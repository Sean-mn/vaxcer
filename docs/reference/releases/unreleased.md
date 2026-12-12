---
description: OpenAPI 3.2, Flyway 마이그레이션, HTTP 파라미터 검증
---

# 미출시 변경 사항 (1.4.0-SNAPSHOT)

`main`에는 1.3.0 이후의 변경 사항이 들어 있습니다. 이 기능을 사용하려면 `main`에서 빌드하거나 해당 변경을 포함한 스냅샷을 사용하세요. [개발 스냅샷 사용 방법](../../guide/getting-started#development-snapshot)

- **로깅** — `vaxcer`가 Logback을 런타임 의존성으로 가져옵니다. 기존 앱이 다른 SLF4J 구현체를 쓰면 Logback을 제외하세요. [로깅 구현체 교체](../../guide/getting-started#replace-the-logging-provider)
- **OpenAPI** — 1.3.0에서는 첫 문서 요청 때 OpenAPI 3.1.0 문서를 생성했습니다. 이제 앱 시작 시 문서를 준비합니다. 3.1.0이 기본값이며 3.2.0과 3.2.1도 선택할 수 있습니다. 클래스패스의 JSON 파일을 그대로 제공하거나, 생성 문서에서 경로를 제외하고 요청·응답 스키마를 참조할 수 있습니다. [OpenAPI 가이드](../../guide/openapi)
- **컨트롤러** — 경로·쿼리 파라미터에 Jakarta Validation 제약을 적용할 수 있습니다. 정수나 열거형의 입력 형식까지 검사하려면 `@PathVariable` 또는 `@RequestParam`에 `strict = true`를 지정하세요. [요청 검증](../../guide/validation) · [파라미터 변환](../../guide/controllers)
- **SQL** — 서버가 요청을 받기 전에 Flyway 마이그레이션을 실행할 수 있습니다. KSP는 `@Repository` 인터페이스에 선언한 `@Select` 메서드의 구현을 생성합니다. [Flyway 설정](../../guide/data/flyway) · [SQL 저장소](../../guide/data/sql-repositories)
- **Kafka** — 토픽 ID와 파티션별 오프셋 범위를 조회할 수 있습니다. 기존 프로젝션에서 `verifyTopicId = true`를 켜려면 먼저 체크포인트에 `topic_id` 열을 추가하고 기존 행의 ID를 확인해 채우세요. 기본값은 `false`입니다. [토픽 조회](../../guide/messaging#topic-state) · [체크포인트 이관](../../guide/kafka-projection)
- **설정** — `[vaxcer.env]`에서 속성별로 환경 변수 이름을 지정할 수 있습니다. [환경 변수 연결](../../guide/configuration#env-bindings)
- **백그라운드 작업** — `fixedDelayWorker`는 작업이 끝난 뒤 지정한 시간만큼 기다립니다. `cronWorker`는 지정한 시간대에서 cron 식과 일치하는 시각에 실행합니다. [백그라운드 작업 가이드](../../guide/background-jobs)
- **WebClient** — `retrieveNdjson<T>()`로 응답을 한 레코드씩 읽습니다. 수집을 중단하면 HTTP 구독도 취소됩니다. [NDJSON 응답 읽기](../../guide/http-client#ndjson)
- **요청 횟수 제한** — 컨트롤러 메서드에 `@RateLimit`을 붙이거나 여러 경로에 `RateLimitFilter`를 적용할 수 있습니다. [429 응답과 재시도 시간](../../guide/rate-limiting#http-429)
- **조회 캐시** — 서비스에 `Cache<K, V>`를 주입하고 `@Configuration` 팩토리 메서드에서 로컬 캐시 또는 Redis를 선택할 수 있습니다. 로컬 캐시의 최대 항목 수와 만료 시간을 지정할 수 있습니다. [캐시 가이드](../../guide/local-cache)
- **Redis** — `RedisOperations.cache`로 여러 서버가 같은 키의 조회를 조율합니다. 키를 무효화하면 이전 조회가 결과를 저장하지 못합니다. 문자열 키에는 `RedisOperations.getOrLoad`와 `invalidate`도 사용할 수 있습니다. [Redis 캐시](../../guide/redis#named-cache)
- **Kafka 아웃박스** — 업무 데이터와 발행할 이벤트를 같은 SQL 트랜잭션에 저장합니다. 워커는 커밋된 이벤트를 Kafka로 발행합니다. [아웃박스 이벤트 발행](../../guide/kafka-outbox)
- **HTTP** — 중첩 경로는 상위 경로와 다른 변수 이름을 쓸 수 있습니다. 허용 출처를 목록으로 지정한 CORS 응답은 출처에 따라 캐시를 구분합니다. HTTP/1.0 스트리밍 응답은 길이를 모르면 연결을 닫아 본문의 끝을 알립니다. [라우팅](../../guide/controllers) · [CORS](../../guide/filters) · [스트리밍](../../guide/streaming)

[전체 버전 목록](../changelog)
