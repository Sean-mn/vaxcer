# Prometheus 메트릭

아래 설정을 사용하려면 `v1.2.0` 이후 소스 트리에서 메트릭 모듈을 추가하세요.

```kotlin
implementation(project(":vaxcer-matric"))
```

모듈을 추가한 뒤 `runVaxcer`로 시작합니다. 메트릭은 기본으로 꺼져 있습니다.

```toml
[vaxcer.metrics]
enabled = true
path = "/metrics"
jvm = true
```

Prometheus의 scrape 대상에 서버 주소와 경로를 지정합니다. 보안 모듈을 사용하면 수집기에 해당 GET 경로를 읽을 권한을 부여하세요. 응답 형식은 수집기의 `Accept` 헤더를 따릅니다.

| 지표 | 용도 |
|---|---|
| `vaxcer_http_request_duration_seconds` | 요청이 디스패치된 시점부터 마지막 쓰기 완료 또는 연결 종료까지 측정합니다. 요청 수는 히스토그램의 `_count`로 조회합니다. |
| `vaxcer_message_attempts_total` | 구독 그룹·목적지별 성공 및 실패 횟수를 집계합니다. 재시도도 한 번의 시도로 셉니다. |
| `vaxcer_message_age_seconds` | 성공적으로 처리한 시각과 Kafka 레코드 시각의 차이입니다. 일반 구독과 SQL projection 모두 기록합니다. |
| `vaxcer_message_offset_lag` | 구독·파티션별로 마지막 처리 위치와 Kafka 끝 오프셋의 차이를 주기적으로 측정합니다. 메시지 압축 등으로 오프셋에 빈 구간이 있을 수 있습니다. |
| `jvm_*` | JVM의 메모리, 스레드, 가비지 컬렉션 정보를 제공합니다. |

HTTP 라벨은 등록된 경로 패턴을 사용합니다. 경로 매칭 전 종료되면 `UNMATCHED`, 전송이 중단되면 `outcome="incomplete"`를 기록합니다. Netty가 디스패치 전에 거부한 요청은 이 지표의 범위 밖입니다. 메시지 나이는 처리된 레코드에서 측정하므로 대기 중인 레코드 수를 나타내지 않습니다.

자체 지표는 생성자로 주입한 `io.prometheus.metrics.model.registry.PrometheusRegistry`에 등록합니다. 프레임워크 지표와 같은 응답에서 조회할 수 있습니다.
