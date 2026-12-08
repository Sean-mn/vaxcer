---
description: 메시지 발행과 구독, Kafka 소비자 그룹과 오프셋
---

# MQ와 Kafka

`vaxcer-core`는 `io.vaxcer.messaging` 패키지에 메시지 형식과 발행·구독 인터페이스를 제공합니다. 메트릭 모듈도 이 API로 처리 결과와 지연을 관측합니다. Kafka 발행·구독을 쓰는 앱은 `vaxcer-data-kafka` 하나만 추가하면 공통 API와 Kafka 클라이언트를 함께 사용할 수 있습니다.

아래 예제는 `v1.2.0` 이후 소스 트리를 기준으로 합니다. 공통 API를 쓰려고 `vaxcer-messaging`에 직접 의존하던 라이브러리는 해당 의존성을 `vaxcer-core`로 바꾸세요.

```kotlin
implementation(project(":vaxcer-data:vaxcer-data-kafka"))
```

실행 디렉터리의 `config/application.toml`에 브로커 주소를 지정하면 Kafka가 켜집니다. 나머지 값은 필요한 것만 추가하세요.

```toml
[vaxcer.data.kafka]
bootstrap-servers = ["localhost:9092"]
retry-backoff = "250ms"

[vaxcer.data.kafka.producer-properties]
"compression.type" = "lz4"
"linger.ms" = 10

[vaxcer.data.kafka.consumer-properties]
"auto.offset.reset" = "latest"
```

`vaxcer.data.kafka.bootstrap-servers`는 주소 목록이나 쉼표로 구분한 문자열을 받습니다. 공통 TLS·SASL 설정은 `vaxcer.data.kafka.client-properties`에 둡니다. 발행자와 소비자가 서로 다른 자격 증명, 브로커 주소 또는 클라이언트 ID를 쓰면 각 역할의 속성 맵에 Kafka 키를 지정하세요. 같은 키는 역할별 값이 우선합니다. 프로필 파일에서는 바꿀 항목만 지정하면 됩니다.

발행기는 Kafka 기본값인 `acks=all`과 멱등 발행을 사용합니다. 리더의 확인만 기다리려면 `producer-properties`에 `acks = 1`을 넣으세요. 이 설정에서는 Kafka가 기본 멱등 발행을 끕니다. `"enable.idempotence" = true`를 명시하려면 `acks=all` 등 Kafka의 멱등 발행 조건을 충족해야 합니다. [Kafka 발행자 설정](https://kafka.apache.org/44/configuration/producer-configs/)

일반 구독은 기본적으로 커밋된 트랜잭션을 읽습니다. `consumer-properties`에서 `"isolation.level" = "read_uncommitted"`를 선택하면 중단된 트랜잭션의 레코드도 받을 수 있습니다. `"auto.offset.reset" = "latest"`는 유효한 커밋 위치가 없는 일반 구독을 파티션 끝에서 시작합니다. SQL projection은 항상 `read_committed`로 읽고 DB 체크포인트에서 재개합니다.

Vaxcer 관리형 구독은 구독 객체의 그룹 ID를 쓰며, 한 번에 한 레코드를 가져와 처리 후 커밋합니다. 이에 따라 `group.id`, `max.poll.records`, `enable.auto.commit`은 구독이 관리합니다. 기본 `MessagePublisher`는 브로커 응답을 기다리므로 `acks=0`을 거절합니다. 트랜잭션을 직접 관리하려면 애플리케이션에 발행기를 구현해 `MessagePublisher` Vaxel로 등록하세요. 기본 발행기는 `transactional.id`를 거절합니다.

## 메시지 발행

다음 예시는 브로커의 확인 응답을 받은 뒤 반환합니다. 키가 같은 메시지는 기본 파티셔너에서 같은 파티션으로 전송됩니다. 파티션 수가 바뀌면 키가 매핑되는 파티션도 바뀔 수 있습니다.

```kotlin
import io.vaxcer.core.Component
import io.vaxcer.messaging.Message
import io.vaxcer.messaging.MessagePublisher

@Component
class OrderEvents(private val publisher: MessagePublisher) {
    suspend fun created(orderId: String, json: String) {
        publisher.publish("orders", Message(payload = json.encodeToByteArray(), key = orderId.encodeToByteArray()))
    }
}
```

메시지는 바이트 배열과 순서가 있는 헤더 목록을 사용합니다. 같은 이름의 헤더를 여러 번 쓸 수 있습니다. null 본문으로 Kafka의 삭제 레코드(tombstone)를 발행할 수 있습니다. 파티션을 직접 선택하거나 브로커가 부여한 오프셋이 필요하면 `KafkaPublisher.send(ProducerRecord)`를 사용하세요. 전송 중 호출이 취소돼도 이미 브로커로 보낸 레코드는 남을 수 있습니다.

## 구독

`MessageSubscription`을 Vaxel로 등록하세요. 같은 토픽을 읽는 같은 그룹의 인스턴스들이 파티션을 나눠 처리합니다. 독립적으로 전체 토픽을 읽을 구독은 다른 그룹 이름을 사용하세요.

```kotlin
import io.vaxcer.core.Component
import io.vaxcer.messaging.Message
import io.vaxcer.messaging.MessageSubscription

@Component
class OrderListener(private val orders: Orders) : MessageSubscription {
    override val destination = "orders"
    override val group = "order-fulfillment"

    override suspend fun handle(message: Message) {
        val payload = message.payload ?: return
        orders.apply(payload.decodeToString())
    }
}
```

소비자는 HTTP 서버가 시작된 뒤 동작합니다. 각 구독은 한 번에 한 레코드를 처리합니다. 핸들러가 실행되는 동안에도 그룹 재할당을 확인합니다. 일반 구독은 핸들러가 정상 반환한 뒤 다음 오프셋을 커밋합니다.

핸들러가 실패하면 해당 파티션을 `vaxcer.data.kafka.retry-backoff` 동안 멈춘 뒤 같은 레코드를 다시 읽습니다. 기본 대기 시간은 1초입니다. 이 시간에도 다른 파티션의 레코드를 처리하고 커밋할 수 있습니다. 실패한 파티션의 후속 레코드는 앞선 레코드가 성공해야 처리됩니다. 재시도 중 파티션을 반납하면 새 소유자가 저장된 위치에서 재개합니다. 처리 직후 프로세스 종료나 재할당이 발생하면 같은 레코드를 다시 처리할 수 있으므로, 결제 같은 외부 작업에는 중복을 판별할 키가 필요합니다.

네트워크 장애나 커밋 시점의 재할당은 재접속해 처리합니다. 잘못된 인증·인가, 복구할 수 없는 오프셋, 지원하지 않는 브로커 버전은 해당 구독을 정지하고 오류를 기록합니다. 원인을 바로잡은 뒤 앱을 다시 시작하세요.

재할당으로 처리 중인 파티션을 반납하면 핸들러를 취소합니다. 앱 종료 시에는 진행 중인 핸들러가 `shutdown-timeout` 동안 완료되기를 기다립니다. 이 시간이 지나면 취소하고 정리를 기다립니다. 오래 실행하는 핸들러는 코루틴 취소에 응답해야 합니다.

`KafkaSubscription`은 토픽, 파티션, 오프셋, 타임스탬프를 포함한 Kafka의 `ConsumerRecord`를 전달합니다. SQL 조회 모델과 읽은 위치를 한 트랜잭션으로 저장하는 방법은 [Kafka projection](./kafka-projection)을 참고하세요. 메트릭 연동에는 `MessageObserver`를 Vaxel로 등록하세요. `SubscriptionLagObserver`를 등록하면 약 10초마다 각 파티션에서 읽을 수 있는 끝 오프셋과 마지막으로 처리한 다음 오프셋의 차이도 얻습니다. 오프셋 사이에는 빈 번호가 있을 수 있습니다. 할당을 반납하면 관측자에게 null을 보냅니다.

### 파티션 할당과 외부 체크포인트 {#partition-lifecycle}

`KafkaSubscription.rebalanceListener`에 Kafka의 `ConsumerRebalanceListener`를 지정하면 구독별로 파티션 할당, 반납, 소유권 상실을 처리할 수 있습니다. 할당 콜백은 체크포인트를 읽기 전에 실행됩니다. 반납과 소유권 상실 때는 해당 파티션의 실행 중인 핸들러에 취소를 요청한 뒤 콜백을 호출합니다. 콜백은 poll 스레드에서 실행되므로 짧게 유지하세요.

체크포인트 저장소를 직접 관리하려면 `KafkaCheckpointSubscription`을 구현하세요. `nextOffset(partition)`은 다음에 읽을 오프셋을, 첫 할당에서는 필요에 따라 `null`을 반환합니다. `null`이면 보존된 첫 오프셋에서 시작합니다. `handle`은 데이터 변경과 다음 오프셋을 저장한 뒤 반환해야 합니다.

Kafka의 그룹 지연 모니터링도 사용하려면 해당 구독에서 `commitOffsetsToKafka = true`로 지정하세요. 할당을 받으면 모든 시작 위치를 검증한 뒤 Kafka에 한 번에 커밋합니다. 이후에는 핸들러가 성공할 때마다 다음 오프셋을 커밋합니다. 재시작 때는 계속 외부 저장소에서 위치를 읽습니다.
