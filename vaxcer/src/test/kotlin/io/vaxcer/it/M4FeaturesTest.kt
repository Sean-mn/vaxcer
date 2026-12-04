package io.vaxcer.it

import io.vaxcer.VaxcerApplication
import io.vaxcer.it.m4.M4App
import io.vaxcer.runVaxcer
import io.vaxcer.web.cors.CorsConfig
import io.vaxcer.web.http.HttpMethod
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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class M4FeaturesTest {
    private lateinit var app: VaxcerApplication
    private val json = JsonMapper.builder().build()

    // Origin 등 제한 헤더를 보내려면 JDK HttpClient 에 허용이 필요하다.
    init {
        System.setProperty("jdk.httpclient.allowRestrictedHeaders", "origin")
    }

    private val client = HttpClient.newHttpClient()

    @BeforeAll
    fun start() {
        app = runVaxcer<M4App> {
            host = "127.0.0.1"
            port = 0
            installShutdownHook = false
            cors(
                CorsConfig(
                    allowedOrigins = setOf("https://app.example"),
                    allowedMethods = setOf(HttpMethod.GET, HttpMethod.POST, HttpMethod.DELETE),
                    exposedHeaders = setOf("X-Total"),
                    allowCredentials = true,
                ),
            )
        }
    }

    @AfterAll
    fun stop() = app.stop()

    private fun uri(path: String) = URI.create("http://127.0.0.1:${app.port}$path")
    private fun send(builder: HttpRequest.Builder): HttpResponse<String> = client.send(builder.build(), BodyHandlers.ofString())
    private fun get(path: String, vararg headers: Pair<String, String>) =
        send(HttpRequest.newBuilder(uri(path)).apply { headers.forEach { (k, v) -> header(k, v) } })
    private fun tree(res: HttpResponse<String>): JsonNode = json.readTree(res.body())

    // ---------- @ExceptionHandler / @ControllerAdvice ----------

    @Test
    fun `ControllerAdvice 가 예외를 응답으로 바꾼다`() {
        val res = get("/shop/out")
        assertEquals(409, res.statusCode())
        assertEquals("OUT_OF_STOCK", tree(res)["code"].asString())
        assertEquals("apple @ /shop/out", tree(res)["detail"].asString())
    }

    @Test
    fun `여러 예외 타입을 받는 핸들러와 ResponseEntity`() {
        val res = get("/shop/illegal")
        assertEquals(422, res.statusCode())
        assertEquals("bad input", tree(res)["detail"].asString())
    }

    @Test
    fun `가장 가까운 타입의 핸들러를 고른다`() {
        val res = get("/shop/generic")
        assertEquals(500, res.statusCode())
        assertEquals("GENERIC", tree(res)["code"].asString())
        assertEquals("UnsupportedOperationException", tree(res)["detail"].asString())
    }

    @Test
    fun `컨트롤러 안의 핸들러가 advice 보다 우선한다`() {
        val res = get("/shop/local")
        assertEquals(418, res.statusCode())
        assertEquals("LOCAL", tree(res)["code"].asString())
    }

    @Test
    fun `넓은 핸들러는 프레임워크 4xx 를 가로채지 않고, 명시한 핸들러는 받는다`() {
        val notFound = get("/shop/nothing")
        assertEquals(404, notFound.statusCode())
        assertEquals("Not Found", tree(notFound)["error"].asString())

        val notAllowed = send(HttpRequest.newBuilder(uri("/shop/open")).DELETE())
        assertEquals(405, notAllowed.statusCode())
        assertEquals("NO_METHOD", tree(notAllowed)["code"].asString())
    }

    // ---------- Bean Validation ----------

    @Test
    fun `Valid 본문 검증 실패는 필드별 오류와 함께 400`() {
        val res = send(
            HttpRequest.newBuilder(uri("/shop/signup")).header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString("""{"name":" ","email":"not-email","age":10}""")),
        )
        assertEquals(400, res.statusCode())
        val fields = tree(res)["errors"].let { errors -> (0 until errors.size()).map { errors[it]["field"].asString() } }
        assertEquals(listOf("age", "email", "name"), fields)
    }

    @Test
    fun `Valid 본문 검증 통과`() {
        val res = send(
            HttpRequest.newBuilder(uri("/shop/signup")).header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString("""{"name":"kim","email":"kim@example.com","age":20}""")),
        )
        assertEquals(201, res.statusCode())
    }

    // ---------- HandlerInterceptor ----------

    @Test
    fun `인터셉터는 어노테이션이 붙은 핸들러에만 적용된다`() {
        assertEquals(403, get("/shop/admin").statusCode())
        val ok = get("/shop/admin", "X-Role" to "admin")
        assertEquals("admin area", ok.body())
        assertEquals("ShopController.admin()", ok.headers().firstValue("x-intercepted").get())

        val open = get("/shop/open")
        assertEquals(200, open.statusCode())
        assertFalse(open.headers().firstValue("x-intercepted").isPresent)
    }

    // ---------- WebFilter ----------

    @Test
    fun `필터는 Order 순서로 감싸고 404 도 지나간다`() {
        val res = get("/shop/open")
        assertEquals(listOf("inner", "outer"), res.headers().allValues("x-filters"))

        val notFound = get("/nothing")
        assertEquals(404, notFound.statusCode())
        assertEquals("404", notFound.headers().firstValue("x-seen-status").get())
    }

    @Test
    fun `필터가 요청을 끊을 수 있다`() {
        val res = get("/blocked")
        assertEquals(401, res.statusCode())
        assertEquals("blocked by filter", res.body())
        assertEquals("401", res.headers().firstValue("x-seen-status").get())
    }

    // ---------- CORS ----------

    private fun preflight(origin: String, method: String, headers: String? = null) = send(
        HttpRequest.newBuilder(uri("/shop/data"))
            .header("Origin", origin)
            .header("Access-Control-Request-Method", method)
            .apply { headers?.let { header("Access-Control-Request-Headers", it) } }
            .method("OPTIONS", BodyPublishers.noBody()),
    )

    @Test
    fun `허용된 origin 의 프리플라이트`() {
        val res = preflight("https://app.example", "DELETE", "Content-Type, X-Custom")
        assertEquals(204, res.statusCode())
        val h = res.headers()
        assertEquals("https://app.example", h.firstValue("access-control-allow-origin").get())
        assertEquals("GET, POST, DELETE", h.firstValue("access-control-allow-methods").get())
        assertEquals("Content-Type, X-Custom", h.firstValue("access-control-allow-headers").get())
        assertEquals("true", h.firstValue("access-control-allow-credentials").get())
        assertEquals("1800", h.firstValue("access-control-max-age").get())
    }

    @Test
    fun `허용되지 않은 origin 이나 메서드의 프리플라이트는 403`() {
        assertEquals(403, preflight("https://evil.example", "GET").statusCode())
        assertEquals(403, preflight("https://app.example", "PUT").statusCode())
    }

    @Test
    fun `실제 요청에 CORS 헤더를 붙이고 허용되지 않은 origin 에는 붙이지 않는다`() {
        val allowed = get("/shop/data", "Origin" to "https://app.example")
        assertEquals(200, allowed.statusCode())
        assertEquals("https://app.example", allowed.headers().firstValue("access-control-allow-origin").get())
        assertEquals("X-Total", allowed.headers().firstValue("access-control-expose-headers").get())
        assertTrue(allowed.headers().allValues("vary").contains("Origin"))

        val denied = get("/shop/data", "Origin" to "https://evil.example")
        assertEquals(200, denied.statusCode())
        assertFalse(denied.headers().firstValue("access-control-allow-origin").isPresent)
    }
}
