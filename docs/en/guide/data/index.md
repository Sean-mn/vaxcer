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

- [Run Flyway migrations](./flyway){#flyway} to apply schema changes before the server starts.
- [Declare a SQL repository](./sql-repositories) to generate an implementation for queries on a Kotlin interface.

## Redis and Kafka

- [Redis](../redis) uses `vaxcer-data-redis` for cache and key operations.
- [Kafka messaging](../messaging) uses `vaxcer-data-kafka` to publish and consume messages.
- [Build a SQL read model from Kafka events](../kafka-projection) with `vaxcer-data-kafka-projection`. The module commits the model changes and the next offset in one database transaction.

## vaxcer-data API

- [CRUD](../../reference/data-access#table-mapping){#crud-with-data-classes} · [Column names](../../reference/data-access#columns){#map-tables-and-columns} · [Write results](../../reference/data-access#writes){#writes-and-return-values} · [Filtering and sorting](../../reference/data-access#filtering){#filter-and-sort-rows}
- [Aggregates](../../reference/data-access#aggregates){#combine-conditions-and-aggregate-rows} · [Joins](../../reference/data-access#joins){#join-two-tables} · [JSON columns](../../reference/data-access#json){#json-columns}
- [SQL queries](../../reference/data-access#sql){#query-with-sql} · [Parameter binding](../../reference/data-access#bindings){#bind-parameters} · [Result mapping](../../reference/data-access#results){#map-results} · [Updates and generated keys](../../reference/data-access#modify-rows){#modify-rows}
- [Transactions](../../reference/data-access#transactions){#transactions} · [Borrowed connections](../../reference/data-access#connections){#use-an-r2dbc-connection-directly} · [ORM transactions](../../reference/data-access#orm-transactions){#share-a-transaction-between-an-orm-and-vaxcer}
