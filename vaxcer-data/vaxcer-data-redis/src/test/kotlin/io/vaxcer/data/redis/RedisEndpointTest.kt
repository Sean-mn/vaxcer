package io.vaxcer.data.redis

import io.lettuce.core.RedisURI
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class RedisEndpointTest {
    @Test
    fun `진단에는 호스트와 포트와 DB 번호만 표시한다`() {
        val tls = RedisURI.create("rediss://sample-secret@localhost:6380/2")
        assertEquals("rediss://localhost:6380/2", tls.displayEndpoint())
        val ipv6 = RedisURI.create("redis://app:sample-secret@[::1]:6379/3?clientName=private-name")
        assertEquals("redis://[::1]:6379/3", ipv6.displayEndpoint())
    }

    @Test
    fun `잘못된 URI의 자격 증명은 예외와 설정 출력에 나타나지 않는다`() {
        val properties = RedisProperties("redis://sample-secret@bad host")
        val error = assertFailsWith<IllegalArgumentException> { Redis(properties) }
        assertFalse("sample-secret" in error.message.orEmpty())
        assertNull(error.cause)
        assertFalse("sample-secret" in properties.toString())
    }
}
