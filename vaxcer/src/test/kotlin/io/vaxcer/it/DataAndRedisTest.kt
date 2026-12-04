package io.vaxcer.it

import io.vaxcer.VaxcerApplication
import io.vaxcer.data.DatabaseClient
import io.vaxcer.it.m7.M7App
import io.vaxcer.runVaxcer
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration
import kotlin.test.assertEquals

/** runVaxcer 가 vaxcer-data, vaxcer-redis 를 자동으로 찾아 실제 PostgreSQL / Redis 로 동작하는지. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DataAndRedisTest {
    private val postgres = GenericContainer(DockerImageName.parse("postgres:17-alpine"))
        .withEnv(mapOf("POSTGRES_USER" to "app", "POSTGRES_PASSWORD" to "secret", "POSTGRES_DB" to "shop"))
        .withExposedPorts(5432)
        .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*", 2).withStartupTimeout(Duration.ofMinutes(2)))
    private val redisContainer = GenericContainer(DockerImageName.parse("redis:8-alpine"))
        .withExposedPorts(6379)
        .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*", 1))

    private lateinit var app: VaxcerApplication
    private val client = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    @BeforeAll
    fun start() {
        postgres.start()
        redisContainer.start()
        app = runVaxcer<M7App> {
            port = 0
            installShutdownHook = false
            properties(
                "datasource.url" to "r2dbc:postgresql://${postgres.host}:${postgres.getMappedPort(5432)}/shop",
                "datasource.username" to "app",
                "datasource.password" to "\${DB_PASSWORD:secret}",
                "redis.url" to "redis://${redisContainer.host}:${redisContainer.getMappedPort(6379)}",
            )
        }
        runBlocking {
            val db = app.container.get<DatabaseClient>()
            db.sql("create table products (id bigserial primary key, name text not null, price bigint not null, stock int not null)").execute()
            db.sql("create table orders (id bigserial primary key, product_id bigint not null, quantity int not null)").execute()
        }
    }

    @AfterAll
    fun stop() {
        app.stop()
        postgres.stop()
        redisContainer.stop()
    }

    private fun uri(path: String) = URI.create("http://127.0.0.1:${app.port}$path")
    private fun get(path: String): HttpResponse<String> = client.send(HttpRequest.newBuilder(uri(path)).build(), BodyHandlers.ofString())
    private fun post(path: String, body: String): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/json").POST(BodyPublishers.ofString(body)).build(),
        BodyHandlers.ofString(),
    )
    private fun tree(res: HttpResponse<String>): JsonNode = json.readTree(res.body())

    @Test
    fun `DB 저장, Redis 캐시, 트랜잭션 롤백까지 HTTP 로 동작한다`() {
        val created = post("/products", """{"name":"apple","price":1500,"stock":3}""")
        assertEquals(201, created.statusCode(), created.body())
        val id = tree(created)["id"].asLong()

        val first = tree(get("/products/$id"))
        assertEquals(false, first["cached"].asBoolean())
        assertEquals("apple", first["product"]["name"].asString())
        assertEquals(true, tree(get("/products/$id"))["cached"].asBoolean())

        val ordered = post("/products/orders", """{"productId":$id,"quantity":2}""")
        assertEquals(200, ordered.statusCode(), ordered.body())
        assertEquals(1, tree(ordered)["stock"].asInt())
        // 주문 후 캐시가 지워졌다
        assertEquals(false, tree(get("/products/$id"))["cached"].asBoolean())

        // 재고 부족: 주문 기록 INSERT 도 함께 롤백되어야 한다
        val rejected = post("/products/orders", """{"productId":$id,"quantity":5}""")
        assertEquals(409, rejected.statusCode())
        assertEquals("1", get("/products/orders/count").body())

        assertEquals(404, get("/products/999999").statusCode())
    }
}
