---
description: Update a SQL read model from Kafka events and resume from each partition's checkpoint
---

# Update a SQL read model from Kafka {#kafka-sql-projection}

`SqlKafkaProjection` consumes Kafka events and updates a SQL read model. It stores the table changes and the next offset in one database transaction. If the application stops just after adding a sale, it can restart without adding the amount from that record again.

## Dependencies and tables

Add `vaxcer-data-kafka-projection` and the R2DBC driver for your database. Set `vaxcer.data.kafka.bootstrap-servers` to your broker addresses and `vaxcer.data.datasource.url` to the database URL for the read model. [Kafka messaging](./messaging) · [Databases](./data/)

Create the following checkpoint table with a database migration before starting the application.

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

Use this DDL as written on PostgreSQL. On MySQL or MariaDB, add `ENGINE=InnoDB DEFAULT CHARACTER SET ascii COLLATE ascii_bin` after the closing parenthesis. Kafka topic names are case-sensitive. The read model table must also support transactions.

## Aggregate sales by store

In this example, the key of each message on `sales` is the store ID. The value contains the bytes of a decimal string representing a whole-number amount. Create the following read model table on PostgreSQL.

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

### Resume after partition assignment

Instances updating the same read model share the projection name and version. The example's default Kafka group is `vaxcer.projection.store-sales.v1`. Without a checkpoint, the projection reads from the earliest retained Kafka offset. With a checkpoint, it starts at the next offset stored in the database.

To set a group name, pass the same value to every instance, for example `group = "sales-reporting"`. The database identifies a checkpoint by projection name, version, topic, and partition. Stop the old group before changing groups. Otherwise, both groups can update the same checkpoint.

By default, offsets are stored only in the database. To record progress in the Kafka group as well, set `commitOffsetsToKafka = true` in the constructor. The projection commits the validated starting position to Kafka on partition assignment, then commits the next offset after each successful database transaction.

A failed broker commit leaves the completed database transaction intact. When the partition is assigned again, processing resumes from the database checkpoint. Use `rebalanceListener` for partition assignment and revocation callbacks. [Subscription callbacks](./messaging#partition-lifecycle)

The `DatabaseClient` passed to the handler participates in the current transaction. Finish all writes with this client in the same coroutine. An exception rolls back both the read model changes and the offset. The database rejects late writes from a consumer that has relinquished the partition.

## Rebuild a projection

1. Create an empty read model table, such as `store_sales_v2`.
2. Configure the projection with `version = 2` to write to the new table. Incrementing the version while keeping the existing totals table would count the same sales again.
3. When the new version catches up with the old model, switch reads to the new table.

- A rebuild requires enough retained events to reconstruct the model. If retention, compaction, or topic recreation has removed the history you need, restore from a snapshot or backup. Create new checkpoints after recreating a topic.
- The transaction guarantee covers one Kafka record's effects in the same database. If a business event is published at two different Kafka offsets, deduplicate by business event ID. For external HTTP calls, emails, or writes to another database, use separate deduplication or an outbox.
- Ordering across instances is guaranteed within each partition. If order matters for a key, supply that key when publishing. Leave checkpoint rows under application control while the application is running.
