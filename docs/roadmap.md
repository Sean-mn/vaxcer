# Vaxcer 로드맵

Spring MVC 의 직관적인 프로그래밍 모델을 Kotlin 코루틴과 이벤트루프(Netty) 위에서 제공하는 실사용 목적의 논블로킹 웹 프레임워크.

## 원칙

- 핸들러는 `suspend fun` 으로 쓴다. 동기 코드처럼 보이지만 이벤트루프를 막지 않는다.
- 핸들러는 이벤트루프에서 실행된다. 블로킹 코드는 `@Blocking` 이나 `blocking { }` 으로 표시하면 워커 풀로 보낸다.
- 요청 컨텍스트는 ThreadLocal 이 아니라 `CoroutineContext` 로 전파한다.
- 요청 처리 경로에서는 리플렉션을 쓰지 않는다. 핸들러 호출기는 시작 시점에 만든다.
- 설정 오류(경로 충돌, 주입 실패)는 요청 시점이 아니라 시작 시점에 실패한다.
- 사용자는 `io.github.tmp-it-play:vaxcer` 의존성 하나만 추가한다. Spring 스타일의 starter 계층은 두지 않는다.

## 모듈

| 모듈 | 역할 |
|---|---|
| `vaxcer` | 사용자가 추가하는 단일 의존성. 진입점 (`vaxcer { }`, 이후 `runVaxcer<App>()`) |
| `vaxcer-core` | DI 어노테이션, 컨테이너, 설정 |
| `vaxcer-runtime` | 코루틴 런타임, `RequestContext`, 블로킹 디스패처 |
| `vaxcer-web` | HTTP 추상화, 라우터, 웹 어노테이션, 핸들러 매핑 |
| `vaxcer-transport-netty` | Netty 기반 `HttpServer` 구현 |
| `vaxcer-data` | PostgreSQL / MySQL / MariaDB (R2DBC), `DatabaseClient`, 트랜잭션. 선택 모듈 |
| `vaxcer-redis` | Redis (Lettuce), `RedisOperations`. 선택 모듈 |
| `vaxcer-test` | `@VaxcerTest`, `TestClient`. 테스트 의존성 |
| `vaxcer-ksp` | 빈 정의와 핸들러 호출 코드를 컴파일 시점에 만드는 KSP 프로세서. 선택 |
| `samples/*` | 예제 앱 |

## 단계

- [x] **M0 API 설계**: 목표 API 정리 (지금은 `samples/hello` 에서 실제로 동작)
- [x] **M1 HTTP 코어**: Netty 서버, 트라이 라우터, 람다 DSL, 코루틴 디스패치, 파이프라이닝 순서 보장, 연결 끊김 시 취소, graceful shutdown
- [x] **M2 어노테이션 MVC**: `@RestController` 매핑, 파라미터 바인딩 (`@PathVariable`, `@RequestParam`, `@RequestHeader`, `@RequestBody`, 사용자 정의 `ArgumentResolver`), 반환값 처리 (`ResponseEntity`, `@ResponseStatus`), Jackson 3 JSON, 타입 변환, 표준 에러 응답, Kotlin 기본값/nullable 파라미터
- [x] **M3 DI 컨테이너**: 컴포넌트 스캔 (ClassGraph), 생성자 주입, `@Configuration`/`@Bean`, `@Primary`/`@Qualifier`, `List<T>` 주입, 순환 참조 감지, `@PostConstruct`/`@PreDestroy`/`AutoCloseable`, 프레임워크 기본 빈 대체
- [x] **M4 웹 부가기능**: `WebFilter` (라우팅 전, 404 포함), `HandlerInterceptor` (라우팅 후, 핸들러 어노테이션 접근), `@Order`, `@ExceptionHandler`/`@ControllerAdvice`, Bean Validation (`@Valid`, hibernate-validator 선택 의존성), CORS
- [x] **M5 런타임 안전장치**: 이벤트루프 블로킹 감지 (스택트레이스 포함 경고, 기본 200ms), MDC `requestId` 자동 전파 (`withLoggingContext`), `X-Request-Id` 수신/응답 헤더
- [x] **M6 설정**: `application.yml` (classpath, `./`, `./config/`), 프로필 (`application-{profile}.yml`, `vaxcer.profiles.active`), 환경변수/시스템 프로퍼티, `${key:default}` 치환, relaxed binding, `@ConfigurationProperties`, `@Value`, `@Profile`, `@ConditionalOnProperty`, `server.*`/`vaxcer.*` 프레임워크 설정
- [x] **M7a 데이터**: `vaxcer-data` (PostgreSQL, MySQL, MariaDB / R2DBC + 커넥션 풀, 이름 있는 파라미터, IN 목록 확장, data class 매핑, `transactional { }`), `vaxcer-redis` (`RedisOperations`), ServiceLoader 기반 모듈 자동 등록
- [x] **M7b 생태계**: 비동기 HTTP 클라이언트 (`WebClient`, 인터페이스 선언형 `@HttpClient`, 요청 ID 전파), 테스트 지원 모듈 `vaxcer-test` (`@VaxcerTest`, 설정이 같으면 애플리케이션 공유, 빈 교체)
- [x] **M8 성능/고도화**
  - native transport: `server.transport` (auto / nio / epoll / kqueue / io_uring), 기본 집합에 epoll/kqueue native 포함
  - 스트리밍 응답: `Flow<T>` 반환 (JSON 배열, NDJSON, SSE), `ServerSentEvent`, `HttpResponse.stream`, 백프레셔와 연결 종료 시 취소
  - 벤치마크: `./gradlew :benchmarks:runner:bench`, 결과는 [benchmarks.md](benchmarks.md)
  - KSP 기반 빈 정의: `vaxcer-ksp`, `vaxcer.di.mode` (auto / generated / reflection)
- [x] **요청 본문 스트리밍**: `@RequestBody` 로 `Flow<ByteArray>`, `Flow<String>` (줄), `Flow<T>` (NDJSON, 원소별 `@Valid`), `RequestBodyStream` 을 받는다. 백프레셔, `server.max-streaming-content-length`, `Expect: 100-continue`, 업로드 중 연결 끊김 감지
- [x] **핸들러 호출 코드 생성**: `vaxcer-ksp` 가 매핑 함수와 `@ExceptionHandler` 를 직접 부르는 코드를 만든다. suspend, 기본값 파라미터(3개까지), 제네릭 파라미터 지원. 없거나 표현할 수 없는 핸들러는 리플렉션 호출
- [x] **GraalVM native image**: 프레임워크 jar 가 자기 메타데이터(`META-INF/native-image/io.vaxcer/...`)를 갖고, `vaxcer-ksp` 가 앱의 컴포넌트, 컨트롤러, DTO, `@HttpClient` 프록시 메타데이터를 만든다. 앱은 tracing agent 없이 `nativeCompile` 만 하면 된다
- [ ] **이후 후보**: data, redis 모듈의 네이티브 이미지 검증, Dokka 문서 jar

## 결정 기록

- **Netty 사용**: HTTP 파싱과 커넥션 관리를 직접 만들지 않는다. `HttpServer` 인터페이스 뒤에 숨겨 교체 가능하게 둔다.
- **DI 는 리플렉션으로 시작**: 정의 추상화(`BeanDefinition`)를 두어 이후 KSP 생성으로 바꿔도 컨테이너는 유지한다.
- **경로 매칭은 관대하게**: 끝 슬래시와 빈 세그먼트는 무시한다 (`/a/` 와 `/a` 는 같다).
- **요청 처리 경로에 kotlin-reflect 없음**: 핸들러는 Java `Method` 로 직접 호출한다. suspend 는 continuation 을 넘기고, 기본값 파라미터는 컴파일러가 만든 `$default` 메서드를 비트마스크로 호출한다.
- **`@Blocking` 만 워커 풀로**: suspend 가 아닌 함수도 이벤트루프에서 실행한다. 스레드 전환 비용을 기본으로 내지 않고, 블로킹 코드는 개발자가 `@Blocking` 으로 표시한다. M5 의 블로킹 감지가 표시를 빠뜨린 곳을 찾아준다.
- **필수 여부는 Kotlin 타입으로**: `required` 속성 대신 nullable 이면 선택, 기본값이 있으면 기본값, 둘 다 아니면 400.
- **어노테이션 없는 단순 타입 파라미터는 쿼리 파라미터**: Spring 과 같다. 복합 타입은 어노테이션이 없으면 시작 시점에 실패한다.
- **기본 빈은 대체 가능**: `JsonMapper`, `JsonCodec`, `ErrorHandler` 는 같은 타입의 빈을 만들면 프레임워크 기본값이 빠진다.
- **프레임워크 4xx 는 명시한 핸들러만 받는다**: `ResponseStatusException` 계열(404, 405, 바인딩/검증 실패)은 그 타입을 직접 선언한 `@ExceptionHandler` 만 처리한다. `Exception` 핸들러가 404 를 500 으로 덮어쓰는 Spring 의 흔한 함정을 피한다.
- **예외 핸들러 우선순위**: 컨트롤러 안의 핸들러, 그 다음 `@ControllerAdvice`, 그 다음 기본 `ErrorHandler`. 같은 범위에서는 클래스 계층상 가장 가까운 타입.
- **필터와 인터셉터 분리**: 필터는 모든 요청(404 포함)에, 인터셉터는 컨트롤러 핸들러에만 적용된다. 인터셉터의 `appliesTo` 는 시작 시점에 평가되어 해당 없는 핸들러에는 비용이 없다.
- **Bean Validation 은 선택 의존성**: hibernate-validator 가 클래스패스에 있을 때만 켜진다. EL 구현이 없으면 ParameterMessageInterpolator 를 쓴다.
- **블로킹 감지는 실행 시간만 잰다**: 이벤트루프에서 도는 코루틴 조각마다 시작 시각을 기록하고 감시 스레드가 임계값을 넘긴 조각의 스택을 찍는다. 루프 큐 대기 시간은 재지 않으므로 고부하만으로는 경고가 나지 않는다. 에이전트가 필요 없어 운영에서도 켜 둔다 (`blockedThreadThreshold = null` 로 끔).
- **요청 ID**: 들어온 `X-Request-Id` 가 안전한 문자(영숫자, `-_.:`, 128자 이하)면 그대로 쓰고 아니면 새로 만든다. 응답 헤더와 MDC `requestId` 에 같은 값이 실린다.
- **설정 우선순위**: 코드 `properties()` > 시스템 프로퍼티 > 환경변수 > 프로필 파일 > `application.yml`. 같은 이름의 파일은 classpath < `./` < `./config/`.
- **서버 설정은 코드가 우선**: `runVaxcer { port = 0 }` 처럼 코드에서 지정한 값은 설정보다 우선한다. 운영에서 환경변수로 바꿀 값은 코드에 쓰지 않는다. 테스트가 CI 의 `SERVER_PORT` 에 흔들리지 않게 하기 위해서다.
- **리스트는 통째로 덮어쓴다**: 높은 우선순위 소스가 리스트를 정의하면 낮은 소스의 원소와 섞지 않는다.
- **YAML 은 snakeyaml-engine**: core 가 Jackson 에 의존하지 않게 하고, 바인딩은 자체 바인더로 해서 오류 메시지에 전체 키 경로(`app.servers[0].port`)를 담는다.
- **DB 는 R2DBC**: 세 DB 모두 드라이버가 있는 표준 SPI. 사용자는 쓰는 DB 의 드라이버만 추가한다. 같은 계약 테스트를 세 DB 컨테이너에서 모두 돌린다.
- **SQL 은 직접 쓴다**: ORM 대신 이름 있는 파라미터(`:id`)와 data class 매핑. 방언별 placeholder(`$1` / `?`)와 `IN (:ids)` 확장은 프레임워크가 한다.
- **트랜잭션은 `db.transactional { }`**: 커넥션을 코루틴 컨텍스트로 전파한다. `@Transactional` 은 프록시가 필요해서 지금은 없다 (KSP 코드 생성 단계에서 검토).
- **Redis 는 `RedisOperations`**: Lettuce 코루틴 API 가 실험 단계라 사용자 코드에 opt-in 을 강요하지 않도록 자주 쓰는 명령을 감쌌다. 나머지는 `Redis.commands` 로 직접 쓴다.
- **선택 모듈은 ServiceLoader 로 찾는다**: `vaxcer-data` 를 추가하고 `datasource.url` 을 설정하면 빈이 생긴다. starter 계층은 없다.
- **HTTP 클라이언트는 JDK HttpClient 위에**: 자체 셀렉터 스레드로 동작하는 논블로킹 클라이언트이고 HTTP/2 와 연결 재사용을 지원한다. 의존성이 늘지 않는다. 응답은 `await` 로 호출한 코루틴의 디스패처(이벤트루프)로 돌아오고, 코루틴이 취소되면 요청도 취소된다.
- **선언형 클라이언트는 컨트롤러 어노테이션을 재사용한다**: `@GetMapping`, `@PathVariable` 등을 인터페이스에 그대로 쓴다. 메서드는 suspend 만 허용하고, 잘못된 선언은 시작할 때 실패한다. nullable 반환은 404 를 null 로 바꾼다.
- **테스트 애플리케이션은 설정 단위로 공유한다**: 같은 `@VaxcerTest` 설정의 클래스들은 애플리케이션 하나를 쓰고, 테스트 실행이 끝날 때 닫는다. 빈 교체는 `BeanContainer.replace` 로 한다 (mock 프레임워크에 묶이지 않는다).
- **native transport 는 auto 가 기본**: Linux 는 epoll, macOS 는 kqueue, 없으면 nio. io_uring 은 커널 버전에 민감해서 직접 지정해야 켠다. 지정한 방식을 쓸 수 없으면 이유와 추가할 의존성을 알려주며 시작하지 않는다.
- **스트리밍 형식은 Accept 로 정한다**: 같은 `Flow` 핸들러가 JSON 배열, NDJSON, SSE 를 모두 낼 수 있다. 요소 타입이 `ServerSentEvent` 면 항상 SSE. 중간에 실패하면 상태 코드를 바꿀 수 없으므로 연결을 닫아 불완전한 응답임을 알린다.
- **벤치마크는 서버 CPU / 요청을 함께 본다**: 한 머신에서는 부하 생성기가 먼저 한계에 닿아 req/s 가 비슷해진다. 서버 프로세스의 CPU 시간을 요청 수로 나눈 값이 효율 비교에 더 낫다.
- **KSP 는 리플렉션 경로와 같은 규칙을 쓴다**: 조건, `@Value`, 설정 바인딩은 core 의 같은 코드를 호출하고, 생성 코드는 생성자 호출만 직접 한다. private 생성자나 기본값 파라미터처럼 표현이 까다로운 클래스는 그 클래스만 리플렉션으로 넘긴다. 같은 픽스처를 두 경로로 만들어 결과를 비교하는 테스트가 있다.
- **핸들러 호출 코드는 호출만 바꾼다**: 인자 해석, 검증, 반환값 쓰기는 지금 코드 그대로이고, `Method.invoke` 자리에 생성된 람다가 들어간다. 키는 `바이너리클래스이름#함수(파라미터이름들)` 이고, 기본값 파라미터는 빠진 조합마다 이름 있는 인자 호출을 만든다(최대 8가지). private 함수, 타입 변수, vararg, 기본값 4개 이상은 리플렉션으로 남긴다. `vaxcer.di.mode=reflection` 이면 생성 코드를 쓰지 않는다. 스캔 패키지에 생성 정의가 있으면 클래스패스 스캔을 하지 않으므로, 컴포넌트는 KSP 를 적용한 모듈에 있어야 한다.
- **요청 본문 스트리밍은 라우트 단위로 정한다**: 요청 헤더가 도착했을 때 라우트를 찾아, 핸들러가 스트리밍 본문을 받으면 aggregator 를 거치지 않는다. 나머지 라우트는 지금처럼 `max-content-length` 안에서 모아 받으므로 `HttpRequest.body` 는 그대로 동기 값이다.
- **본문 백프레셔는 소켓 읽기로**: 읽지 않은 본문이 1MB 를 넘으면 소켓 읽기를 멈추고 256KB 아래에서 다시 읽는다. 파이프라이닝 큐도 읽기를 멈추므로 두 이유를 따로 관리한다(`ReadGate`).
- **본문을 다 읽지 않고 응답하면**: 남은 본문을 2MB 까지 받아서 버리고 연결을 유지한다. Content-Length 로 그보다 크다고 알면 바로 닫고, chunked 는 버리다가 2MB 를 넘거나 5초 안에 끝나지 않으면 닫는다. 스트리밍 응답은 업로드를 읽으며 만들어질 수 있으므로 응답을 다 보낸 뒤에 판단한다.
- **네이티브 이미지는 KSP 를 전제로 한다**: 클래스패스 스캔은 네이티브에서 할 수 없으므로, 네이티브 이미지 안에서 생성 정의가 없으면 바로 실패시킨다. `@HttpClient` 인터페이스 목록도 KSP 가 만든다. 앱 메타데이터는 시그니처에서 닿는 타입만 적는다(컴포넌트, 핸들러 파라미터와 반환 타입, 그 프로퍼티 타입을 재귀로). logback 메타데이터는 logback 이 있을 때만 적용되게 조건을 건다.
- **네이티브 이미지에서 transport=auto 는 NIO**: epoll/kqueue 는 실행할 때마다 native 라이브러리를 임시 파일로 꺼내야 해서 시작이 수백 ms 늦어진다(macOS 측정: NIO 19ms, kqueue 250ms 이상). 명시하면 그대로 쓴다.
- **HEAD 자동 처리**: HEAD 핸들러가 없으면 GET 핸들러를 쓰고 본문만 뺀다.
- **커넥션당 순차 처리**: HTTP/1.1 파이프라이닝 응답 순서를 위해 한 커넥션의 요청은 하나씩 처리하고 나머지는 큐에 쌓는다. 큐가 차면 읽기를 멈춘다.
