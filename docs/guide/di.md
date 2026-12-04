---
description: 컴포넌트 스캔, 생성자 주입, @Bean, 조건부 빈, 생명주기
---

# 의존성 주입

## 컴포넌트

| 어노테이션 | 용도 |
|---|---|
| `@Component` | 일반 빈 |
| `@Service`, `@Repository` | `@Component` 와 같습니다. 계층 표시용 |
| `@RestController` | 컨트롤러 |
| `@ControllerAdvice` | 전역 `@ExceptionHandler` |
| `@Configuration` | `@Bean` 팩토리 메서드를 담는 클래스 |
| `@ConfigurationProperties(prefix)` | 설정 바인딩 빈. [설정](./configuration#configurationproperties) 참고 |

`runVaxcer<App>()` 은 `App` 의 패키지 아래를 스캔합니다. 다른 패키지는 `scanPackages += "..."`. `@Component` 를 메타 어노테이션으로 붙인 사용자 어노테이션도 스캔됩니다. 빈 이름은 클래스 이름의 첫 글자를 소문자로 바꾼 것이고, `@Component("name")` 으로 바꿉니다.

모든 빈은 싱글턴이고, 시작할 때 전부 만듭니다. 주입 실패는 시작할 때 드러납니다.

## 생성자 주입

주 생성자 파라미터에 주입합니다. 필드 주입과 setter 주입은 없습니다.

```kotlin
@Service
class OrderService(
    private val repository: OrderRepository,
    private val notifiers: List<Notifier>,           // Notifier 빈 전부
    @Qualifier("sms") private val sms: Notifier,      // 이름으로
    private val audit: AuditLog?,                     // 없으면 null
    @Value("\${order.max-items:100}") private val maxItems: Int,
)
```

같은 타입의 후보가 여럿일 때 고르는 순서:

1. `@Qualifier("name")` 이 있으면 그 이름
2. `@Primary` 가 붙은 빈이 하나면 그 빈
3. 파라미터 이름과 같은 이름의 빈
4. 아니면 시작할 때 실패

순환 의존성은 시작할 때 경로와 함께 실패합니다.

## @Bean

직접 만들어야 하는 객체는 `@Configuration` 의 `@Bean` 메서드로 등록합니다. 메서드 파라미터도 주입됩니다.

```kotlin
@Configuration
class ClockConfig {
    @Bean
    fun clock(): Clock = Clock.systemUTC()

    @Bean("auditDataSource")
    @Primary
    fun auditStore(props: AuditProperties): AuditStore = AuditStore(props.url)
}
```

## 조건부 빈

`@Profile` 과 `@ConditionalOnProperty` 는 클래스와 `@Bean` 메서드에 붙입니다.

```kotlin
@Component
@Profile("prod", "staging")              // 하나라도 활성이면. "!prod" 는 prod 가 아닐 때
class S3Storage : Storage

@Component
@ConditionalOnProperty("storage.type", havingValue = "local", matchIfMissing = true)
class LocalStorage : Storage
```

`havingValue` 를 비우면 값이 있고 `false` 가 아닐 때 맞습니다. `matchIfMissing` 은 키가 없을 때의 결과입니다.

## 생명주기

```kotlin
@Component
class Cache {
    @PostConstruct fun warmUp() { ... }      // 주입 직후
    @PreDestroy fun flush() { ... }          // 종료 시, 생성 역순
}
```

`AutoCloseable` 빈은 `@PreDestroy` 없이도 종료 시 `close()` 가 호출됩니다.

## 프레임워크 기본 빈

같은 타입의 빈을 만들면 기본값 대신 쓰입니다.

| 타입 | 기본값 |
|---|---|
| `JsonMapper` | Kotlin 모듈을 넣은 Jackson 3 매퍼 |
| `JsonCodec` | `JacksonJsonCodec` |
| `ErrorHandler` | `DefaultErrorHandler` |
| `WebClient` | `http.client.*` 설정을 쓰는 클라이언트 |
| `Database`, `DatabaseClient` | `vaxcer-data`, `datasource.url` 이 있을 때 |
| `Redis`, `RedisOperations` | `vaxcer-redis`, `redis.url` 이 있을 때 |

## 코드로 등록

```kotlin
runVaxcer<App> {
    beans {
        registerInstance("clock", Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
        registerClass(ExtraService::class)
    }
}
```

`VaxcerApplication.container` 로 컨테이너에 접근합니다. `container.get<T>()`, `getOrNull<T>()`, `getAll<T>()`.
