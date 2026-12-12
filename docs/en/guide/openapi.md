---
description: Serve a classpath JSON contract or generate an OpenAPI 3.1 or 3.2 document from routes and view it in Swagger UI
---

# OpenAPI documents

Add the `vaxcer-openapi` dependency and set `enabled = true`. At startup, the module generates the document from the registered routes and caches it for subsequent requests.

```kotlin
implementation("io.github.vaxcer:vaxcer-openapi:1.4.0-SNAPSHOT")
```

Set `spec-version` in `application.toml` to `"3.1.0"` (the default), `"3.2.0"`, or `"3.2.1"`. Both 3.2 versions support the same features. Use `version` for your application's API version.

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

With these settings, `GET /openapi.json` returns `"3.2.1"` in `openapi` and `"1.4.0"` in `info.version`. Swagger UI is at `GET /swagger-ui`.

List each registered path pattern exactly as written in `exclude-paths`. Specify `/health` and `/health/live` separately. A match removes all HTTP methods for that path from the generated document and Swagger UI. The route still serves requests. Vaxcer automatically excludes the document path and the enabled UI path.

When Vaxcer omits 3.2-only entries from a 3.1.0 document, it logs their locations in one `WARN` before the server starts listening. For example, a registered `QUERY` route still handles requests when the 3.1.0 document omits its operation. Set `spec-version` to `"3.2.0"` or `"3.2.1"` to include it.

## Serve an existing JSON contract

Put the JSON document in `src/main/resources/contracts/orders.json` and set its classpath location in `application.toml`.

```toml
[vaxcer.openapi]
enabled = true
source = "classpath:/contracts/orders.json"
path = "/v3/api-docs"
ui = true
```

`GET /v3/api-docs` returns the file unchanged with `Content-Type: application/json`. Swagger UI loads the same URL. Setting `source` bypasses `spec-version`, `exclude-paths`, document customizers, and version filtering. Edit the JSON file to change the published paths, API title, version, servers, or security schemes.

Clients resolve relative references. For example, if a 3.2 document has no `$self`, a `"$ref": "orders-path.json"` under `paths` resolves to `/v3/orders-path.json`. If the document sets `$self`, clients use that URI as the base. Serve the referenced file where clients will look for it. [OpenAPI base URI rules](https://spec.openapis.org/oas/v3.2.1.html#establishing-the-base-uri)

Vaxcer reads the file once during startup and checks that it contains a single JSON object. A missing file or invalid JSON stops startup. For a native image, include the resource in the application's reachability metadata. Omit `source` to generate the document from the registered routes.

## What the document contains

| Source | Document content |
|---|---|
| `@PathVariable`, `@RequestParam`, `@RequestHeader`, `@CookieValue`, and unannotated scalar parameters | Path parameters are always required. Other parameters are required if they have no default and their type is non-nullable. |
| `@RequestBody` | Objects use JSON, strings use plain text, and byte arrays use binary. A `Flow<T>` of objects uses NDJSON. |
| `@FormField` | A `multipart/form-data` schema if a field is a file, otherwise `application/x-www-form-urlencoded` |
| Return type | Response schema. For `ResponseEntity<T>`, `Flow<T>`, and similar types, the schema uses `T`. `@ResponseStatus` sets the status code. |
| Data classes | `components.schemas`, with Jackson `@JsonProperty` and `@JsonIgnore`, nullability, enums, and generic type arguments |

Jackson's `ObjectNode` describes a JSON object with arbitrary keys. `ArrayNode` describes an array. Scalar nodes use their Jackson JSON representation. For example, a `BinaryNode` is a Base64 string. `JsonNode` accepts objects, arrays, and scalar values.

For a DTO that accepts a value through a `@JsonSetter` method or field, the schema uses the Jackson input name. A property used only for input has `writeOnly: true`. For example, the `avatarUrl` property in the controller guide's `AvatarPatch` accepts both omission and an explicit `null`. [PATCH request example](./controllers#distinguish-a-missing-patch-field-from-null)

The generator reads default-group Jakarta Validation constraints on DTO properties and handler parameters. It maps numeric bounds and signs, `@Size` for strings, arrays, or maps, and simple portable `@Pattern` expressions without flags. For sealed types with Jackson name-based type IDs stored in a property, it generates `oneOf` and `discriminator` when it can resolve the subtype names. Use a document customizer for other validation groups, serialization rules, or schema keywords.

In both 3.2 versions, `itemSchema` describes each item in an NDJSON request or response and each event in an SSE response. A route registered with `HttpMethod.QUERY` appears as `query`. A `CONNECT` route appears under `additionalOperations.CONNECT`.

For a `Flow<T>` response, the document includes the default media type and the SSE and NDJSON formats available through the `Accept` header. A `Flow<ServerSentEvent<T>>` response always uses SSE.

A controller function gets the `operationId` `Controller.function` and a tag with the controller name. A lambda route contributes only its path variables automatically.

## Descriptions and examples

Use annotations from `io.vaxcer.openapi` to document a controller. This example assumes the application provides an `OrderService` with `get(id)` and `save(order)` methods.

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

| Annotation | Target | Document content |
|---|---|---|
| `@ApiOperation` | Controller function | `summary` and `description` describe the operation. `tags` replace the default tag, the controller name. `requestBodyRef` sets the schema reference for a JSON request body. |
| `@ApiResponse` | Controller function | One response per status. Use `type` or `ref` for a JSON body schema, `content` for media types and named examples, and `headers` for response headers. For the same status, the annotation replaces the entire inferred response. Omit `type`, `ref`, and `content` for a response without a body. |
| `@Schema` | Class, property, field, constructor parameter, handler parameter | A class contributes its `description`. Property examples appear in `examples`. Path, query, header, and cookie parameter examples appear in `example`. |
| `@Deprecated` | Controller function | `deprecated: true` |

Write `example` as a string. If the schema type is integer, number, or boolean, the value is converted to that type. If it cannot be converted, it stays a string. For a primary constructor property, use `@param:Schema`, `@property:Schema`, or `@field:Schema`.

Use `@Schema(description = "...")` on a `@RequestBody` parameter to describe the whole request body. Each `ApiExample.value` contains one JSON value. For example, write a JSON string in Kotlin as `value = "\"missing\""`. If the example cannot be parsed as JSON, startup fails. An explicit `ApiContent` for `application/json` takes precedence over both `type` and `ref` on `@ApiResponse`.

The example's `@ApiResponse` documents the 404 response. Configure the application's error handler to return `application/problem+json` and the documented body when it cannot find an order. [Exception handling](./errors)

### Reuse a schema for a request and response

This example registers the `AccountSettings` schema and references it from the request body and the 200 response for `PUT /settings`. The application supplies `SettingsService.update`, which takes a Jackson `ObjectNode` and returns an `ObjectNode`.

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

Check the response to `GET /openapi.json` for `components.schemas.AccountSettings`. The request body and the 200 response for `PUT /settings` both contain `"$ref": "#/components/schemas/AccountSettings"`. To enforce the type of `theme`, add validation to your application.

`requestBodyRef` requires a JSON `@RequestBody`. If the handler has no body, takes plain text or binary data, or reads a `Flow<T>` stream, document generation fails at startup.

For another response media type, use an entry such as `ApiContent(mediaType = "application/problem+json", ref = "#/components/schemas/Problem")`. When both `type` and `ref` are set on the same response schema, `ref` takes precedence.

If a setter and getter use the same JSON name with different types, the shared schema lists both shapes in `anyOf`. Use separate request and response schema references when clients need the exact type for each direction, or when a custom Jackson mapper changes the JSON representation.

## Edit the generated document in Kotlin

Register an `OpenApiDocumentCustomizer` as a Vaxel. This example uses `@Service` in a package processed by Vaxcer KSP. If several customizers edit the same field, use `@Order` to set their order. Lower values run first.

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

Read a copy of any value with `document["paths", "/orders/{id}", "get"]`. Each path segment selects an object key or a zero-based index in an existing array. For example, `"200"` under `responses` selects the status code, and `"0"` under `parameters` selects the first parameter. Pass the exact HTTP method name to `operation`, including its case, as in `"GET"`. Use `merge` for any OpenAPI field, including `webhooks`, callbacks, and security schemes. It merges nested maps and replaces lists, scalar values, and nulls. Use `append` to add one item to an array, `replace` to replace a value, or `remove` to delete one.

To supply the entire document from Kotlin, call `replace(value = mapOf(...))`. If you omit the root `openapi` field, Vaxcer fills it with the configured `spec-version`. If you supply a different value, startup fails.

## Security schemes

With the [security module](./security) enabled (`vaxcer.security.enabled = true`), the generated document declares a JWT bearer scheme.

- `components.securitySchemes.bearerAuth` declares a `type: http`, `scheme: bearer` scheme, and the document requires it everywhere.
- A route with a `PUBLIC` policy in `vaxcer.security.routes` gets `security: []`, which marks it as callable without authentication.
- Other routes list 401 and 403 responses.

To choose yourself, for example when a gateway in front of the service authenticates requests, set `bearer-auth`. Without the security module, the generator does not read `PUBLIC` policies, so every operation requires the scheme.

```toml
[vaxcer.openapi]
bearer-auth = true    # false leaves the scheme out even with the security module enabled
```

## Limitations

- For a contract that targets both 3.1 and 3.2, use absolute URIs for external references that depend on the 3.2 `$self` base URI, or set them per version in the customizer. When preparing 3.1 output, Vaxcer can inline a reusable media type from the same document. An external media type reference leaves the media type without a schema.
- The route-based generator uses reflection. In a native image, the module provides reflection metadata for its settings classes and annotations, and [KSP](./ksp) generates metadata for controllers and their parameter and return types. Without KSP, register controller types yourself.
- For a controller function with parameters, the document lists a 400 response alongside the normal response. Describe error body schemas with `@ApiResponse`.
- Swagger UI loads its scripts from the jsDelivr CDN. If the CDN is unreachable, read the JSON document directly at the configured `vaxcer.openapi.path`.
- With the security module enabled, add access rules for both paths. Decide whether to expose the document in production.
