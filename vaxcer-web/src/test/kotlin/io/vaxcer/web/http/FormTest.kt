package io.vaxcer.web.http

import io.vaxcer.runtime.RequestContext
import io.vaxcer.web.error.ResponseStatusException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class FormTest {
    @Test
    fun `parses url-encoded fields as UTF-8`() {
        val form = Form.parse("application/x-www-form-urlencoded; charset=UTF-8", "name=%ED%95%9C+%EA%B8%80&tag=a&tag=b&empty&=x".toByteArray())
        assertEquals("한 글", form.field("name"))
        assertEquals(listOf("a", "b"), form.fields["tag"])
        assertEquals("", form.field("empty"))
        assertEquals("x", form.field(""))
    }

    @Test
    fun `parses multipart fields and files`() {
        val body = "preamble\r\n--b0\r\nContent-Disposition: form-data; name=\"title\"\r\n\r\n안녕\r\n" +
            "--b0\r\nContent-Disposition: form-data; name=\"doc\"; filename=\"a.txt\"; filename*=UTF-8''%ED%8C%8C%EC%9D%BC.txt\r\n" +
            "Content-Type: text/plain\r\n\r\nline1\r\n--b0-not-a-delimiter\r\n--b0\r\n" +
            "Content-Disposition: form-data; name=\"raw\"; filename=\"r.bin\"\r\n\r\n\u0000\u0001\r\n--b0--\r\nepilogue"
        val form = Form.parse("multipart/form-data; boundary=\"b0\"", body.toByteArray())
        assertEquals("안녕", form.field("title"))
        val doc = form.file("doc")!!
        assertEquals("파일.txt", doc.filename)
        assertEquals("text/plain", doc.contentType)
        assertEquals("line1\r\n--b0-not-a-delimiter", String(doc.content))
        assertEquals("application/octet-stream", form.file("raw")!!.contentType)
        assertEquals(2, form.file("raw")!!.size)
        assertNull(form.file("title"))
    }

    @Test
    fun `accepts a body that starts with the delimiter`() {
        val body = "--x\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n1\r\n--x--"
        assertEquals("1", Form.parse("multipart/form-data; boundary=x", body.toByteArray()).field("a"))
    }

    @Test
    fun `rejects malformed bodies and other media types`() {
        assertEquals(400, assertFailsWith<ResponseStatusException> { Form.parse("multipart/form-data", ByteArray(0)) }.status.code)
        val unterminated = "--x\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n1"
        assertEquals(400, assertFailsWith<ResponseStatusException> { Form.parse("multipart/form-data; boundary=x", unterminated.toByteArray()) }.status.code)
        assertEquals(415, assertFailsWith<ResponseStatusException> { Form.parse("application/json", "{}".toByteArray()) }.status.code)
    }

    @Test
    fun `limits the number of fields`() {
        val body = (0..Form.MAX_FIELDS).joinToString("&") { "f$it=1" }
        assertEquals(413, assertFailsWith<ResponseStatusException> { Form.parse("application/x-www-form-urlencoded", body.toByteArray()) }.status.code)
    }

    @Test
    fun `parses the body once per request context`() = runBlocking {
        val request = object : HttpRequest {
            override val method = HttpMethod.POST
            override val path = "/"
            override val headers = HttpHeaders.of(HttpHeaders.CONTENT_TYPE to "application/x-www-form-urlencoded")
            override val queryParameters = emptyMap<String, List<String>>()
            override val pathVariables = emptyMap<String, String>()
            override val body = "a=1".toByteArray()
        }
        withContext(RequestContext("r1")) { assertSame(request.form(), request.form()) }
        assertEquals("1", request.form().field("a"))
    }
}
