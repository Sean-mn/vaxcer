---
description: 컴포넌트 스캔, 생성자 주입, @Vaxel, 조건부 Vaxel, 생명주기
---

# 의존성 주입

**Vaxel(백셀)**은 Vaxcer 컨테이너가 관리하는 객체입니다. 클래스를 스캔하거나, 팩토리 메서드로 만들거나, 인스턴스를 직접 등록할 수 있습니다.

## 컴포넌트

| 어노테이션 | 용도 |
|---|---|
| `@Component` | 일반 Vaxel |
| `@Service`, `@Repository` | `@Component`와 같습니다. 계층 표시용 |
| `@RestController` | 컨트롤러 |
| `@ControllerAdvice` | 전역 `@ExceptionHandler` |
| `@Configuration` | `@Vaxel` 팩토리 메서드를 담는 클래스 |
| `@ConfigurationProperties(prefix)` | [접두사가 같은 설정값을 데이터 클래스에 바인딩](./configuration#configurationproperties) |

`runVaxcer<App>()`은 `App`이 속한 패키지와 하위 패키지를 스캔합니다. `scanPackages += "..."`로 패키지를 지정하면 그 목록만 스캔합니다. 이때 애플리케이션 패키지도 스캔하려면 목록에 포함하세요. `@Component`를 메타 어노테이션으로 선언한 사용자 정의 어노테이션도 인식합니다. 기본 Vaxel 이름은 클래스 이름의 첫 글자를 소문자로 바꾼 이름입니다. 이름을 직접 지정하려면 `@Component("name")`을 사용하세요.

컨테이너는 시작할 때 모든 Vaxel을 싱글턴으로 생성합니다. 필요한 의존성을 주입할 수 없으면 이 단계에서 오류가 발생합니다.

## 생성자 주입

Vaxel에 필요한 의존성은 주 생성자의 파라미터로 선언합니다. 필드 주입과 세터 주입은 지원하지 않습니다.

```kotlin
@Service
class OrderService(
    private val repository: OrderRepository,
    private val notifiers: List<Notifier>,           // All Notifier Vaxels
    @Qualifier("sms") private val sms: Notifier,      // By Vaxel name
    private val audit: AuditLog?,                     // Null if absent
    @Value("\${order.max-items:100}") private val maxItems: Int,
)
```

같은 타입의 Vaxel이 여러 개라면 다음 순서로 주입할 Vaxel을 찾습니다.

1. `@Qualifier("name")`이 있으면 지정한 이름의 Vaxel을 찾습니다.
2. 이름을 지정하지 않았고 `@Primary`가 붙은 Vaxel이 하나면 그 Vaxel을 선택합니다.
3. 그다음에는 파라미터 이름과 같은 이름의 Vaxel을 찾습니다.
4. Vaxel을 하나로 정할 수 없으면 애플리케이션 시작 시 오류가 발생합니다.

순환 의존성이 있으면 시작할 때 오류 메시지에 순환 경로가 표시됩니다.

## @Vaxel

직접 만들어야 하는 객체는 `@Configuration`의 `@Vaxel` 메서드로 등록합니다. 메서드 파라미터도 주입됩니다.

```kotlin
import io.vaxcer.core.Vaxel

@Configuration
class ClockConfig {
    @Vaxel
    fun clock(): Clock = Clock.systemUTC()

    @Vaxel("auditDataSource")
    @Primary
    fun auditStore(props: AuditProperties): AuditStore = AuditStore(props.url)
}
```

## 조건부 Vaxel

`@Profile`과 `@ConditionalOnProperty`는 클래스와 `@Vaxel` 메서드에 붙입니다.

```kotlin
@Component
@Profile("prod", "staging")              // Either profile can be active. "!prod" matches when prod is inactive.
class S3Storage : Storage

@Component
@ConditionalOnProperty("storage.type", havingValue = "local", matchIfMissing = true)
class LocalStorage : Storage
```

`havingValue`를 비우면 설정값이 존재하고 그 값이 `false`가 아닐 때 조건을 충족합니다. 키가 없을 때는 `matchIfMissing` 값으로 결정합니다.

## 생명주기

```kotlin
@Component
class Cache {
    @PostConstruct fun warmUp() { ... }      // After injection
    @PreDestroy fun flush() { ... }          // On shutdown, in reverse creation order
}
```

`AutoCloseable` Vaxel은 `@PreDestroy` 없이도 종료 시 `close()`가 호출됩니다.

## 프레임워크 기본 Vaxel

아래 타입의 Vaxel을 직접 등록하면 프레임워크가 제공하는 기본 Vaxel을 대체할 수 있습니다.

| 타입 | 기본값 |
|---|---|
| `JsonMapper` | Kotlin 모듈을 넣은 Jackson 3 매퍼 |
| `JsonCodec` | `JacksonJsonCodec` |
| `ErrorHandler` | `DefaultErrorHandler` |
| `WebClient` | `vaxcer.http.client.*` 설정을 쓰는 클라이언트 |
| `Database`, `DatabaseClient` | `vaxcer-data`, `vaxcer.data.datasource.url`이 있을 때 |
| `ExposedAdapter` | `vaxcer-data-exposed`, `vaxcer.data.datasource.url`이 있을 때 |
| `KomapperAdapter` | `vaxcer-data-komapper`, `vaxcer.data.datasource.url`이 있을 때 |
| `Redis`, `RedisOperations` | `vaxcer-data-redis`, `vaxcer.data.redis.url`이 있을 때 |

## 코드로 등록

```kotlin
runVaxcer<App> {
    vaxels {
        registerInstance("clock", Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
        registerClass(ExtraService::class)
    }
}
```

`VaxcerApplication.container`에서 Vaxel을 조회할 수 있습니다. Vaxel 하나를 찾을 때는 `container.get<T>()`, Vaxel이 없을 수 있으면 `getOrNull<T>()`, 해당 타입의 Vaxel을 모두 찾을 때는 `getAll<T>()`를 사용하세요.

등록된 이름은 `container.vaxelNames`로 확인합니다. 특정 어노테이션이 붙은 객체는 `container.vaxelsAnnotatedWith(...)`로 조회합니다.
