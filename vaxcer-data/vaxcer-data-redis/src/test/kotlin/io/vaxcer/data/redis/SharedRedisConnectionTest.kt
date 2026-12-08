package io.vaxcer.data.redis

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SharedRedisConnectionTest {
    @Test
    fun `callers share an attempt and retry after connection failure`() = runBlocking {
        val attempts = mutableListOf<CompletableDeferred<String>>()
        val shared = SharedRedisConnection { CompletableDeferred<String>().also(attempts::add) }
        val first = shared.acquire()
        val waiter = launch(start = CoroutineStart.UNDISPATCHED) { shared.acquire().await() }
        waiter.cancelAndJoin()
        assertSame(first, shared.acquire())
        assertFalse(first.isCancelled)
        attempts.single().completeExceptionally(IllegalStateException("Connection failed"))
        assertFailsWith<IllegalStateException> { first.await() }

        val retry = shared.acquire()
        assertEquals(2, attempts.size)
        attempts.last().complete("connected")
        assertEquals("connected", retry.await())
        assertSame(retry, shared.acquire())
    }

    @Test
    fun `closing during connection releases waiters and prevents new attempts`() {
        val shared = SharedRedisConnection { CompletableDeferred<String>() }
        val pending = shared.acquire()
        shared.close()
        assertTrue(pending.isCancelled)
        assertFailsWith<IllegalStateException> { shared.acquire() }
    }

    @Test
    fun `creating Redis operations can defer the first connection until use`() = runBlocking {
        val redis = Redis(RedisProperties("redis://127.0.0.1:1"), failFast = false)
        val operations = redis.use { RedisOperations(it) }
        val error = assertFailsWith<IllegalStateException> { operations.get("sample") }
        assertEquals("The Redis client is closed", error.message)
    }
}
