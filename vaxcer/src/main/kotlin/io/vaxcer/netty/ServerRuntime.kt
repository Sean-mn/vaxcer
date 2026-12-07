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

/** 서버 하나가 공유하는 코루틴 실행 환경. */
internal class ServerRuntime(val monitor: BlockingMonitor?) {
    val scope = CoroutineScope(SupervisorJob())

    private val dispatchers = ConcurrentHashMap<EventLoop, CoroutineDispatcher>()
    private val activeRequests = AtomicInteger()
    private val requestCounter = AtomicLong()
    private val idPrefix = Integer.toHexString((System.nanoTime() xor System.currentTimeMillis()).toInt())

    /**
     * 이벤트루프마다 디스패처를 하나만 만든다. 이 디스패처는 닫지 않는다(닫으면 이벤트루프가 종료된다).
     * 블로킹 감지가 켜져 있으면 모든 코루틴 조각의 실행 시간을 잰다.
     */
    fun dispatcherFor(eventLoop: EventLoop): CoroutineDispatcher =
        dispatchers.computeIfAbsent(eventLoop) { loop ->
            val raw = loop.asCoroutineDispatcher()
            monitor?.wrap(raw) ?: raw
        }

    /** 요청 코루틴의 컨텍스트: 이벤트루프 디스패처, 요청 컨텍스트, MDC(requestId). */
    fun requestContext(eventLoop: EventLoop, requestId: String): CoroutineContext =
        dispatcherFor(eventLoop) + RequestContext(requestId) + MDCContext(mapOf(REQUEST_ID_MDC_KEY to requestId))

    fun nextRequestId(): String = "$idPrefix-${requestCounter.incrementAndGet()}"

    fun track(job: Job) {
        activeRequests.incrementAndGet()
        job.invokeOnCompletion { activeRequests.decrementAndGet() }
    }

    val active: Int get() = activeRequests.get()
}
