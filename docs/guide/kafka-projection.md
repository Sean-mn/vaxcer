---
description: Kafka 이벤트로 SQL 조회 모델을 갱신하고 파티션별 처리 위치에서 재개하는 방법
---

# Kafka SQL projection

`SqlKafkaProjection`은 Kafka 이벤트를 읽어 조회용 SQL 테이블에 반영합니다. 조회 테이블 변경과 다음 오프셋을 같은 DB 트랜잭션에 저장합니다. 예를 들어 매출을 더한 직후 애플리케이션이 종료돼도 재시작 때 같은 Kafka 레코드의 매출을 두 번 더하지 않습니다.

## 의존성과 테이블

`vaxcer-data-kafka-projection`과 사용할 DB의 R2DBC 드라이버를 추가하세요. `vaxcer.data.kafka.bootstrap-servers`에 Kafka 브로커 주소를, `vaxcer.data.datasource.url`에 조회 모델을 저장할 DB 주소를 지정하세요. [Kafka 가이드](./messaging) · [데이터베이스 가이드](./data)

애플리케이션을 시작하기 전에 DB 마이그레이션으로 다음 체크포인트 테이블을 만드세요.

```sql
CREATE TABLE vaxcer_projection_checkpoint (
    projection_name    VARCHAR(128) NOT NULL,
    projection_version INTEGER      NOT NULL,
    topic              VARCHAR(249) NOT NULL,
    partition_id       INTEGER      NOT NULL,
    owner_id           VARCHAR(36)  NOT NULL,
    next_offset        BIGINT,
    PRIMARY KEY (projection_name, projection_version, topic, partition_id)
);
```

PostgreSQL에서는 이 DDL을 그대로 쓸 수 있습니다. MySQL과 MariaDB에서는 닫는 괄호 뒤에 `ENGINE=InnoDB DEFAULT CHARACTER SET ascii COLLATE ascii_bin`을 지정하세요. Kafka는 토픽 이름의 대소문자를 구분합니다. 조회 테이블도 트랜잭션을 지원해야 합니다.

## 매출 집계 예제

이 예제에서 `sales` 토픽의 메시지 키는 상점 ID입니다. 값은 정수 금액을 10진수 문자열로 인코딩한 바이트입니다. PostgreSQL용 조회 테이블을 만드세요.

```sql
CREATE TABLE store_sales_v1 (
    store_id VARCHAR(128) PRIMARY KEY,
    amount BIGINT NOT NULL
);
```

```kotlin
import io.vaxcer.core.Configuration
import io.vaxcer.core.Vaxel
import io.vaxcer.data.DatabaseClient
import io.vaxcer.data.kafka.projection.SqlKafkaProjection

@Configuration
class SalesConfiguration {
    @Vaxel
    fun storeSales(database: DatabaseClient) =
        SqlKafkaProjection(name = "store-sales", topic = "sales", database = database) { db, record ->
            val store = requireNotNull(record.key()).decodeToString()
            val amount = requireNotNull(record.value()).decodeToString().toLong()
            db.sql("""
                INSERT INTO store_sales_v1 (store_id, amount) VALUES (:store, :amount)
                ON CONFLICT (store_id) DO UPDATE SET amount = store_sales_v1.amount + EXCLUDED.amount
            """).bind("store", store).bind("amount", amount).execute()
        }
}
```

같은 projection의 모든 인스턴스는 이름과 버전을 공유합니다. 위 예제의 Kafka 그룹은 `vaxcer.projection.store-sales.v1`입니다. 파티션을 처음 받으면 Kafka에 보존된 가장 이른 위치부터 읽습니다. 다시 할당받으면 DB에 저장한 다음 오프셋에서 시작합니다.

그룹 이름은 생성자의 `group = "sales-reporting"`으로 지정할 수 있습니다. 같은 projection을 실행하는 모든 인스턴스에 같은 그룹을 지정하세요. DB 체크포인트는 projection 이름, 버전, 토픽, 파티션으로 식별합니다. 그룹 이름을 바꿀 때는 두 그룹이 같은 체크포인트를 동시에 갱신하지 않도록 이전 그룹을 먼저 중지하세요.

기본값에서는 오프셋을 DB에만 저장합니다. 생성자에 `commitOffsetsToKafka = true`를 지정하면 파티션 할당 시 검증된 시작 위치와 각 DB 트랜잭션이 성공한 뒤의 다음 오프셋을 Kafka 그룹에도 기록합니다. 브로커 커밋에 실패해도 이미 완료한 DB 트랜잭션은 유지되며, 재할당 때 DB 위치에서 재개합니다. 파티션 수명주기 콜백은 `rebalanceListener`로 지정합니다. [구독 콜백](./messaging#partition-lifecycle)

처리 함수에는 트랜잭션에 참여하는 `DatabaseClient`가 전달됩니다. 같은 코루틴에서 이 클라이언트의 쓰기를 완료하세요. 처리 중 예외가 발생하면 조회 테이블과 오프셋을 함께 롤백합니다. 이전 소비자가 파티션을 뒤늦게 처리하려 해도 DB의 소유자 검사에서 쓰기를 거절합니다.

## 재구축과 보장 범위

- 모델을 다시 만들 때는 빈 조회 테이블을 준비하세요. 예를 들어 `store_sales_v2`를 만들고 `version = 2`인 projection이 이 테이블에 쓰도록 합니다. 새 버전이 따라잡으면 조회를 전환하세요. 버전만 올리고 기존 합계 테이블을 재사용하면 매출이 두 번 더해집니다.
- 재구축에는 조회 모델을 만들 만큼의 이벤트가 남아 있어야 합니다. Kafka 보존 기간, 토픽 압축, 토픽 재생성으로 이력이 사라지면 스냅샷이나 백업이 필요합니다. 토픽을 재생성한 뒤에는 이전 체크포인트를 재사용하지 마세요.
- 이 보장은 같은 DB에서 같은 Kafka 레코드를 반영하는 작업에 적용됩니다. 같은 업무 이벤트를 서로 다른 Kafka 오프셋으로 두 번 발행한 경우에는 업무 이벤트 ID로 중복을 처리하세요. 외부 HTTP 요청, 이메일, 다른 DB의 쓰기에는 별도 중복 처리나 아웃박스가 필요합니다.
- 인스턴스 간 처리 순서는 파티션별로 보장됩니다. 같은 키의 순서가 중요하면 발행할 때 그 키를 지정하세요. 애플리케이션이 실행되는 동안 체크포인트 행을 직접 편집하지 마세요.
