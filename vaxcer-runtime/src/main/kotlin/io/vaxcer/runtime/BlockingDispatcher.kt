package io.vaxcer.runtime

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/**
 * Runs blocking code outside the event loop.
 *
 * A blocking call on an event-loop thread stalls every connection assigned to that loop.
 * Handlers annotated with `@Blocking` and [blocking] blocks run on this dispatcher.
 */
public object BlockingDispatcher {
    public const val DEFAULT_PARALLELISM: Int = 64

    @Volatile
    public var dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(DEFAULT_PARALLELISM)
        private set

    /** Call once during application startup. */
    public fun configure(parallelism: Int) {
        require(parallelism > 0) { "parallelism must be at least 1: $parallelism" }
        dispatcher = Dispatchers.IO.limitedParallelism(parallelism)
    }
}

/** Runs [block] on the blocking worker pool and returns its result. */
public suspend fun <T> blocking(block: () -> T): T =
    withContext(BlockingDispatcher.dispatcher) { block() }
