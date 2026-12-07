package io.vaxcer.netty

import io.netty.bootstrap.ServerBootstrap
import io.netty.channel.Channel
import io.netty.channel.ChannelInitializer
import io.netty.channel.ChannelOption
import io.netty.channel.EventLoopGroup
import io.netty.channel.MultiThreadIoEventLoopGroup
import io.netty.channel.socket.SocketChannel
import io.netty.handler.codec.http.HttpObjectAggregator
import io.netty.handler.codec.http.HttpServerCodec
import io.netty.handler.codec.http.HttpServerKeepAliveHandler
import io.vaxcer.runtime.BlockedThreadEvent
import io.vaxcer.runtime.BlockingMonitor
import io.vaxcer.web.HttpExchangeObserver
import io.vaxcer.web.WebHandler
import io.vaxcer.web.server.HttpServer
import io.vaxcer.web.server.ServerConfig
import io.vaxcer.web.server.Transport
import kotlinx.coroutines.cancel
import org.slf4j.LoggerFactory
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration

public class NettyHttpServer private constructor(
    private val config: ServerConfig,
    private val webHandler: WebHandler,
    onBlocked: (BlockedThreadEvent) -> Unit,
    private val observer: HttpExchangeObserver?,
) : HttpServer {
    public constructor(
        config: ServerConfig, webHandler: WebHandler,
        onBlocked: (BlockedThreadEvent) -> Unit = BlockingMonitor::logBlocked,
    ) : this(config, webHandler, onBlocked, null)

    public constructor(config: ServerConfig, webHandler: WebHandler, observer: HttpExchangeObserver?) :
        this(config, webHandler, BlockingMonitor::logBlocked, observer)

    private val runtime = ServerRuntime(config.blockedThreadThreshold?.let { BlockingMonitor(it, onBlocked) })
    private val started = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)
    private val terminated = CountDownLatch(1)

    private var bossGroup: EventLoopGroup? = null
    private var workerGroup: EventLoopGroup? = null
    private var serverChannel: Channel? = null
    private var shutdownHook: Thread? = null

    override val port: Int
        get() = (serverChannel?.localAddress() as? InetSocketAddress)?.port
            ?: error("The server has not started")

    override val isRunning: Boolean get() = started.get() && !stopped.get()

    /** The active transport. If [ServerConfig.transport] is AUTO, startup selects the transport. */
    public var transport: Transport = config.transport
        private set

    override fun start(): HttpServer {
        check(started.compareAndSet(false, true)) { "The server has already started" }
        val selected = Transports.select(config.transport)
        transport = selected.transport
        val boss = MultiThreadIoEventLoopGroup(1, selected.ioHandlerFactory())
        val worker = MultiThreadIoEventLoopGroup(config.ioThreads, selected.ioHandlerFactory())
        bossGroup = boss
        workerGroup = worker

        try {
            serverChannel = ServerBootstrap()
                .group(boss, worker)
                .channel(selected.serverChannel)
                .option(ChannelOption.SO_BACKLOG, 1024)
                .childOption(ChannelOption.TCP_NODELAY, true)
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childHandler(object : ChannelInitializer<SocketChannel>() {
                    override fun initChannel(ch: SocketChannel) {
                        ch.pipeline()
                            .addLast("codec", HttpServerCodec(config.maxInitialLineLength, config.maxHeaderSize, 8192))
                            .addLast("keepAlive", HttpServerKeepAliveHandler())
                            .addLast("streamingBody", StreamingBodyHandler(webHandler, config.maxStreamingContentLength))
                            .addLast("aggregator", HttpObjectAggregator(config.maxContentLength))
                            .addLast("dispatcher", RequestDispatchHandler(webHandler, runtime, observer))
                    }
                })
                .bind(config.host, config.port)
                .sync()
                .channel()
        } catch (e: Throwable) {
            runtime.monitor?.close()
            boss.shutdownGracefully(0, 0, TimeUnit.SECONDS)
            worker.shutdownGracefully(0, 0, TimeUnit.SECONDS)
            terminated.countDown()
            throw e
        }

        if (config.installShutdownHook) {
            shutdownHook = Thread({ stop() }, "vaxcer-shutdown").also { Runtime.getRuntime().addShutdownHook(it) }
        }
        log.info("Vaxcer started on {}:{} ({} routes, {})", config.host, port, webHandler.router.routes.size, transport.name.lowercase())
        return this
    }

    override fun stop(gracePeriod: Duration) {
        if (!started.get() || !stopped.compareAndSet(false, true)) return
        log.info("Vaxcer stopping (grace period {})", gracePeriod)

        // Stop accepting new connections.
        serverChannel?.close()?.syncUninterruptibly()

        // Wait for active requests to finish.
        val deadline = System.nanoTime() + gracePeriod.inWholeNanoseconds
        while (runtime.active > 0 && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        if (runtime.active > 0) log.warn("Cancelling {} requests that exceeded the shutdown grace period", runtime.active)

        // Cancel remaining coroutines and shut down the event loops.
        runtime.scope.cancel()
        runtime.monitor?.close()
        workerGroup?.shutdownGracefully(0, 2, TimeUnit.SECONDS)?.syncUninterruptibly()
        bossGroup?.shutdownGracefully(0, 2, TimeUnit.SECONDS)?.syncUninterruptibly()

        shutdownHook?.let { hook ->
            if (Thread.currentThread() !== hook) {
                runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
            }
        }
        log.info("Vaxcer stopped")
        terminated.countDown()
    }

    override fun awaitTermination() {
        terminated.await()
    }

    private companion object {
        private val log = LoggerFactory.getLogger(NettyHttpServer::class.java)
    }
}
