package io.vaxcer.netty

import io.vaxcer.web.WebHandler
import io.vaxcer.web.error.DefaultErrorHandler
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.routing.Router
import io.vaxcer.web.routing.routes
import io.vaxcer.web.server.ServerConfig
import io.vaxcer.web.server.Transport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class StreamingAndTransportTest {
    private val client = HttpClient.newHttpClient()
    private var server: NettyHttpServer? = null
    private val cancelled = CompletableDeferred<Unit>()
    private val produced = AtomicInteger()

    private val router = Router().routes {
        get("/hello") { HttpResponse.ok("hello") }
        get("/ticks") {
            HttpResponse.stream(flow { repeat(3) { emit("tick$it\n".toByteArray()); delay(300) } }, "text/plain")
        }
        get("/forever") {
            HttpResponse.stream(flow {
                try {
                    while (true) { emit("x".toByteArray()); produced.incrementAndGet(); delay(10) }
                } finally {
                    cancelled.complete(Unit)
                }
            })
        }
        get("/big") { // 64MB: 클라이언트보다 빨리 만들면 백프레셔가 걸려야 한다
            HttpResponse.stream(flow { repeat(1024) { i -> emit(ByteArray(64 * 1024) { (i % 251).toByte() }) } })
        }
        get("/broken") {
            HttpResponse.stream(flow { emit("partial".toByteArray()); error("중간 실패") })
        }
    }

    private fun start(transport: Transport = Transport.AUTO): NettyHttpServer {
        val handler = WebHandler(router, DefaultErrorHandler(JacksonJsonCodec(defaultJsonMapper())))
        return NettyHttpServer(ServerConfig(host = "127.0.0.1", port = 0, installShutdownHook = false, transport = transport), handler)
            .also { server = it; it.start() }
    }

    @AfterEach
    fun stop() {
        server?.stop(1.seconds)
    }

    private fun uri(path: String) = URI.create("http://127.0.0.1:${server!!.port}$path")
    private val isMac = System.getProperty("os.name").lowercase().contains("mac")
    private val isLinux = System.getProperty("os.name").lowercase().contains("linux")

    @Test
    fun `AUTO 는 OS 의 native transport 를 고른다`() {
        val s = start()
        val expected = when {
            isMac -> Transport.KQUEUE
            isLinux -> Transport.EPOLL
            else -> Transport.NIO
        }
        assertEquals(expected, s.transport)
        assertEquals("hello", client.send(HttpRequest.newBuilder(uri("/hello")).build(), BodyHandlers.ofString()).body())
    }

    @Test
    fun `NIO 를 직접 고를 수 있다`() {
        assertEquals(Transport.NIO, start(Transport.NIO).transport)
        assertEquals("hello", client.send(HttpRequest.newBuilder(uri("/hello")).build(), BodyHandlers.ofString()).body())
    }

    @Test
    fun `쓸 수 없는 transport 를 지정하면 이유와 함께 실패한다`() {
        assumeTrue(isMac)
        val e = assertFailsWith<IllegalStateException> { start(Transport.EPOLL) }
        server = null
        assertContains(e.message!!, "epoll")
        val uring = assertFailsWith<IllegalStateException> { start(Transport.IO_URING) }
        server = null
        assertContains(uring.message!!, "클래스패스에 없습니다")
    }

    @Test
    fun `청크를 받는 대로 보낸다`() {
        start()
        val startedAt = System.nanoTime()
        val response = client.send(HttpRequest.newBuilder(uri("/ticks")).build(), BodyHandlers.ofLines())
        val arrivals = mutableListOf<Long>()
        val lines = response.body().peek { arrivals += (System.nanoTime() - startedAt) / 1_000_000 }.toList()
        assertEquals(listOf("tick0", "tick1", "tick2"), lines)
        assertEquals("chunked", response.headers().firstValue("transfer-encoding").orElse(null))
        assertTrue(arrivals[0] < 250, "첫 청크가 스트림이 끝나기 전에 와야 합니다: $arrivals")
        assertTrue(arrivals[2] >= 550, "마지막 청크는 나중에 와야 합니다: $arrivals")
    }

    @Test
    fun `큰 스트림도 순서와 내용이 보존된다 (keep-alive 재사용 포함)`() {
        start()
        repeat(2) {
            val body = client.send(HttpRequest.newBuilder(uri("/big")).build(), BodyHandlers.ofInputStream()).body()
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            body.use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                    total += n
                }
            }
            val expected = MessageDigest.getInstance("SHA-256")
            repeat(1024) { i -> expected.update(ByteArray(64 * 1024) { (i % 251).toByte() }) }
            assertEquals(64L * 1024 * 1024, total)
            assertTrue(digest.digest().contentEquals(expected.digest()))
        }
    }

    @Test
    fun `클라이언트가 끊으면 스트림 수집이 취소된다`() = runBlocking {
        start()
        Socket("127.0.0.1", server!!.port).use { socket ->
            socket.getOutputStream().write("GET /forever HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
            readSome(socket.getInputStream())
        }
        withTimeout(3_000) { cancelled.await() }
        val after = produced.get()
        delay(200)
        assertEquals(after, produced.get(), "취소 후에도 계속 만들고 있습니다")
    }

    @Test
    fun `중간에 실패하면 연결을 닫는다`() {
        start()
        val e = assertFailsWith<IOException> {
            client.send(HttpRequest.newBuilder(uri("/broken")).build(), BodyHandlers.ofString())
        }
        assertTrue(e.message != null || e.cause != null)
        // 서버는 계속 동작한다
        assertEquals("hello", client.send(HttpRequest.newBuilder(uri("/hello")).build(), BodyHandlers.ofString()).body())
    }

    @Test
    fun `HEAD 는 스트림을 수집하지 않는다`() {
        start()
        val res = client.send(HttpRequest.newBuilder(uri("/forever")).method("HEAD", HttpRequest.BodyPublishers.noBody()).build(), BodyHandlers.ofString())
        assertEquals(200, res.statusCode())
        assertEquals(0, produced.get())
    }

    private fun readSome(input: InputStream) {
        val buf = ByteArray(1024)
        var total = 0
        while (total < 200) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
        }
    }
}
