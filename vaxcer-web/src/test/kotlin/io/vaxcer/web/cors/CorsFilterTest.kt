package io.vaxcer.web.cors

import io.mockk.every
import io.mockk.mockk
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.fail

class CorsFilterTest {
    private val origin = "https://shop.example"
    private val filter = CorsFilter(CorsConfig(
        allowedOrigins = setOf(origin),
        allowedMethods = setOf(HttpMethod.POST),
        allowedHeaders = setOf("X-Order"),
        allowCredentials = true,
    ))

    private suspend fun preflight(from: String = origin, requestedMethod: String = "POST", requestedHeader: String = "x-order") =
        filter.filter(mockk<HttpRequest> {
            every { method } returns HttpMethod.OPTIONS
            every { headers } returns HttpHeaders.of(
                "Origin" to from,
                "Access-Control-Request-Method" to requestedMethod,
                "Access-Control-Request-Headers" to requestedHeader,
            )
        }) { fail("Preflight must finish before routing") }

    @Test
    fun `when a preflight matches the policy then it grants the requested origin and credentials`() = runTest {
        val response = preflight()

        assertEquals(204, response.status.code)
        assertEquals(origin, response.headers["Access-Control-Allow-Origin"])
        assertEquals("true", response.headers["Access-Control-Allow-Credentials"])
        assertEquals("X-Order", response.headers["Access-Control-Allow-Headers"])
        assertEquals("POST", response.headers["Access-Control-Allow-Methods"])
    }

    @Test
    fun `when any preflight constraint fails then the response denies access`() = runTest {
        for (response in listOf(
            preflight(from = "https://other.example"),
            preflight(requestedMethod = "DELETE"),
            preflight(requestedHeader = "X-Other"),
        )) {
            assertEquals(403, response.status.code)
            assertNull(response.headers["Access-Control-Allow-Origin"])
        }
    }

    @Test
    fun `when credentials are enabled then the wildcard origin is rejected`() {
        assertFailsWith<IllegalArgumentException> { CorsConfig(allowedOrigins = setOf("*"), allowCredentials = true) }
    }
}
