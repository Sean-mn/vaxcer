---
description: WebFilter, HandlerInterceptor, 실행 순서, CORS
---

# 필터, 인터셉터, CORS

| | `WebFilter` | `HandlerInterceptor` |
|---|---|---|
| 적용 대상 | 모든 요청 (404, 람다 라우트 포함) | 컨트롤러 핸들러 |
| 시점 | 라우팅 전 | 라우팅 후, 인자 바인딩 전 |
| 핸들러 정보 | 없음 | `HandlerInfo` (컨트롤러, 함수, 경로, 어노테이션) |

둘 다 빈으로 만들면 등록됩니다. 여럿이면 `@Order`(작을수록 먼저, 기본 0)나 `Ordered` 구현으로 순서를 정합니다.

## WebFilter

```kotlin
@Component
@Order(10)
class TimingFilter : WebFilter {
    override suspend fun filter(request: HttpRequest, chain: FilterChain): HttpResponse {
        val start = System.nanoTime()
        val response = chain.proceed(request)
        log.info("{} {} {}us", request.method, request.path, (System.nanoTime() - start) / 1000)
        return response
    }
}
```

`chain.proceed` 를 부르지 않고 응답을 돌려주면 요청이 거기서 끝납니다. 빈이 아닌 필터는 `runVaxcer<App> { filter(MyFilter()) }` 로 더합니다.

## HandlerInterceptor

```kotlin
annotation class RequiresRole(val value: String)

@Component
class RoleInterceptor(private val auth: AuthService) : HandlerInterceptor {
    // 시작할 때 핸들러마다 한 번 평가한다. false 인 핸들러에는 비용이 없다
    override fun appliesTo(handler: HandlerInfo) = handler.findAnnotation<RequiresRole>() != null

    override suspend fun intercept(request: HttpRequest, handler: HandlerInfo, chain: HandlerChain): HttpResponse {
        val role = handler.findAnnotation<RequiresRole>()!!.value
        if (!auth.hasRole(request, role)) throw ResponseStatusException(HttpStatus.FORBIDDEN)
        return chain.proceed(request)
    }
}
```

`findAnnotation` 은 함수에서 찾고, 없으면 컨트롤러 클래스에서 찾습니다.

## CORS

설정으로 켭니다.

```yaml
server:
  cors:
    enabled: true
    allowed-origins: [https://app.example.com]
    allowed-methods: [GET, POST, PUT, DELETE]
    allowed-headers: ["*"]
    exposed-headers: [X-Request-Id]
    allow-credentials: true
    max-age: 30m
```

코드로는 `runVaxcer<App> { cors(CorsConfig(allowedOrigins = setOf("https://app.example.com"))) }`. CORS 필터는 다른 필터보다 먼저 실행되고, preflight(`OPTIONS` 와 `Access-Control-Request-Method`)에는 핸들러를 거치지 않고 응답합니다.
