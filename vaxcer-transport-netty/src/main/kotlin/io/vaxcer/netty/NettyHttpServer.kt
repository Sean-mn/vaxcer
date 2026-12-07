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
            ?: error("서버가 시작되지 않았습니다")

    override val isRunning: Boolean get() = started.get() && !stopped.get()

    /** 실제로 쓰는 전송 방식. [ServerConfig.transport] 가 AUTO 면 시작할 때 정해진다. */
    public var transport: Transport = config.transport
        private set

    override fun start(): HttpServer {
        check(started.compareAndSet(false, true)) { "이미 시작된 서버입니다" }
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

        // 1. 새 연결을 받지 않는다.
        serverChannel?.close()?.syncUninterruptibly()

        // 2. 진행 중인 요청이 끝나기를 기다린다.
        val deadline = System.nanoTime() + gracePeriod.inWholeNanoseconds
        while (runtime.active > 0 && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        if (runtime.active > 0) log.warn("유예 시간 안에 끝나지 않은 요청 {}건을 취소합니다", runtime.active)

        // 3. 남은 코루틴을 취소하고 이벤트루프를 닫는다.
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
