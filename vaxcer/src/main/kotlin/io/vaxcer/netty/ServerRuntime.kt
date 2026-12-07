package io.vaxcer.netty

import io.netty.channel.EventLoop
import io.vaxcer.runtime.BlockingMonitor
import io.vaxcer.runtime.REQUEST_ID_MDC_KEY
import io.vaxcer.runtime.RequestContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.slf4j.MDCContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext

/** Coroutine execution context shared by a server's requests. */
internal class ServerRuntime(val monitor: BlockingMonitor?) {
    val scope = CoroutineScope(SupervisorJob())

    private val dispatchers = ConcurrentHashMap<EventLoop, CoroutineDispatcher>()
    private val activeRequests = AtomicInteger()
    private val requestCounter = AtomicLong()
    private val idPrefix = Integer.toHexString((System.nanoTime() xor System.currentTimeMillis()).toInt())

    /**
     * Creates one dispatcher per event loop. Closing the dispatcher would also shut down the event loop.
     * When blocking detection is enabled, measures each segment between coroutine suspensions.
     */
    fun dispatcherFor(eventLoop: EventLoop): CoroutineDispatcher =
        dispatchers.computeIfAbsent(eventLoop) { loop ->
            val raw = loop.asCoroutineDispatcher()
            monitor?.wrap(raw) ?: raw
        }

    /** Creates the request coroutine context with the event-loop dispatcher, request context, and request ID in the MDC. */
    fun requestContext(eventLoop: EventLoop, requestId: String): CoroutineContext =
        dispatcherFor(eventLoop) + RequestContext(requestId) + MDCContext(mapOf(REQUEST_ID_MDC_KEY to requestId))

    fun nextRequestId(): String = "$idPrefix-${requestCounter.incrementAndGet()}"

    fun track(job: Job) {
        activeRequests.incrementAndGet()
        job.invokeOnCompletion { activeRequests.decrementAndGet() }
    }

    val active: Int get() = activeRequests.get()
}
