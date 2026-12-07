---
description: JWT 액세스 토큰과 라우트별 접근 정책
---

# 인증과 인가

외부 인증 서버에서 받은 액세스 토큰으로 API를 보호할 때 `vaxcer-security`를 추가합니다. 아래 설정은 `v1.2.0` 이후 소스 트리에 적용됩니다.

인증·인가 모듈은 기본적으로 꺼져 있습니다. 기존 앱을 업데이트할 때는 활성화 값과 라우트 규칙을 함께 `vaxcer.security` 아래로 옮기세요.

```kotlin
implementation(project(":vaxcer-security"))
```

`runVaxcer<App>()`에서 `vaxcer.security.enabled`를 켜면 아래 설정이 적용됩니다. 경량 `vaxcer { }`에서는 빌더에 `routeAccess = JwtRouteAccess(properties)`를 직접 지정합니다. 클라이언트는 HTTPS로 `Authorization: Bearer <access-token>` 헤더를 보냅니다. Vaxcer를 HTTP로 실행할 때는 앞단 프록시에서 TLS를 종료합니다.

```toml
[vaxcer.security]
enabled = true
issuer = "https://id.example.com"
audience = "orders-api"
jwks-uri = "https://id.example.com/.well-known/jwks.json"
roles-claim = "roles"

[[vaxcer.security.routes]]
method = "GET"
path = "/health"
access = "PUBLIC"

[[vaxcer.security.routes]]
method = "GET"
path = "/me"
access = "AUTHENTICATED"

[[vaxcer.security.routes]]
method = "GET"
path = "/orders/{id}"
access = "REQUIRE"
scopes = ["orders.read"]
roles = ["operator"]
```

`PUBLIC`은 토큰을 읽지 않습니다. `AUTHENTICATED`는 유효한 토큰을 요구합니다. `REQUIRE`는 토큰에 지정된 scope와 role이 **모두** 있는지 확인합니다. scope는 토큰의 `scope` 문자열을 공백으로 구분합니다. role은 `roles-claim`으로 지정한 최상위 클레임의 문자열 배열에서 읽습니다.

경로에는 라우터에 등록한 템플릿을 정확히 적습니다. 어노테이션 컨트롤러와 람다 라우트 모두에 같은 규칙이 적용됩니다. GET 라우트로 매칭된 HEAD 요청은 해당 GET 규칙을 따릅니다. 등록된 라우트를 정책에서 생략하면 접근을 거부합니다. CORS를 사용하면 CORS 필터가 라우팅 전에 사전 요청에 응답합니다. 요청을 직접 끝내는 애플리케이션 필터는 라우트 정책보다 먼저 동작합니다. 보호할 기능은 라우트에 등록하세요.

`JwtRouteAccess`는 Nimbus JOSE + JWT로 RS256 서명과 액세스 토큰 유형(`at+jwt`, `application/at+jwt`), 발급자, 대상 API, 사용자 식별자(`sub`), 만료 시각을 검증합니다. `nbf`가 있으면 사용 시작 시각도 검사합니다. 시계 오차 허용값은 60초입니다. 공개 키는 설정한 HTTPS JWKS 주소에서 받아 캐시합니다. 키가 바뀌면 횟수 제한을 두고 다시 조회합니다. 이 작업은 이벤트루프 밖에서 실행합니다.

핸들러는 `io.vaxcer.security.currentPrincipalOrNull`로 인증된 사용자 정보를 읽습니다.

```kotlin
@GetMapping("/me")
suspend fun me(): String = checkNotNull(currentPrincipalOrNull()).subject
```

보호 라우트는 토큰이 없거나 유효하지 않으면 `401`과 `WWW-Authenticate: Bearer` 챌린지를 반환합니다. 유효한 토큰에 권한이 부족하면 `403`을 반환합니다. 공개 키 서버에서 키를 얻을 수 없으면 `503`을 반환합니다. 메트릭을 활성화한 경우 수집 경로에도 요청 메서드와 접근 정책을 지정하세요.
