---
description: 클래스패스의 JSON 계약을 제공하거나 라우트에서 OpenAPI 3.1 문서를 생성하고 Swagger UI로 확인하는 방법
---

# OpenAPI 문서

`vaxcer-openapi` 의존성을 추가하고 `enabled = true`를 설정하세요. 문서를 처음 요청하면 등록된 라우트에서 OpenAPI 3.1 문서를 생성합니다. 설명과 예시를 더하려면 컨트롤러에 어노테이션을 붙이세요.

```kotlin
implementation("io.github.vaxcer:vaxcer-openapi:1.4.0-SNAPSHOT")
```

```toml
[vaxcer.openapi]
enabled = true
title = "Orders API"
version = "1.4.0"
servers = ["https://api.example.com"]
ui = true
```

`GET /openapi.json`에서 문서를, `ui = true`이면 `GET /swagger-ui`에서 Swagger UI를 볼 수 있습니다.

## 기존 JSON 계약 제공

`src/main/resources/contracts/orders.json`에 JSON 문서를 넣고 `application.toml`에서 클래스패스 위치를 지정하세요.

```toml
[vaxcer.openapi]
enabled = true
source = "classpath:/contracts/orders.json"
path = "/v3/api-docs"
ui = true
```

`GET /v3/api-docs`는 파일 내용을 그대로 `Content-Type: application/json`으로 반환합니다. Swagger UI도 이 URL을 읽습니다. API 제목, 버전, 서버, 보안 스킴은 JSON 파일에서 수정하세요. 파일에 `"$ref": "orders-path.json"`이 있으면 클라이언트는 `/v3/orders-path.json`을 요청합니다. 참조할 파일도 해당 경로에 배포하세요.

Vaxcer는 시작할 때 파일을 한 번 읽고 JSON 객체 하나가 들어 있는지 확인합니다. 파일이 없거나 JSON 형식이 잘못되면 시작에 실패합니다. 네이티브 이미지에서는 앱의 reachability metadata에 리소스를 포함하세요. `source`를 생략하면 등록된 라우트에서 문서를 생성합니다.

## 문서에 들어가는 내용

| 출처 | 문서 내용 |
|---|---|
| `@PathVariable`, `@RequestParam`, `@RequestHeader`, `@CookieValue`, 어노테이션 없는 단순 타입 | 경로 변수는 항상 필수입니다. 그 밖의 파라미터는 기본값이 없고 `null`을 허용하지 않을 때 필수입니다. |
| `@RequestBody` | 객체는 JSON, 문자열은 텍스트, 바이트 배열은 바이너리로 표시합니다. 객체를 담은 `Flow<T>`는 NDJSON으로 표시합니다. |
| `@FormField` | 파일이 있으면 `multipart/form-data`, 없으면 `application/x-www-form-urlencoded` 스키마 |
| 반환 타입 | 응답 스키마. `ResponseEntity<T>`, `Flow<T>` 등은 `T`를 씁니다. `@ResponseStatus`가 있으면 그 상태 코드를 씁니다. |
| 데이터 클래스 | `components.schemas`. Jackson의 `@JsonProperty`, `@JsonIgnore`, nullable, enum, 제네릭 타입 인자를 반영합니다. |

컨트롤러 함수는 `operationId`가 `컨트롤러.함수`, 태그가 컨트롤러 이름입니다. 람다 라우트는 경로 변수만 문서에 들어갑니다.

## 설명과 예시 추가

컨트롤러에 `io.vaxcer.openapi`의 어노테이션을 붙여 문서를 보완할 수 있습니다. 예제에서는 앱의 `OrderService`가 `get(id)`와 `save(order)`를 제공한다고 가정합니다.

```kotlin
@Schema(description = "An order")
data class Order(
    @param:Schema(description = "Order number", example = "A-1001") val id: String,
    @param:Schema(example = "3") val quantity: Int,
)

data class Problem(val message: String)

@RestController
@RequestMapping("/orders")
class OrderController(private val orders: OrderService) {
    @GetMapping("/{id}")
    @ApiOperation(summary = "Get an order", description = "Returns cancelled orders too.", tags = ["orders"])
    @ApiResponse(status = 404, description = "No such order", type = Problem::class)
    fun get(@PathVariable @Schema(description = "Order number", example = "A-1001") id: String): Order = orders.get(id)

    @Deprecated("Use PUT /orders/{id}")
    @PostMapping("/{id}")
    fun update(@PathVariable id: String, @RequestBody order: Order): Order = orders.save(order.copy(id = id))
}
```

| 어노테이션 | 대상 | 문서 내용 |
|---|---|---|
| `@ApiOperation` | 컨트롤러 함수 | `summary`, `description`. `tags`를 지정하면 기본 태그(컨트롤러 이름)를 대신합니다. |
| `@ApiResponse` | 컨트롤러 함수 | 응답 하나. 상태마다 반복해서 붙입니다. `type`은 JSON 본문 타입이고, 기본값 `Unit::class`는 본문 없는 응답입니다. 함수 자체의 상태 코드를 지정하면 반환 타입으로 만든 응답을 대신합니다. |
| `@Schema` | 클래스, 프로퍼티, 필드, 생성자 파라미터, 핸들러 파라미터 | 클래스에는 `description`이 들어갑니다. 프로퍼티 예시는 `examples`, 경로·쿼리·헤더·쿠키 파라미터 예시는 `example`에 들어갑니다. |
| `@Deprecated` | 컨트롤러 함수 | `deprecated: true` |

`example`은 문자열로 적습니다. 스키마 타입이 정수, 숫자, 불리언이면 그 타입으로 바꾸고, 바꿀 수 없으면 문자열로 둡니다. 주 생성자에 선언한 프로퍼티에는 `@param:Schema`, `@property:Schema`, `@field:Schema` 중 하나를 쓰세요.

## 보안 스킴

[보안 모듈](./security)을 켜면(`vaxcer.security.enabled = true`) 라우트에서 생성한 문서에 JWT bearer 스킴이 들어갑니다.

- `components.securitySchemes.bearerAuth`에 `type: http`, `scheme: bearer` 스킴을 선언하고, 문서 전체에 이 스킴을 요구합니다.
- `vaxcer.security.routes`에서 `PUBLIC` 정책인 라우트는 `security: []`로 표시해 인증 없이 호출할 수 있음을 나타냅니다.
- 그 밖의 라우트에는 401, 403 응답을 표시합니다.

앞단 게이트웨이가 인증하는 경우처럼 직접 정하려면 `bearer-auth`를 지정하세요. 보안 모듈을 끈 상태에서는 `PUBLIC` 정책을 읽지 않으므로 모든 operation이 스킴을 요구합니다.

```toml
[vaxcer.openapi]
bearer-auth = true    # false leaves the scheme out even with the security module enabled
```

## 제한 사항

- 라우트에서 문서를 생성할 때는 첫 요청에서 리플렉션을 한 번 사용합니다. 네이티브 이미지에서는 모듈이 설정 클래스와 어노테이션의 리플렉션 메타데이터를 제공하고, [KSP](./ksp)가 컨트롤러와 파라미터, 반환 타입의 메타데이터를 생성합니다. KSP 없이 빌드하면 컨트롤러 타입을 직접 등록해야 합니다.
- 파라미터가 있는 컨트롤러 함수에는 기본 응답과 함께 400 응답을 표시합니다. 오류 응답의 본문 스키마는 `@ApiResponse`로 지정합니다.
- Swagger UI는 jsDelivr CDN에서 스크립트를 받습니다. CDN에 접근할 수 없으면 `vaxcer.openapi.path`에 설정한 경로에서 JSON 문서를 직접 확인하세요.
- 보안 모듈을 켜면 두 경로에도 접근 정책을 지정하세요. 운영 환경에서는 문서를 공개할지 먼저 정하세요.
