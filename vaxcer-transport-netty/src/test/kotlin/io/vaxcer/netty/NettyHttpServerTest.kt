package io.vaxcer.netty

import io.vaxcer.runtime.blocking
import io.vaxcer.runtime.currentRequestContext
import io.vaxcer.web.WebHandler
import io.vaxcer.web.error.DefaultErrorHandler
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.routing.Router
import io.vaxcer.web.routing.routes
import io.vaxcer.web.server.ServerConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import io.vaxcer.runtime.BlockedThreadEvent
import org.junit.jupiter.api.AfterEach
import org.slf4j.MDC
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.milliseconds
import org.junit.jupiter.api.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class NettyHttpServerTest {
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()
    private lateinit var server: NettyHttpServer

    private val handlerCancelled = CompletableDeferred<Unit>()

    private val router = Router().routes {
        get("/hello") { HttpResponse.ok("hello") }
        get("/users/{id}") { req -> HttpResponse.ok("user ${req.pathVariable("id")} q=${req.queryParameter("q")}") }
        post("/echo") { req -> HttpResponse.text(req.bodyAsText(), HttpStatus.CREATED) }
        get("/slow") { delay(300); HttpResponse.ok("slow") }
        get("/fast") { HttpResponse.ok("fast") }
        get("/boom") { error("boom") }
        get("/context") { HttpResponse.ok(currentRequestContext().requestId) }
        get("/blocking") {
            HttpResponse.ok(blocking { Thread.currentThread().name })
        }
        get("/thread") { HttpResponse.ok(Thread.currentThread().name) }
        get("/mdc") {
            val before = MDC.get("requestId")
            delay(20)
            val afterSuspend = MDC.get("requestId")
            val inBlocking = blocking { MDC.get("requestId") }
            HttpResponse.ok("$before $afterSuspend $inBlocking")
        }
        get("/sleep") {
            Thread.sleep(400)
            HttpResponse.ok("slept")
        }
        get("/sleep-after-suspend") {
            delay(10)
            Thread.sleep(400)
            HttpResponse.ok("slept")
        }
        get("/hang") {
            try {
                awaitCancellation()
            } finally {
                handlerCancelled.complete(Unit)
            }
        }
    }

    private val webHandler = WebHandler(router, DefaultErrorHandler(JacksonJsonCodec(defaultJsonMapper())))

    private fun start() {
        server = NettyHttpServer(ServerConfig(host = "127.0.0.1", port = 0, installShutdownHook = false), webHandler)
        server.start()
    }

    @AfterEach
    fun tearDown() {
        server.stop(1.seconds)
    }

    private fun uri(path: String) = URI.create("http://127.0.0.1:${server.port}$path")

    private fun get(path: String) = client.send(HttpRequest.newBuilder(uri(path)).GET().build(), BodyHandlers.ofString())

    @Test
    fun `기본 라우팅과 경로 변수, 쿼리 파라미터`() {
        start()
        assertEquals("hello", get("/hello").body())
        val res = get("/users/42?q=abc")
        assertEquals(200, res.statusCode())
        assertEquals("user 42 q=abc", res.body())
        assertEquals("text/plain; charset=UTF-8", res.headers().firstValue("content-type").get())
    }

    @Test
    fun `요청 본문을 받는다`() {
        start()
        val res = client.send(
            HttpRequest.newBuilder(uri("/echo")).POST(HttpRequest.BodyPublishers.ofString("안녕")).build(),
            BodyHandlers.ofString(),
        )
        assertEquals(201, res.statusCode())
        assertEquals("안녕", res.body())
    }

    @Test
    fun `404, 405, 500 응답`() {
        start()
        assertEquals(404, get("/nope").statusCode())

        val notAllowed = client.send(
            HttpRequest.newBuilder(uri("/hello")).DELETE().build(), BodyHandlers.ofString(),
        )
        assertEquals(405, notAllowed.statusCode())
        assertEquals("GET, HEAD", notAllowed.headers().firstValue("allow").get())

        assertEquals(500, get("/boom").statusCode())
        // 예외 후에도 서버는 계속 동작한다.
        assertEquals("hello", get("/hello").body())
    }

    @Test
    fun `HEAD 는 본문 없이 Content-Length 를 보낸다`() {
        start()
        val res = client.send(
            HttpRequest.newBuilder(uri("/hello")).method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
            BodyHandlers.ofString(),
        )
        assertEquals(200, res.statusCode())
        assertEquals("", res.body())
        assertEquals("5", res.headers().firstValue("content-length").get())
    }

    @Test
    fun `핸들러는 이벤트루프에서, blocking 블록은 워커 풀에서 실행된다`() {
        start()
        val handlerThread = get("/thread").body()
        val blockingThread = get("/blocking").body()
        assertTrue(handlerThread != blockingThread, "handler=$handlerThread blocking=$blockingThread")
        assertTrue(blockingThread.startsWith("DefaultDispatcher-worker"), blockingThread)
    }

    @Test
    fun `suspend 중인 요청이 같은 이벤트루프의 다른 요청을 막지 않는다`() {
        server = NettyHttpServer(
            ServerConfig(host = "127.0.0.1", port = 0, ioThreads = 1, installShutdownHook = false),
            webHandler,
        )
        server.start()

        val slow = client.sendAsync(HttpRequest.newBuilder(uri("/slow")).build(), BodyHandlers.ofString())
        Thread.sleep(50)
        val startedAt = System.nanoTime()
        assertEquals("fast", get("/fast").body())
        val fastMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)

        assertTrue(fastMillis < 200, "fast 요청이 ${fastMillis}ms 걸림")
        assertEquals("slow", slow.get(2, TimeUnit.SECONDS).body())
    }

    @Test
    fun `요청마다 RequestContext 가 있고 X-Request-Id 를 존중한다`() {
        start()
        val generated = get("/context").body()
        assertTrue(generated.isNotBlank())

        val res = client.send(
            HttpRequest.newBuilder(uri("/context")).header("X-Request-Id", "abc-123").build(),
            BodyHandlers.ofString(),
        )
        assertEquals("abc-123", res.body())
    }

    @Test
    fun `파이프라이닝된 요청에 순서대로 응답한다`() {
        start()
        Socket("127.0.0.1", server.port).use { socket ->
            socket.soTimeout = 3000
            val pipelined = "GET /slow HTTP/1.1\r\nHost: x\r\n\r\nGET /fast HTTP/1.1\r\nHost: x\r\n\r\n"
            socket.getOutputStream().apply { write(pipelined.toByteArray()); flush() }

            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val bodies = List(2) { readResponseBody(reader) }
            assertEquals(listOf("slow", "fast"), bodies)
        }
    }

    @Test
    fun `클라이언트가 끊으면 핸들러 코루틴이 취소된다`() {
        start()
        Socket("127.0.0.1", server.port).use { socket ->
            socket.getOutputStream().apply { write("GET /hang HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray()); flush() }
            Thread.sleep(100)
        }
        CompletableFuture.supplyAsync {
            kotlinx.coroutines.runBlocking { handlerCancelled.await() }
        }.get(2, TimeUnit.SECONDS)
    }

    @Test
    fun `MDC 의 requestId 가 suspend 뒤와 blocking 블록 안에서도 유지되고 응답 헤더로 돌아간다`() {
        start()
        val res = client.send(
            HttpRequest.newBuilder(uri("/mdc")).header("X-Request-Id", "trace-42").build(),
            BodyHandlers.ofString(),
        )
        assertEquals("trace-42 trace-42 trace-42", res.body())
        assertEquals("trace-42", res.headers().firstValue("x-request-id").get())

        val generated = get("/mdc")
        val ids = generated.body().split(" ").toSet()
        assertEquals(1, ids.size)
        assertEquals(ids.single(), generated.headers().firstValue("x-request-id").get())
    }

    @Test
    fun `잘못된 X-Request-Id 는 무시하고 새로 만든다`() {
        start()
        val res = client.send(
            HttpRequest.newBuilder(uri("/context")).header("X-Request-Id", "bad id <script>").build(),
            BodyHandlers.ofString(),
        )
        assertTrue(res.body() != "bad id <script>" && res.body().isNotBlank(), res.body())
    }

    @Test
    fun `이벤트루프를 막는 핸들러를 스택트레이스와 함께 보고한다`() {
        val events = CopyOnWriteArrayList<BlockedThreadEvent>()
        server = NettyHttpServer(
            ServerConfig(host = "127.0.0.1", port = 0, installShutdownHook = false, blockedThreadThreshold = 100.milliseconds),
            webHandler,
        ) { events += it }
        server.start()

        assertEquals("slow", get("/slow").body()) // delay 는 블로킹이 아니다
        assertEquals("slept", get("/blocking").let { get("/sleep") }.body())
        assertEquals("slept", get("/sleep-after-suspend").body())
        Thread.sleep(100)

        assertEquals(2, events.size, events.joinToString { it.blockedFor.toString() })
        assertTrue(events.all { it.thread.name.contains("multiThreadIoEventLoopGroup") || it.thread.name.contains("EventLoop", ignoreCase = true) }, events.joinToString { it.thread.name })
        assertTrue(events.all { e -> e.stackTrace.any { it.className.startsWith("io.vaxcer.netty.NettyHttpServerTest") } })
    }

    private fun readResponseBody(reader: BufferedReader): String {
        var contentLength = 0
        while (true) {
            val line = reader.readLine()
            if (line.isEmpty()) break
            if (line.lowercase().startsWith("content-length:")) contentLength = line.substringAfter(':').trim().toInt()
        }
        val buf = CharArray(contentLength)
        var read = 0
        while (read < contentLength) read += reader.read(buf, read, contentLength - read)
        return String(buf)
    }
}
