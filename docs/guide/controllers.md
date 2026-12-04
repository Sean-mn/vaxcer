---
description: 매핑 어노테이션, 파라미터 바인딩, 타입 변환, 반환값 처리
---

# 컨트롤러

`@RestController` 클래스는 빈으로 등록되고, 매핑 어노테이션이 붙은 함수가 라우트가 됩니다.

```kotlin
@RestController
@RequestMapping("/orders")
class OrderController(private val orders: OrderService) {
    @GetMapping
    suspend fun list(@RequestParam page: Int = 1, @RequestParam size: Int = 20): List<Order> = orders.list(page, size)

    @GetMapping("/{id}")
    suspend fun get(@PathVariable id: Long): Order = orders.get(id)

    @PostMapping
    @ResponseStatus(201)
    suspend fun create(@RequestBody @Valid request: CreateOrder): Order = orders.create(request)

    @DeleteMapping("/{id}")
    @ResponseStatus(204)
    suspend fun delete(@PathVariable id: Long) = orders.delete(id)
}
```

## 매핑

| 어노테이션 | 메서드 |
|---|---|
| `@GetMapping(path)` | GET |
| `@PostMapping(path)` | POST |
| `@PutMapping(path)` | PUT |
| `@PatchMapping(path)` | PATCH |
| `@DeleteMapping(path)` | DELETE |
| `@RequestMapping(path, method = ["GET", "POST"])` | 지정한 메서드. 클래스에 붙이면 경로 접두사 |

- 경로 변수는 `{name}`. 한 세그먼트에 대응합니다.
- 끝 슬래시와 빈 세그먼트는 무시합니다. `/a/` 와 `/a` 는 같은 경로입니다.
- 같은 메서드와 경로가 둘 이상이면 시작할 때 실패합니다.
- 경로는 맞는데 메서드가 없으면 405 와 `Allow` 헤더, 경로가 없으면 404.

## 파라미터

| 선언 | 값 |
|---|---|
| `@PathVariable id: Long` | 경로 변수. 이름을 바꾸려면 `@PathVariable("orderId")` |
| `@RequestParam q: String` | 쿼리 파라미터. `List<T>` 면 같은 이름의 값 전부 |
| `@RequestHeader("X-Tenant") tenant: String` | 요청 헤더 |
| `@RequestBody body: T` | JSON 본문 (Jackson). `@Valid` 를 붙이면 검증 |
| `request: HttpRequest` | 요청 전체 |
| `headers: HttpHeaders` | 요청 헤더 |
| `ctx: RequestContext` | [요청 컨텍스트](./execution-model#요청-컨텍스트) |
| 어노테이션 없는 단순 타입 | 같은 이름의 쿼리 파라미터 |

값이 없을 때는 Kotlin 선언을 따릅니다.

- 기본값이 있으면 기본값
- nullable 이면 `null`
- 둘 다 아니면 400

어노테이션 없는 복합 타입은 시작할 때 실패합니다. 스트리밍 본문(`Flow`, `RequestBodyStream`)은 [스트리밍](./streaming#요청-본문) 문서를 봅니다.

### 문자열 변환

경로 변수, 쿼리 파라미터, 헤더, 설정 값에 같은 변환을 씁니다.

| 타입 | 형식 |
|---|---|
| `String`, `Char`, 숫자, `BigDecimal`, `BigInteger` | |
| `Boolean` | `true/false`, `yes/no`, `on/off`, `1/0` |
| enum | 이름, 대소문자 무시 |
| `UUID` | |
| `LocalDate`, `LocalDateTime`, `Instant` 등 java.time | ISO-8601 |
| `kotlin.time.Duration`, `java.time.Duration` | `500ms`, `30s`, `5m`, `1h`, `2d`, `PT30S` |
| `DataSize` | `512KB`, `10MB` |

변환에 실패하면 400.

## 반환값

| 반환 타입 | 응답 |
|---|---|
| `Unit`, `null` | 본문 없음 |
| `String` | `text/plain; charset=utf-8` |
| `ByteArray` | `application/octet-stream` |
| 그 밖의 객체 | JSON |
| `ResponseEntity<T>` | 상태 코드와 헤더를 지정하고, 본문은 위 규칙 |
| `HttpResponse` | 그대로 |
| `Flow<T>` | 스트리밍. [스트리밍](./streaming#응답) 참고 |

상태 코드 기본값은 200 이고 `@ResponseStatus(201)` 로 바꿉니다. 204, 304 는 본문을 보내지 않습니다.

```kotlin
@PostMapping
suspend fun create(@RequestBody request: CreateOrder): ResponseEntity<Order> {
    val order = orders.create(request)
    return ResponseEntity.created("/orders/${order.id}", order)
}
```

`ResponseEntity` 팩토리: `ok(body)`, `created(location, body)`, `noContent()`, `status(status, body)`. `header(name, value)` 로 헤더를 더합니다.

## JSON

Jackson 3 의 `JsonMapper` 를 씁니다. Kotlin 모듈이 들어 있어 data class, nullable, 기본값을 그대로 다룹니다. 설정을 바꾸려면 `JsonMapper` 빈을 만듭니다. 프레임워크 기본값 대신 쓰입니다.

```kotlin
@Configuration
class JsonConfig {
    @Bean
    fun jsonMapper(): JsonMapper = defaultJsonMapper().rebuild()
        .enable(SerializationFeature.INDENT_OUTPUT)
        .build()
}
```

## 사용자 정의 파라미터

`ArgumentResolver` 빈을 만들면 기본 규칙보다 먼저 적용됩니다. `binderFor` 는 시작할 때 파라미터마다 한 번 호출되고, `null` 을 돌려주면 다음 resolver 로 넘어갑니다.

```kotlin
annotation class CurrentUser

@Component
class CurrentUserResolver(private val auth: AuthService) : ArgumentResolver {
    override fun binderFor(parameter: MethodParameter): ArgumentBinder? {
        if (parameter.annotation<CurrentUser>() == null) return null
        return ArgumentBinder { request -> auth.userOf(request.headers["Authorization"]) }
    }
}

@GetMapping("/me")
suspend fun me(@CurrentUser user: User): User = user
```
