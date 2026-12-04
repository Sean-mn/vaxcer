package io.vaxcer.netty

import io.vaxcer.web.WebHandler
import io.vaxcer.web.error.DefaultErrorHandler
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.http.readAll
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.routing.Router
import io.vaxcer.web.routing.routes
import io.vaxcer.web.server.ServerConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class RequestStreamingTest {
    private val client = HttpClient.newHttpClient()
    private var server: NettyHttpServer? = null
    private val maxBuffered = AtomicLong()
    private val disconnected = CompletableDeferred<Throwable>()

    private val router = Router().routes {
        get("/hello") { HttpResponse.ok("hello") }
        post("/upload", streamingBody = true) { request ->
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            request.bodyStream!!.collect { chunk -> digest.update(chunk); size += chunk.size }
            HttpResponse.ok("$size ${HexFormat.of().formatHex(digest.digest())}")
        }
        post("/lazy", streamingBody = true) { request ->
            val stream = request.bodyStream as NettyBodyStream
            repeat(10) { delay(50); maxBuffered.accumulateAndGet(stream.bufferedBytes, ::maxOf) } // 읽지 않고 기다린다
            var size = 0L
            stream.collect { size += it.size }
            HttpResponse.ok("$size")
        }
        post("/reject", streamingBody = true) { HttpResponse.status(HttpStatus.BAD_REQUEST) } // 본문을 읽지 않는다
        post("/peek", streamingBody = true) { HttpResponse.stream(flowOf("ok".toByteArray()), "text/plain") } // 본문을 읽지 않고 스트리밍 응답
        post("/small", streamingBody = true) { request -> HttpResponse.ok(String(request.bodyStream!!.readAll(16))) }
        post("/aggregated") { request -> HttpResponse.ok("${request.body.size}") }
        post("/hang", streamingBody = true) { request ->
            try {
                request.bodyStream!!.collect { }
                HttpResponse.ok("done")
            } catch (e: IOException) {
                disconnected.complete(e)
                throw e
            }
        }
    }

    private fun start(maxStreaming: Long = -1): NettyHttpServer {
        val handler = WebHandler(router, DefaultErrorHandler(JacksonJsonCodec(defaultJsonMapper())))
        val config = ServerConfig(host = "127.0.0.1", port = 0, installShutdownHook = false, maxContentLength = 10 shl 20, maxStreamingContentLength = maxStreaming)
        return NettyHttpServer(config, handler).also { server = it; it.start() }
    }

    @AfterEach
    fun stop() {
        server?.stop(1.seconds)
    }

    private fun uri(path: String) = URI.create("http://127.0.0.1:${server!!.port}$path")

    /** [size] 바이트를 만들어 내는 스트림. 메모리에 전부 올리지 않는다. */
    private fun generated(size: Long, digest: MessageDigest? = null): InputStream = object : InputStream() {
        var position = 0L
        override fun read(): Int = if (position >= size) -1 else (position++ % 251).toInt().also { digest?.update(it.toByte()) }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (position >= size) return -1
            val n = minOf(len.toLong(), size - position).toInt()
            for (i in 0 until n) b[off + i] = ((position + i) % 251).toByte()
            digest?.update(b, off, n)
            position += n
            return n
        }
    }

    private fun post(
        path: String,
        size: Long,
        chunked: Boolean = true,
        expectContinue: Boolean = false,
        http: HttpClient = client,
    ): java.net.http.HttpResponse<String> {
        val publisher = if (chunked) BodyPublishers.ofInputStream { generated(size) } else BodyPublishers.fromPublisher(BodyPublishers.ofInputStream { generated(size) }, size)
        return http.send(HttpRequest.newBuilder(uri(path)).expectContinue(expectContinue).POST(publisher).build(), BodyHandlers.ofString())
    }

    @Test
    fun `일반 라우트 한도(10MB)를 넘는 100MB 를 스트리밍으로 받는다`() {
        start()
        val expected = MessageDigest.getInstance("SHA-256")
        generated(100L shl 20, expected).use { it.transferTo(java.io.OutputStream.nullOutputStream()) }
        val response = post("/upload", 100L shl 20)
        assertEquals(200, response.statusCode(), response.body())
        assertEquals("${100L shl 20} ${HexFormat.of().formatHex(expected.digest())}", response.body())

        // Content-Length 가 있는 업로드도 같고, 같은 연결을 계속 쓴다
        assertEquals("${5L shl 20}", post("/upload", 5L shl 20, chunked = false).body().substringBefore(' '))
        // 일반 라우트는 여전히 한도가 있다
        assertEquals(413, post("/aggregated", 11L shl 20, chunked = false).statusCode())
        assertEquals("${1L shl 20}", post("/aggregated", 1L shl 20).body())
    }

    @Test
    fun `핸들러가 읽지 않으면 버퍼가 한도 근처에서 멈춘다 (백프레셔)`() {
        start()
        val response = post("/lazy", 50L shl 20)
        assertEquals("${50L shl 20}", response.body())
        assertTrue(maxBuffered.get() <= NettyBodyStream.HIGH_WATER + (256 shl 10), "버퍼 최대 ${maxBuffered.get()} 바이트")
        assertTrue(maxBuffered.get() > 0)
    }

    @Test
    fun `남은 본문이 작으면 버리고 연결을 유지한다`() {
        start()
        Socket("127.0.0.1", server!!.port).use { socket ->
            socket.soTimeout = 3_000
            val out = socket.getOutputStream()
            out.write("POST /reject HTTP/1.1\r\nHost: x\r\nContent-Length: 100000\r\n\r\n".toByteArray())
            out.write(ByteArray(1024))
            out.flush()
            Thread.sleep(100) // 응답이 나간 뒤에 나머지를 보낸다
            out.write(ByteArray(100000 - 1024))
            out.write("GET /hello HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
            val text = socket.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
            assertContains(text, "HTTP/1.1 400")
            assertTrue(text.endsWith("hello"), "같은 연결에서 다음 요청을 처리해야 합니다: $text")
        }
    }

    @Test
    fun `chunked 본문도 남은 양이 작으면 버리고 연결을 유지한다`() {
        start()
        Socket("127.0.0.1", server!!.port).use { socket ->
            socket.soTimeout = 3_000
            val out = socket.getOutputStream()
            out.write("POST /reject HTTP/1.1\r\nHost: x\r\nTransfer-Encoding: chunked\r\n\r\n".toByteArray())
            out.write(chunk(1024))
            out.flush()
            Thread.sleep(100)
            repeat(10) { out.write(chunk(64 * 1024)) }
            out.write("0\r\n\r\nGET /hello HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
            val text = socket.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
            assertContains(text, "HTTP/1.1 400")
            assertTrue(text.endsWith("hello"), text)
        }
    }

    @Test
    fun `chunked 본문을 2MB 넘게 더 보내면 연결을 닫는다`() {
        start()
        Socket("127.0.0.1", server!!.port).use { socket ->
            socket.soTimeout = 5_000
            val out = socket.getOutputStream()
            out.write("POST /reject HTTP/1.1\r\nHost: x\r\nTransfer-Encoding: chunked\r\n\r\n".toByteArray())
            out.write(chunk(1024))
            out.flush()
            val writeFailed = runCatching { repeat(100) { out.write(chunk(64 * 1024)); out.flush() } }.isFailure // 6MB 이상
            // 서버가 닫았으면 EOF 나 연결 재설정이 온다. 닫지 않았으면 읽기 시간 초과가 난다
            val closedByServer = runCatching { socket.getInputStream().readBytes(); true }
                .getOrElse { it !is java.net.SocketTimeoutException }
            assertTrue(writeFailed || closedByServer, "연결이 닫혀야 합니다")
        }
    }

    private fun chunk(size: Int): ByteArray = "${Integer.toHexString(size)}\r\n".toByteArray() + ByteArray(size) + "\r\n".toByteArray()

    @Test
    fun `남은 본문이 크면 연결을 닫는다`() {
        start()
        Socket("127.0.0.1", server!!.port).use { socket ->
            socket.soTimeout = 3_000
            val out = socket.getOutputStream()
            out.write("POST /reject HTTP/1.1\r\nHost: x\r\nContent-Length: 5000000\r\n\r\n".toByteArray())
            out.write(ByteArray(1024))
            out.flush()
            val text = socket.getInputStream().readBytes().toString(Charsets.ISO_8859_1) // 서버가 닫아야 끝난다
            assertContains(text, "HTTP/1.1 400")
            assertContains(text.lowercase(), "connection: close")
        }
        assertEquals("hello", client.send(HttpRequest.newBuilder(uri("/hello")).build(), BodyHandlers.ofString()).body())
    }

    @Test
    fun `본문을 덜 읽고 스트리밍 응답을 끝내면 응답을 마치고 연결을 닫는다`() {
        start()
        Socket("127.0.0.1", server!!.port).use { socket ->
            socket.soTimeout = 3_000
            socket.getOutputStream().apply {
                write("POST /peek HTTP/1.1\r\nHost: x\r\nContent-Length: 5000000\r\n\r\n".toByteArray())
                write(ByteArray(1024))
                flush()
            }
            val text = socket.getInputStream().readBytes().toString(Charsets.ISO_8859_1) // 닫혀야 끝난다
            assertContains(text, "HTTP/1.1 200")
            assertContains(text, "\r\n2\r\nok\r\n0\r\n\r\n") // 마지막 청크까지 보낸다
        }
    }

    @Test
    fun `스트리밍 본문 한도를 넘으면 413`() {
        start(maxStreaming = 1L shl 20)
        assertEquals(413, post("/upload", 2L shl 20).statusCode())                     // chunked: 받다가 넘는다 (나머지는 버리고 연결 유지)
        assertEquals(413, post("/upload", 2L shl 20, chunked = false).statusCode())    // Content-Length 로 바로 판단
        assertEquals(200, post("/upload", 512L shl 10).statusCode())
    }

    @Test
    fun `readAll 은 작은 본문을 모으고 한도를 넘으면 413`() {
        start()
        val ok = client.send(HttpRequest.newBuilder(uri("/small")).POST(BodyPublishers.ofString("hello")).build(), BodyHandlers.ofString())
        assertEquals("hello", ok.body())
        val big = client.send(HttpRequest.newBuilder(uri("/small")).POST(BodyPublishers.ofString("x".repeat(100))).build(), BodyHandlers.ofString())
        assertEquals(413, big.statusCode())
    }

    @Test
    fun `Expect 100-continue`() {
        start()
        val response = post("/upload", 3L shl 20, chunked = false, expectContinue = true)
        assertEquals(200, response.statusCode())
        assertEquals("${3L shl 20}", response.body().substringBefore(' '))
    }

    @Test
    fun `업로드 중에 연결이 끊기면 수집 중 IOException`() = runBlocking {
        start()
        Socket("127.0.0.1", server!!.port).use { socket ->
            socket.getOutputStream().apply {
                write("POST /hang HTTP/1.1\r\nHost: x\r\nTransfer-Encoding: chunked\r\n\r\n400\r\n".toByteArray())
                write(ByteArray(1024))
                write("\r\n".toByteArray())
                flush()
            }
            delay(200)
        }
        val error = withTimeout(3_000) { disconnected.await() }
        assertTrue(error is IOException)
    }

    @Test
    fun `스트리밍 요청 뒤에 파이프라이닝된 요청도 순서대로 처리한다`() {
        start()
        Socket("127.0.0.1", server!!.port).use { socket ->
            socket.soTimeout = 3_000
            socket.getOutputStream().write(
                ("POST /upload HTTP/1.1\r\nHost: x\r\nContent-Length: 5\r\n\r\nhello" +
                    "GET /hello HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n").toByteArray(),
            )
            val text = socket.getInputStream().readBytes().toString(Charsets.UTF_8)
            val first = text.indexOf("5 2cf24dba")
            val second = text.indexOf("\r\n\r\nhello")
            assertTrue(first in 0 until second, text)
        }
    }
}
