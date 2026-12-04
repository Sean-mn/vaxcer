package io.vaxcer.kspit

import io.vaxcer.test.TestClient
import io.vaxcer.test.TestResponse
import io.vaxcer.test.VaxcerTest
import io.vaxcer.web.mvc.GeneratedInvokers
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GeneratedInvokerKeysTest {
    @Test
    fun `매핑 함수와 예외 핸들러의 호출 코드가 만들어진다`() {
        val invokers = GeneratedInvokers.load()
        val keys = invokers.keys
        val type = HandlerController::class.java.name
        listOf("plain(id,tag)", "suspending(n)", "defaults(page,size,sort)", "create(item,request)", "teapot(e)", "blocking()")
            .forEach { assertTrue("$type#$it" in keys, "$it 가 없습니다: $keys") }
        assertFalse("$type#hidden()" in keys, "private 함수는 만들지 않는다")
        assertTrue("${OrderController::class.java.name}#get(id)" in keys)
    }
}

/** 생성 코드 모드와 리플렉션 모드가 같은 응답을 내는지 확인한다. */
abstract class HandlerContract(private val client: TestClient) {
    private fun TestResponse.text(expected: String) = apply { assertEquals(expected, body, toString()) }

    @Test
    fun `일반 함수와 nullable 파라미터`() {
        client.get("/h/plain/3?tag=x").expectStatus(200).text("plain-3-x")
        client.get("/h/plain/3").expectStatus(200).text("plain-3-null")
    }

    @Test
    fun `suspend 함수`() {
        client.get("/h/suspend?n=21").expectStatus(200).expectJson("/n", 42)
    }

    @Test
    fun `기본값 파라미터 조합`() {
        client.get("/h/defaults").text("1/20/id")
        client.get("/h/defaults?size=5").text("1/5/id")
        client.get("/h/defaults?page=3&sort=name").text("3/20/name")
        client.get("/h/defaults?page=2&size=9&sort=x").text("2/9/x")
    }

    @Test
    fun `제네릭 파라미터와 본문`() {
        client.get("/h/list?ids=1&ids=2&ids=3").text("6")
        client.post("/h/items", mapOf("name" to "a", "qty" to 2)).expectStatus(201).expectJson("/name", "a@/h/items")
        client.post("/h/stream") {
            header("Content-Type", "application/x-ndjson")
            rawBody = "{\"name\":\"a\",\"qty\":2}\n{\"name\":\"b\",\"qty\":5}"
        }.expectStatus(200).text("7")
    }

    @Test
    fun `블로킹, 예외 핸들러, Unit, HttpResponse, private`() {
        client.get("/h/blocking").expectStatus(200).text("onEventLoop=false")
        client.get("/h/fail").expectStatus(418).expectJson("/error", "short and stout")
        client.get("/h/unit").expectStatus(200)
        client.get("/h/response").text("raw")
        client.get("/h/private").text("hidden")
    }
}

@VaxcerTest(KspApp::class, properties = ["shop.name=m", "label.retries=1"])
class GeneratedHandlerTest(client: TestClient) : HandlerContract(client)

@VaxcerTest(KspApp::class, properties = ["shop.name=m", "label.retries=1", "vaxcer.di.mode=reflection"])
class ReflectionHandlerTest(client: TestClient) : HandlerContract(client)
