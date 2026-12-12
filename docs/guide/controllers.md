---
description: 매핑 어노테이션, 파라미터 바인딩, 타입 변환, 반환값 처리, 쿠키, 폼과 파일 업로드
---

# 컨트롤러

컨트롤러 클래스에 `@RestController`를 붙이고 각 함수에 HTTP 메서드와 경로를 지정하세요. 컨트롤러는 Vaxel로 등록되므로 예제의 `OrderService`처럼 필요한 서비스를 생성자로 받을 수 있습니다.

```kotlin
@RestController
@RequestMapping("/orders")
class OrderController(private val orders: OrderService) {
    @GetMapping
    suspend fun list(@RequestParam page: Int = 1, @RequestParam size: Int = 20): List<Order> = orders.list(page, size)

    @GetMapping("/{id}")
    suspend fun get(@PathVariable id: Long): Order = orders.get(id)

    @PostMapping
    @ResponseStatus(status = StandardHttpStatus.CREATED)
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
| `@RequestMapping(path, methods = [HttpMethod.GET, HttpMethod.POST])` | 지정한 메서드. 클래스에 붙이면 경로 접두사 |

- 경로 변수 `{name}`은 경로의 한 세그먼트에 해당합니다.
- 문자열로 메서드를 지정할 때는 `method = ["GET", "POST"]`를 사용합니다.
- 끝 슬래시와 빈 세그먼트는 무시합니다. `/a/`와 `/a`는 같은 경로입니다.
- 같은 HTTP 메서드와 경로를 두 번 등록하면 애플리케이션이 시작할 때 오류가 발생합니다.
- 등록된 경로가 없으면 404로 응답합니다. 경로는 있지만 요청 메서드를 지원하지 않으면 405로 응답하고 `Allow` 헤더에 허용하는 메서드를 담습니다.

`GET /orders/{id}`와 `POST /orders/{orderId}/items`처럼 경로가 다르면 각 핸들러에서 변수 이름을 따로 정할 수 있습니다. 같은 경로에 메서드를 추가할 때는 변수 이름을 맞추세요. `GET /orders/{id}`가 있으면 `PATCH /orders/{id}`를 등록할 수 있습니다. `PATCH /orders/{orderId}`를 등록하면 앱이 시작되지 않습니다.

## 파라미터

| 선언 | 값 |
|---|---|
| `@PathVariable("id") orderId: Long` | 경로의 `{id}` 값을 Kotlin 파라미터 `orderId`에 바인딩합니다. 두 이름이 같으면 `@PathVariable`만 써도 됩니다. |
| `@RequestParam q: String` | 쿼리 파라미터 `q`. `List<T>`로 선언하면 같은 이름의 값을 모두 받습니다 |
| `@RequestHeader(header = HttpHeader.AUTHORIZATION) token: String` | `Authorization` 헤더 |
| `@RequestHeader("X-Tenant") tenant: String` | 직접 지정한 이름의 헤더 |
| `@RequestBody body: CreateOrder` | Jackson이 JSON을 DTO로 변환합니다. 필드를 검증하려면 `@Valid`를 붙이세요. |
| `@RequestBody body: String` 또는 `ByteArray` | 본문을 각각 텍스트 또는 바이트로 읽습니다. |
| `@CookieValue session: String` | 쿠키 `session`. 이름을 바꾸려면 `@CookieValue("sid")` |
| `@FormField name: String` | 폼 필드. [폼과 파일 업로드](#폼과-파일-업로드) 참고 |
| `@FormField file: FilePart` | 업로드한 파일. `List<FilePart>`로 선언하면 같은 이름의 파일을 모두 받습니다 |
| `form: Form` | 폼 전체 |
| `request: HttpRequest` | 요청 전체 |
| `headers: HttpHeaders` | 요청 헤더 |
| `ctx: RequestContext` | [요청 컨텍스트](./execution-model#요청-컨텍스트) |
| 어노테이션 없는 단순 타입 | 같은 이름의 쿼리 파라미터 |

요청에서 단일 값을 생략하면 Kotlin 기본값을 사용하고, 기본값이 없으면 nullable 파라미터에 `null`을 전달합니다. 필수 값이 없으면 HTTP 400으로 응답합니다. 검증 대상인 파라미터에 `@NotNull`을 붙이면 Kotlin 기본값을 적용하기 전에 검증에 실패합니다. [HTTP 파라미터 검증](./validation#경로-변수와-쿼리-파라미터-검증)

쿼리, 헤더, 폼에서 컬렉션을 받고 기본값을 선언하지 않았다면, 값이 하나도 없을 때 `List<T>`와 `Set<T>`는 빈 컬렉션을 받습니다. nullable 컬렉션은 같은 경우에 `null`을 받습니다.

어노테이션이 없는 복합 타입을 기본 규칙으로 바인딩할 수 없으면 앱이 시작할 때 오류가 발생합니다. 큰 요청 본문은 `Flow`나 `RequestBodyStream`으로 [나눠 읽으세요](./streaming#요청-본문).

### 문자열 변환

경로 변수, 쿼리 파라미터, 헤더, 설정값은 다음 규칙에 따라 문자열에서 선언한 타입으로 변환합니다.

| 타입 | 형식 |
|---|---|
| `String` | 입력 문자열 그대로 |
| `Char` | 문자 하나 |
| 정수 타입과 `BigInteger` | 정수 문자열. 예: `42` |
| `Float`, `Double`, `BigDecimal` | 숫자 문자열. 예: `3.14` |
| `Boolean` | `true/false`, `yes/no`, `on/off`, `1/0` |
| `enum` | 이름, 대소문자 무시 |
| `UUID` | UUID 문자열. 예: `550e8400-e29b-41d4-a716-446655440000` |
| `LocalDate`, `LocalDateTime`, `Instant` 등 `java.time` 타입 | ISO-8601 |
| `kotlin.time.Duration`, `java.time.Duration` | `500ms`, `30s`, `5m`, `1h`, `2d`, `PT30S` |
| `DataSize` | `512KB`, `10MB` |

정수나 열거형의 입력 형식을 엄격하게 검사하려면 `@PathVariable(strict = true)` 또는 `@RequestParam(strict = true)`를 사용하세요. 쿼리 파라미터가 컬렉션이면 각 원소를 검사합니다. 선택적 파라미터를 생략하면 기본값이나 `null`을 사용합니다. `?count=`처럼 빈 값을 보내면 엄격한 변환에 실패합니다.

- `Byte`, `Short`, `Int`, `Long`, `BigInteger`는 선택적 부호 뒤에 ASCII 십진 숫자를 받습니다. `57`, `-57`, `+057`은 모두 유효합니다. 쿼리에서 더하기 기호는 `%2B`로 인코딩하세요. 앞뒤에 공백이 있거나 타입의 범위를 벗어나면 변환에 실패합니다. `%20`을 디코딩한 공백도 검사합니다.
- 열거형은 대소문자와 밑줄까지 선언한 이름과 일치해야 합니다. 상수 이름이 `PLAIN_TEXT`이면 `PLAIN_TEXT`를 허용하고 `plain-text`는 거부합니다.

다른 타입에 `strict = true`를 지정하면 핸들러 등록에 실패합니다. 요청 값을 변환할 수 없으면 `BindingException`이 발생합니다. 기본 응답은 HTTP 400입니다. `@ExceptionHandler`에서 응답을 지정할 수 있습니다.

## 반환값

| 반환 타입 | 응답 |
|---|---|
| `Unit`, `null` | 본문 없음 |
| `String` | `text/plain; charset=utf-8` |
| `ByteArray` | `application/octet-stream` |
| 그 밖의 객체 | JSON |
| `ResponseEntity<T>` | 상태 코드와 헤더를 지정하고, 본문은 위 규칙 |
| `HttpResponse` | 그대로 |
| `Flow<T>` | [스트리밍 응답](./streaming#응답). 각 요소가 준비되는 대로 전송 |

기본 상태 코드는 200입니다. 201로 응답하려면 `@ResponseStatus(status = StandardHttpStatus.CREATED)` 또는 `@ResponseStatus(201)`을 붙이세요. 사용자 정의 상태 코드도 `@ResponseStatus(499)`처럼 100~599 사이의 정수로 지정할 수 있습니다.

204와 304 응답에는 본문이 없습니다. 204 응답에서는 서버가 `Content-Length`를 제거합니다. 304 응답에서는 기본적으로 이 헤더를 생략합니다. 직접 지정할 때는 같은 요청에 200으로 응답했다면 보냈을 본문의 바이트 수를 쓰세요. [RFC 9110 §8.6](https://www.rfc-editor.org/rfc/rfc9110.html#section-8.6)

어노테이션에 `io.vaxcer.web.http` 패키지의 `StandardHttpStatus`, `HttpMethod`, `HttpHeader`를 쓸 수 있습니다. 응답 객체에는 `HttpStatus.CREATED`나 `StandardHttpStatus.CREATED.httpStatus`를 전달하세요.

```kotlin
@PostMapping
suspend fun create(@RequestBody request: CreateOrder): ResponseEntity<Order> {
    val order = orders.create(request)
    return ResponseEntity.created("/orders/${order.id}", order)
}
```

`ResponseEntity`는 `ok(body)`, `created(location, body)`, `noContent()`, `status(status, body)`로 만듭니다. 헤더는 `header(name, value)`로 추가합니다.

## JSON

데이터 클래스를 선언하지 않고 JSON을 읽으려면 객체는 `@RequestBody body: ObjectNode`로, 배열은 `@RequestBody body: ArrayNode`로 받으세요. 두 타입은 `tools.jackson.databind.node` 패키지에 있습니다. 문자열이나 숫자 같은 값도 받으려면 `tools.jackson.databind.JsonNode`를 사용하세요. 노드를 그대로 반환하면 JSON 응답이 됩니다.

기본 JSON 매퍼는 Jackson 3의 `JsonMapper`입니다. Kotlin 모듈이 포함되어 있어 데이터 클래스의 생성자 기본값과 `null`을 허용하는 타입을 처리합니다. 매퍼 설정을 바꾸려면 `JsonMapper` Vaxel을 직접 등록하세요.

```kotlin
@Configuration
class JsonConfig {
    @Vaxel
    fun jsonMapper(): JsonMapper = defaultJsonMapper().rebuild()
        .enable(SerializationFeature.INDENT_OUTPUT)
        .build()
}
```

### PATCH에서 필드 생략과 null 구분하기

`val avatarUrl: String? = null`로 선언하면 필드를 생략한 요청과 명시적으로 `null`을 보낸 요청 모두 값이 `null`입니다. 아래 DTO는 Jackson이 `avatarUrl`의 세터를 호출했는지도 기억합니다. 컨트롤러에서 `@RequestBody patch: AvatarPatch`로 받고 서비스에서 `patch.applyTo(currentAvatarUrl)`을 호출하세요.

```kotlin
import com.fasterxml.jackson.annotation.JsonSetter

class AvatarPatch {
    private var supplied = false
    private var replacement: String? = null

    @JsonSetter("avatarUrl")
    fun readAvatarUrl(value: String?) {
        supplied = true
        replacement = value
    }

    fun applyTo(current: String?): String? = if (supplied) replacement else current
}
```

```kotlin
@PatchMapping("/webhooks/{id}")
suspend fun updateAvatar(@PathVariable id: Long, @RequestBody patch: AvatarPatch) =
    webhooks.updateAvatar(id, patch)
```

| 요청 본문 | 바인딩 결과 | 기존 값이 `"old.png"`일 때 |
|---|---|---|
| `{}` | 세터 호출 생략 | `"old.png"` 유지 |
| `{"avatarUrl":null}` | 세터에 `null` 전달 | `null`로 삭제 |
| `{"avatarUrl":"new.png"}` | 세터에 새 값 전달 | `"new.png"`로 교체 |

## 쿠키

요청 쿠키는 `@CookieValue`나 `request.cookies`로 읽습니다. 같은 이름이 여러 번 오면 첫 값을 사용합니다.

응답에 쿠키를 넣으려면 `HttpResponse.withCookie()`나 `ResponseEntity.cookie()`에 `Cookie`를 전달하세요.

```kotlin
@PostMapping("/login")
suspend fun login(@RequestBody request: LoginRequest): HttpResponse {
    val token = sessions.create(request)
    return HttpResponse.ok("signed in").withCookie(Cookie("session", token, maxAge = 1.hours, secure = true))
}

@PostMapping("/logout")
fun logout(): HttpResponse = HttpResponse.noContent().withCookie(Cookie.expired("session"))
```

`Cookie`의 기본값은 `Path=/`, `HttpOnly`, `SameSite=Lax`입니다. HTTPS를 쓰면 `secure = true`를 지정하세요. `SameSite.NONE`은 `secure = true`일 때만 허용합니다. 쿠키 이름이나 값에 `;`, 공백, 제어 문자처럼 헤더를 깨뜨릴 수 있는 문자가 있으면 `IllegalArgumentException`이 발생합니다.

## 폼과 파일 업로드

`@FormField`는 `application/x-www-form-urlencoded`와 `multipart/form-data` 본문의 필드를 바인딩합니다. 파일은 `FilePart` 타입으로 받습니다.

```kotlin
@PostMapping("/avatars")
suspend fun upload(
    @FormField userId: Long,
    @FormField file: FilePart,
    @FormField caption: String? = null,
): String {
    file.transferTo(avatars.pathFor(userId))
    return "saved ${file.size} bytes"
}
```

- 필드 텍스트는 [문자열 변환](#문자열-변환) 규칙으로 선언한 타입에 맞춥니다.
- 값이 없을 때의 처리는 다른 파라미터와 같습니다. 기본값, `null`, 400 순서로 적용합니다.
- 다른 `Content-Type`이면 415로 응답합니다. 형식이 잘못된 본문은 400, 필드가 1,000개를 넘으면 413으로 응답합니다.
- `FilePart.filename`은 클라이언트가 보낸 파일 이름입니다. 예를 들어 `filename="report;v2.pdf"`는 `report;v2.pdf`로 읽습니다. 파일 경로로 쓰기 전에 검증하세요.

`FilePart`의 내용은 다음 멤버로 읽습니다.

| 멤버 | 동작 |
|---|---|
| `size` | 바이트 단위 크기 |
| `suspend fun bytes()` | 내용 전체를 `ByteArray`로 읽음. 큰 파일에는 다른 멤버를 쓰세요 |
| `inputStream()` | 내용을 읽는 스트림. 임시 파일을 읽으면 블로킹되므로 이벤트 루프 밖에서 읽으세요 |
| `suspend fun transferTo(path)` | 지정한 경로에 저장. 임시 파일이면 복사하지 않고 이동함 |

`@FormField`나 `Form` 파라미터가 있는 메서드는 요청 본문을 스트림으로 읽습니다. `vaxcer.server.multipart.max-file-size`는 파일 하나의 크기를, `max-request-size`는 폼 본문 전체의 크기를 제한합니다. `vaxcer.server.max-streaming-content-length`를 설정했다면 전체 본문에는 그 한도도 적용됩니다.

```toml
[vaxcer.server.multipart]
max-file-size = "100MB"       # Largest file. Default 10MB
max-request-size = "200MB"    # Largest form body. Default 10MB
file-size-threshold = "256KB" # Larger files go to a temporary file
location = "/var/tmp/uploads" # Defaults to java.io.tmpdir
```

- 파일 하나가 `max-file-size`를 넘거나 전체 본문이 `max-request-size`를 넘으면 413으로 응답합니다. 요청의 `Content-Length`가 전체 한도를 넘으면 폼을 읽기 전에 응답합니다. 그 밖에는 본문을 읽으면서 두 한도를 검사합니다.
- 텍스트 필드와 작은 파일은 요청 하나당 모두 합쳐 10MB까지 메모리에 둡니다. 텍스트 필드가 이 값을 넘으면 413으로 응답하고, 파일은 임시 파일로 옮깁니다.
- 임시 파일은 핸들러가 반환하면 삭제됩니다. 파일을 남기려면 핸들러 안에서 `transferTo`를 호출하세요. 응답 스트림에서 임시 파일을 나중에 읽으면 안 됩니다.

람다 라우트에서는 `request.form()`으로 같은 결과를 얻습니다. 한 요청 안에서는 처음 파싱한 결과를 재사용합니다. 람다 라우트는 기본적으로 본문을 버퍼링하므로 `vaxcer.server.max-content-length`도 적용됩니다. 큰 파일을 받으려면 스트리밍을 켜세요. 다음 라우트는 `file` 필드로 받은 파일의 크기를 바이트 단위로 반환합니다.

```kotlin
post("/upload/size", streamingBody = true) { request ->
    val file = request.form().file("file")
        ?: return@post HttpResponse.text("Missing file", HttpStatus.BAD_REQUEST)
    HttpResponse.ok(file.size.toString())
}
```

## 사용자 정의 파라미터

기본 바인딩 규칙을 적용하기 전에 요청 값을 직접 읽으려면 `ArgumentResolver`를 Vaxel로 등록하세요. 앱이 시작할 때 파라미터마다 `binderFor`를 한 번 호출합니다. `null`을 반환하면 다음 리졸버가 해당 파라미터를 검사합니다.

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
