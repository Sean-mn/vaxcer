---
description: Validate Kotlin request objects with Hibernate Validator and read field errors in an HTTP 400 response
---

# Request body validation

Add Jakarta Validation's `@Valid` to an `@RequestBody` parameter to validate its fields after vaxcer decodes the JSON object. If a constraint fails, the server returns HTTP 400 before calling the controller.

## Add Hibernate Validator

Add the dependency to your application's `build.gradle.kts`. Hibernate Validator includes the Jakarta Validation API as a dependency. When `runVaxcer` finds Hibernate Validator on the classpath, it registers a shared `jakarta.validation.Validator` for services and HTTP handlers. On shutdown, the Vaxcer container closes the default factory it created. [Hibernate Validator 9.2](https://hibernate.org/validator/releases/9.2/)

```kotlin
dependencies {
    implementation("org.hibernate.validator:hibernate-validator:9.2.0.Final")
}
```

## Validate a Kotlin request object

Place the controller in the same package as the application class or in a subpackage. Use `@field:` to put constraints on Kotlin data class fields. To validate the fields of a nested object, add `@field:Valid` to the property that holds it.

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

Start the application and send a request with an invalid email address.

```sh
curl -i http://localhost:8080/users/preview \
  -H 'Content-Type: application/json' \
  -d '{"name":"Ada","email":"invalid","age":30}'
```

The default error handler returns HTTP 400 with the field path and message for each violation.

```json
{
  "status": 400,
  "error": "Bad Request",
  "message": "Request validation failed",
  "path": "/users/preview",
  "errors": [{"field": "email", "message": "Enter a valid email address"}]
}
```

Malformed JSON produces HTTP 400 during decoding. That response omits the `errors` array because validation has not run.

## Choose a validator

If the default validator cannot load a Jakarta Expression Language (EL) implementation, it uses parameter interpolation for error messages. For example, in an `@Min(5)` message, `{value}` becomes `5` and `${validatedValue}` appears literally. Add a Jakarta EL implementation to the application's runtime dependencies if your messages use EL expressions. [Hibernate Validator message interpolation](https://docs.hibernate.org/validator/9.2/reference/en-US/html_single/#non-el-message-interpolator)

- Inject `jakarta.validation.Validator` into a service constructor to use the same rules as the default HTTP adapter. An application-supplied `Validator` takes precedence. During Hibernate Validator setup, vaxcer also accepts an application-provided `ValidatorFactory` and obtains the validator from it.
- To implement your own rules, register an `io.vaxcer.web.validation.BodyValidator` Vaxel. Return an empty list from `validate(value)` on success or a list of `FieldError(field, message)` values on failure. The application still needs the Jakarta Validation API for the `@Valid` annotation.
- If a JSON request parameter has `@Valid` and no body validator is available, the application fails to start when it registers the route.

## Validate an NDJSON stream

With `@RequestBody @Valid events: Flow<Event>`, the handler starts before vaxcer validates the records. Each record is validated just before the handler receives it. If the third record fails validation, the handler may already have processed the first two. The error path `[3].name` identifies the field in the third nonblank line. [Streaming request bodies](./streaming) · [Customize error responses](./errors)
