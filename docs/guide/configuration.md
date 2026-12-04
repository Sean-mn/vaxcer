---
description: 설정 파일 위치, 프로필, 우선순위, @ConfigurationProperties, @Value
---

# 설정

## 소스와 우선순위

높은 것부터:

1. 코드: `runVaxcer<App> { port = 9090 }`, `properties("key" to value)`
2. 시스템 프로퍼티: `-Dserver.port=9090`
3. 환경변수: `SERVER_PORT=9090`
4. 프로필 파일 `application-{profile}.yml`. 프로필이 여럿이면 뒤에 온 것이 우선
5. `application.yml`

같은 이름의 파일은 classpath, `./`, `./config/` 순서로 읽고 뒤의 것이 우선합니다. `.yml` 과 `.yaml` 을 모두 찾습니다.

높은 소스가 리스트를 정의하면 낮은 소스의 리스트와 섞지 않고 통째로 바꿉니다.

## 프로필

`vaxcer.profiles.active: prod,eu` 나 `VAXCER_PROFILES_ACTIVE=prod`, 코드의 `profiles("prod")` 로 켭니다. 모두 합쳐집니다.

## 키 이름

`max-content-length`, `maxContentLength`, `MAX_CONTENT_LENGTH` 는 같은 키입니다. 환경변수는 `.` 을 `_` 로 바꾸고 대문자로 씁니다(`SERVER_MAX_CONTENT_LENGTH`). 리스트 원소는 `servers[0].host`.

## 치환

값 안에서 `${key}` 나 `${key:기본값}` 으로 다른 키나 환경변수를 참조합니다.

```yaml
datasource:
  password: ${DB_PASSWORD}
app:
  base-url: https://${APP_HOST:localhost}:8080
```

## @ConfigurationProperties

접두사 아래 값을 data class 주 생성자에 바인딩한 빈을 만듭니다.

```kotlin
@ConfigurationProperties("payment")
data class PaymentProperties(
    val apiUrl: String,                         // payment.api-url, 필수
    val timeout: Duration = 3.seconds,          // 선택
    val retry: Retry = Retry(),                 // payment.retry.*
    val currencies: List<String> = listOf("KRW"),
    val fees: Map<String, BigDecimal> = emptyMap(),
) {
    data class Retry(val maxAttempts: Int = 3, val backoff: Duration = 200.milliseconds)
}
```

```yaml
payment:
  api-url: https://pay.example.com
  timeout: 5s
  retry:
    max-attempts: 5
  currencies: [KRW, USD]
```

- 필수 값이 없거나 변환에 실패하면 시작할 때 전체 키 경로(`payment.retry.max-attempts`)와 함께 실패합니다.
- nullable 이면 선택, 기본값이 있으면 기본값.
- 값 형식은 [문자열 변환](./controllers#문자열-변환)과 같습니다. 중첩 data class, `List`, `Set`, `Map` 을 쓸 수 있습니다.

## @Value

생성자 파라미터 하나에 값을 넣습니다. 문자열에 섞어 쓸 수 있습니다.

```kotlin
@Component
class Greeter(
    @Value("\${app.greeting:hello}") private val greeting: String,
    @Value("\${app.hosts:a,b}") private val hosts: List<String>,     // 쉼표 구분
    @Value("v\${app.version}") private val label: String,
)
```

## 코드에서 읽기

`application.environment` 나 주입받은 `Environment`:

```kotlin
val port: String? = environment["server.port"]
```

## 서버 설정은 코드가 우선

`runVaxcer { port = 0 }` 처럼 코드에 쓴 서버 설정은 설정 파일과 환경변수보다 우선합니다. 운영에서 바꿀 값은 코드에 쓰지 않습니다.

전체 키는 [설정 레퍼런스](/reference/configuration).
