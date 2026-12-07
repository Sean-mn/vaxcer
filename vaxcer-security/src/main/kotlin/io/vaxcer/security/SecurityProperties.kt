package io.vaxcer.security

import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.routing.PathPattern

/** RS256 JWT verification settings for an external issuer and access policies for registered routes. */
public data class SecurityProperties(
    val issuer: String,
    val audience: String,
    val jwksUri: String,
    val rolesClaim: String = "roles",
    val routes: List<SecurityRule> = emptyList(),
) {
    init {
        require(issuer.isNotBlank() && audience.isNotBlank() && rolesClaim.isNotBlank()) {
            "issuer, audience, and roles-claim must be nonblank under vaxcer.security"
        }
    }
}

public enum class AccessMode { PUBLIC, AUTHENTICATED, REQUIRE }

public data class SecurityRule(
    val method: HttpMethod,
    val path: String,
    val access: AccessMode,
    val scopes: Set<String> = emptySet(),
    val roles: Set<String> = emptySet(),
) {
    init {
        PathPattern.parse(path)
        require((access == AccessMode.REQUIRE) == (scopes.isNotEmpty() || roles.isNotEmpty())) {
            "REQUIRE rules must specify at least one scope or role. Other access modes must leave both empty: $method $path"
        }
        require(scopes.none { it.isBlank() || it.any(Char::isWhitespace) } && roles.none { it.isBlank() }) {
            "Scopes and roles must be nonblank and scopes cannot contain whitespace: $method $path"
        }
    }
}
