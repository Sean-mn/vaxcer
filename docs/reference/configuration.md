---
description: vaxcer 가 읽는 모든 설정 키와 기본값
---

# 설정 레퍼런스

이 레퍼런스는 `v1.2.0` 이후 소스의 설정 키를 설명합니다. 프레임워크가 읽는 키는 모두 `vaxcer.`로 시작합니다.

## vaxcer.server {#server}

| 키 | 기본값 | 설명 |
|---|---|---|
| `vaxcer.server.host` | `0.0.0.0` | 바인딩 주소 |
| `vaxcer.server.port` | `8080` | `0`을 지정하면 사용 가능한 포트를 자동으로 선택 |
| `vaxcer.server.io-threads` | `0` | 이벤트 루프 스레드 수. `0`이면 코어 수의 2배 |
| `vaxcer.server.transport` | `auto` | `auto`, `nio`, `epoll`, `kqueue`, `io_uring`. 네이티브 이미지에서 `auto`는 `nio` |
| `vaxcer.server.max-content-length` | `10MB` | 일반 요청 본문 최대 크기. 넘으면 413 |
| `vaxcer.server.max-streaming-content-length` | 없음 | 스트리밍 본문 최대 크기 |
| `vaxcer.server.shutdown-grace-period` | `10s` | 종료 시 처리 중인 요청을 기다리는 시간 |
| `vaxcer.server.cors.enabled` | `false` | |
| `vaxcer.server.cors.allowed-origins` | `[*]` | |
| `vaxcer.server.cors.allowed-methods` | `[GET, HEAD, POST]` | |
| `vaxcer.server.cors.allowed-headers` | `[*]` | |
| `vaxcer.server.cors.exposed-headers` | `[]` | |
| `vaxcer.server.cors.allow-credentials` | `false` | |
| `vaxcer.server.cors.max-age` | `30m` | |

## vaxcer

| 키 | 기본값 | 설명 |
|---|---|---|
| `vaxcer.profiles.active` | 없음 | 활성화할 프로필 이름의 배열 또는 쉼표로 구분한 문자열 |
| `vaxcer.blocking.threads` | `64` | `@Blocking`, `blocking { }` 워커 풀 크기 |
| `vaxcer.blocking.detection` | `true` | 이벤트 루프 블로킹 감지 |
| `vaxcer.blocking.warn-threshold` | `200ms` | 이벤트 루프에서 코루틴이 중단 없이 실행될 때 경고를 기록하는 기준 시간 |
| `vaxcer.di.mode` | `auto` | `auto`: KSP 생성 정의가 있으면 사용. `generated`: 생성 정의만. `reflection`: 생성 코드를 쓰지 않음 |

## vaxcer.http.client {#http-client}

| 키 | 기본값 | 설명 |
|---|---|---|
| `vaxcer.http.client.connect-timeout` | `5s` | |
| `vaxcer.http.client.read-timeout` | `30s` | 요청 시작부터 응답 헤더 수신까지(JDK 25) 또는 본문 수신 완료까지(JDK 26 이상)의 제한 시간 |
| `vaxcer.http.client.propagate-request-id` | `true` | 요청 처리 중이면 `X-Request-Id` 전달 |
| `vaxcer.http.client.follow-redirects` | `true` | |

## vaxcer.data {#data}

SQL, Redis, Kafka는 `vaxcer.data` 아래에 각각의 설정을 둡니다. 사용하는 모듈의 연결 정보만 지정하세요. 환경 변수로는 `VAXCER_DATA_DATASOURCE_URL`, `VAXCER_DATA_REDIS_URL`, `VAXCER_DATA_KAFKA_BOOTSTRAPSERVERS`로 연결 대상을 지정할 수 있습니다.

### vaxcer.data.datasource (vaxcer-data) {#data-datasource}

| 키 | 기본값 | 설명 |
|---|---|---|
| `vaxcer.data.datasource.url` | | `r2dbc:postgresql://`, `r2dbc:mysql://`, `r2dbc:mariadb://`. `jdbc:`로 시작해도 됩니다. 없으면 모듈이 꺼집니다 |
| `vaxcer.data.datasource.username` | | |
| `vaxcer.data.datasource.password` | | |
| `vaxcer.data.datasource.fail-fast` | `true` | 시작할 때 데이터베이스 연결을 확인하고 실패하면 애플리케이션 시작을 중단 |
| `vaxcer.data.datasource.pool.initial-size` | `2` | |
| `vaxcer.data.datasource.pool.max-size` | `10` | |
| `vaxcer.data.datasource.pool.max-idle-time` | `30m` | |
| `vaxcer.data.datasource.pool.max-acquire-time` | `5s` | 풀에서 연결을 얻을 때까지 기다리는 최대 시간 |
| `vaxcer.data.datasource.pool.validation-query` | 없음 | 연결 검증에 사용할 SQL. 비워 두면 드라이버의 검증 기능을 사용 |

### vaxcer.data.redis (vaxcer-data-redis) {#data-redis-vaxcer-data-redis}

| 키 | 기본값 | 설명 |
|---|---|---|
| `vaxcer.data.redis.url` | | `redis://host:6379/0`, `rediss://`는 TLS, `redis://:password@host`. 없으면 모듈이 꺼집니다 |
| `vaxcer.data.redis.timeout` | `5s` | 명령 시간 제한 |
| `vaxcer.data.redis.client-name` | 없음 | `CLIENT SETNAME` |
| `vaxcer.data.redis.fail-fast` | `true` | 시작 시 연결을 확인합니다. `false`이면 첫 사용 시 연결하고, 실패하면 다음 호출에서 다시 시도합니다. |

### vaxcer.data.kafka (vaxcer-data-kafka) {#data-kafka-vaxcer-data-kafka}

| 키 | 기본값 | 설명 |
|---|---|---|
| `vaxcer.data.kafka.bootstrap-servers` | 없음 | Kafka를 켜고 기본 브로커 주소를 지정합니다. 주소 목록과 쉼표 구분 문자열을 받습니다. |
| `vaxcer.data.kafka.shutdown-timeout` | `10s` | 종료 시 진행 중인 핸들러를 기다리는 시간. 이후 취소를 요청하고 정리를 기다립니다. |
| `vaxcer.data.kafka.retry-backoff` | `1s` | 핸들러 실패 후 같은 파티션에서 재시도할 때까지의 시간. 0 이상의 유한한 값입니다. |
| `vaxcer.data.kafka.client-properties` | 빈 맵 | 공통 Kafka 속성. `"security.protocol" = "SSL"`처럼 원래 이름을 씁니다. |
| `vaxcer.data.kafka.producer-properties` | 빈 맵 | 발행자 전용 Kafka 속성. `compression.type`, `linger.ms`, `acks` 등을 지정합니다. 같은 키는 공통 값보다 우선합니다. |
| `vaxcer.data.kafka.consumer-properties` | 빈 맵 | 소비자 전용 Kafka 속성. `fetch.min.bytes` 등을 지정합니다. 일반 구독은 `isolation.level`, `auto.offset.reset`도 선택할 수 있습니다. 같은 키는 공통 값보다 우선합니다. |

발행 확인과 관리형 구독의 오프셋 규칙은 [MQ와 Kafka](../guide/messaging)를 참고하세요.

## vaxcer.metrics (vaxcer-matric) {#metrics-vaxcer-matric}

| 키 | 기본값 | 설명 |
|---|---|---|
| `vaxcer.metrics.enabled` | `false` | HTTP·메시지 계측과 Prometheus 수집 경로 등록 |
| `vaxcer.metrics.path` | `/metrics` | 수집기가 읽는 고정 GET 경로 |
| `vaxcer.metrics.jvm` | `true` | JVM 메모리·가비지 컬렉션·스레드 계측 |

## vaxcer.security (vaxcer-security) {#security-vaxcer-security}

| 키 | 기본값 | 설명 |
|---|---|---|
| `vaxcer.security.enabled` | `false` | 실제 매칭한 라우트에 접근 정책 적용 |
| `vaxcer.security.issuer` | 필수 | 신뢰할 JWT 발급자 |
| `vaxcer.security.audience` | 필수 | 이 API를 식별하는 대상 값 |
| `vaxcer.security.jwks-uri` | 필수 | 공개 서명 키를 제공하는 HTTPS 주소 |
| `vaxcer.security.roles-claim` | `roles` | 역할 목록을 읽을 클레임 이름 |
| `vaxcer.security.routes` | 빈 목록 | 등록 메서드·경로 패턴별 접근 정책. 목록에 없는 핸들러는 접근을 거부합니다. |

정책 설정 예시는 [인증과 인가](../guide/security)를 참고하세요.
