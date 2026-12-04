package io.vaxcer.it

import io.vaxcer.VaxcerApplication
import io.vaxcer.core.container.BeanCreationException
import io.vaxcer.it.client.consumer.ConsumerApp
import io.vaxcer.it.client.consumer.ItemClient
import io.vaxcer.it.client.consumer.MiscClient
import io.vaxcer.it.client.consumer.NewItem
import io.vaxcer.it.client.invalid.InvalidClientApp
import io.vaxcer.it.client.upstream.UpstreamApp
import io.vaxcer.runVaxcer
import io.vaxcer.web.client.WebClient
import io.vaxcer.web.client.WebClientRequestException
import io.vaxcer.web.client.WebClientResponseException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HttpClientTest {
    private lateinit var upstream: VaxcerApplication
    private lateinit var consumer: VaxcerApplication
    private val http = HttpClient.newHttpClient()

    private val items get() = consumer.container.get<ItemClient>()
    private val misc get() = consumer.container.get<MiscClient>("misc")
    private val upstreamUrl get() = "http://127.0.0.1:${upstream.port}"

    @BeforeAll
    fun start() {
        upstream = runVaxcer<UpstreamApp> { port = 0; installShutdownHook = false }
        consumer = runVaxcer<ConsumerApp> {
            port = 0
            installShutdownHook = false
            properties("upstream.url" to upstreamUrl, "http.client.read-timeout" to "500ms")
        }
    }

    @AfterAll
    fun stop() {
        consumer.stop()
        upstream.stop()
    }

    private fun get(path: String, vararg headers: Pair<String, String>) = http.send(
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:${consumer.port}$path")).apply { headers.forEach { header(it.first, it.second) } }.build(),
        BodyHandlers.ofString(),
    )

    @Test
    fun `선언형 클라이언트로 생성, 조회, 목록, 삭제`(): Unit = runBlocking {
        val created = items.create(NewItem("apple", listOf("fruit")), apiKey = "secret")
        assertEquals("apple", created.name)
        assertEquals(created, items.get(created.id))
        assertEquals(created, items.find(created.id))
        assertTrue(created in items.list("fruit"))
        assertTrue(created !in items.list("none"))

        items.delete(created.id)
        assertNull(items.find(created.id)) // nullable 반환: 404 면 null
        val e = assertFailsWith<WebClientResponseException> { items.get(created.id) } // non-null 반환: 예외
        assertEquals(404, e.status.code)
        assertContains(e.body, "없음")
    }

    @Test
    fun `헤더가 틀리면 상태 코드와 본문이 예외에 담긴다`(): Unit = runBlocking {
        val e = assertFailsWith<WebClientResponseException> { items.create(NewItem("x", emptyList()), apiKey = "wrong") }
        assertEquals(401, e.status.code)
    }

    @Test
    fun `ClientResponse 반환은 상태 코드와 상관없이 응답을 준다`(): Unit = runBlocking {
        val response = misc.boom()
        assertEquals(503, response.status.code)
        assertContains(response.bodyAsString(), "점검 중")
    }

    @Test
    fun `경로 변수와 쿼리 값은 인코딩된다`(): Unit = runBlocking {
        assertEquals(mapOf("value" to "a b/c", "q" to "x&y=z 한글"), misc.echo("a b/c", "x&y=z 한글"))
    }

    @Test
    fun `서비스에 주입한 클라이언트를 컨트롤러에서 쓴다`() {
        runBlocking { items.create(NewItem("kiwi", listOf("green")), "secret"); items.create(NewItem("lime", listOf("green")), "secret") }
        val res = get("/summary/green")
        assertEquals(200, res.statusCode(), res.body())
        assertContains(res.body(), "\"count\":2")
    }

    @Test
    fun `요청 ID 가 upstream 으로 전파된다`() {
        val res = get("/relay-request-id", "X-Request-Id" to "trace-123")
        assertEquals("trace-123", res.body())
    }

    @Test
    fun `읽기 시간 초과는 WebClientRequestException`(): Unit = runBlocking {
        val elapsed = measureTime {
            val e = assertFailsWith<WebClientRequestException> { misc.slow() }
            assertContains(e.message!!, "시간 초과")
        }
        assertTrue(elapsed < 1_500.milliseconds, "elapsed=$elapsed")
        // 컨트롤러에서 처리하지 않으면 500
        assertEquals(500, get("/slow").statusCode())
    }

    @Test
    fun `코루틴 취소는 요청을 취소한다`(): Unit = runBlocking {
        val client = WebClient.create(upstreamUrl)
        client.use {
            assertFailsWith<TimeoutCancellationException> { withTimeout(100) { it.get("/misc/slow").timeout(kotlin.time.Duration.parse("10s")).retrieve<String>() } }
        }
    }

    @Test
    fun `WebClient 직접 사용과 동시 요청`(): Unit = runBlocking {
        val client = consumer.container.get<WebClient>().withBaseUrl(upstreamUrl)
        val results = (1..50).map { i -> async { client.get("/misc/echo/{v}", "v$i").query("q", i).retrieve<Map<String, String>>() } }.awaitAll()
        assertEquals((1..50).map { mapOf("value" to "v$it", "q" to "$it") }, results)
        assertEquals("trace", client.get("/misc/request-id").header("X-Request-Id", "trace").retrieve<String>())
    }

    @Test
    fun `연결할 수 없으면 WebClientRequestException`(): Unit = runBlocking {
        WebClient.create("http://127.0.0.1:1").use { client ->
            assertFailsWith<WebClientRequestException> { client.get("/x").retrieve<String>() }
        }
    }

    @Test
    fun `suspend 가 아닌 메서드는 시작 시점에 실패한다`() {
        val e = assertFailsWith<BeanCreationException> {
            runVaxcer<InvalidClientApp> { port = 0; installShutdownHook = false }
        }
        assertContains(e.message!!, "suspend 여야 합니다")
    }
}
