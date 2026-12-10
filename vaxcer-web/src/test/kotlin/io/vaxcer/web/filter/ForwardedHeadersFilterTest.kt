package io.vaxcer.web.filter

import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ForwardedHeadersFilterTest {
    private val filter = ForwardedHeadersFilter()

    private fun request(peer: String?, vararg headers: Pair<String, String>) = object : HttpRequest {
        override val method = HttpMethod.GET
        override val path = "/"
        override val headers = HttpHeaders.of("Host" to "internal:8080", *headers)
        override val queryParameters = emptyMap<String, List<String>>()
        override val pathVariables = emptyMap<String, String>()
        override val body = ByteArray(0)
        override val remoteAddress = peer
    }

    @Test
    fun `ignores headers from a peer that is not a trusted proxy`() {
        assertNull(filter.resolve(request("203.0.113.9", "X-Forwarded-For" to "198.51.100.1", "X-Forwarded-Proto" to "https")))
    }

    @Test
    fun `takes the nearest untrusted address so a client cannot spoof the chain`() {
        val resolved = filter.resolve(request("10.0.0.1", "X-Forwarded-For" to "1.1.1.1, 198.51.100.7, 10.0.0.2"))!!
        assertEquals("198.51.100.7", resolved.remoteAddress)
    }

    @Test
    fun `applies proto, host, and port of the client hop`() {
        val resolved = filter.resolve(
            request("127.0.0.1", "X-Forwarded-For" to "198.51.100.7", "X-Forwarded-Proto" to "HTTPS", "X-Forwarded-Host" to "api.example.com", "X-Forwarded-Port" to "8443"),
        )!!
        assertEquals("https", resolved.scheme)
        assertEquals("api.example.com:8443", resolved.host)
    }

    @Test
    fun `parses RFC 7239 elements with quotes, IPv6, and ports`() {
        val resolved = filter.resolve(
            request("::1", "Forwarded" to "for=\"[2001:db8::1]:4711\";proto=https;host=example.com, for=10.0.0.5:1234"),
        )!!
        assertEquals("2001:db8:0:0:0:0:0:1", resolved.remoteAddress)
        assertEquals("https", resolved.scheme)
        assertEquals("example.com", resolved.host)
    }

    @Test
    fun `rejects invalid scheme and host values`() {
        val resolved = filter.resolve(
            request("127.0.0.1", "X-Forwarded-For" to "198.51.100.7", "X-Forwarded-Proto" to "javascript", "X-Forwarded-Host" to "evil.com/path"),
        )!!
        assertEquals("http", resolved.scheme)
        assertEquals("internal:8080", resolved.host)
    }

    @Test
    fun `keeps the peer address for obfuscated or host name nodes without a DNS lookup`() {
        assertEquals("127.0.0.1", filter.resolve(request("127.0.0.1", "Forwarded" to "for=_hidden;proto=https"))!!.remoteAddress)
        assertEquals("127.0.0.1", filter.resolve(request("127.0.0.1", "X-Forwarded-For" to "localhost"))!!.remoteAddress)
    }

    @Test
    fun `matches CIDR ranges`() {
        val range = IpRange.parse("172.16.0.0/12")
        assertTrue(range.contains(IpRange.literal("172.31.255.255")!!))
        assertFalse(range.contains(IpRange.literal("172.32.0.0")!!))
        assertFalse(range.contains(IpRange.literal("::1")!!))
        assertTrue(IpRange.parse("fc00::/7").contains(IpRange.literal("fd12::1")!!))
        assertNull(IpRange.literal("example.com"))
    }
}
