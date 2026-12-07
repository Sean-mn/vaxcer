package io.vaxcer.web.http

import io.vaxcer.web.annotation.RequestHeader
import io.vaxcer.web.annotation.resolveName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class HttpHeaderTest {
    @Test
    fun `enum과 문자열로 같은 헤더 값을 읽고 쓴다`() {
        val headers = HttpHeaders()
        headers[HttpHeader.SET_COOKIE] = "first=1"
        headers.add("set-cookie", "second=2")
        assertEquals("first=1", headers["Set-Cookie"])
        assertEquals(listOf("first=1", "second=2"), headers.getAll(HttpHeader.SET_COOKIE))
        headers.remove(HttpHeader.SET_COOKIE)
        assertFalse("Set-Cookie" in headers)
        assertFailsWith<IllegalArgumentException> { headers[HttpHeader.PARAMETER_NAME] }
    }

    @Test
    fun `헤더 바인딩은 enum과 사용자 이름 및 추론한 이름을 구분한다`() {
        assertEquals("Authorization", RequestHeader(header = HttpHeader.AUTHORIZATION).resolveName { error("unused") })
        assertEquals("X-Tenant", RequestHeader("X-Tenant").resolveName { error("unused") })
        assertEquals("x-request-id", RequestHeader().resolveName { "x-request-id" })
        assertFailsWith<IllegalArgumentException> { RequestHeader("X-Tenant", HttpHeader.HOST).resolveName { "host" } }
    }
}
