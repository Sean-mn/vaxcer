package io.vaxcer.it

import io.vaxcer.VaxcerApplication
import io.vaxcer.it.upload.UploadApp
import io.vaxcer.runVaxcer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import kotlin.test.assertContains
import kotlin.test.assertEquals

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UploadControllerTest {
    private lateinit var app: VaxcerApplication
    private val client = HttpClient.newHttpClient()

    @BeforeAll
    fun start() {
        // 일반 본문 한도는 1MB 로 낮춘다. 스트리밍 라우트는 이 한도와 상관없다.
        app = runVaxcer<UploadApp> { port = 0; installShutdownHook = false; maxContentLength = 1 shl 20 }
    }

    @AfterAll
    fun stop() = app.stop()

    private fun post(path: String, body: BodyPublisherSpec, vararg headers: Pair<String, String>): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:${app.port}$path"))
            .apply { headers.forEach { header(it.first, it.second) } }
            .POST(body.publisher).build(),
        BodyHandlers.ofString(),
    )

    class BodyPublisherSpec(val publisher: HttpRequest.BodyPublisher)

    private fun text(value: String) = BodyPublisherSpec(BodyPublishers.ofString(value))
    private fun zeros(size: Long) = BodyPublisherSpec(BodyPublishers.ofInputStream {
        object : InputStream() {
            var left = size
            override fun read(): Int = if (left-- > 0) 0 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val n = minOf(len.toLong(), left).toInt()
                b.fill(0, off, off + n)
                left -= n
                return n
            }
        }
    })

    @Test
    fun `Flow ByteArray 는 일반 본문 한도와 상관없이 받는다`() {
        val res = post("/upload/bytes", zeros(30L shl 20))
        assertEquals(200, res.statusCode(), res.body())
        assertEquals("""{"size":${30L shl 20}}""", res.body())
    }

    @Test
    fun `Flow String 은 줄 단위`() {
        assertEquals("""["a","b","c"]""", post("/upload/lines", text("a\r\nb\n\nc")).body())
    }

    @Test
    fun `Flow T 는 NDJSON 을 줄마다 읽고 검증한다`() {
        val body = (1..1000).joinToString("\n") { """{"name":"e$it","amount":$it}""" }
        val ok = post("/upload/events", text(body), "Content-Type" to "application/x-ndjson", "X-Tenant" to "acme")
        assertEquals(200, ok.statusCode(), ok.body())
        assertEquals("""{"tenant":"acme","count":1000,"total":500500}""", ok.body())

        val invalid = post("/upload/events", text("""{"name":"a","amount":1}""" + "\n" + """{"name":"","amount":-1}"""), "X-Tenant" to "t")
        assertEquals(400, invalid.statusCode())
        assertContains(invalid.body(), "[2].name")
        assertContains(invalid.body(), "[2].amount")

        val broken = post("/upload/events", text("""{"name":"a","amount":1}""" + "\n" + "{oops"), "X-Tenant" to "t")
        assertEquals(400, broken.statusCode())
        assertContains(broken.body(), "2번째 줄")

        val wrongType = post("/upload/events", text("{}"), "Content-Type" to "application/json", "X-Tenant" to "t")
        assertEquals(415, wrongType.statusCode())
    }

    @Test
    fun `RequestBodyStream 은 Content-Length 를 알려준다`() {
        assertEquals("""{"declared":5,"size":5}""", post("/upload/raw", text("hello")).body())
    }

    @Test
    fun `업로드를 읽으면서 응답으로 흘려보낸다`() {
        val res = post("/upload/echo", text("""{"name":"a","amount":1}""" + "\n" + """{"name":"b","amount":2}"""))
        assertEquals("text/event-stream", res.headers().firstValue("content-type").get())
        assertEquals("data:a:2\n\ndata:b:4\n\n", res.body())
    }
}
