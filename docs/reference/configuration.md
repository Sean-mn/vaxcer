---
description: vaxcer 가 읽는 모든 설정 키와 기본값
---

# 설정 레퍼런스

## server

| 키 | 기본값 | 설명 |
|---|---|---|
| `server.host` | `0.0.0.0` | 바인딩 주소 |
| `server.port` | `8080` | `0`을 지정하면 사용 가능한 포트를 자동으로 선택 |
| `server.io-threads` | `0` | 이벤트 루프 스레드 수. `0`이면 코어 수의 2배 |
| `server.transport` | `auto` | `auto`, `nio`, `epoll`, `kqueue`, `io_uring`. 네이티브 이미지에서 `auto`는 `nio` |
| `server.max-content-length` | `10MB` | 일반 요청 본문 최대 크기. 넘으면 413 |
| `server.max-streaming-content-length` | 없음 | 스트리밍 본문 최대 크기 |
| `server.shutdown-grace-period` | `10s` | 종료 시 처리 중인 요청을 기다리는 시간 |
| `server.cors.enabled` | `false` | |
| `server.cors.allowed-origins` | `[*]` | |
| `server.cors.allowed-methods` | `[GET, HEAD, POST]` | |
| `server.cors.allowed-headers` | `[*]` | |
| `server.cors.exposed-headers` | `[]` | |
| `server.cors.allow-credentials` | `false` | |
| `server.cors.max-age` | `30m` | |

## vaxcer

| 키 | 기본값 | 설명 |
|---|---|---|
| `vaxcer.profiles.active` | 없음 | 활성화할 프로필 이름을 쉼표로 구분 |
| `vaxcer.blocking.threads` | `64` | `@Blocking`, `blocking { }` 워커 풀 크기 |
| `vaxcer.blocking.detection` | `true` | 이벤트 루프 블로킹 감지 |
| `vaxcer.blocking.warn-threshold` | `200ms` | 이벤트 루프에서 코루틴이 중단 없이 실행될 때 경고를 기록하는 기준 시간 |
| `vaxcer.di.mode` | `auto` | `auto`: KSP 생성 정의가 있으면 사용. `generated`: 생성 정의만. `reflection`: 생성 코드를 쓰지 않음 |

## http.client

| 키 | 기본값 | 설명 |
|---|---|---|
| `http.client.connect-timeout` | `5s` | |
| `http.client.read-timeout` | `30s` | 요청 전체 시간 제한 |
| `http.client.propagate-request-id` | `true` | 요청 처리 중이면 `X-Request-Id` 전달 |
| `http.client.follow-redirects` | `true` | |

## datasource (vaxcer-data)

| 키 | 기본값 | 설명 |
|---|---|---|
| `datasource.url` | | `r2dbc:postgresql://`, `r2dbc:mysql://`, `r2dbc:mariadb://`. `jdbc:`로 시작해도 됩니다. 없으면 모듈이 꺼집니다 |
| `datasource.username` | | |
| `datasource.password` | | |
| `datasource.fail-fast` | `true` | 시작할 때 데이터베이스 연결을 확인하고 실패하면 애플리케이션 시작을 중단 |
| `datasource.pool.initial-size` | `2` | |
| `datasource.pool.max-size` | `10` | |
| `datasource.pool.max-idle-time` | `30m` | |
| `datasource.pool.max-acquire-time` | `5s` | 풀에서 연결을 얻을 때까지 기다리는 최대 시간 |
| `datasource.pool.validation-query` | 없음 | 연결 검증에 사용할 SQL. 비워 두면 드라이버의 검증 기능을 사용 |

## redis (vaxcer-redis)

| 키 | 기본값 | 설명 |
|---|---|---|
| `redis.url` | | `redis://host:6379/0`, `rediss://`는 TLS, `redis://:password@host`. 없으면 모듈이 꺼집니다 |
| `redis.timeout` | `5s` | 명령 시간 제한 |
| `redis.client-name` | 없음 | `CLIENT SETNAME` |
