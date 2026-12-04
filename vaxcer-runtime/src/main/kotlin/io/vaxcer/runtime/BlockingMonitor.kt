package io.vaxcer.runtime

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import org.slf4j.LoggerFactory
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * 이벤트루프 스레드에서 오래 실행되는 코드를 찾는다.
 *
 * 이벤트루프에서 실행되는 코드 조각(코루틴이 suspend 없이 이어서 도는 구간)마다 시작 시각을 기록하고,
 * 감시 스레드가 [threshold] 를 넘긴 조각을 발견하면 그 순간의 스택트레이스와 함께 [onBlocked] 를 부른다.
 * 루프 큐의 대기 시간은 재지 않으므로, 부하가 높을 뿐인 상황에서는 경고가 나지 않는다.
 *
 * 조각 하나에 한 번만 보고한다.
 */
public class BlockingMonitor(
    public val threshold: Duration = DEFAULT_THRESHOLD,
    private val onBlocked: (BlockedThreadEvent) -> Unit = ::logBlocked,
) : AutoCloseable {
    init {
        require(threshold.isPositive()) { "threshold 는 양수여야 합니다: $threshold" }
    }

    private class ThreadState(val thread: Thread) {
        @Volatile
        var startedAt: Long = 0L

        @Volatile
        var reportedFor: Long = 0L
    }

    private val states = CopyOnWriteArrayList<ThreadState>()
    private val local = ThreadLocal.withInitial { ThreadState(Thread.currentThread()).also { states += it } }
    private val thresholdNanos = threshold.inWholeNanoseconds

    @Volatile
    private var running = true

    private val watchdog = Thread(::watch, "vaxcer-blocked-thread-checker").apply {
        isDaemon = true
        start()
    }

    /** [block] 을 감시 대상 구간으로 실행한다. 중첩되면 가장 바깥 구간만 잰다. */
    public inline fun <T> monitored(block: () -> T): T {
        val token = enter()
        try {
            return block()
        } finally {
            exit(token)
        }
    }

    /** @suppress [monitored] 전용. */
    @PublishedApi
    internal fun enter(): Boolean {
        val state = local.get()
        if (state.startedAt != 0L) return false
        state.startedAt = System.nanoTime()
        return true
    }

    /** @suppress [monitored] 전용. */
    @PublishedApi
    internal fun exit(outermost: Boolean) {
        if (outermost) local.get().startedAt = 0L
    }

    /** [delegate] 가 실행하는 모든 코루틴 조각을 감시하는 디스패처. */
    public fun wrap(delegate: CoroutineDispatcher): CoroutineDispatcher = MonitoredDispatcher(delegate, this)

    private fun watch() {
        val interval = maxOf(10L, threshold.inWholeMilliseconds / 4)
        while (running) {
            try {
                TimeUnit.MILLISECONDS.sleep(interval)
            } catch (e: InterruptedException) {
                return
            }
            val now = System.nanoTime()
            for (state in states) {
                val started = state.startedAt
                if (started == 0L || state.reportedFor == started) continue
                val elapsed = now - started
                if (elapsed < thresholdNanos) continue
                state.reportedFor = started
                val event = BlockedThreadEvent(state.thread, elapsed.toDuration(), state.thread.stackTrace)
                try {
                    onBlocked(event)
                } catch (e: Throwable) {
                    log.warn("블로킹 감지 콜백 실패", e)
                }
            }
        }
    }

    override fun close() {
        running = false
        watchdog.interrupt()
    }

    private class MonitoredDispatcher(
        private val delegate: CoroutineDispatcher,
        private val monitor: BlockingMonitor,
    ) : CoroutineDispatcher() {
        override fun isDispatchNeeded(context: CoroutineContext): Boolean = delegate.isDispatchNeeded(context)

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            delegate.dispatch(context, Runnable { monitor.monitored { block.run() } })
        }

        override fun toString(): String = "Monitored($delegate)"
    }

    public companion object {
        public val DEFAULT_THRESHOLD: Duration = 200.milliseconds
        private val log = LoggerFactory.getLogger(BlockingMonitor::class.java)

        private fun Long.toDuration(): Duration = (this / 1_000_000).milliseconds

        /** 기본 동작: 스택트레이스를 담아 WARN 로그를 남긴다. */
        public fun logBlocked(event: BlockedThreadEvent) {
            log.warn(
                "이벤트루프 스레드 '{}' 가 {} 이상 막혀 있습니다. 블로킹 코드라면 @Blocking 이나 blocking { } 으로 옮기세요",
                event.thread.name,
                event.blockedFor,
                event.asException(),
            )
        }
    }
}

public class BlockedThreadEvent(
    public val thread: Thread,
    public val blockedFor: Duration,
    public val stackTrace: Array<StackTraceElement>,
) {
    /** 로그에 스택트레이스를 찍기 위한 예외. 던지지 않는다. */
    public fun asException(): Throwable =
        BlockedThreadException("'${thread.name}' 가 $blockedFor 동안 실행 중인 위치").also { it.stackTrace = stackTrace }
}

public class BlockedThreadException internal constructor(message: String) : RuntimeException(message)
