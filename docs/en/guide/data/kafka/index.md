---
description: Publish and consume Kafka messages or update a SQL read model
---

# Kafka

- [Publish and consume messages](../../messaging) with `vaxcer-data-kafka`. An ordinary subscription commits the next offset to Kafka after its handler succeeds.
- [Update a SQL read model](../../kafka-projection) with `vaxcer-data-kafka-projection`. The projection stores the changes and the next offset in one database transaction. On restart, it resumes from the offset stored in the database.
