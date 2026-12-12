---
description: 클래스패스의 JSON 계약을 제공하거나 라우트에서 OpenAPI 3.1 또는 3.2 문서를 생성하고 Swagger UI로 확인하는 방법
---

# OpenAPI 문서

`vaxcer-openapi` 의존성을 추가하고 `enabled = true`를 설정하세요. Vaxcer는 시작할 때 등록된 라우트에서 문서를 한 번 생성합니다. 이후 요청에는 캐시한 문서를 반환합니다.

```kotlin
implementation("io.github.vaxcer:vaxcer-openapi:1.4.0-SNAPSHOT")
```

`application.toml`의 `spec-version`에는 `"3.1.0"`(기본값), `"3.2.0"`, `"3.2.1"` 중 하나를 지정하세요. 3.2.0과 3.2.1에서 사용할 수 있는 기능은 같습니다. `version`에는 앱의 API 버전을 지정하세요.

```toml
[vaxcer.openapi]
enabled = true
spec-version = "3.2.1"
title = "Orders API"
version = "1.4.0"
servers = ["https://api.example.com"]
exclude-paths = ["/health", "/health/live", "/health/ready", "/metrics"]
ui = true
```

이 설정으로 `GET /openapi.json`을 요청하면 `openapi`는 `"3.2.1"`, `info.version`은 `"1.4.0"`입니다. Swagger UI는 `GET /swagger-ui`에서 볼 수 있습니다.

`exclude-paths`에는 등록한 경로 패턴을 그대로 적으세요. `/health`와 `/health/live`는 각각 지정해야 합니다. 일치하는 경로의 모든 HTTP 메서드가 생성 문서와 Swagger UI에서 빠집니다. 해당 라우트는 계속 요청을 처리합니다. 문서 경로와 활성화한 UI 경로는 자동으로 제외됩니다.

3.1.0에서 3.2 전용 항목을 제외하면 Vaxcer는 서버가 요청을 받기 전에 해당 위치를 모아 `WARN` 로그를 한 번 남깁니다. 예를 들어 등록한 `QUERY` 라우트는 계속 요청을 처리하지만 3.1.0 문서에는 표시되지 않습니다. 이 라우트를 문서에 표시하려면 `spec-version`을 `"3.2.0"` 또는 `"3.2.1"`로 설정하세요.

## 기존 JSON 계약 제공

`src/main/resources/contracts/orders.json`에 JSON 문서를 넣고 `application.toml`에서 클래스패스 위치를 지정하세요.

```toml
[vaxcer.openapi]
enabled = true
source = "classpath:/contracts/orders.json"
path = "/v3/api-docs"
ui = true
```

`GET /v3/api-docs`는 파일 내용을 그대로 `Content-Type: application/json`으로 반환합니다. Swagger UI도 이 URL을 읽습니다. `source`를 지정하면 `spec-version`, `exclude-paths`, 문서 편집 코드, 버전별 필터링을 적용하지 않습니다. 공개할 경로와 API 제목, 버전, 서버, 보안 스킴은 JSON 파일에서 수정하세요.

상대 참조는 클라이언트가 해석합니다. 예를 들어 3.2 문서의 `paths`에서 `"$ref": "orders-path.json"`을 쓰고 문서에 `$self`가 없으면 참조 경로는 `/v3/orders-path.json`입니다. `$self`가 있으면 그 URI를 기준으로 경로를 해석합니다. 참조할 파일을 클라이언트가 읽을 위치에 배포하세요. [OpenAPI의 기준 URI 규칙](https://spec.openapis.org/oas/v3.2.1.html#establishing-the-base-uri)

Vaxcer는 시작할 때 파일을 한 번 읽고 JSON 객체 하나가 들어 있는지 확인합니다. 파일이 없거나 JSON 형식이 잘못되면 시작에 실패합니다. 네이티브 이미지에서는 앱의 reachability metadata에 리소스를 포함하세요. `source`를 생략하면 등록된 라우트에서 문서를 생성합니다.

## 문서에 들어가는 내용

| 출처 | 문서 내용 |
|---|---|
| `@PathVariable`, `@RequestParam`, `@RequestHeader`, `@CookieValue`, 어노테이션 없는 단순 타입 | 경로 변수는 항상 필수입니다. 그 밖의 파라미터는 기본값이 없고 `null`을 허용하지 않을 때 필수입니다. |
| `@RequestBody` | 객체는 JSON, 문자열은 텍스트, 바이트 배열은 바이너리로 표시합니다. 객체를 담은 `Flow<T>`는 NDJSON으로 표시합니다. |
| `@FormField` | 파일이 있으면 `multipart/form-data`, 없으면 `application/x-www-form-urlencoded` 스키마 |
| 반환 타입 | 응답 스키마. `ResponseEntity<T>`, `Flow<T>` 등은 `T`를 씁니다. `@ResponseStatus`가 있으면 그 상태 코드를 씁니다. |
| 데이터 클래스 | `components.schemas`. Jackson의 `@JsonProperty`, `@JsonIgnore`, nullable, enum, 제네릭 타입 인자를 반영합니다. |

Jackson의 `ObjectNode`는 임의의 키를 가진 JSON 객체로, `ArrayNode`는 배열로 표시합니다. 스칼라 노드는 Jackson이 쓰는 JSON 형식을 따릅니다. 예를 들어 `BinaryNode`는 Base64 문자열입니다. `JsonNode`는 객체, 배열, 스칼라를 모두 허용합니다.

DTO가 `@JsonSetter`를 붙인 메서드나 필드로 값을 받으면 스키마에 Jackson의 입력 이름이 들어갑니다. 입력으로만 쓰는 필드에는 `writeOnly: true`가 붙습니다. 예를 들어 컨트롤러 가이드의 `AvatarPatch`에서 `avatarUrl`은 생략할 수 있고 명시적인 `null`도 받습니다. [PATCH 요청 예제](./controllers#patch에서-필드-생략과-null-구분하기)

생성기는 DTO 프로퍼티와 핸들러 파라미터에 붙인 Jakarta Validation 기본 그룹의 제약을 읽습니다. 숫자 범위와 부호, 문자열·배열·맵의 `@Size`, 플래그가 없고 Java와 JSON Schema에서 같은 의미로 쓰이는 단순 `@Pattern`을 반영합니다. Jackson이 프로퍼티에 타입 이름을 넣는 sealed 타입에서는 하위 타입 이름을 확인할 수 있을 때 `oneOf`와 `discriminator`를 생성합니다. 다른 검증 그룹이나 직렬화 규칙, 스키마 키워드는 Kotlin으로 문서에 추가하세요.

두 3.2 버전 모두 `itemSchema`로 NDJSON 요청·응답의 각 항목과 SSE 응답의 각 이벤트 형식을 나타냅니다. `HttpMethod.QUERY`로 등록한 라우트는 `query`에, `CONNECT` 라우트는 `additionalOperations.CONNECT`에 들어갑니다.

일반 `Flow<T>` 응답에는 기본 형식과 `Accept` 헤더로 선택할 수 있는 SSE·NDJSON 형식이 들어갑니다. `Flow<ServerSentEvent<T>>`는 SSE 응답만 제공합니다.

컨트롤러 함수는 `operationId`가 `컨트롤러.함수`, 태그가 컨트롤러 이름입니다. 람다 라우트는 경로 변수만 자동으로 문서화합니다.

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
    @ApiResponse(
        status = 404,
        description = "No such order",
        headers = [ApiHeader(name = "X-Request-ID", description = "Request identifier")],
        content = [ApiContent(
            mediaType = "application/problem+json",
            type = Problem::class,
            examples = [ApiExample(name = "missing", value = """{"message":"Order not found"}""")],
        )],
    )
    fun get(@PathVariable @Schema(description = "Order number", example = "A-1001") id: String): Order = orders.get(id)

    @Deprecated("Use PUT /orders/{id}")
    @PostMapping("/{id}")
    fun update(@PathVariable id: String, @RequestBody order: Order): Order = orders.save(order.copy(id = id))
}
```

| 어노테이션 | 대상 | 문서 내용 |
|---|---|---|
| `@ApiOperation` | 컨트롤러 함수 | `summary`와 `description`으로 작업을 설명합니다. `tags`는 기본 태그인 컨트롤러 이름을 대체합니다. `requestBodyRef`로 JSON 요청 본문의 스키마 참조를 지정합니다. |
| `@ApiResponse` | 컨트롤러 함수 | 상태 코드별 응답을 지정합니다. `type` 또는 `ref`로 JSON 본문 스키마를 지정합니다. `content`로 미디어 타입과 이름 붙인 예시를, `headers`로 응답 헤더를 지정합니다. 같은 상태 코드의 자동 응답은 통째로 교체합니다. `type`, `ref`, `content`를 모두 생략하면 본문 없는 응답이 됩니다. |
| `@Schema` | 클래스, 프로퍼티, 필드, 생성자 파라미터, 핸들러 파라미터 | 클래스에는 `description`이 들어갑니다. 프로퍼티 예시는 `examples`, 경로·쿼리·헤더·쿠키 파라미터 예시는 `example`에 들어갑니다. |
| `@Deprecated` | 컨트롤러 함수 | `deprecated: true` |

`example`은 문자열로 적습니다. 스키마 타입이 정수, 숫자, 불리언이면 그 타입으로 바꾸고, 바꿀 수 없으면 문자열로 둡니다. 주 생성자에 선언한 프로퍼티에는 `@param:Schema`, `@property:Schema`, `@field:Schema` 중 하나를 쓰세요.

요청 본문 전체에 설명을 붙이려면 `@RequestBody` 파라미터에 `@Schema(description = "...")`를 쓰세요. 응답 예시의 `ApiExample.value`에는 JSON 값 하나를 적습니다. 예를 들어 JSON 문자열은 Kotlin에서 `value = "\"missing\""`으로 적습니다. 예시를 JSON으로 읽을 수 없으면 앱이 시작되지 않습니다. `application/json`에 `ApiContent`를 지정하면 그 항목이 `@ApiResponse`의 `type`이나 `ref`보다 우선합니다.

예제의 `@ApiResponse`는 404 응답의 형식을 문서에 기록합니다. 주문을 찾지 못했을 때 실제로 `application/problem+json`과 예제의 본문을 반환하도록 앱의 오류 핸들러를 설정하세요. [예외 처리](./errors)

### 요청과 응답에서 스키마 재사용

다음 예제는 `AccountSettings` 스키마를 등록하고 `PUT /settings`의 요청 본문과 200 응답에서 참조합니다. 앱의 `SettingsService.update`는 Jackson의 `ObjectNode`를 받아 `ObjectNode`를 반환합니다.

```kotlin
import tools.jackson.databind.node.ObjectNode

private const val SETTINGS_SCHEMA = "#/components/schemas/AccountSettings"

@Service
class SettingsDocumentation : OpenApiDocumentCustomizer {
    override fun customize(document: OpenApiDocument) {
        document.schema("AccountSettings", mapOf(
            "type" to "object",
            "properties" to mapOf("theme" to mapOf("type" to "string")),
        ))
    }
}

@RestController
class SettingsController(private val settingsService: SettingsService) {
    @PutMapping("/settings")
    @ApiOperation(requestBodyRef = SETTINGS_SCHEMA)
    @ApiResponse(status = 200, ref = SETTINGS_SCHEMA)
    fun update(@RequestBody settings: ObjectNode): ObjectNode = settingsService.update(settings)
}
```

`GET /openapi.json`의 응답에서 `components.schemas.AccountSettings`를 확인하세요. `PUT /settings`의 요청 본문과 200 응답에는 모두 `"$ref": "#/components/schemas/AccountSettings"`가 들어갑니다. `theme` 값의 타입을 검사하려면 앱에 검증 코드를 추가하세요.

`requestBodyRef`를 쓰려면 핸들러에 JSON `@RequestBody`가 있어야 합니다. 본문이 없거나 일반 텍스트, 바이너리 데이터 또는 `Flow<T>` 스트림을 받으면 앱 시작 중에 문서 생성이 실패합니다.

다른 응답 미디어 타입에는 `ApiContent(mediaType = "application/problem+json", ref = "#/components/schemas/Problem")`처럼 참조를 지정하세요. 같은 응답 스키마에 `type`과 `ref`를 함께 지정하면 `ref`가 우선합니다.

같은 JSON 이름의 세터와 게터가 서로 다른 타입을 쓰면 공유 스키마는 두 형식을 `anyOf`로 표시합니다. 입력과 출력 각각에 정확한 타입이 필요하거나 사용자 정의 Jackson 매퍼로 형식을 바꿨다면 요청과 응답에 해당 스키마 참조를 지정하세요.

## Kotlin으로 생성 문서 편집

`OpenApiDocumentCustomizer` 구현체를 Vaxel로 등록하세요. 이 예제는 Vaxcer KSP가 처리하는 패키지에서 `@Service`를 사용합니다. 여러 구현체가 같은 필드를 편집하면 `@Order`로 순서를 지정하세요. 값이 작은 구현체부터 실행합니다.

```kotlin
import io.vaxcer.core.Order as CustomizerOrder
import io.vaxcer.core.Service
import io.vaxcer.openapi.OpenApiDocument
import io.vaxcer.openapi.OpenApiDocumentCustomizer

@Service
@CustomizerOrder(10)
class OrdersDocumentation : OpenApiDocumentCustomizer {
    override fun customize(document: OpenApiDocument) {
        document.merge("info", fields = mapOf("contact" to mapOf("name" to "Orders team")))
        document.operation("/orders/{id}", "GET", mapOf("operationId" to "getOrder"))
        document.schema("Order", mapOf("additionalProperties" to false))
        if (document.specVersion != "3.1.0") {
            document.append("tags", value = mapOf("name" to "store"))
            document.append("tags", value = mapOf("name" to "orders", "parent" to "store"))
        }
    }
}
```

`document["paths", "/orders/{id}", "get"]`으로 해당 값의 복사본을 읽을 수 있습니다. 경로의 각 문자열은 객체의 키 또는 배열의 인덱스입니다. 예를 들어 `responses` 아래의 `"200"`은 상태 코드이고, `parameters` 아래의 `"0"`은 첫 번째 파라미터입니다. `operation`에는 예제의 `"GET"`처럼 HTTP 메서드 이름을 대소문자까지 맞춰 전달하세요. `merge`는 중첩된 맵을 병합하고 목록, 단일 값, `null`은 새 값으로 교체합니다. `webhooks`, 콜백, 보안 스킴도 같은 방식으로 추가할 수 있습니다. 배열에 항목 하나를 추가하려면 `append`, 값을 교체하려면 `replace`, 삭제하려면 `remove`를 쓰세요.

문서 전체를 Kotlin으로 작성하려면 `replace(value = mapOf(...))`를 사용하세요. 루트의 `openapi` 필드를 생략하면 Vaxcer가 `spec-version` 값을 넣습니다. 직접 지정한 값이 `spec-version`과 다르면 앱이 시작되지 않습니다.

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

- 3.1과 3.2에서 같은 계약을 쓸 때 외부 참조가 3.2의 `$self`를 기준으로 한다면 절대 URI를 쓰거나 커스터마이저에서 버전별로 URI를 지정하세요. 3.1 문서를 준비할 때 같은 문서의 미디어 타입 참조는 해당 위치에 펼칠 수 있습니다. 외부 미디어 타입을 참조하면 미디어 타입 이름만 남습니다.
- 라우트에서 문서를 생성할 때 리플렉션을 사용합니다. 네이티브 이미지에서는 모듈이 설정 클래스와 어노테이션의 리플렉션 메타데이터를 제공하고, [KSP](./ksp)가 컨트롤러와 파라미터, 반환 타입의 메타데이터를 생성합니다. KSP 없이 빌드하면 컨트롤러 타입을 직접 등록해야 합니다.
- 파라미터가 있는 컨트롤러 함수에는 기본 응답과 함께 400 응답을 표시합니다. 오류 응답의 본문 스키마는 `@ApiResponse`로 지정합니다.
- Swagger UI는 jsDelivr CDN에서 스크립트를 받습니다. CDN에 접근할 수 없으면 `vaxcer.openapi.path`에 설정한 경로에서 JSON 문서를 직접 확인하세요.
- 보안 모듈을 켜면 두 경로에도 접근 정책을 지정하세요. 운영 환경에서는 문서를 공개할지 먼저 정하세요.
