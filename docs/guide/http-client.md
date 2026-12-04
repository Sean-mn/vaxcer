---
description: 선언형 @HttpClient 인터페이스와 WebClient
---

# HTTP 클라이언트

JDK `HttpClient` 위의 논블로킹 클라이언트입니다. 응답은 호출한 코루틴으로 돌아오고, 코루틴이 취소되면 요청도 취소됩니다. 요청 처리 중에 호출하면 현재 요청 ID 를 `X-Request-Id` 로 보냅니다.

## @HttpClient

컨트롤러와 같은 어노테이션으로 인터페이스를 선언하면 스캔 패키지 안의 인터페이스가 빈이 됩니다.

```kotlin
@HttpClient(url = "\${services.user.url}")
interface UserClient {
    @GetMapping("/users/{id}")
    suspend fun find(@PathVariable id: Long): User?               // 404 면 null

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

- 모든 메서드는 `suspend` 여야 합니다. 잘못된 선언은 시작할 때 실패합니다.
- `url` 은 설정 치환(`${...}`)을 씁니다. 빈 이름은 `name` 으로 지정하고, 비우면 인터페이스 이름의 첫 글자를 소문자로 바꿉니다.

| 반환 타입 | 동작 |
|---|---|
| `T` | 2xx 면 JSON 을 `T` 로, 아니면 `WebClientResponseException` |
| `T?` | 404 면 `null` |
| `Unit` | 본문을 버립니다. 2xx 가 아니면 예외 |
| `ClientResponse` | 상태와 상관없이 응답 그대로 |

## WebClient

기본 `WebClient` 빈을 주입받습니다.

```kotlin
@Service
class PaymentGateway(webClient: WebClient) {
    private val client = webClient.withBaseUrl("https://pay.example.com").withHeader("Authorization", "Bearer ...")

    suspend fun charge(request: Charge): Receipt =
        client.post("/charges").body(request).timeout(10.seconds).retrieve()

    suspend fun receipt(id: String): Receipt? =
        client.get("/receipts/{id}", id).retrieveOrNull()           // 404 면 null

    suspend fun status(id: String): HttpStatus =
        client.get("/charges/{id}", id).query("expand", "all").exchange().status
}
```

- URI 의 `{name}` 은 순서대로 인자로 채우고 인코딩합니다.
- `body(value)` 는 JSON, `body(bytes, contentType)`, `textBody(text)`.
- `retrieve<T>()`: 2xx 아니면 `WebClientResponseException(status, headers, body)`.
- `exchange()`: 상태와 상관없이 `ClientResponse`. `body<T>()`, `bodyAsString()`, `requireSuccess()`.
- 연결 실패나 시간 초과는 `WebClientRequestException`.
- `withBaseUrl`, `withHeader` 는 연결 풀을 공유하는 새 클라이언트를 돌려줍니다.

## 설정

```yaml
http:
  client:
    connect-timeout: 5s
    read-timeout: 30s          # 요청별로는 timeout(...)
    propagate-request-id: true
    follow-redirects: true
```

`@HttpClient` 인터페이스와 기본 `WebClient` 가 같은 설정과 연결 풀을 씁니다. 직접 만들려면 `WebClient.create(baseUrl, codec, WebClientOptions(...))`.
