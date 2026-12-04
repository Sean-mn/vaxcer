package io.vaxcer.it

import io.vaxcer.VaxcerApplication
import io.vaxcer.it.stream.StreamApp
import io.vaxcer.runVaxcer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import kotlin.test.assertEquals

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StreamingControllerTest {
    private lateinit var app: VaxcerApplication
    private val client = HttpClient.newHttpClient()

    @BeforeAll
    fun start() {
        app = runVaxcer<StreamApp> { port = 0; installShutdownHook = false }
    }

    @AfterAll
    fun stop() = app.stop()

    private fun get(path: String, accept: String? = null): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:${app.port}$path")).apply { accept?.let { header("Accept", it) } }.build(),
        BodyHandlers.ofString(),
    )

    private fun HttpResponse<String>.header(name: String) = headers().firstValue(name).orElse(null)

    @Test
    fun `Flow 는 기본으로 JSON 배열로 스트리밍한다`() {
        val res = get("/stream/prices")
        assertEquals(200, res.statusCode())
        assertEquals("application/json", res.header("content-type"))
        assertEquals("chunked", res.header("transfer-encoding"))
        assertEquals("""[{"symbol":"VX","value":100},{"symbol":"VX","value":101},{"symbol":"VX","value":102}]""", res.body())
    }

    @Test
    fun `빈 Flow 는 빈 배열`() {
        assertEquals("[]", get("/stream/empty").body())
    }

    @Test
    fun `Accept 가 ndjson 이면 줄 단위 JSON`() {
        val res = get("/stream/prices", "application/x-ndjson")
        assertEquals("application/x-ndjson", res.header("content-type"))
        assertEquals((100..102).joinToString("") { """{"symbol":"VX","value":$it}""" + "\n" }, res.body())
    }

    @Test
    fun `Accept 가 event-stream 이면 SSE`() {
        val res = get("/stream/prices", "text/event-stream")
        assertEquals("text/event-stream", res.header("content-type"))
        assertEquals("no-cache", res.header("cache-control"))
        assertEquals("""data:{"symbol":"VX","value":100}""" + "\n\n", res.body().substringBefore("\n\n") + "\n\n")
    }

    @Test
    fun `ServerSentEvent 는 id, event, retry 필드를 쓴다`() {
        val res = get("/stream/events")
        assertEquals("text/event-stream", res.header("content-type"))
        val expected = """
            id:100
            event:price
            retry:3000
            data:{"symbol":"VX","value":100}

            id:101
            event:price
            data:{"symbol":"VX","value":101}

            id:102
            event:price
            data:{"symbol":"VX","value":102}
        """.trimIndent() + "\n\n"
        assertEquals(expected, res.body())
    }

    @Test
    fun `Flow String 은 text plain`() {
        val res = get("/stream/lines")
        assertEquals("text/plain; charset=UTF-8", res.header("content-type"))
        assertEquals("a\nb\n", res.body())
    }

    @Test
    fun `ResponseEntity 로 상태와 헤더를 정한다`() {
        val res = get("/stream/entity")
        assertEquals(202, res.statusCode())
        assertEquals("stream", res.header("x-kind"))
        assertEquals(2, Regex("symbol").findAll(res.body()).count())
        // 요청 ID 헤더도 붙는다
        assertEquals(true, res.header("x-request-id") != null)
    }
}
