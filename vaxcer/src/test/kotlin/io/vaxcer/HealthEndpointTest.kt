package io.vaxcer

import io.vaxcer.core.health.Health
import io.vaxcer.core.health.HealthIndicator
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.routing.RouteMatch
import io.vaxcer.web.routing.Router
import io.vaxcer.web.routing.routes
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds

class HealthEndpointTest {
    private fun indicator(name: String, check: suspend () -> Health) = object : HealthIndicator {
        override val name = name
        override suspend fun check() = check()
    }

    private fun call(indicators: List<HealthIndicator>, path: String, stopping: Boolean = false): Pair<Int, String> = runBlocking {
        val endpoint = HealthEndpoint(indicators, "/health", 50.milliseconds, JacksonJsonCodec(defaultJsonMapper()), AtomicBoolean(stopping))
        val router = Router().routes(endpoint::register)
        val request = object : HttpRequest {
            override val method = HttpMethod.GET
            override val path = path
            override val headers = HttpHeaders()
            override val queryParameters = emptyMap<String, List<String>>()
            override val pathVariables = emptyMap<String, String>()
            override val body = ByteArray(0)
        }
        val response = (router.match(HttpMethod.GET, path) as RouteMatch.Found).route.handler.handle(request)
        response.status.code to String(response.body)
    }

    @Test
    fun `reports UP when every check passes`() {
        val (status, body) = call(listOf(indicator("db") { Health.up(mapOf("pool" to 3)) }), "/health/ready")
        assertEquals(200, status)
        assertEquals("""{"status":"UP","checks":{"db":{"status":"UP","details":{"pool":3}}}}""", body)
    }

    @Test
    fun `reports DOWN for a failing, throwing, or slow check`() {
        val (status, body) = call(
            listOf(
                indicator("down") { Health.down() },
                indicator("error") { error("password=secret") },
                indicator("slow") { awaitCancellation() },
            ),
            "/health",
        )
        assertEquals(503, status)
        assertEquals(
            """{"status":"DOWN","checks":{"down":{"status":"DOWN"},"error":{"status":"DOWN","details":{"error":"java.lang.IllegalStateException"}},""" +
                """"slow":{"status":"DOWN","details":{"error":"timed out after 50ms"}}}}""",
            body,
        )
    }

    @Test
    fun `liveness runs no checks`() {
        assertEquals(200 to """{"status":"UP"}""", call(listOf(indicator("down") { Health.down() }), "/health/live"))
    }

    @Test
    fun `reports OUT_OF_SERVICE on readiness while stopping and keeps liveness UP`() {
        val up = listOf(indicator("db") { Health.up() })
        assertEquals(503 to """{"status":"OUT_OF_SERVICE"}""", call(up, "/health/ready", stopping = true))
        assertEquals(503, call(up, "/health", stopping = true).first)
        assertEquals(200, call(up, "/health/live", stopping = true).first)
    }
}
