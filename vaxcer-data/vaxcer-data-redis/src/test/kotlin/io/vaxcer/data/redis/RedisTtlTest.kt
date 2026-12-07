package io.vaxcer.data.redis

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds

class RedisTtlTest {
    @Test
    fun `positive TTLs round up to a whole millisecond`() {
        assertEquals(1L, 1.nanoseconds.toRedisTtlMillis())
        assertEquals(2L, 1_001.microseconds.toRedisTtlMillis())
        assertEquals(3L, 3.milliseconds.toRedisTtlMillis())
        val longTtl = 1_000_000.days
        assertEquals(longTtl.inWholeMilliseconds, longTtl.toRedisTtlMillis())
    }

    @Test
    fun `SET expiration requires a finite positive TTL`() {
        for (invalid in listOf(Duration.ZERO, (-1).nanoseconds, Duration.INFINITE, -Duration.INFINITE)) {
            assertFailsWith<IllegalArgumentException> { invalid.toRedisTtlMillis() }
        }
    }
}
