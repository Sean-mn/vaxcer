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
    private val route = Router().add(HttpMethod.GET, "/users/{id}") { error("핸들러는 호출되지 않습니다") }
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
    fun `라우터가 선택한 메서드와 템플릿으로 scope와 role을 검사한다`() = runBlocking(RequestContext("test")) {
        val rule = SecurityRule(HttpMethod.GET, "/users/{id}", AccessMode.REQUIRE, setOf("read"), setOf("user"))
        val policy = JwtRouteAccess(listOf(rule)) { principal }
        request.headers["Authorization"] = "Bearer token"
        assertNull(policy.authorize(request, route))
        assertEquals(principal, currentPrincipalOrNull())
        val restricted = JwtRouteAccess(listOf(rule.copy(roles = setOf("admin")))) { principal }
        assertEquals(403, restricted.authorize(request, route)?.status?.code)
    }

    @Test
    fun `공개 라우트와 토큰 누락 및 정의되지 않은 정책을 구분한다`() = runBlocking(RequestContext("test")) {
        val policy = JwtRouteAccess(emptyList()) { principal }
        assertEquals("Bearer", policy.authorize(request, route)?.headers?.get("WWW-Authenticate"))
        request.headers["Authorization"] = "Bearer token"
        assertEquals(403, policy.authorize(request, route)?.status?.code)
        request.headers.add("Authorization", "Bearer other")
        assertEquals(401, policy.authorize(request, route)?.status?.code)
        val open = JwtRouteAccess(listOf(SecurityRule(HttpMethod.GET, "/users/{id}", AccessMode.PUBLIC))) { error("공개 라우트") }
        assertNull(open.authorize(request, route))
    }

    @Test
    fun `권한 조건을 빠뜨리거나 중복된 정책은 등록할 수 없다`() {
        assertFailsWith<IllegalArgumentException> { SecurityRule(HttpMethod.GET, "/x", AccessMode.REQUIRE) }
        val rule = SecurityRule(HttpMethod.GET, "/x", AccessMode.PUBLIC)
        assertFailsWith<IllegalArgumentException> { JwtRouteAccess(listOf(rule, rule)) { principal } }
    }
}
