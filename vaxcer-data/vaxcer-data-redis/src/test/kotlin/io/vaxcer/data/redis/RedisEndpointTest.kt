package io.vaxcer.data.redis

import io.lettuce.core.RedisURI
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class RedisEndpointTest {
    @Test
    fun `the diagnostic endpoint includes only the host port and database number`() {
        val tls = RedisURI.create("rediss://sample-secret@localhost:6380/2")
        assertEquals("rediss://localhost:6380/2", tls.displayEndpoint())
        val ipv6 = RedisURI.create("redis://app:sample-secret@[::1]:6379/3?clientName=private-name")
        assertEquals("redis://[::1]:6379/3", ipv6.displayEndpoint())
    }

    @Test
    fun `invalid URI credentials stay out of exceptions and configuration output`() {
        val properties = RedisProperties("redis://sample-secret@bad host")
        val error = assertFailsWith<IllegalArgumentException> { Redis(properties) }
        assertFalse("sample-secret" in error.message.orEmpty())
        assertNull(error.cause)
        assertFalse("sample-secret" in properties.toString())
    }
}
