package io.vaxcer.it

import io.vaxcer.VaxcerApplication
import io.vaxcer.it.app.TestApp
import io.vaxcer.runVaxcer
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.RestController
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AnnotatedControllerTest {
    private lateinit var app: VaxcerApplication
    private val client = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    @BeforeAll
    fun start() {
        app = runVaxcer<TestApp> {
            host = "127.0.0.1"
            port = 0
            installShutdownHook = false
        }
    }

    @AfterAll
    fun stop() = app.stop()

    private fun uri(path: String) = URI.create("http://127.0.0.1:${app.port}$path")

    private fun send(builder: HttpRequest.Builder): HttpResponse<String> = client.send(builder.build(), BodyHandlers.ofString())
    private fun get(path: String) = send(HttpRequest.newBuilder(uri(path)))
    private fun post(path: String, body: String, contentType: String = "application/json") =
        send(HttpRequest.newBuilder(uri(path)).header("Content-Type", contentType).POST(BodyPublishers.ofString(body)))
    private fun tree(res: HttpResponse<String>): JsonNode = json.readTree(res.body())

    @Test
    fun `JSON 본문으로 생성하고 조회한다`() {
        val created = post("/users", """{"name":"kim","joined":"2026-03-01"}""")
        assertEquals(201, created.statusCode())
        assertEquals("application/json", created.headers().firstValue("content-type").get())
        val id = tree(created)["id"].asLong()
        assertEquals("2026-03-01", tree(created)["joined"].asString())

        val fetched = get("/users/$id")
        assertEquals(200, fetched.statusCode())
        assertEquals("kim", tree(fetched)["name"].asString())
    }

    @Test
    fun `Kotlin 기본값이 있는 JSON 필드는 생략할 수 있다`() {
        val created = post("/users", """{"name":"lee"}""")
        assertEquals("2026-01-01", tree(created)["joined"].asString())
    }

    @Test
    fun `ResponseEntity 로 상태와 헤더를 정한다`() {
        val res = post("/users/with-location", """{"name":"park"}""")
        assertEquals(201, res.statusCode())
        val id = tree(res)["id"].asLong()
        assertEquals("/users/$id", res.headers().firstValue("location").get())
    }

    @Test
    fun `Unit 반환과 ResponseStatus 204`() {
        val id = tree(post("/users", """{"name":"del"}"""))["id"].asLong()
        val res = send(HttpRequest.newBuilder(uri("/users/$id")).DELETE())
        assertEquals(204, res.statusCode())
        assertEquals("", res.body())
        assertEquals(404, send(HttpRequest.newBuilder(uri("/users/$id")).DELETE()).statusCode())
    }

    @Test
    fun `쿼리 파라미터 기본값과 enum 변환`() {
        post("/users", """{"name":"zz"}""")
        post("/users", """{"name":"aa"}""")
        val limited = tree(get("/users?limit=1"))
        assertEquals(1, limited.size())

        val sorted = tree(get("/users?sort=name&limit=100"))
        val byName = (0 until sorted.size()).map { sorted[it]["name"].asString() }
        assertEquals(byName.sorted(), byName)

        val bad = get("/users?sort=weird")
        assertEquals(400, bad.statusCode())
        assertContains(tree(bad)["message"].asString(), "sort")
    }

    @Test
    fun `어노테이션 없는 단순 타입과 nullable 파라미터`() {
        assertEquals("hello world", get("/greet").body())
        assertEquals("hello kim!", get("/greet?name=kim&excited=true").body())
        assertEquals("text/plain; charset=UTF-8", get("/greet").headers().firstValue("content-type").get())
    }

    @Test
    fun `List 쿼리 파라미터`() {
        assertEquals("6", get("/sum?values=1&values=2&values=3").body())
        assertEquals("0", get("/sum").body())
    }

    @Test
    fun `여러 기본값 파라미터와 suspend 를 함께 쓴다`() {
        assertEquals("1 2 3 4 true f", get("/many/1/2").body())
        assertEquals("1 2 30 4 false f", get("/many/1/2?c=30&e=false").body())
    }

    @Test
    fun `헤더 바인딩은 camelCase 이름을 kebab-case 헤더로 찾는다`() {
        val res = send(HttpRequest.newBuilder(uri("/headers")).header("User-Agent", "vaxcer-test").header("X-Trace", "t1"))
        assertEquals("vaxcer-test", tree(res)["userAgent"].asString())
        assertEquals("t1", tree(res)["trace"].asString())
    }

    @Test
    fun `HttpRequest 와 RequestContext 를 주입받는다`() {
        val res = send(HttpRequest.newBuilder(uri("/request")).header("X-Request-Id", "req-1"))
        assertEquals("/request", tree(res)["path"].asString())
        assertEquals("req-1", tree(res)["requestId"].asString())
    }

    @Test
    fun `빈으로 등록한 ArgumentResolver 를 쓴다`() {
        assertEquals("public", get("/tenant").body())
        assertEquals("acme", send(HttpRequest.newBuilder(uri("/tenant")).header("X-Tenant", "acme")).body())
    }

    @Test
    fun `Bean 메서드로 만든 빈이 서비스에 주입된다`() {
        assertEquals("\"2026-12-04\"", get("/today").body())
    }

    @Test
    fun `일반 함수와 suspend 핸들러는 이벤트루프, Blocking 만 워커 풀에서 실행된다`() {
        val suspendThread = get("/thread/suspend").body()
        val plainThread = get("/thread/plain").body()
        val blockingThread = get("/thread/blocking").body()
        assertFalse(suspendThread.startsWith("DefaultDispatcher-worker"), suspendThread)
        assertFalse(plainThread.startsWith("DefaultDispatcher-worker"), plainThread)
        assertTrue(blockingThread.startsWith("DefaultDispatcher-worker"), blockingThread)
    }

    @Test
    fun `잘못된 요청은 이유와 함께 400`() {
        val notNumber = get("/users/abc")
        assertEquals(400, notNumber.statusCode())
        assertContains(tree(notNumber)["message"].asString(), "id")
        assertEquals("/users/abc", tree(notNumber)["path"].asString())

        val missingField = post("/users", """{"joined":"2026-01-01"}""")
        assertEquals(400, missingField.statusCode())
        assertContains(tree(missingField)["message"].asString(), "name")

        val broken = post("/users", """{"name":""")
        assertEquals(400, broken.statusCode())

        val empty = post("/users", "")
        assertEquals(400, empty.statusCode())
        assertContains(tree(empty)["message"].asString(), "요청 본문")
    }

    @Test
    fun `JSON 이 아닌 Content-Type 은 415, String 본문은 그대로 받는다`() {
        assertEquals(415, post("/users", "name=kim", "application/x-www-form-urlencoded").statusCode())
        assertEquals("plain text", post("/echo", "plain text", "text/plain").body())
    }

    @Test
    fun `ResponseStatusException 과 처리되지 않은 예외`() {
        val notFound = get("/users/999999")
        assertEquals(404, notFound.statusCode())
        assertEquals("user 999999 가 없습니다", tree(notFound)["message"].asString())

        val boom = get("/boom")
        assertEquals(500, boom.statusCode())
        assertFalse(boom.body().contains("secret"), "5xx 응답에 내부 메시지가 노출됨: ${boom.body()}")
    }

    @Test
    fun `등록되지 않은 경로와 메서드`() {
        val notFound = get("/nope")
        assertEquals(404, notFound.statusCode())
        assertEquals("Not Found", tree(notFound)["error"].asString())

        val notAllowed = send(HttpRequest.newBuilder(uri("/today")).DELETE())
        assertEquals(405, notAllowed.statusCode())
        assertEquals("GET, HEAD", notAllowed.headers().firstValue("allow").get())
    }

    // ---------- 시작 시점 검증 ----------

    @RestController
    class WrongPathVariable {
        @GetMapping("/items/{id}")
        suspend fun get(@PathVariable itemId: Long) = itemId
    }

    class Unknown

    @RestController
    class UnbindableParameter {
        @GetMapping("/x")
        suspend fun get(unknown: Unknown) = unknown.toString()
    }

    private fun startWith(controller: kotlin.reflect.KClass<*>) = runVaxcer<TestApp> {
        port = 0
        installShutdownHook = false
        scanPackages += "io.vaxcer.it.nothing"
        beans { registerClass(controller) }
    }

    @Test
    fun `경로에 없는 PathVariable 은 시작 시점에 실패한다`() {
        val e = assertFailsWith<IllegalStateException> { startWith(WrongPathVariable::class) }
        assertContains(e.message!!, "{itemId}")
    }

    @Test
    fun `바인딩할 수 없는 파라미터는 시작 시점에 실패한다`() {
        val e = assertFailsWith<IllegalStateException> { startWith(UnbindableParameter::class) }
        assertContains(e.message!!, "unknown")
    }
}
