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

    @Test
    fun `scopes and roles are checked against the method and path template selected by the router`() = runBlocking(RequestContext("test")) {
        val rule = SecurityRule(HttpMethod.GET, "/users/{id}", AccessMode.REQUIRE, setOf("read"), setOf("user"))
        val policy = JwtRouteAccess(listOf(rule)) { principal }
        request.headers["Authorization"] = "Bearer token"
        assertNull(policy.authorize(request, route))
        assertEquals(principal, currentPrincipalOrNull())
        val restricted = JwtRouteAccess(listOf(rule.copy(roles = setOf("admin")))) { principal }
        assertEquals(403, restricted.authorize(request, route)?.status?.code)
    }

    @Test
    fun `public routes missing tokens and missing policies have distinct outcomes`() = runBlocking(RequestContext("test")) {
        val policy = JwtRouteAccess(emptyList()) { principal }
        assertEquals("Bearer", policy.authorize(request, route)?.headers?.get("WWW-Authenticate"))
        request.headers["Authorization"] = "Bearer token"
        assertEquals(403, policy.authorize(request, route)?.status?.code)
        request.headers.add("Authorization", "Bearer other")
        assertEquals(401, policy.authorize(request, route)?.status?.code)
        val open = JwtRouteAccess(listOf(SecurityRule(HttpMethod.GET, "/users/{id}", AccessMode.PUBLIC))) { error("public routes should not verify tokens") }
        assertNull(open.authorize(request, route))
    }

    @Test
    fun `rules with missing permissions or duplicate policies are rejected`() {
        assertFailsWith<IllegalArgumentException> { SecurityRule(HttpMethod.GET, "/x", AccessMode.REQUIRE) }
        val rule = SecurityRule(HttpMethod.GET, "/x", AccessMode.PUBLIC)
        assertFailsWith<IllegalArgumentException> { JwtRouteAccess(listOf(rule, rule)) { principal } }
    }
}
