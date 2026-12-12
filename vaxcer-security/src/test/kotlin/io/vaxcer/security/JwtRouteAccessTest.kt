package io.vaxcer.security

import io.vaxcer.runtime.RequestContext
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.routing.Router
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class JwtRouteAccessTest {
    private val route = Router().add(HttpMethod.GET, "/users/{id}") { error("the route handler should not run") }
    private val principal = SecurityPrincipal("alice", setOf("read"), setOf("user"))
    private val request = object : HttpRequest {
        override val method = HttpMethod.HEAD
        override val path = "/users/1"
        override val headers = HttpHeaders()
        override val queryParameters = emptyMap<String, List<String>>()
        override val pathVariables = mapOf("id" to "1")
        override val body = byteArrayOf()
    }

    private val required = SecurityRule(HttpMethod.GET, "/users/{id}", AccessMode.REQUIRE, setOf("read"), setOf("user"))

    @Test
    fun `when the token grants the required scopes and roles then the principal becomes available`() = runBlocking(RequestContext("test")) {
        val policy = JwtRouteAccess(listOf(required)) { principal }
        request.headers["Authorization"] = "Bearer token"

        assertNull(policy.authorize(request, route))
        assertEquals(principal, currentPrincipalOrNull())
    }

    @Test
    fun `when any required scope or role is missing then access is forbidden`() = runBlocking(RequestContext("test")) {
        request.headers["Authorization"] = "Bearer token"
        val restrictions = listOf(required.copy(scopes = setOf("read", "write")), required.copy(roles = setOf("user", "admin")))
        for (rule in restrictions) {
            val policy = JwtRouteAccess(listOf(rule)) { principal }
            assertEquals(403, policy.authorize(request, route)?.status?.code)
            assertNull(currentPrincipalOrNull())
        }
    }

    @Test
    fun `when a protected request has no token then it receives a bearer challenge`() = runBlocking {
        val policy = JwtRouteAccess(listOf(required)) { error("Unexpected token verification") }
        val response = policy.authorize(request, route)

        assertEquals(401, response?.status?.code)
        assertEquals("Bearer", response?.headers?.get("WWW-Authenticate"))
    }

    @Test
    fun `when a verified request has no matching policy then access is forbidden`() = runBlocking {
        val policy = JwtRouteAccess(emptyList()) { principal }
        request.headers["Authorization"] = "Bearer token"

        assertEquals(403, policy.authorize(request, route)?.status?.code)
    }

    @Test
    fun `when two authorization headers are present then token verification is skipped`() = runBlocking {
        val policy = JwtRouteAccess(listOf(required)) { error("Unexpected token verification") }
        request.headers.add("Authorization", "Bearer token")
        request.headers.add("Authorization", "Bearer other")

        assertEquals(401, policy.authorize(request, route)?.status?.code)
    }

    @Test
    fun `when a route is public then access is granted without verifying a token`() = runBlocking {
        val open = SecurityRule(HttpMethod.GET, "/users/{id}", AccessMode.PUBLIC)
        val policy = JwtRouteAccess(listOf(open)) { error("Unexpected token verification") }

        assertNull(policy.authorize(request, route))
    }

    @Test
    fun `when a rule requires access then it must name at least one permission`() {
        assertFailsWith<IllegalArgumentException> { SecurityRule(HttpMethod.GET, "/x", AccessMode.REQUIRE) }
    }

    @Test
    fun `when two policies name the same route then policy creation fails`() {
        assertFailsWith<IllegalArgumentException> { JwtRouteAccess(listOf(required, required)) { principal } }
    }
}
