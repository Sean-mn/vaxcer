---
description: vaxcer 의 설계 결정과 이유
---

# 설계 결정

## 실행

- Netty 를 쓴다. HTTP 파싱과 연결 관리는 직접 만들지 않고 `HttpServer` 인터페이스 뒤에 둔다.
- 핸들러는 이벤트루프에서 실행한다. suspend 가 아닌 함수도 마찬가지다. 스레드 전환 비용을 기본으로 내지 않고, 블로킹 코드만 `@Blocking` 으로 워커 풀에 보낸다. 표시를 빠뜨린 곳은 블로킹 감지가 찾는다.
- 블로킹 감지는 이벤트루프에서 도는 코루틴 조각의 실행 시간만 잰다. 큐 대기 시간은 재지 않으므로 고부하만으로는 경고가 나지 않는다. 에이전트가 필요 없어 운영에서 켜 둔다.
- 요청 컨텍스트는 ThreadLocal 대신 `CoroutineContext` 로 전달한다.
- 한 연결의 요청은 하나씩 처리하고 나머지는 큐에 쌓는다. HTTP/1.1 파이프라이닝 응답 순서를 지키기 위해서다. 큐가 차면 소켓 읽기를 멈춘다.
- `transport=auto` 는 Linux 에서 epoll, macOS 에서 kqueue 다. io_uring 은 커널 버전에 민감해서 지정해야 켠다.

## 웹

- 요청 처리 경로에서 kotlin-reflect 를 쓰지 않는다. 인자 바인더와 호출기는 시작할 때 만든다. KSP 가 없으면 Java `Method` 를 직접 부른다(suspend 는 continuation 을 넘기고, 기본값 파라미터는 컴파일러가 만든 `$default` 메서드를 비트마스크로 부른다). KSP 가 있으면 생성된 람다가 함수를 직접 부른다.
- 필수 여부는 Kotlin 타입으로 정한다. nullable 이면 선택, 기본값이 있으면 기본값, 둘 다 아니면 400. `required` 속성은 없다.
- 어노테이션 없는 단순 타입 파라미터는 쿼리 파라미터다. 복합 타입은 어노테이션이 없으면 시작할 때 실패한다.
- 경로의 끝 슬래시와 빈 세그먼트는 무시한다.
- 프레임워크가 내는 4xx 는 그 타입을 직접 선언한 `@ExceptionHandler` 만 받는다. `Exception` 핸들러가 404 를 500 으로 덮어쓰지 않게 하기 위해서다.
- 필터는 라우팅 전 모든 요청에, 인터셉터는 컨트롤러 핸들러에만 적용한다. 인터셉터의 `appliesTo` 는 시작할 때 평가한다.
- Bean Validation 은 hibernate-validator 가 있을 때만 켜진다. EL 구현이 없으면 `ParameterMessageInterpolator` 를 쓴다.
- 스트리밍 응답 형식은 `Accept` 로 정한다. 같은 `Flow` 핸들러가 JSON 배열, NDJSON, SSE 를 낸다.
- 요청 본문 스트리밍은 라우트 단위로 정한다. 요청 헤더가 도착하면 라우트를 찾아, 스트리밍 본문을 받는 핸들러면 본문을 모으지 않는다. 나머지 라우트의 `HttpRequest.body` 는 동기 값으로 남는다.
- HTTP 클라이언트는 JDK `HttpClient` 위에 만들었다. 의존성이 늘지 않고 HTTP/2 와 연결 재사용을 지원한다.
- 선언형 클라이언트는 컨트롤러 어노테이션을 그대로 쓴다.

## DI 와 설정

- 빈 정의를 `BeanDefinition` 으로 추상화해서 리플렉션 경로와 KSP 생성 경로가 같은 컨테이너를 쓴다. 두 경로로 같은 픽스처를 만들어 결과를 비교하는 테스트가 있다.
- 모든 빈은 싱글턴이고 시작할 때 만든다. 주입 실패를 요청 시점이 아니라 시작 시점에 드러내기 위해서다.
- 프레임워크 기본 빈(`JsonMapper`, `JsonCodec`, `ErrorHandler`, `WebClient`)은 같은 타입의 빈을 만들면 빠진다.
- 선택 모듈은 ServiceLoader 로 찾는다. 모듈을 추가하고 설정하면 빈이 생긴다. starter 계층은 없다.
- 서버 설정은 코드 값이 설정 파일과 환경변수보다 우선한다. 테스트의 `port = 0` 이 CI 의 `SERVER_PORT` 에 흔들리지 않게 하기 위해서다.
- 높은 우선순위 소스가 리스트를 정의하면 통째로 바꾼다.
- YAML 은 snakeyaml-engine 으로 읽고 자체 바인더로 바인딩한다. core 가 Jackson 에 의존하지 않고, 오류 메시지에 전체 키 경로를 담는다.

## 데이터

- R2DBC 를 쓴다. 세 DB 모두 드라이버가 있는 표준 SPI 이고, 같은 계약 테스트를 세 DB 컨테이너에서 돌린다.
- ORM 대신 이름 있는 파라미터와 data class 매핑을 쓴다.
- 트랜잭션은 `db.transactional { }` 이고 커넥션을 코루틴 컨텍스트로 전달한다. `@Transactional` 은 프록시가 필요해서 없다.
- Lettuce 코루틴 API 가 실험 단계라 자주 쓰는 명령을 `RedisOperations` 로 감쌌다. 사용자 코드에 opt-in 을 강요하지 않는다.

## 빌드

- KSP 생성물은 리플렉션 경로와 같은 core 코드(조건, `@Value`, 설정 바인딩)를 호출하고, 생성자와 함수 호출만 직접 한다.
- 네이티브 이미지는 KSP 를 전제로 한다. 앱 메타데이터는 시그니처에서 닿는 타입만 적는다. logback 메타데이터는 logback 이 있을 때만 적용되도록 조건을 건다.
- 네이티브 이미지에서 `transport=auto` 는 NIO 다. macOS 측정에서 NIO 는 19ms, kqueue 는 250ms 이상 걸렸다.
