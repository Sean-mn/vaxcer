package io.vaxcer.security

import io.vaxcer.runtime.currentRequestContext
import io.vaxcer.runtime.currentRequestContextOrNull
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.routing.Route
import io.vaxcer.web.routing.RouteAccess

/** User identity from a token whose signature and claims have been verified. */
public data class SecurityPrincipal(val subject: String, val scopes: Set<String>, val roles: Set<String>)

private const val PRINCIPAL_KEY = "io.vaxcer.security.principal"

/** Authentication details for the current request, or null on public routes and outside an HTTP request. */
public suspend fun currentPrincipalOrNull(): SecurityPrincipal? =
    currentRequestContextOrNull()?.get(PRINCIPAL_KEY) as? SecurityPrincipal

/** Looks up the access policy by the matched route's registered method and path. Routes without a policy deny access. */
public class JwtRouteAccess internal constructor(
    rules: List<SecurityRule>,
    private val verify: suspend (String) -> SecurityPrincipal?,
) : RouteAccess {
    public constructor(properties: SecurityProperties) : this(properties.routes, JwtVerifier(properties)::verify)

    private val rules = rules.associateBy { it.method to it.path }.also {
        require(it.size == rules.size) { "Multiple access policies specify the same HTTP method and route path" }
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
