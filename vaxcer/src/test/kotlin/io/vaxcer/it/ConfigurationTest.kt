package io.vaxcer.it

import io.vaxcer.VaxcerApplication
import io.vaxcer.it.m6.M6App
import io.vaxcer.runVaxcer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class ConfigurationTest {
    private val client = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()
    private var app: VaxcerApplication? = null

    @AfterEach
    fun stop() {
        app?.stop()
    }

    private fun start(configure: io.vaxcer.VaxcerBuilder.() -> Unit): VaxcerApplication =
        runVaxcer<M6App> {
            installShutdownHook = false
            configure()
        }.also { app = it }

    private fun info(app: VaxcerApplication): JsonNode {
        val res = client.send(
            HttpRequest.newBuilder(URI.create("http://127.0.0.1:${app.port}/shop/info")).build(),
            BodyHandlers.ofString(),
        )
        assertEquals(200, res.statusCode(), res.body())
        return json.readTree(res.body())
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    @Test
    fun `application yml 값이 ConfigurationProperties, Value, 기본 프로필 빈에 들어간다`() {
        val info = info(start { port = 0 })
        assertEquals("vaxcer-shop", info["name"].asString())
        assertEquals(0.1, info["discount"].asDouble())
        assertEquals("fruit", info["categories"][0].asString())
        assertEquals("1000 KRW", info["price"].asString())
        assertEquals(false, info["beta"].asBoolean())
        assertEquals("no motto", info["motto"].asString())
    }

    @Test
    fun `프로필 파일과 프로필 빈이 함께 바뀐다`() {
        val info = info(start { port = 0; profiles("premium") })
        assertEquals("vaxcer-premium", info["name"].asString())
        assertEquals(0.3, info["discount"].asDouble())
        assertEquals("* 1000 KRW *", info["price"].asString())
        assertEquals("fruit", info["categories"][0].asString()) // 프로필에 없는 값은 기본 파일 값
    }

    @Test
    fun `properties 로 넘긴 값이 가장 우선하고 조건부 빈을 켠다`() {
        val info = info(
            start {
                port = 0
                properties("shop.name" to "override", "shop.beta.enabled" to true, "shop.motto" to "fresh \${shop.currency}")
            },
        )
        assertEquals("override", info["name"].asString())
        assertEquals(true, info["beta"].asBoolean())
        assertEquals("fresh KRW", info["motto"].asString())
    }

    @Test
    fun `서버 포트를 설정에서 읽는다`() {
        val port = freePort()
        val app = start { properties("server.port" to port) }
        assertEquals(port, app.port)
        info(app)
    }

    @Test
    fun `코드에서 지정한 값이 설정보다 우선한다`() {
        val configured = freePort()
        val app = start { port = 0; properties("server.port" to configured) }
        assertNotEquals(configured, app.port)
    }

    @Test
    fun `CORS 를 설정으로 켠다`() {
        val app = start {
            port = 0
            properties("server.cors.enabled" to true, "server.cors.allowed-origins[0]" to "https://app.example")
        }
        System.setProperty("jdk.httpclient.allowRestrictedHeaders", "origin")
        val res = HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI.create("http://127.0.0.1:${app.port}/shop/info")).header("Origin", "https://app.example").build(),
            BodyHandlers.ofString(),
        )
        assertEquals("https://app.example", res.headers().firstValue("access-control-allow-origin").get())
    }

    @Test
    fun `잘못된 설정은 키 이름과 함께 시작 시점에 실패한다`() {
        val e = assertFailsWith<Exception> { start { properties("server.port" to "eighty") } }
        assertContains(e.message!!, "server.port")
        assertContains(e.message!!, "eighty")
    }
}
