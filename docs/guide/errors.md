---
description: 기본 에러 응답, @ExceptionHandler, @ControllerAdvice, Jakarta Validation
---

# 예외 처리와 검증

## 기본 에러 응답

예외를 별도로 처리하지 않으면 서버는 다음 형식의 JSON 응답을 보냅니다.

```json
{"status":404,"error":"Not Found","message":"User 99 was not found","path":"/users/99"}
```

| 예외 | 상태 |
|---|---|
| `ResponseStatusException(status, reason)` | 지정한 상태. `reason`이 `message`가 됩니다 |
| 바인딩 실패 (변환 실패, 필수 값 없음, 잘못된 JSON) | 400 |
| 검증 실패 | 400, `errors: [{"field":..., "message":...}]` 추가 |
| 경로가 없음 / 경로는 있지만 메서드를 지원하지 않음 | 각각 404 / 405. 405 응답에는 `Allow` 헤더 포함 |
| 그 밖의 예외 | 500, `message` 없음. 서버 로그에 스택 트레이스 |

```kotlin
suspend fun find(id: Long): User =
    repository.findById(id) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "User $id was not found")
```

오류 응답 형식을 바꾸려면 `ErrorHandler` Vaxel을 등록하세요. 이 Vaxel이 기본 `DefaultErrorHandler`를 대체합니다.

## @ExceptionHandler

예외를 응답으로 바꾸는 함수입니다. 컨트롤러 안에 두면 그 컨트롤러에만, `@ControllerAdvice` 클래스에 두면 전체에 적용됩니다.

```kotlin
@ControllerAdvice
class ApiErrors {
    @ExceptionHandler
    @ResponseStatus(status = StandardHttpStatus.CONFLICT)
    fun conflict(e: DuplicateKeyException): Map<String, String> = mapOf("error" to "duplicate", "key" to e.key)

    @ExceptionHandler(IllegalArgumentException::class, IllegalStateException::class)
    fun badRequest(e: RuntimeException, request: HttpRequest): ResponseEntity<Map<String, String?>> =
        ResponseEntity.status(HttpStatus.BAD_REQUEST, mapOf("message" to e.message, "path" to request.path))
}
```

- 처리할 예외 타입을 `@ExceptionHandler(...)`의 인자로 지정합니다. 생략하면 함수의 예외 파라미터 타입을 사용합니다.
- 파라미터로 예외, `HttpRequest`, `HttpHeaders`, `RequestContext`를 받습니다.
- 반환값은 일반 컨트롤러 핸들러와 같은 규칙으로 HTTP 응답으로 변환합니다.
- 컨트롤러 안에서 먼저 핸들러를 찾고, 없으면 `@ControllerAdvice`에서 찾습니다. 일치하는 핸들러가 없으면 `ErrorHandler`가 처리합니다. 같은 범위에서는 발생한 예외와 상속 계층상 가장 가까운 타입이 우선합니다.
- 프레임워크가 내는 4xx(`ResponseStatusException` 계열)는 그 타입을 직접 선언한 핸들러만 받습니다. `fun all(e: Exception)` 핸들러가 404를 500으로 바꾸지 않습니다.
- `@Blocking`을 붙이면 워커 풀에서 실행합니다.

## 검증

`org.hibernate.validator:hibernate-validator`를 추가하면 `@Valid`를 붙인 `@RequestBody`를 Jakarta Validation으로 검증합니다. 검증기를 설정하지 않고 `@Valid`를 사용하면 애플리케이션 시작 시 오류가 발생합니다.

```kotlin
data class CreateUser(
    @field:NotBlank val name: String,
    @field:Email val email: String,
    @field:Min(0) val age: Int,
)

@PostMapping("/users")
suspend fun create(@RequestBody @Valid request: CreateUser): User = users.create(request)
```

Kotlin 프로퍼티를 검증하려면 제약 어노테이션에 `@field:`를 붙이세요. 검증에 실패하면 응답 본문에 필드별 오류가 표시됩니다.

```json
{"status":400,"error":"Bad Request","message":"Request validation failed","path":"/users",
 "errors":[{"field":"email","message":"must be a well-formed email address"}]}
```
