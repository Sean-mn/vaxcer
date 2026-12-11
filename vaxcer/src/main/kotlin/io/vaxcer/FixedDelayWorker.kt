package io.vaxcer

import io.vaxcer.core.ApplicationWorker
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import kotlin.time.Duration

/**
 * Runs [task] after [initialDelay], then waits [interval] after each run completes.
 * Register the returned worker as a Vaxel. Each application instance runs its own worker.
 * A failed run is logged. Shutdown cancels the active run and waits for its cleanup.
 */
public fun fixedDelayWorker(
    name: String,
    interval: Duration,
    initialDelay: Duration = Duration.ZERO,
    task: suspend () -> Unit,
): ApplicationWorker = FixedDelayWorker(name, interval, initialDelay, Dispatchers.Default, task)

internal class FixedDelayWorker(
    name: String,
    interval: Duration,
    initialDelay: Duration,
    dispatcher: CoroutineDispatcher,
    task: suspend () -> Unit,
) : ApplicationWorker {
    init {
        require(name.isNotBlank()) { "Worker name must not be blank" }
        require(interval.isFinite() && interval.isPositive()) { "Worker interval must be positive and finite" }
        require(initialDelay.isFinite() && !initialDelay.isNegative()) { "Worker initial delay must be non-negative and finite" }
    }

    private val job = CoroutineScope(dispatcher + CoroutineName(name)).launch(start = CoroutineStart.LAZY) {
        delay(initialDelay)
        while (isActive) {
            try {
                coroutineScope { task() }
            } catch (e: Exception) {
                ensureActive()
                LoggerFactory.getLogger(FixedDelayWorker::class.java).error("Fixed-delay worker '{}' failed", name, e)
            }
            delay(interval)
        }
    }

    override fun start() {
        job.start()
    }

    override fun beginShutdown() {
        job.cancel()
    }

    override fun stop() {
        runBlocking { job.cancelAndJoin() }
    }
}
