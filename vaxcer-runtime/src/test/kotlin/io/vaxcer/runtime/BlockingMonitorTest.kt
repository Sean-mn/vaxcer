package io.vaxcer.runtime

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class BlockingMonitorTest {

    @Test
    fun `임계값을 넘긴 구간을 스택트레이스와 함께 한 번만 보고한다`() {
        val events = CopyOnWriteArrayList<BlockedThreadEvent>()
        BlockingMonitor(50.milliseconds) { events += it }.use { monitor ->
            monitor.monitored { sleepingCode() }
            monitor.monitored { /* 빠른 구간 */ }
            Thread.sleep(100)
        }
        assertEquals(1, events.size)
        val event = events.single()
        assertEquals(Thread.currentThread(), event.thread)
        assertTrue(event.blockedFor >= 50.milliseconds, "blockedFor=${event.blockedFor}")
        assertTrue(event.stackTrace.any { it.methodName == "sleepingCode" }, event.stackTrace.joinToString("\n"))
    }

    private fun sleepingCode() = Thread.sleep(250)

    @Test
    fun `suspend 로 기다리는 시간은 블로킹이 아니다`() {
        val events = CopyOnWriteArrayList<BlockedThreadEvent>()
        val executor = Executors.newSingleThreadExecutor()
        BlockingMonitor(50.milliseconds) { events += it }.use { monitor ->
            val dispatcher = monitor.wrap(executor.asCoroutineDispatcher())
            runBlocking {
                launch(dispatcher) {
                    delay(200)
                    withContext(BlockingDispatcher.dispatcher) { Thread.sleep(200) }
                }.join()
            }
            Thread.sleep(100)
        }
        executor.shutdown()
        assertTrue(events.isEmpty(), events.joinToString { it.thread.name })
    }

    @Test
    fun `감시 디스패처에서 블로킹하면 보고한다`() {
        val events = CopyOnWriteArrayList<BlockedThreadEvent>()
        val executor = Executors.newSingleThreadExecutor { Thread(it, "loop-1") }
        BlockingMonitor(50.milliseconds) { events += it }.use { monitor ->
            val dispatcher = monitor.wrap(executor.asCoroutineDispatcher())
            runBlocking {
                launch(dispatcher) {
                    delay(10)
                    Thread.sleep(250)
                }.join()
            }
        }
        executor.shutdown()
        assertEquals(listOf("loop-1"), events.map { it.thread.name })
    }
}
