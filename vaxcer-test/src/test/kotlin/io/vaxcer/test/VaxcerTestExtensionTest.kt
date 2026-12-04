package io.vaxcer.test

import io.vaxcer.VaxcerApplication
import io.vaxcer.test.fixture.DefaultGreeter
import io.vaxcer.test.fixture.FakeGreeter
import io.vaxcer.test.fixture.FakeGreeterConfigurer
import io.vaxcer.test.fixture.FixtureApp
import io.vaxcer.test.fixture.Greeter
import io.vaxcer.test.fixture.NewNote
import io.vaxcer.test.fixture.Note
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.opentest4j.AssertionFailedError
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame

/** 같은 설정의 테스트 클래스가 애플리케이션을 공유하는지 확인하는 기록. */
object SharedApps {
    val byConfig = ConcurrentHashMap<String, VaxcerApplication>()

    fun check(config: String, app: VaxcerApplication) {
        val first = byConfig.putIfAbsent(config, app)
        if (first != null) assertSame(first, app, "같은 설정인데 애플리케이션을 새로 띄웠습니다")
    }
}

@VaxcerTest(FixtureApp::class, properties = ["greeting.prefix=Hi"])
class VaxcerTestExtensionTest(
    private val client: TestClient,
    private val greeter: Greeter,
) {
    @Test
    fun `생성자로 클라이언트와 빈을 받는다`() {
        assertIs<DefaultGreeter>(greeter)
        assertEquals("Hi, kim", greeter.greet("kim"))
        client.get("/greet/kim")
            .expectStatus(200)
            .expectHeader("Content-Type", "application/json")
            .expectJson("/message", "Hi, kim")
            .expectJson("/length", 3) // 응답 쪽 Long 과 Int 비교
    }

    @Test
    fun `POST 본문과 헤더, 본문 역직렬화`() {
        val note = client.post("/notes", NewNote("hello", listOf("a", "b"))) { header("X-User", "lee") }
            .expectStatus(201)
            .expectJson("/tags", listOf("a", "b"))
            .body<Note>()
        assertEquals("lee: hello", note.text)
    }

    @Test
    fun `실패 메시지에 기대값, 실제값, 본문이 담긴다`() {
        val status = assertFailsWith<AssertionFailedError> { client.get("/nope").expectStatus(200) }
        assertEquals(200, status.expected.value)
        assertEquals(404, status.actual.value)
        assertContains(status.message!!, "/nope")

        val json = assertFailsWith<AssertionFailedError> { client.get("/greet/x").expectJson("/message", "Bye") }
        assertContains(json.message!!, "/message")
        assertFailsWith<AssertionFailedError> { client.get("/greet/x").expectJson("/missing", 1) }
    }

    @Test
    fun `메서드 파라미터로도 받는다`(app: TestApplication, application: VaxcerApplication) {
        assertSame(app.application, application)
        SharedApps.check("hi", application)
    }

    @Nested
    inner class NestedTests {
        @Test
        fun `Nested 클래스는 바깥 설정을 쓴다`(application: VaxcerApplication) {
            SharedApps.check("hi", application)
            client.get("/greet/n").expectJson("/message", "Hi, n")
        }
    }
}

@VaxcerTest(FixtureApp::class, properties = ["greeting.prefix=Hi"])
class SameConfigTest {
    @Test
    fun `같은 설정이면 애플리케이션을 공유한다`(application: VaxcerApplication) {
        SharedApps.check("hi", application)
    }
}

@VaxcerTest(FixtureApp::class, configurer = FakeGreeterConfigurer::class)
class ConfigurerTest(private val client: TestClient) {
    @Test
    fun `configurer 로 빈을 교체한다`(greeter: Greeter) {
        assertIs<FakeGreeter>(greeter)
        client.get("/greet/kim").expectBody(mapOf("message" to "fake kim", "length" to 3))
    }
}

class StartTestApplicationTest {
    @Test
    fun `어노테이션 없이 띄우고 닫는다`() {
        val port = startTestApplication<FixtureApp> { properties("greeting.prefix" to "Yo") }.use { app ->
            app.client.get("/greet/a").expectJson("/message", "Yo, a")
            assertEquals("Yo, a", app.bean<Greeter>().greet("a"))
            app.port
        }
        assertFailsWith<java.net.ConnectException> {
            java.net.Socket("127.0.0.1", port).close()
        }
    }
}
