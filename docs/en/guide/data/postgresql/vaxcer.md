---
description: Read PostgreSQL JSONB columns and bind query parameters with vaxcer-data
---

# Use vaxcer with PostgreSQL

Add the SQL module and PostgreSQL R2DBC driver to `build.gradle.kts`, then [configure the PostgreSQL connection](./).

```kotlin
dependencies {
    implementation("io.github.vaxcer:vaxcer-data:1.4.0-SNAPSHOT")
    runtimeOnly("org.postgresql:r2dbc-postgresql:1.1.3.RELEASE")
}
```

## Read a JSONB column

This example uses an `events` table with an `id BIGINT` primary key and a nullable `payload JSONB` column. When you call `bind("id", id)`, vaxcer converts `:id` to the PostgreSQL marker `$1`.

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

If no row matches, `find` returns `null`. If the row has a SQL `NULL` in `payload`, `Event.payload` is `null`. A row containing the JSON literal `null` yields `SqlJson("null")`. [Table mappings](/en/reference/data-access#table-mapping) · [SQL queries](/en/reference/data-access#sql)

## Indexed binding

If your SQL already uses PostgreSQL markers such as `$1` and `$2`, bind each value by index.

```kotlin
suspend fun updatePayload(db: DatabaseClient, id: Long, payload: SqlJson?): Long =
    db.sql("UPDATE events SET payload = $1::jsonb WHERE id = $2")
        .bindNullable(0, payload).bind(1, id).execute()
```

Index `0` corresponds to `$1`. Bind each number once, even if it occurs several times. An indexed `SqlJson` binds as text, so the SQL uses an explicit `::jsonb` cast. [Indexed binding](/en/reference/data-access#indexed-bindings)
