package io.vaxcer.security

import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.routing.PathPattern

/** 외부 발급자의 RS256 JWT 검증 설정 및 등록된 라우트별 접근 정책. */
public data class SecurityProperties(
    val issuer: String,
    val audience: String,
    val jwksUri: String,
    val rolesClaim: String = "roles",
    val routes: List<SecurityRule> = emptyList(),
) {
    init {
        require(issuer.isNotBlank() && audience.isNotBlank() && rolesClaim.isNotBlank()) {
            "vaxcer.security의 issuer, audience, roles-claim은 비어 있을 수 없습니다"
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
            "REQUIRE 정책에만 필수 scope 또는 role을 지정하세요: $method $path"
        }
        require(scopes.none { it.isBlank() || it.any(Char::isWhitespace) } && roles.none { it.isBlank() }) {
            "빈 권한이나 공백이 포함된 scope를 지정할 수 없습니다: $method $path"
        }
    }
}
