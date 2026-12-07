---
description: WebFilter, HandlerInterceptor, 실행 순서, CORS
---

# 필터, 인터셉터, CORS

| | `WebFilter` | `HandlerInterceptor` |
|---|---|---|
| 적용 대상 | 모든 요청 (404, 람다 라우트 포함) | 컨트롤러 핸들러 |
| 시점 | 라우팅 전 | 라우팅 후, 인자 바인딩 전 |
| 핸들러 정보 | 없음 | `HandlerInfo` (컨트롤러, 함수, 경로, 어노테이션) |

필터와 인터셉터는 각각 Vaxel로 등록할 수 있습니다. 같은 종류가 여러 개라면 `@Order`나 `Ordered`로 실행 순서를 정합니다. 기본값은 0이며 값이 작을수록 먼저 실행됩니다.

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

필터가 `chain.proceed`를 호출하지 않고 응답을 반환하면 이후 필터와 핸들러는 실행되지 않습니다. 필터를 직접 등록하려면 `runVaxcer<App> { filter(MyFilter()) }`를 사용하세요.

## HandlerInterceptor

```kotlin
annotation class RequiresRole(val value: String)

@Component
class RoleInterceptor(private val auth: AuthService) : HandlerInterceptor {
    // Evaluated once per handler at startup. Only matching handlers run this interceptor.
    override fun appliesTo(handler: HandlerInfo) = handler.findAnnotation<RequiresRole>() != null

    override suspend fun intercept(request: HttpRequest, handler: HandlerInfo, chain: HandlerChain): HttpResponse {
        val role = handler.findAnnotation<RequiresRole>()!!.value
        if (!auth.hasRole(request, role)) throw ResponseStatusException(HttpStatus.FORBIDDEN)
        return chain.proceed(request)
    }
}
```

`findAnnotation`은 핸들러 함수에서 어노테이션을 먼저 찾고, 없으면 컨트롤러 클래스에서 찾습니다.

## CORS

다음은 지정한 출처에서 보낸 요청을 허용하는 CORS 설정입니다.

```toml
[vaxcer.server.cors]
enabled = true
allowed-origins = ["https://app.example.com"]
allowed-methods = ["GET", "POST", "PUT", "DELETE"]
allowed-headers = ["*"]
exposed-headers = ["X-Request-Id"]
allow-credentials = true
max-age = "30m"
```

코드에서 설정하려면 `runVaxcer<App> { cors(CorsConfig(allowedOrigins = setOf("https://app.example.com"))) }`를 사용하세요. CORS 필터는 기본 순서의 필터보다 먼저 실행됩니다. 브라우저가 출처와 `Access-Control-Request-Method` 헤더를 담아 `OPTIONS` 요청을 보내면 CORS 필터가 직접 응답합니다.
