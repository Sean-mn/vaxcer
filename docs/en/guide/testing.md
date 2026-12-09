---
description: Check HTTP responses and register test Vaxels with vaxcer-test
---

# Testing

Add `vaxcer-test` as a test dependency to send requests to your application with `TestClient` and check the responses.

```kotlin
dependencies {
    testImplementation("io.github.vaxcer:vaxcer-test:1.2.1")
}
```

## @VaxcerTest

By default, `@VaxcerTest` starts your app on an available port on `127.0.0.1`. Declare the `TestClient` and any Vaxels you need as constructor parameters on the test class.

```kotlin
@VaxcerTest(App::class, properties = ["feature.beta=true"], profiles = ["test"])
class UserApiTest(private val client: TestClient, private val users: UserRepository) {
    @Test
    fun `create and retrieve a user`() {
        val id = client.post("/users", CreateUser("kim"))
            .expectStatus(201)
            .expectJson("/name", "kim")
            .body<User>().id

        client.get("/users/$id").expectStatus(200).expectJson("/id", id)
    }
}
```

- `@VaxcerTest` applies profiles in declaration order. With `profiles = ["staging", "local"]`, `local` takes precedence for keys defined in both profiles.
- Test classes with the same `application`, `properties`, `profiles`, and `configurer` share one application. A different profile order starts a separate application. Applications shut down after the test run.
- The container looks up Vaxels by parameter type. When several Vaxels match, it uses the container's selection rules, including the parameter name.
- If several test classes share a configuration, annotate a common base class.

## TestClient

| Purpose | API |
|---|---|
| Send a request | `get`, `delete`, `head`, `post(path, body)`, `put`, `patch`, `request(method, path, body)` |
| Configure a request | `{ header(name, value); query(name, value); bearer(token); rawBody = "..."; timeout = ... }` |
| Check a response | `expectStatus(201)`, `expectHeader(name, value)`, `expectJson("/a/0/b", value)`, `expectBody(value)` |
| Read a value | `status`, `body` (string), `json` (`JsonNode`), `body<T>()`, `header(name)` |

Values passed as `body` are sent as JSON. To send another format such as NDJSON, assign a string to `rawBody` as shown in the example.

`expectJson` checks the value at a JSON Pointer. Numeric values compare by value across numeric types. On failure, `AssertionFailedError` reports the expected and actual values.

```kotlin
client.post("/events") {
    header("Content-Type", "application/x-ndjson")
    rawBody = "{\"name\":\"a\"}\n{\"name\":\"b\"}"
}.expectStatus(200)
```

## Replace a Vaxel

To keep tests from calling a payment service, replace `PaymentGateway` with a test implementation in a `VaxcerTestConfigurer`. Set `configurer` on the test classes that need this configuration.

```kotlin
class FakePayments : VaxcerTestConfigurer {
    override fun configure(builder: VaxcerBuilder) {
        builder.vaxels { replace(PaymentGateway::class, FakePaymentGateway()) }
    }
}

@VaxcerTest(App::class, configurer = FakePayments::class)
class CheckoutTest(private val client: TestClient)
```

## Manage the application lifecycle

Call `startTestApplication` to control startup and shutdown in your test. Call `close()` after the assertions finish.

```kotlin
val app = startTestApplication<App> { properties("feature.beta" to true) }
app.client.get("/health").expectStatus(200)
val repo = app.vaxel<UserRepository>()
app.close()
```
