package io.vaxcer.test

import io.vaxcer.web.http.Form
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.net.http.WebSocket
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class TestHelpersTest {
    @Test
    fun `multipart body parses back into the same fields and files`() = runBlocking {
        val request = TestRequest().apply {
            multipart {
                field("title", "hello \"quoted\"")
                file("file", "a.txt", "line1\r\n--not-a-boundary".toByteArray(), "text/plain")
            }
        }
        val contentType = request.headers.single { it.first == "Content-Type" }.second
        val form = Form.parse(contentType, request.bodyBytes()!!)
        assertEquals("hello \"quoted\"", form.field("title"))
        val file = form.file("file")!!
        assertEquals("a.txt", file.filename)
        assertEquals("text/plain", file.contentType)
        assertContentEquals("line1\r\n--not-a-boundary".toByteArray(), file.bytes())
    }

    @Test
    fun `urlencoded form and cookies are encoded`() {
        val request = TestRequest().apply {
            form("q" to "a b", "lang" to "한")
            cookie("a", "1")
            cookie("b", "2")
        }
        assertEquals("q=a+b&lang=%ED%95%9C", String(request.bodyBytes()!!, StandardCharsets.UTF_8))
        assertEquals("a=1; b=2", request.headers.single { it.first == "Cookie" }.second)
    }

    @Test
    fun `cookies are read from Set-Cookie headers without attributes`() {
        val response = TestResponse(
            "GET /", 200, mapOf("set-cookie" to listOf("session=abc; Path=/; HttpOnly", "theme=dark")), ByteArray(0), JsonMapper(),
        )
        assertEquals(mapOf("session" to "abc", "theme" to "dark"), response.cookies)
        response.expectCookie("session", "abc")
        assertFailsWith<AssertionError> { response.expectCookie("theme", "light") }
    }

    @Test
    fun `listener joins fragments into whole messages`() {
        val listener = TestWebSocket.Listener()
        val socket = FakeWebSocket()
        listener.onText(socket, "hel", false)
        listener.onText(socket, "lo", true)
        listener.onBinary(socket, ByteBuffer.wrap(byteArrayOf(1, 2)), false)
        listener.onBinary(socket, ByteBuffer.wrap(byteArrayOf(3)), true)
        listener.onClose(socket, 1001, "bye")

        assertEquals("hello", listener.messages.take())
        assertContentEquals(byteArrayOf(1, 2, 3), listener.messages.take() as ByteArray)
        assertEquals(1001, assertIs<TestWebSocket.Closed>(listener.messages.take()).code)
        assertEquals(4, socket.requested)
    }

    private class FakeWebSocket : WebSocket {
        var requested = 0L
        override fun request(n: Long) { requested += n }
        override fun sendText(data: CharSequence, last: Boolean) = throw UnsupportedOperationException()
        override fun sendBinary(data: ByteBuffer, last: Boolean) = throw UnsupportedOperationException()
        override fun sendPing(message: ByteBuffer) = throw UnsupportedOperationException()
        override fun sendPong(message: ByteBuffer) = throw UnsupportedOperationException()
        override fun sendClose(statusCode: Int, reason: String) = throw UnsupportedOperationException()
        override fun getSubprotocol() = ""
        override fun isOutputClosed() = false
        override fun isInputClosed() = false
        override fun abort() {}
    }
}
