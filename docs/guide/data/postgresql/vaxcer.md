---
description: vaxcer-data로 PostgreSQL의 JSONB 열을 읽고 쿼리 파라미터를 바인딩하기
---

# Vaxcer로 PostgreSQL 사용하기

`build.gradle.kts`에 SQL 모듈과 PostgreSQL R2DBC 드라이버를 추가하고 [PostgreSQL 연결](./)을 설정하세요.

```kotlin
dependencies {
    implementation("io.github.vaxcer:vaxcer-data:1.4.0-SNAPSHOT")
    runtimeOnly("org.postgresql:r2dbc-postgresql:1.1.3.RELEASE")
}
```

## JSONB 열 조회

다음 예제는 기본 키 `id BIGINT`와 `NULL`을 허용하는 `payload JSONB` 열이 있는 `events` 테이블을 사용합니다. `bind("id", id)`로 값을 전달하면 Vaxcer가 `:id`를 PostgreSQL의 `$1`로 변환합니다.

```kotlin
import io.vaxcer.core.Repository
import io.vaxcer.data.DatabaseClient
import io.vaxcer.data.SqlJson

data class Event(val id: Long, val payload: SqlJson?)

@Repository
class EventRepository(private val db: DatabaseClient) {
    suspend fun find(id: Long): Event? =
        db.sql("SELECT id, payload FROM events WHERE id = :id")
            .bind("id", id).mapTo<Event>().oneOrNull()
}
```

행이 없으면 `find`는 `null`을 반환합니다. 행의 `payload`가 SQL `NULL`이면 `Event.payload`가 `null`입니다. JSON 리터럴 `null`을 저장한 행에서는 `SqlJson("null")`을 받습니다. [테이블 매핑](/reference/data-access#table-mapping) · [SQL 조회](/reference/data-access#sql)

## 위치 바인딩

기존 PostgreSQL 쿼리에 `$1`, `$2`가 있으면 각 값의 위치를 지정하세요.

```kotlin
suspend fun updatePayload(db: DatabaseClient, id: Long, payload: SqlJson?): Long =
    db.sql("UPDATE events SET payload = $1::jsonb WHERE id = $2")
        .bindNullable(0, payload).bind(1, id).execute()
```

인덱스 `0`은 `$1`에 대응합니다. 같은 번호가 여러 번 나오면 한 번만 바인딩하세요. 위치로 바인딩한 `SqlJson`은 드라이버에 문자열로 전달되므로 SQL에 `::jsonb` 캐스트를 지정합니다. [위치 바인딩](/reference/data-access#indexed-bindings)

## 복합 기본 키로 삽입하거나 갱신하기 {#upsert}

`account_channel_notification` 테이블에서 `(account_id, channel_id)`를 기본 키로 사용합니다. `settings`는 `jsonb`, `changed_at`은 기본값이나 BEFORE 트리거가 채우는 `timestamptz` 열입니다. 삽입할 열만 지정하세요.

```kotlin
data class Notification(
    val accountId: Long,
    val channelId: Long,
    val settings: SqlJson,
    val changedAt: java.time.Instant,
)

suspend fun save(db: DatabaseClient, account: Long, channel: Long, settings: SqlJson): Notification {
    val table = db.table("account_channel_notification", primaryKey = listOf(Notification::accountId, Notification::channelId))
    return table.upsertReturning(update = listOf(Notification::settings)) {
        set(Notification::accountId, account)
        set(Notification::channelId, channel)
        set(Notification::settings, settings)
    }
}
```

같은 키로 다시 호출하면 `settings`를 갱신합니다. PostgreSQL은 `RETURNING`으로 `changedAt`을 포함한 전체 행을 반환합니다. 타입이 있는 JSON 프로퍼티에는 매핑에 등록한 코덱을 적용합니다. 다른 고유 제약 조건을 사용하려면 해당 프로퍼티를 `conflict = listOf(...)`로 지정하세요. 충돌 기준 열과 갱신할 열은 삽입 값에도 포함해야 합니다.

## 여러 트랜잭션에서 같은 PostgreSQL 세션 사용하기 {#session}

작업 전체에 쓸 연결을 한 번 빌려 `sql`과 `transactional`에 전달하세요. 아래 코드는 두 트랜잭션의 안팎에서 PostgreSQL이 같은 백엔드 PID를 반환하는지 확인합니다.

```kotlin
db.withConnection { session ->
    val pid = db.sql(session, "SELECT pg_backend_pid()").mapTo<Int>().one()
    repeat(2) {
        db.transactional(session) {
            check(db.sql("SELECT pg_backend_pid()").mapTo<Int>().one() == pid)
        }
        check(db.sql(session, "SELECT pg_backend_pid()").mapTo<Int>().one() == pid)
    }
}
```
