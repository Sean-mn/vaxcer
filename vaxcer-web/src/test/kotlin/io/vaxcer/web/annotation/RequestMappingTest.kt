package io.vaxcer.web.annotation

import io.vaxcer.web.http.HttpMethod
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RequestMappingTest {
    @Test
    fun `문자열과 열거형 메서드를 합친다`() {
        val mapping = RequestMapping(method = arrayOf("get"), methods = arrayOf(HttpMethod.HEAD, HttpMethod.OPTIONS))
        assertEquals(listOf(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS), mapping.resolveMethods { error(it) })
    }

    @Test
    fun `두 표기로 같은 메서드를 지정하면 거부한다`() {
        val mapping = RequestMapping(method = arrayOf("get"), methods = arrayOf(HttpMethod.GET))
        assertFailsWith<IllegalStateException> { mapping.resolveMethods { error(it) } }
    }

    @Test
    fun `올바른 열거형과 함께 지정한 잘못된 문자열도 거부한다`() {
        val mapping = RequestMapping(method = arrayOf("unknown"), methods = arrayOf(HttpMethod.GET))
        assertFailsWith<IllegalStateException> { mapping.resolveMethods { error(it) } }
    }
}
