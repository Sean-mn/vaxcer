---
description: Generate an OpenAPI 3.1 document from registered routes and view it in Swagger UI
---

# OpenAPI documents

The `vaxcer-openapi` module reads the registered routes and serves an OpenAPI 3.1 document. It needs no extra annotations.

```kotlin
implementation("io.github.vaxcer:vaxcer-openapi:1.3.0")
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

## What the document contains

| Source | Document content |
|---|---|
| `@PathVariable`, `@RequestParam`, `@RequestHeader`, `@CookieValue`, and unannotated scalar parameters | Path parameters are always required. Other parameters are required if they have no default and their type is non-nullable. |
| `@RequestBody` | Objects use JSON, strings use plain text, and byte arrays use binary. A `Flow<T>` of objects uses NDJSON. |
| `@FormField` | A `multipart/form-data` schema if a field is a file, otherwise `application/x-www-form-urlencoded` |
| Return type | Response schema. For `ResponseEntity<T>`, `Flow<T>`, and similar types, the schema uses `T`. `@ResponseStatus` sets the status code. |
| Data classes | `components.schemas`, with Jackson `@JsonProperty` and `@JsonIgnore`, nullability, enums, and generic type arguments |

A controller function gets the `operationId` `Controller.function` and a tag with the controller name. A lambda route contributes only its path variables.

## Limitations

- The document is built once, on the first request, with reflection. A native image needs reflection configuration.
- For a controller function with parameters, the document lists a 400 response alongside the normal response. It omits error body schemas and examples.
- The Swagger UI page loads its scripts from the jsDelivr CDN. Without external network access, the UI does not load. `/openapi.json` still works.
- With the security module enabled, add access rules for both paths. Decide whether to expose the document in production.
