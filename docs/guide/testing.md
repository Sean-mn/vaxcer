---
description: vaxcer-test 의 @VaxcerTest, TestClient, 빈 교체
---

# 테스트

```kotlin
dependencies {
    testImplementation("io.github.tmp-it-play:vaxcer-test:1.0.0")
}
```

## @VaxcerTest

애플리케이션을 임의 포트(127.0.0.1)로 띄우고, 테스트 클래스 생성자 파라미터에 `TestClient` 와 빈을 넣습니다.

```kotlin
@VaxcerTest(App::class, properties = ["feature.beta=true"], profiles = ["test"])
class UserApiTest(private val client: TestClient, private val users: UserRepository) {
    @Test
    fun `사용자 생성과 조회`() {
        val id = client.post("/users", CreateUser("kim"))
            .expectStatus(201)
            .expectJson("/name", "kim")
            .body<User>().id

        client.get("/users/$id").expectStatus(200).expectJson("/id", id)
    }
}
```

- 설정(애플리케이션, properties, profiles, configurer)이 같은 테스트 클래스는 애플리케이션 하나를 공유하고, 테스트 실행이 끝날 때 닫습니다.
- 파라미터는 타입으로 찾고, 후보가 여럿이면 파라미터 이름과 같은 이름의 빈을 씁니다.
- 공통 부모 클래스에 붙여도 됩니다.

## TestClient

| | |
|---|---|
| 요청 | `get`, `delete`, `head`, `post(path, body)`, `put`, `patch`, `request(method, path, body)` |
| 요청 설정 | `{ header(name, value); query(name, value); bearer(token); rawBody = "..."; timeout = ... }` |
| 검증 | `expectStatus(201)`, `expectHeader(name, value)`, `expectJson("/a/0/b", value)`, `expectBody(value)` |
| 값 | `status`, `body`(문자열), `json`(JsonNode), `body<T>()`, `header(name)` |

`body` 인자는 JSON 으로 보냅니다. `expectJson` 은 JSON Pointer 를 쓰고 숫자는 타입 상관없이 값으로 비교합니다. 실패하면 `AssertionFailedError` 로 기대값과 실제값을 보여줍니다.

```kotlin
client.post("/events") {
    header("Content-Type", "application/x-ndjson")
    rawBody = "{\"name\":\"a\"}\n{\"name\":\"b\"}"
}.expectStatus(200)
```

## 빈 교체

```kotlin
class FakePayments : VaxcerTestConfigurer {
    override fun configure(builder: VaxcerBuilder) {
        builder.beans { replace(PaymentGateway::class, FakePaymentGateway()) }
    }
}

@VaxcerTest(App::class, configurer = FakePayments::class)
class CheckoutTest(private val client: TestClient)
```

## 직접 띄우기

```kotlin
val app = startTestApplication<App> { properties("feature.beta" to true) }
app.client.get("/health").expectStatus(200)
val repo = app.bean<UserRepository>()
app.close()
```
