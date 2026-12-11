---
description: Serve a classpath JSON contract or generate an OpenAPI 3.1 document from routes and view it in Swagger UI
---

# OpenAPI documents

Add the `vaxcer-openapi` dependency and set `enabled = true`. On the first request for the document, the module generates an OpenAPI 3.1 document from the registered routes. Add controller annotations to describe operations and give examples.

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

The document is at `GET /openapi.json`. With `ui = true`, Swagger UI is at `GET /swagger-ui`.

## Serve an existing JSON contract

Put the JSON document in `src/main/resources/contracts/orders.json` and set its classpath location in `application.toml`.

```toml
[vaxcer.openapi]
enabled = true
source = "classpath:/contracts/orders.json"
path = "/v3/api-docs"
ui = true
```

`GET /v3/api-docs` returns the file unchanged with `Content-Type: application/json`. Swagger UI loads the same URL. Edit the JSON file to change the API title, version, servers, or security schemes. A reference such as `"$ref": "orders-path.json"` resolves to `/v3/orders-path.json`. Serve the referenced file at that path.

Vaxcer reads the file once during startup and checks that it contains a single JSON object. A missing file or invalid JSON stops startup. For a native image, include the resource in the application's reachability metadata. Omit `source` to generate the document from the registered routes.

## What the document contains

| Source | Document content |
|---|---|
| `@PathVariable`, `@RequestParam`, `@RequestHeader`, `@CookieValue`, and unannotated scalar parameters | Path parameters are always required. Other parameters are required if they have no default and their type is non-nullable. |
| `@RequestBody` | Objects use JSON, strings use plain text, and byte arrays use binary. A `Flow<T>` of objects uses NDJSON. |
| `@FormField` | A `multipart/form-data` schema if a field is a file, otherwise `application/x-www-form-urlencoded` |
| Return type | Response schema. For `ResponseEntity<T>`, `Flow<T>`, and similar types, the schema uses `T`. `@ResponseStatus` sets the status code. |
| Data classes | `components.schemas`, with Jackson `@JsonProperty` and `@JsonIgnore`, nullability, enums, and generic type arguments |

A controller function gets the `operationId` `Controller.function` and a tag with the controller name. A lambda route contributes only its path variables.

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
    @ApiResponse(status = 404, description = "No such order", type = Problem::class)
    fun get(@PathVariable @Schema(description = "Order number", example = "A-1001") id: String): Order = orders.get(id)

    @Deprecated("Use PUT /orders/{id}")
    @PostMapping("/{id}")
    fun update(@PathVariable id: String, @RequestBody order: Order): Order = orders.save(order.copy(id = id))
}
```

| Annotation | Target | Document content |
|---|---|---|
| `@ApiOperation` | Controller function | `summary` and `description`. `tags` replace the default tag, the controller name. |
| `@ApiResponse` | Controller function | One response. Repeat it for each status. `type` is the JSON body type, and the default `Unit::class` means no body. A response for the function's own status replaces the one built from the return type. |
| `@Schema` | Class, property, field, constructor parameter, handler parameter | A class contributes its `description`. Property examples appear in `examples`. Path, query, header, and cookie parameter examples appear in `example`. |
| `@Deprecated` | Controller function | `deprecated: true` |

Write `example` as a string. If the schema type is integer, number, or boolean, the value is converted to that type. If it cannot be converted, it stays a string. For a primary constructor property, use `@param:Schema`, `@property:Schema`, or `@field:Schema`.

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

- The route-based generator runs once, on the first request, with reflection. In a native image, the module provides reflection metadata for its settings classes and annotations, and [KSP](./ksp) generates metadata for controllers and their parameter and return types. Without KSP, register controller types yourself.
- For a controller function with parameters, the document lists a 400 response alongside the normal response. Describe error body schemas with `@ApiResponse`.
- Swagger UI loads its scripts from the jsDelivr CDN. If the CDN is unreachable, read the JSON document directly at the configured `vaxcer.openapi.path`.
- With the security module enabled, add access rules for both paths. Decide whether to expose the document in production.
