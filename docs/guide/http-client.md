---
description: 선언형 @HttpClient 인터페이스와 WebClient
---

# HTTP 클라이언트

외부 HTTP API의 경로를 인터페이스에 선언하려면 `@HttpClient`를 쓰세요. 코드에서 요청을 조립하려면 `WebClient`를 주입받으세요.

두 방식 모두 JDK의 논블로킹 `HttpClient`를 사용합니다. 응답이 오면 요청을 보낸 코루틴이 재개되고, 코루틴을 취소하면 HTTP 요청도 취소됩니다. 기본 설정에서는 서버가 다른 서비스를 호출할 때 처리 중인 요청의 ID를 `X-Request-Id` 헤더에 담습니다.

## @HttpClient

스캔 대상 패키지에 인터페이스를 선언하고 `@HttpClient`를 붙이세요. 각 메서드에는 컨트롤러와 같은 매핑 어노테이션을 사용합니다. 다른 Vaxel의 생성자에서 이 인터페이스를 받을 수 있습니다.

```kotlin
@HttpClient(url = "\${services.user.url}")
interface UserClient {
    @GetMapping("/users/{id}")
    suspend fun find(@PathVariable id: Long): User?               // Returns null for a 404 response.

    @GetMapping("/users")
    suspend fun search(@RequestParam q: String, @RequestHeader("X-Tenant") tenant: String): List<User>

    @PostMapping("/users")
    suspend fun create(@RequestBody request: CreateUser): User

    @DeleteMapping("/users/{id}")
    suspend fun delete(@PathVariable id: Long)
}

@Service
class SignupService(private val users: UserClient)
```

- 인터페이스의 요청 메서드는 모두 `suspend`로 선언하세요. 선언이 잘못되면 애플리케이션 시작 시 오류가 발생합니다.
- 함수마다 매핑 어노테이션을 하나만 붙이세요. `@RequestMapping`에는 `methods = [HttpMethod.GET]`처럼 HTTP 메서드 하나를 지정하세요.
- 헤더 이름은 `@RequestHeader(header = HttpHeader.AUTHORIZATION)`처럼 enum으로도 지정할 수 있습니다.
- `url`에는 설정값을 참조하는 `${...}` 표현식을 쓸 수 있습니다. Vaxel 이름은 `name`으로 지정합니다. 생략하면 인터페이스 이름의 첫 글자를 소문자로 바꾼 이름을 사용합니다.

| 반환 타입 | 동작 |
|---|---|
| `T` | 2xx 응답이면 본문을 `T`로 읽습니다. 객체는 JSON으로 역직렬화하며, 2xx 이외의 상태 코드에서는 `WebClientResponseException`이 발생합니다 |
| `T?` | 404면 `null` |
| `Unit` | 본문을 버립니다. 2xx가 아니면 예외 |
| `ClientResponse` | 상태와 상관없이 응답 그대로 |

## WebClient

`WebClient`를 생성자로 받아 서비스의 기본 URL과 헤더를 지정하세요. 예제의 `charge`는 결제 결과를 본문에서 읽고, `status`는 응답 상태 코드만 읽습니다.

```kotlin
@Service
class PaymentGateway(webClient: WebClient) {
    private val client = webClient.withBaseUrl("https://pay.example.com").withHeader("Authorization", "Bearer ...")

    suspend fun charge(request: Charge): Receipt =
        client.post("/charges").body(request).timeout(10.seconds).retrieve()

    suspend fun receipt(id: String): Receipt? =
        client.get("/receipts/{id}", id).retrieveOrNull()           // Returns null for a 404 response.

    suspend fun status(id: String): HttpStatus =
        client.get("/charges/{id}", id).query("expand", "all").exchange().status
}
```

- URI의 `{name}`에는 인자를 전달한 순서대로 인코딩해 넣습니다.
- JSON 본문은 `body(value)`, 바이트 본문은 `body(bytes, contentType)`, 텍스트 본문은 `textBody(text)`로 지정합니다.
- `retrieve<T>()`는 성공 응답의 본문을 읽습니다. 상태 코드가 2xx 범위를 벗어나면 `WebClientResponseException(status, headers, body)` 예외를 던집니다.
- `exchange()`는 상태 코드와 관계없이 `ClientResponse`를 반환합니다. 본문은 `body<T>()`나 `bodyAsString()`으로 읽고, 성공 여부는 `requireSuccess()`로 검사합니다.
- 연결에 실패하거나 제한 시간을 초과하면 `WebClientRequestException`이 발생합니다.
- `withBaseUrl`, `withHeader`는 연결 풀을 공유하는 새 클라이언트를 돌려줍니다.

## 인터셉터

모든 호출에 헤더를 붙이거나 호출 시간을 재려면 `ClientInterceptor`를 Vaxel로 등록하세요. 기본 `WebClient`와 이를 쓰는 `@HttpClient` 프록시에 적용됩니다. 여러 개면 `@Order` 순서대로 실행하며, 먼저 실행하는 인터셉터가 바깥쪽에서 감쌉니다.

```kotlin
@Service
class ApiKeyInterceptor(@Value("\${payments.api-key}") private val apiKey: String) : ClientInterceptor {
    override suspend fun intercept(request: ClientRequest, next: ClientExchange): ClientResponse {
        if (request.url.host == "pay.example.com") request.header("X-Api-Key", apiKey)
        return next.proceed(request)
    }
}
```

`withBaseUrl`, `withHeader`로 만든 클라이언트도 같은 인터셉터를 사용합니다. [분산 추적](./tracing) 모듈은 이 방식으로 `traceparent` 헤더를 붙입니다.

## 설정

```toml
[vaxcer.http.client]
connect-timeout = "5s"
read-timeout = "30s"          # Override per request with timeout(...).
propagate-request-id = true
follow-redirects = true
```

`@HttpClient` 인터페이스와 기본 `WebClient`는 설정과 연결 풀을 공유합니다. 별도의 클라이언트가 필요하면 `WebClient.create(baseUrl, codec, WebClientOptions(...))`로 생성하세요.

`read-timeout`은 요청을 보낼 때부터 적용됩니다. JDK 버전에 따라 제한 시간을 재는 구간이 다릅니다.

| JDK | 제한 시간을 재는 마지막 시점 |
|---|---|
| 25 | 응답 헤더를 받은 시점 |
| 26 이상 | 응답 본문을 모두 받은 시점 |

[JDK의 HTTP 요청 시간 제한](https://docs.oracle.com/en/java/javase/26/docs/api/java.net.http/java/net/http/HttpRequest.Builder.html#timeout(java.time.Duration))
