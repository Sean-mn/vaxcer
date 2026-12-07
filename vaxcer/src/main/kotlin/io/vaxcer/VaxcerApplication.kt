package io.vaxcer

import io.vaxcer.core.container.VaxelContainer
import io.vaxcer.web.server.HttpServer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration

/** 실행 중인 애플리케이션. [stop] 은 서버를 먼저 멈추고 컨테이너를 닫는다. */
public class VaxcerApplication internal constructor(
    public val container: VaxelContainer,
    public val server: HttpServer,
    private val gracePeriod: Duration,
) {
    private val stopped = AtomicBoolean(false)
    private val terminated = CountDownLatch(1)
    private var shutdownHook: Thread? = null

    public val port: Int get() = server.port

    public val environment: io.vaxcer.core.env.Environment get() = container.environment

    public fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        try {
            server.stop(gracePeriod)
        } finally {
            container.close()
            shutdownHook?.let { hook ->
                if (Thread.currentThread() !== hook) runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
            }
            terminated.countDown()
        }
    }

    public fun awaitTermination() {
        terminated.await()
    }

    internal fun installShutdownHook() {
        shutdownHook = Thread({ stop() }, "vaxcer-shutdown").also { Runtime.getRuntime().addShutdownHook(it) }
    }
}
