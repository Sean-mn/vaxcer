package bench

import io.netty.bootstrap.Bootstrap
import io.netty.buffer.Unpooled
import io.netty.channel.Channel
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInitializer
import io.netty.channel.ChannelOption
import io.netty.channel.MultiThreadIoEventLoopGroup
import io.netty.channel.SimpleChannelInboundHandler
import io.netty.channel.nio.NioIoHandler
import io.netty.channel.socket.SocketChannel
import io.netty.channel.socket.nio.NioSocketChannel
import io.netty.handler.codec.http.DefaultFullHttpRequest
import io.netty.handler.codec.http.FullHttpResponse
import io.netty.handler.codec.http.HttpClientCodec
import io.netty.handler.codec.http.HttpHeaderNames
import io.netty.handler.codec.http.HttpMethod
import io.netty.handler.codec.http.HttpObjectAggregator
import io.netty.handler.codec.http.HttpVersion
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** 지연 시간 히스토그램. 0~100ms 는 10µs 단위, 그 위는 1ms 단위로 10초까지. 한 스레드에서만 기록한다. */
class Histogram {
    private val fine = LongArray(10_000)
    private val coarse = LongArray(10_000)
    var count = 0L
        private set

    fun record(nanos: Long) {
        val micros = nanos / 1_000
        if (micros < 100_000) fine[(micros / 10).toInt()]++ else coarse[(micros / 1_000).coerceAtMost(9_999).toInt()]++
        count++
    }

    fun merge(other: Histogram) {
        for (i in fine.indices) fine[i] += other.fine[i]
        for (i in coarse.indices) coarse[i] += other.coarse[i]
        count += other.count
    }

    /** [q] 분위수 (0..1) 의 지연 시간, 밀리초. */
    fun percentile(q: Double): Double {
        if (count == 0L) return 0.0
        val target = (count * q).toLong().coerceAtLeast(1)
        var seen = 0L
        for (i in fine.indices) {
            seen += fine[i]
            if (seen >= target) return (i * 10 + 10) / 1_000.0
        }
        for (i in coarse.indices) {
            seen += coarse[i]
            if (seen >= target) return (i + 1).toDouble()
        }
        return 10_000.0
    }
}

data class LoadResult(
    val requests: Long,
    val errors: Long,
    val seconds: Double,
    val latency: Histogram,
    val errorCauses: Map<String, Int> = emptyMap(),
) {
    val rps: Double get() = requests / seconds
}

/** 연결 [connections] 개로 응답을 받는 즉시 다음 요청을 보낸다 (closed-loop, 파이프라이닝 없음). */
class LoadGenerator(private val threads: Int) : AutoCloseable {
    private val group = MultiThreadIoEventLoopGroup(threads, NioIoHandler.newFactory())
    private val histograms = ThreadLocal.withInitial { Histogram().also { all += it } }
    private val all = java.util.concurrent.CopyOnWriteArrayList<Histogram>()
    private val causes = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun run(host: String, port: Int, path: String, connections: Int, seconds: Int): LoadResult {
        all.clear()
        causes.clear()
        val requests = AtomicLong()
        val errors = AtomicLong()
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val closed = CountDownLatch(connections)
        val template = DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, path, Unpooled.EMPTY_BUFFER).apply {
            headers().set(HttpHeaderNames.HOST, "$host:$port")
        }
        val generation = Any()
        histogramsReset(generation)

        val bootstrap = Bootstrap().group(group).channel(NioSocketChannel::class.java)
            .option(ChannelOption.TCP_NODELAY, true)
            .handler(object : ChannelInitializer<SocketChannel>() {
                override fun initChannel(ch: SocketChannel) {
                    ch.pipeline().addLast(HttpClientCodec(), HttpObjectAggregator(1 shl 20), object : SimpleChannelInboundHandler<FullHttpResponse>() {
                        private var sentAt = 0L

                        private fun send(channel: Channel) {
                            sentAt = System.nanoTime()
                            channel.writeAndFlush(template.retainedDuplicate())
                        }

                        override fun channelActive(ctx: ChannelHandlerContext) = send(ctx.channel())

                        override fun channelRead0(ctx: ChannelHandlerContext, msg: FullHttpResponse) {
                            histograms.get().record(System.nanoTime() - sentAt)
                            requests.incrementAndGet()
                            if (msg.status().code() != 200) errors.incrementAndGet()
                            if (running.get()) send(ctx.channel()) else ctx.close()
                        }

                        override fun channelInactive(ctx: ChannelHandlerContext) = closed.countDown()

                        @Deprecated("Deprecated in Java")
                        override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
                            errors.incrementAndGet()
                            causes.merge("${cause.javaClass.simpleName}: ${cause.message}", 1, Int::plus)
                            ctx.close()
                        }
                    })
                }
            })

        // macOS 의 accept backlog 는 기본 128 이다. 한꺼번에 연결하면 커널이 끊으므로 나눠서 연결한다.
        val channels = (1..connections).chunked(100).flatMap { batch ->
            batch.map { bootstrap.connect(host, port) }.onEach { it.awaitUninterruptibly() }
        }
        val failed = channels.count { !it.isSuccess }
        if (failed > 0) {
            causes.merge("연결 실패: ${channels.first { !it.isSuccess }.cause()?.message}", failed, Int::plus)
            repeat(failed) { closed.countDown() }
        }
        val startedAt = System.nanoTime()
        Thread.sleep(seconds * 1_000L)
        running.set(false)
        val elapsed = (System.nanoTime() - startedAt) / 1e9
        val measured = requests.get()
        closed.await(10, TimeUnit.SECONDS)
        template.release()

        val merged = Histogram()
        all.forEach { merged.merge(it) }
        return LoadResult(measured, errors.get(), elapsed, merged, causes.toMap())
    }

    /** 실행마다 스레드별 히스토그램을 새로 만든다. */
    private fun histogramsReset(@Suppress("UNUSED_PARAMETER") generation: Any) {
        group.forEach { executor -> executor.submit { histograms.remove() }.syncUninterruptibly() }
    }

    override fun close() {
        group.shutdownGracefully(0, 1, TimeUnit.SECONDS).syncUninterruptibly()
    }
}
