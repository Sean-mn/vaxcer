package io.vaxcer.runtime

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class BlockingMonitorTest {

    @Test
    fun `reports a segment over the threshold once with its stack trace`() {
        val events = CopyOnWriteArrayList<BlockedThreadEvent>()
        BlockingMonitor(50.milliseconds) { events += it }.use { monitor ->
            monitor.monitored { sleepingCode() }
            monitor.monitored { /* Fast segment. */ }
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
    fun `time spent suspended is excluded`() {
        val events = CopyOnWriteArrayList<BlockedThreadEvent>()
        val executor = Executors.newSingleThreadExecutor()
        BlockingMonitor(50.milliseconds) { events += it }.use { monitor ->
            val dispatcher = monitor.wrap(executor.asCoroutineDispatcher())
            runBlocking {
                launch(dispatcher) {
                    delay(200)
                }.join()
            }
            Thread.sleep(100)
        }
        executor.shutdown()
        assertTrue(events.isEmpty(), events.joinToString { it.thread.name })
    }

    @Test
    fun `reports blocking on the monitored dispatcher`() {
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
