---
description: 기본 에러 응답, @ExceptionHandler, @ControllerAdvice, Bean Validation
---

# 예외 처리와 검증

## 기본 에러 응답

처리되지 않은 예외는 JSON 으로 응답합니다.

```json
{"status":404,"error":"Not Found","message":"user 99 가 없습니다","path":"/users/99"}
```

| 예외 | 상태 |
|---|---|
| `ResponseStatusException(status, reason)` | 지정한 상태. `reason` 이 `message` 가 됩니다 |
| 바인딩 실패 (변환 실패, 필수 값 없음, 잘못된 JSON) | 400 |
| 검증 실패 | 400, `errors: [{"field":..., "message":...}]` 추가 |
| 라우트 없음 / 메서드 없음 | 404 / 405 (`Allow` 헤더 포함) |
| 그 밖의 예외 | 500, `message` 없음. 서버 로그에 스택트레이스 |

```kotlin
suspend fun find(id: Long): User =
    repository.findById(id) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "user $id 가 없습니다")
```

형식을 바꾸려면 `ErrorHandler` 빈을 만듭니다. 기본 `DefaultErrorHandler` 대신 쓰입니다.

## @ExceptionHandler

예외를 응답으로 바꾸는 함수입니다. 컨트롤러 안에 두면 그 컨트롤러에만, `@ControllerAdvice` 클래스에 두면 전체에 적용됩니다.

```kotlin
@ControllerAdvice
class ApiErrors {
    @ExceptionHandler
    @ResponseStatus(409)
    fun conflict(e: DuplicateKeyException): Map<String, String> = mapOf("error" to "duplicate", "key" to e.key)

    @ExceptionHandler(IllegalArgumentException::class, IllegalStateException::class)
    fun badRequest(e: RuntimeException, request: HttpRequest): ResponseEntity<Map<String, String?>> =
        ResponseEntity.status(HttpStatus.BAD_REQUEST, mapOf("message" to e.message, "path" to request.path))
}
```

- 처리할 타입은 `@ExceptionHandler(...)` 인자로 주거나, 비우면 예외 파라미터 타입을 씁니다.
- 파라미터로 예외, `HttpRequest`, `HttpHeaders`, `RequestContext` 를 받습니다.
- 반환값은 일반 핸들러와 같은 규칙으로 응답이 됩니다.
- 고르는 순서: 컨트롤러 안의 핸들러, `@ControllerAdvice`, `ErrorHandler`. 같은 범위에서는 클래스 계층상 가장 가까운 타입.
- 프레임워크가 내는 4xx(`ResponseStatusException` 계열)는 그 타입을 직접 선언한 핸들러만 받습니다. `fun all(e: Exception)` 핸들러가 404 를 500 으로 바꾸지 않습니다.
- `@Blocking` 을 붙이면 워커 풀에서 실행합니다.

## 검증

`org.hibernate.validator:hibernate-validator` 를 추가하면 `@Valid` 가 붙은 `@RequestBody` 를 Jakarta Bean Validation 으로 검증합니다. 의존성이 없는데 `@Valid` 를 쓰면 시작할 때 실패합니다.

```kotlin
data class CreateUser(
    @field:NotBlank val name: String,
    @field:Email val email: String,
    @field:Min(0) val age: Int,
)

@PostMapping("/users")
suspend fun create(@RequestBody @Valid request: CreateUser): User = users.create(request)
```

Kotlin 프로퍼티에는 `@field:` 를 붙입니다. 실패 응답:

```json
{"status":400,"error":"Bad Request","message":"요청 값 검증에 실패했습니다","path":"/users",
 "errors":[{"field":"email","message":"올바른 형식의 이메일 주소여야 합니다"}]}
```
