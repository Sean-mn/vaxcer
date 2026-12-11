---
description: Hibernate Validator로 Kotlin 요청 본문, 경로 변수, 쿼리 파라미터, 헤더를 검증하고 HTTP 400 응답에서 필드별 오류 확인하기
---

# 요청 검증

`@RequestBody` 파라미터에 Jakarta Validation의 `@Valid`를 붙이면 vaxcer가 JSON을 Kotlin 객체로 읽은 뒤 필드를 검증합니다. 제약 조건을 위반하면 컨트롤러를 호출하기 전에 HTTP 400으로 응답합니다.

## Hibernate Validator 추가

앱의 `build.gradle.kts`에 다음 의존성을 추가하세요. Hibernate Validator가 Jakarta Validation API를 함께 가져옵니다. `runVaxcer`는 클래스패스에서 Hibernate Validator를 찾으면 서비스와 HTTP 핸들러가 함께 사용하는 `jakarta.validation.Validator`를 등록합니다. Vaxcer 컨테이너는 종료할 때 직접 생성한 기본 팩터리를 닫습니다. [Hibernate Validator 9.2](https://hibernate.org/validator/releases/9.2/)

```kotlin
dependencies {
    implementation("org.hibernate.validator:hibernate-validator:9.2.0.Final")
}
```

## Kotlin 요청 객체 검증

컨트롤러를 앱 클래스와 같은 패키지 또는 하위 패키지에 두세요. Kotlin 데이터 클래스에서는 `@field:`로 필드에 제약 조건을 붙이세요. 중첩 객체의 필드까지 검사하려면 그 객체를 담은 프로퍼티에 `@field:Valid`를 붙이세요.

```kotlin
package com.example

import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RestController
import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank

data class CreateUser(
    @field:NotBlank val name: String,
    @field:Email(message = "Enter a valid email address") val email: String,
    @field:Min(0) val age: Int,
)

@RestController
class UserPreviewController {
    @PostMapping("/users/preview")
    fun preview(@RequestBody @Valid request: CreateUser): CreateUser = request
}
```

앱을 시작한 뒤 잘못된 이메일 주소로 요청을 보내세요.

```sh
curl -i http://localhost:8080/users/preview \
  -H 'Content-Type: application/json' \
  -d '{"name":"Ada","email":"invalid","age":30}'
```

기본 오류 핸들러는 HTTP 400과 함께 각 오류의 필드 경로와 메시지를 반환합니다.

```json
{
  "status": 400,
  "error": "Bad Request",
  "message": "Request validation failed",
  "path": "/users/preview",
  "errors": [{"field": "email", "message": "Enter a valid email address"}]
}
```

JSON 문법이 잘못되면 객체를 읽는 단계에서 HTTP 400을 반환합니다. 이 경우 검증 단계에 도달하지 않아 응답에 `errors` 배열이 없습니다.

## HTTP 파라미터 검증 {#경로-변수와-쿼리-파라미터-검증}

`@PathVariable`, `@RequestParam`, `@RequestHeader`, `@RequestBody` 파라미터에 제약 조건을 직접 붙이세요. 리플렉션과 KSP 모두 요청값을 변환한 뒤 핸들러 호출 전에 검증합니다. 아래 예제에서 오류 응답의 필드 이름은 HTTP 경로에 선언한 `id`입니다.

```kotlin
package com.example

import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.RequestParam
import io.vaxcer.web.annotation.RestController
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Positive

@RestController
class OrderController {
    @GetMapping("/accounts/{id}/orders")
    suspend fun list(
        @PathVariable("id") @Positive(message = "Use a positive ID") accountId: Long,
        @RequestParam @Min(1, message = "Use at least one") limit: Int = 20,
    ): String = "$accountId/$limit"
}
```

`GET /accounts/0/orders`는 HTTP 400을 반환하고 `errors`에 `{"field":"id","message":"Use a positive ID"}`를 넣습니다. 숫자로 변환할 수 없는 ID는 기존 변환 오류를 반환합니다. `GET /accounts/2/orders`는 `2/20`을 반환합니다. 기본 인자를 생략하면 Jakarta에는 null이 전달됩니다. `@Min`은 null을 허용하므로 핸들러를 호출할 때 Kotlin이 기본값을 적용합니다. 예를 들어 `limit`에 `@NotNull`을 추가하면 Kotlin 기본값이 있어도 클라이언트가 값을 보내야 합니다. [KSP](./ksp)를 적용하면 같은 예제를 생성된 핸들러 호출로 실행할 수 있습니다.

헤더에 `@RequestHeader("X-Revision") @Positive revision: Int`를 선언하고 값 `0`을 보내면 오류 필드는 `X-Revision`입니다. 본문에 `@RequestBody @Size(min = 2) text: String`을 선언하고 한 글자를 보내면 필드는 `text`입니다. 이 바인딩은 메서드와 상위 선언의 파라미터에 붙인 제약을 검사합니다. 여러 인자의 관계를 검사하는 메서드 제약은 앱에서 처리하세요.

본문의 DTO 필드만 검증할 때는 `@Valid`를 쓰세요. 인터페이스의 본문 파라미터에 선언한 `@Valid`도 적용됩니다. 사용자 정의 `ArgumentResolver`가 본문을 제공할 때도 그 값을 검증합니다. 같은 본문 인자에 `@Valid`와 직접 제약을 함께 붙이면 Jakarta가 인자와 DTO 필드를 한 번에 검사합니다. 별도로 등록한 `BodyValidator`가 있으면 Jakarta 검사 전에 실행합니다.

## 검증기 선택

Jakarta Expression Language(EL) 구현체가 없어도 기본 검증기는 오류 메시지에 제약 조건의 매개변수를 넣을 수 있습니다. 예를 들어 `@Min(5)`에서 `{value}`는 `5`가 되고 `${validatedValue}`는 그대로 표시됩니다. 메시지에 EL 식을 쓰려면 앱의 런타임 의존성에 Jakarta EL 구현체를 추가하세요. [Hibernate Validator의 메시지 처리](https://docs.hibernate.org/validator/9.2/reference/en-US/html_single/#non-el-message-interpolator)

- 서비스 생성자에 `jakarta.validation.Validator`를 주입하면 기본 HTTP 어댑터와 같은 규칙을 사용합니다. 앱이 `Validator`를 등록하면 해당 인스턴스가 우선합니다. Hibernate Validator를 사용할 때 앱이 `ValidatorFactory`만 등록하면 그 팩터리에서 검증기를 가져옵니다.
- HTTP 파라미터의 Jakarta 검증을 유지하면서 본문에 별도 규칙을 적용하려면 `io.vaxcer.web.validation.BodyValidator`를 Vaxel로 등록하세요. `validate(value)`에서 통과하면 빈 목록을, 실패하면 `FieldError(field, message)` 목록을 반환하세요. 이때도 `@Valid`를 쓰려면 앱에 Jakarta Validation API가 필요합니다.
- JSON 요청 파라미터에 `@Valid`를 붙였는데 본문 검증기가 없으면 라우트 등록 중 오류가 발생해 앱이 시작되지 않습니다.

## NDJSON 스트림 검증

`@RequestBody @Valid events: Flow<Event>`를 쓰면 핸들러가 먼저 실행됩니다. 각 레코드는 핸들러에 전달되기 직전에 검증합니다. 세 번째 레코드가 검증에 실패했을 때는 핸들러가 앞의 두 레코드를 이미 처리했을 수 있습니다. 오류 경로 `[3].name`은 빈 줄을 제외한 세 번째 줄의 `name` 필드를 가리킵니다. [스트리밍 요청 본문](./streaming) · [오류 응답 변경](./errors)
