---
description: Select a SQL database, Redis cache, or Kafka messaging module for a vaxcer application
---

# Data {#databases}

## SQL databases {#connect-to-a-database}

Select a database name for its connection settings. Select an API in the same row for dependencies and query examples.

| <span id="external-orms">Database</span> | vaxcer | <span id="exposed">Exposed</span> | <span id="komapper">Komapper</span> |
| --- | --- | --- | --- |
| [PostgreSQL](./postgresql/) | [SQL and table mapping](./postgresql/vaxcer) | [Table DSL](./postgresql/exposed) | [KSP entity mapping](./postgresql/komapper) |
| [MySQL / MariaDB](./mysql-mariadb/) | [SQL and table mapping](./mysql-mariadb/vaxcer) | [Table DSL](./mysql-mariadb/exposed) | [KSP entity mapping](./mysql-mariadb/komapper) |

## Run Flyway migrations before the server starts {#flyway}

Once your application has a [PostgreSQL connection](./postgresql/), add the following dependencies. The application uses its existing R2DBC driver for queries. Flyway uses the JDBC driver for migrations.

```kotlin
dependencies {
    implementation("io.github.vaxcer:vaxcer-data-flyway:1.4.0-SNAPSHOT")
    runtimeOnly("org.flywaydb:flyway-database-postgresql:13.14.0")
    runtimeOnly("org.postgresql:postgresql:42.7.15")
}
```

For MySQL or MariaDB, use `org.flywaydb:flyway-mysql:13.14.0` and the JDBC driver for your database (`com.mysql:mysql-connector-j:26.10.0` or `org.mariadb.jdbc:mariadb-java-client:4.0.0`).

Save your first migration as `src/main/resources/db/migration/V1__create_project_roles.sql`. This SQL creates the table used in the [composite key insert and delete example](../../reference/data-access#writes).

```sql
CREATE TABLE project_roles (
    project_id BIGINT NOT NULL,
    name VARCHAR(64) NOT NULL,
    description VARCHAR(255),
    PRIMARY KEY (project_id, name)
);
```

Enable Flyway in the `application.toml` file that configures your datasource.

```toml
[vaxcer.data.flyway]
enabled = true
```

`runVaxcer` applies pending migrations before it opens the HTTP port or starts workers, including Kafka consumers. A migration failure aborts startup. Flyway reuses the resolved datasource credentials. For a URL with TLS or driver options, supply `vaxcer.data.flyway.jdbc-url` with the equivalent JDBC options. To select the migration schema, set `vaxcer.data.flyway.default-schema`. [Flyway settings](../../reference/configuration#data-flyway)

## Redis and Kafka

- [Redis](../redis) uses `vaxcer-data-redis` for cache and key operations.
- [Kafka messaging](../messaging) uses `vaxcer-data-kafka` to publish and consume messages.
- [Build a SQL read model from Kafka events](../kafka-projection) with `vaxcer-data-kafka-projection`. The module commits the model changes and the next offset in one database transaction.

## vaxcer-data API

- [CRUD](../../reference/data-access#table-mapping){#crud-with-data-classes} · [Column names](../../reference/data-access#columns){#map-tables-and-columns} · [Write results](../../reference/data-access#writes){#writes-and-return-values} · [Filtering and sorting](../../reference/data-access#filtering){#filter-and-sort-rows}
- [Aggregates](../../reference/data-access#aggregates){#combine-conditions-and-aggregate-rows} · [Joins](../../reference/data-access#joins){#join-two-tables} · [JSON columns](../../reference/data-access#json){#json-columns}
- [SQL queries](../../reference/data-access#sql){#query-with-sql} · [Parameter binding](../../reference/data-access#bindings){#bind-parameters} · [Result mapping](../../reference/data-access#results){#map-results} · [Updates and generated keys](../../reference/data-access#modify-rows){#modify-rows}
- [Transactions](../../reference/data-access#transactions){#transactions} · [Borrowed connections](../../reference/data-access#connections){#use-an-r2dbc-connection-directly} · [ORM transactions](../../reference/data-access#orm-transactions){#share-a-transaction-between-an-orm-and-vaxcer}
