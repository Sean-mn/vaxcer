package io.vaxcer.web.http

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours

class CookieTest {
    @Test
    fun `parses cookie headers and keeps the first value of a repeated name`() {
        val cookies = Cookies.parse(listOf("a=1; b=\"quoted\"; broken; =x", "a=2; c="))
        assertEquals(mapOf("a" to "1", "b" to "quoted", "c" to ""), cookies)
    }

    @Test
    fun `formats restrictive defaults`() {
        assertEquals("id=abc; Path=/; HttpOnly; SameSite=Lax", Cookie("id", "abc").toSetCookieHeader())
    }

    @Test
    fun `formats all attributes`() {
        val header = Cookie("id", "abc", maxAge = 1.hours, domain = "example.com", secure = true, sameSite = SameSite.STRICT).toSetCookieHeader()
        assertTrue(header.startsWith("id=abc; Max-Age=3600; Expires="), header)
        assertTrue(header.endsWith("; Domain=example.com; Path=/; Secure; HttpOnly; SameSite=Strict"), header)
    }

    @Test
    fun `expired cookie has zero max age and the epoch expiry`() {
        val header = Cookie.expired("id").toSetCookieHeader()
        assertTrue(header.startsWith("id=; Max-Age=0; Expires=Thu, 1 Jan 1970 00:00:00 GMT"), header)
    }

    @Test
    fun `rejects values that could inject attributes or headers`() {
        assertFailsWith<IllegalArgumentException> { Cookie("id", "a; Domain=evil") }
        assertFailsWith<IllegalArgumentException> { Cookie("id", "a\r\nX: y") }
        assertFailsWith<IllegalArgumentException> { Cookie("bad name", "a") }
        assertFailsWith<IllegalArgumentException> { Cookie("id", "a", path = "/; Secure") }
        assertFailsWith<IllegalArgumentException> { Cookie("id", "a", sameSite = SameSite.NONE) }
    }

    @Test
    fun `adds one Set-Cookie header per cookie`() {
        val response = HttpResponse.ok("").withCookie(Cookie("a", "1")).withCookie(Cookie("b", "2"))
        assertEquals(listOf("a=1; Path=/; HttpOnly; SameSite=Lax", "b=2; Path=/; HttpOnly; SameSite=Lax"), response.headers.getAll("Set-Cookie"))
        val entity = ResponseEntity.ok("x").cookie(Cookie("a", "1")).cookie(Cookie.expired("b"))
        assertEquals(2, entity.headers.getAll("Set-Cookie").size)
    }
}
