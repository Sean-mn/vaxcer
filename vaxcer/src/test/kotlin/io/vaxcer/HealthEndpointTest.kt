package io.vaxcer

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.vaxcer.core.health.Health
import io.vaxcer.core.health.HealthIndicator
import io.vaxcer.web.json.JsonCodec
import io.vaxcer.web.routing.Router
import io.vaxcer.web.routing.routes
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds

class HealthEndpointTest {
    private fun indicator(name: String, check: suspend () -> Health) = object : HealthIndicator {
        override val name = name
        override suspend fun check() = check()
    }

    private suspend fun call(path: String, vararg indicators: HealthIndicator, stopping: Boolean = false): Pair<Int, Map<*, *>> {
        val payload = slot<Map<*, *>>()
        val codec = mockk<JsonCodec> { every { write(capture(payload)) } returns byteArrayOf() }
        val endpoint = HealthEndpoint(indicators.toList(), "/health", 50.milliseconds, codec, AtomicBoolean(stopping))
        val route = Router().routes(endpoint::register).routes.single { it.pattern.raw == path }
        return route.handler.handle(mockk()).status.code to payload.captured
    }

    @Test
    fun `when all indicators are healthy then readiness includes their details`() = runTest {
        val (status, report) = call("/health/ready", indicator("db") { Health.up(mapOf("pool" to 3)) })

        assertEquals(200, status)
        assertEquals("UP", report["status"])
        assertEquals(mapOf("db" to mapOf("status" to "UP", "details" to mapOf("pool" to 3))), report["checks"])
    }

    @Test
    fun `when checks fail or time out then readiness reports each failure without leaking its message`() = runTest {
        val (status, report) = call("/health",
            indicator("down") { Health.down() },
            indicator("error") { error("password=secret") },
            indicator("slow") { awaitCancellation() },
        )

        assertEquals(503, status)
        assertEquals("DOWN", report["status"])
        assertEquals(mapOf(
            "down" to mapOf("status" to "DOWN"),
            "error" to mapOf("status" to "DOWN", "details" to mapOf("error" to "java.lang.IllegalStateException")),
            "slow" to mapOf("status" to "DOWN", "details" to mapOf("error" to "timed out after 50ms")),
        ), report["checks"])
    }

    @Test
    fun `when liveness is requested then it reports UP without running indicators`() = runTest {
        var checks = 0
        val (status, report) = call("/health/live", indicator("db") { checks++; Health.down() })

        assertEquals(0, checks)
        assertEquals(200, status)
        assertEquals(mapOf("status" to "UP"), report)
    }

    @Test
    fun `when stopping then readiness leaves service and liveness stays up without running checks`() = runTest {
        var checks = 0
        val db = indicator("db") { checks++; Health.up() }
        val unavailable = 503 to mapOf("status" to "OUT_OF_SERVICE")

        assertEquals(unavailable, call("/health/ready", db, stopping = true))
        assertEquals(unavailable, call("/health", db, stopping = true))
        assertEquals(200 to mapOf("status" to "UP"), call("/health/live", db, stopping = true))
        assertEquals(0, checks)
    }
}
