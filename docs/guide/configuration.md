---
description: 설정 파일 위치, 프로필, 우선순위, @ConfigurationProperties, @Value
---

# 설정

`v1.2.0` 이후 소스에서는 프레임워크 설정을 모두 `vaxcer` 아래에 둡니다. 애플리케이션이 정의한 `app`, `payment` 등의 설정은 원하는 경로에 둘 수 있습니다.

## 소스와 우선순위

같은 키에 여러 값을 지정하면 다음 순서로 값을 선택합니다.

1. 코드: `runVaxcer<App> { port = 9090 }`, `properties("key" to value)`
2. 시스템 프로퍼티: `-Dvaxcer.server.port=9090`
3. 환경 변수: `VAXCER_SERVER_PORT=9090`
4. 프로필 파일 `application-{profile}.toml`. 여러 프로필을 활성화하면 나중에 지정한 프로필의 값이 우선합니다.
5. `application.toml`

기본 파일과 각 프로필 파일을 클래스패스, 실행 디렉터리(`./`), `./config/` 순서로 읽습니다. 같은 파일의 같은 키는 나중에 읽은 위치의 값이 우선합니다.

여러 곳에서 같은 리스트를 설정하면 우선순위가 가장 높은 곳의 리스트 전체를 사용합니다.

`Map<String, String>`에서 점이 들어간 키는 `"compression.type" = "lz4"`처럼 따옴표로 감싸 한 항목으로 지정할 수 있습니다. 프로필에서 같은 키를 지정하면 해당 값만 바뀌고 다른 맵 항목은 기본 파일의 값을 유지합니다.

## 프로필

설정 파일의 `vaxcer.profiles.active = ["prod", "eu"]`로 프로필을 활성화합니다. 쉼표로 구분한 문자열이나 환경 변수 `VAXCER_PROFILES_ACTIVE=prod,eu`도 사용할 수 있습니다. 코드에서 `profiles("prod")`로 지정한 프로필과 설정 우선순위에 따라 선택된 프로필을 합쳐 적용합니다.

## 키 이름

설정 파일에서는 `max-content-length`, `maxContentLength`, `MAX_CONTENT_LENGTH`를 같은 키로 읽습니다. 환경 변수에서는 `.`을 `_`로 바꾸고 하이픈을 뺀 뒤 대문자로 씁니다. 예를 들어 `vaxcer.server.max-content-length`는 `VAXCER_SERVER_MAXCONTENTLENGTH`입니다. `VAXCER_SERVER_MAX_CONTENT_LENGTH`는 `vaxcer.server.max.content.length`로 읽습니다. TOML에서 문자열 목록은 `hosts = ["a", "b"]`로 지정합니다. 객체 목록은 원소마다 `[[servers]]` 테이블을 추가합니다. 코드에서 첫 원소의 호스트를 조회할 때는 `servers[0].host`를 사용합니다.

Vaxcer 설정 경로에서 대괄호는 인덱스와 맵 키를 구분합니다. `"items[0]"`처럼 경로에서 하나의 이름으로 표현할 수 없는 TOML 키를 쓰면 시작 시 파일과 오류 위치를 표시합니다.

## 치환

값 안에서 `${key}`나 `${key:기본값}`으로 다른 키나 환경 변수를 참조합니다.

```toml
[vaxcer.data.datasource]
password = "${DB_PASSWORD}"

[app]
base-url = "https://${APP_HOST:localhost}:8080"
```

## @ConfigurationProperties

지정한 접두사로 시작하는 설정값을 데이터 클래스의 주 생성자에 전달해 Vaxel을 만듭니다.

```kotlin
@ConfigurationProperties("payment")
data class PaymentProperties(
    val apiUrl: String,                         // payment.api-url, required
    val timeout: Duration = 3.seconds,          // Optional
    val retry: Retry = Retry(),                 // payment.retry.*
    val currencies: List<String> = listOf("KRW"),
    val fees: Map<String, BigDecimal> = emptyMap(),
) {
    data class Retry(val maxAttempts: Int = 3, val backoff: Duration = 200.milliseconds)
}
```

```toml
[payment]
api-url = "https://pay.example.com"
timeout = "5s"
currencies = ["KRW", "USD"]

[payment.retry]
max-attempts = 5
```

- 필수 설정값이 없거나 값을 변환할 수 없으면 애플리케이션이 시작할 때 오류가 발생합니다. 오류 메시지에는 전체 키 경로(`payment.retry.max-attempts`)가 표시됩니다.
- 값을 생략하면 생성자에 선언한 기본값을 사용합니다. 기본값이 없고 파라미터 타입이 `null`을 허용하면 `null`을 전달합니다.
- 설정값에는 요청 파라미터와 같은 [문자열 변환 규칙](./controllers#문자열-변환)을 적용합니다. 중첩 데이터 클래스와 `List`, `Set`, `Map`도 쓸 수 있습니다.

## @Value

생성자 파라미터에 설정값을 주입합니다. 문자열의 일부만 설정값으로 치환할 수도 있습니다.

```kotlin
@Component
class Greeter(
    @Value("\${app.greeting:hello}") private val greeting: String,
    @Value("\${app.hosts:a,b}") private val hosts: List<String>,     // Comma-separated values
    @Value("v\${app.version}") private val label: String,
)
```

## 코드에서 읽기

코드에서 값을 읽으려면 `application.environment`나 주입받은 `Environment`에서 키를 조회하세요.

```kotlin
val port: String? = environment["vaxcer.server.port"]
```

## 서버 설정은 코드가 우선

`runVaxcer { port = 0 }`처럼 코드에 쓴 서버 설정은 설정 파일과 환경 변수보다 우선합니다. 운영에서 바꿀 값은 코드에 쓰지 않습니다.

[전체 설정 키와 기본값](/reference/configuration)
