---
description: vaxcer-test 의 @VaxcerTest, TestClient, Vaxel 교체
---

# 테스트

```kotlin
dependencies {
    testImplementation("io.github.tmp-it-play:vaxcer-test:1.2.0")
}
```

## @VaxcerTest

기본 설정에서는 테스트 애플리케이션이 `127.0.0.1`의 빈 포트에서 시작합니다. 테스트 클래스의 생성자에서 `TestClient`와 애플리케이션 Vaxel을 주입받을 수 있습니다.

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

- `@VaxcerTest`는 프로필을 선언한 순서로 적용합니다. `profiles = ["staging", "local"]`이면 두 프로필에 있는 같은 키는 `local`의 값을 사용합니다.
- `application`, `properties`, `profiles`, `configurer` 설정이 같은 테스트 클래스들은 하나의 애플리케이션을 공유합니다. 프로필 순서가 다르면 별도 애플리케이션을 사용합니다. 전체 테스트 실행이 끝나면 애플리케이션을 종료합니다.
- 주입할 Vaxel은 파라미터 타입으로 찾습니다. 같은 타입의 후보가 여러 개면 컨테이너의 Vaxel 선택 규칙을 따르며, 파라미터 이름도 Vaxel을 구분하는 데 사용합니다.
- 여러 테스트 클래스가 같은 설정을 쓰면 공통 부모 클래스에 어노테이션을 붙일 수 있습니다.

## TestClient

| 용도 | API |
|---|---|
| 요청 | `get`, `delete`, `head`, `post(path, body)`, `put`, `patch`, `request(method, path, body)` |
| 요청 설정 | `{ header(name, value); query(name, value); bearer(token); rawBody = "..."; timeout = ... }` |
| 검증 | `expectStatus(201)`, `expectHeader(name, value)`, `expectJson("/a/0/b", value)`, `expectBody(value)` |
| 값 | `status`, `body`(문자열), `json`(`JsonNode`), `body<T>()`, `header(name)` |

`body` 인자로 전달한 값은 JSON으로 보냅니다. `expectJson`은 JSON Pointer로 검증할 위치를 지정합니다. 숫자는 타입이 달라도 값이 같으면 일치합니다. 검증에 실패하면 `AssertionFailedError`에서 기대값과 실제값을 확인할 수 있습니다.

```kotlin
client.post("/events") {
    header("Content-Type", "application/x-ndjson")
    rawBody = "{\"name\":\"a\"}\n{\"name\":\"b\"}"
}.expectStatus(200)
```

## Vaxel 교체

```kotlin
class FakePayments : VaxcerTestConfigurer {
    override fun configure(builder: VaxcerBuilder) {
        builder.vaxels { replace(PaymentGateway::class, FakePaymentGateway()) }
    }
}

@VaxcerTest(App::class, configurer = FakePayments::class)
class CheckoutTest(private val client: TestClient)
```

## 직접 띄우기

```kotlin
val app = startTestApplication<App> { properties("feature.beta" to true) }
app.client.get("/health").expectStatus(200)
val repo = app.vaxel<UserRepository>()
app.close()
```
