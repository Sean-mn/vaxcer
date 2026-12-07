package io.vaxcer.security

import io.vaxcer.runtime.currentRequestContext
import io.vaxcer.runtime.currentRequestContextOrNull
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.routing.Route
import io.vaxcer.web.routing.RouteAccess

/** 서명과 클레임을 검증한 사용자의 정보. */
public data class SecurityPrincipal(val subject: String, val scopes: Set<String>, val roles: Set<String>)

private const val PRINCIPAL_KEY = "io.vaxcer.security.principal"

/** 현재 요청의 인증 정보. 공개 경로나 HTTP 요청 밖에서는 null. */
public suspend fun currentPrincipalOrNull(): SecurityPrincipal? =
    currentRequestContextOrNull()?.get(PRINCIPAL_KEY) as? SecurityPrincipal

/** 실제로 선택된 라우트의 등록 메서드와 경로로 정책을 찾는다. 정책이 없는 라우트는 거부한다. */
public class JwtRouteAccess internal constructor(
    rules: List<SecurityRule>,
    private val verify: suspend (String) -> SecurityPrincipal?,
) : RouteAccess {
    public constructor(properties: SecurityProperties) : this(properties.routes, JwtVerifier(properties)::verify)

    private val rules = rules.associateBy { it.method to it.path }.also {
        require(it.size == rules.size) { "같은 메서드와 경로에 접근 정책을 두 번 등록했습니다" }
    }

    override suspend fun authorize(request: HttpRequest, route: Route): HttpResponse? {
        val rule = rules[route.method to route.pattern.raw]
        if (rule?.access == AccessMode.PUBLIC) return null
        val headers = request.headers.getAll("Authorization")
        if (headers.isEmpty()) return challenge(HttpStatus.UNAUTHORIZED, "Bearer")
        val token = headers.singleOrNull()?.let { BEARER.matchEntire(it)?.groupValues?.get(1) }
        val principal = token?.let { verify(it) } ?: return challenge(HttpStatus.UNAUTHORIZED, "Bearer error=\"invalid_token\"")
        if (rule == null || !principal.scopes.containsAll(rule.scopes) || !principal.roles.containsAll(rule.roles)) {
            return challenge(HttpStatus.FORBIDDEN, "Bearer error=\"insufficient_scope\"")
        }
        currentRequestContext()[PRINCIPAL_KEY] = principal
        return null
    }

    private fun challenge(status: HttpStatus, value: String): HttpResponse =
        HttpResponse(status, HttpHeaders.of("WWW-Authenticate" to value))

    private companion object {
        val BEARER = Regex("""Bearer +([^\s,]+)""", RegexOption.IGNORE_CASE)
    }
}
