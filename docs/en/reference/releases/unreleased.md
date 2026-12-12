---
description: OpenAPI 3.2, Flyway migrations, and HTTP parameter validation
---

# Unreleased changes (1.4.0-SNAPSHOT)

These changes are on `main` after 1.3.0. To use them, build from `main` or use a snapshot that includes the change you need. [Use a development snapshot](../../guide/getting-started#development-snapshot)

- **Logging** — The `vaxcer` application dependency includes Logback at runtime. If your application already uses another SLF4J provider, exclude Logback. [Replace the logging provider](../../guide/getting-started#replace-the-logging-provider)
- **OpenAPI** — In 1.3.0, the first document request triggered OpenAPI 3.1.0 generation. The application now prepares the document at startup. The default is still 3.1.0, with 3.2.0 and 3.2.1 also available. You can serve a JSON file from the classpath or exclude paths and reference request and response schemas in a generated document. [OpenAPI guide](../../guide/openapi)
- **Controllers** — You can apply Jakarta Validation constraints to path and query parameters. To check the input format of an integer or enum, set `strict = true` on `@PathVariable` or `@RequestParam`. [Request validation](../../guide/validation) · [Parameter conversion](../../guide/controllers)
- **SQL** — You can run Flyway migrations before the server accepts requests. KSP can generate implementations of `@Select` methods on a `@Repository` interface. [Configure Flyway](../../guide/data/flyway) · [SQL repositories](../../guide/data/sql-repositories)
- **Kafka** — You can inspect topic IDs and partition offset ranges. Before enabling `verifyTopicId = true` for an existing projection, add a `topic_id` checkpoint column and populate existing rows with verified IDs. The default is `false`. [Inspect a topic](../../guide/messaging#topic-state) · [Migrate checkpoints](../../guide/kafka-projection)
- **Configuration** — Use `[vaxcer.env]` to name the environment variable for a property. [Environment bindings](../../guide/configuration#env-bindings)
- **Background jobs** — A `fixedDelayWorker` waits for the specified interval after a run finishes. A `cronWorker` runs at times that match a cron expression in the selected time zone. [Background jobs guide](../../guide/background-jobs)
- **WebClient** — `retrieveNdjson<T>()` reads the response one record at a time. Stopping collection cancels the HTTP subscription. [Read an NDJSON response](../../guide/http-client#ndjson)
- **Rate limiting** — Apply `@RateLimit` to a controller method or share a `RateLimitFilter` across routes. [429 responses and retry timing](../../guide/rate-limiting#http-429)
- **Caching lookups** — Inject `Cache<K, V>` into a service and choose local or Redis storage in a `@Configuration` factory method. A local cache supports a maximum entry count and a time to live. [Cache guide](../../guide/local-cache)
- **Redis** — Use `RedisOperations.cache` to coordinate loads for a key across servers. Invalidating a key prevents an earlier load from storing its result. `RedisOperations.getOrLoad` and `invalidate` also support raw string keys. [Redis cache](../../guide/redis#named-cache)
- **Kafka outbox** — Store a pending event in the same SQL transaction as a business change. A worker publishes committed events to Kafka. [Publish outbox events](../../guide/kafka-outbox)
- **HTTP** — A nested route can use a different variable name from its parent route. With an explicit CORS origin list, responses vary by origin for caching. An HTTP/1.0 stream with no declared length ends when the server closes the connection. [Routing](../../guide/controllers) · [CORS](../../guide/filters) · [Streaming](../../guide/streaming)

[All versions](../changelog)
