---
description: Server, data, metrics, and security configuration keys and defaults on main
---

# Configuration reference

On `main`, all framework configuration keys start with `vaxcer.`. For release `1.2.1` from Maven Central, see the [1.2.1 configuration keys and defaults (Korean)](https://github.com/vaxcer/vaxcer/blob/v1.2.1/docs/reference/configuration.md).

## vaxcer.server {#server}

| Key | Default | Description |
|---|---|---|
| `vaxcer.server.host` | `0.0.0.0` | Bind address |
| `vaxcer.server.port` | `8080` | Set to `0` to select an available port |
| `vaxcer.server.io-threads` | `0` | Number of event loop threads. `0` uses twice the number of cores |
| `vaxcer.server.transport` | `auto` | `auto`, `nio`, `epoll`, `kqueue`, or `io_uring`. In native images, `auto` selects `nio` |
| `vaxcer.server.max-content-length` | `10MB` | Maximum buffered request body size. Larger bodies receive 413 |
| `vaxcer.server.max-streaming-content-length` | Unlimited | Maximum streaming request body size |
| `vaxcer.server.shutdown-grace-period` | `10s` | Time to wait for in-flight requests during shutdown |
| `vaxcer.server.cors.enabled` | `false` | Enable the CORS filter |
| `vaxcer.server.cors.allowed-origins` | `[*]` | Allowed origins. List each origin explicitly when `allow-credentials` is `true` |
| `vaxcer.server.cors.allowed-methods` | `[GET, HEAD, POST]` | HTTP methods allowed in CORS preflight requests |
| `vaxcer.server.cors.allowed-headers` | `[*]` | Request headers allowed in a preflight request |
| `vaxcer.server.cors.exposed-headers` | `[]` | Additional response headers that browser scripts can read |
| `vaxcer.server.cors.allow-credentials` | `false` | Allow cross-origin requests with credentials |
| `vaxcer.server.cors.max-age` | `30m` | Time browsers can cache a preflight result |

## vaxcer

| Key | Default | Description |
|---|---|---|
| `vaxcer.profiles.active` | None | Active profile names as an array or a comma-separated string |
| `vaxcer.blocking.threads` | `64` | Worker pool size for `@Blocking` and `blocking { }` |
| `vaxcer.blocking.detection` | `true` | Enable event loop blocking detection |
| `vaxcer.blocking.warn-threshold` | `200ms` | Log a warning when a coroutine runs on an event loop without suspending for this long |
| `vaxcer.di.mode` | `auto` | `auto` uses KSP definitions when available. `generated` requires generated definitions. `reflection` uses reflection |

## vaxcer.http.client {#http-client}

| Key | Default | Description |
|---|---|---|
| `vaxcer.http.client.connect-timeout` | `5s` | Maximum time to establish a new connection |
| `vaxcer.http.client.read-timeout` | `30s` | Timeout starting when the request is sent. On JDK 25 it ends when the headers arrive. On JDK 26 or later it covers the entire response body |
| `vaxcer.http.client.propagate-request-id` | `true` | Forward `X-Request-Id` during request handling |
| `vaxcer.http.client.follow-redirects` | `true` | Follow redirects according to the JDK's `NORMAL` policy |

## vaxcer.data {#data}

Set connection details only for modules your application uses. Use these names when supplying connection details through environment variables.

| Connection | Environment variable |
|---|---|
| SQL database | `VAXCER_DATA_DATASOURCE_URL` |
| Redis | `VAXCER_DATA_REDIS_URL` |
| Kafka brokers | `VAXCER_DATA_KAFKA_BOOTSTRAPSERVERS` |

### vaxcer.data.datasource (vaxcer-data) {#data-datasource}

| Key | Default | Description |
|---|---|---|
| `vaxcer.data.datasource.url` | None | Connection URL starting with `r2dbc:postgresql://`, `r2dbc:mysql://`, or `r2dbc:mariadb://`. The `jdbc:` prefix is also accepted. Omitting the URL disables the SQL module |
| `vaxcer.data.datasource.username` | None | Database username |
| `vaxcer.data.datasource.password` | None | Database password |
| `vaxcer.data.datasource.fail-fast` | `true` | Check the database connection at startup and stop startup if the check fails |
| `vaxcer.data.datasource.pool.initial-size` | `2` | Initial number of connections in the pool |
| `vaxcer.data.datasource.pool.max-size` | `10` | Maximum number of open connections in the pool |
| `vaxcer.data.datasource.pool.max-idle-time` | `30m` | Maximum time to retain an idle connection |
| `vaxcer.data.datasource.pool.max-acquire-time` | `5s` | Maximum time to wait for a pooled connection |
| `vaxcer.data.datasource.pool.validation-query` | None | SQL used to validate connections. If empty, use the driver's validation |

### vaxcer.data.redis (vaxcer-data-redis) {#data-redis-vaxcer-data-redis}

| Key | Default | Description |
|---|---|---|
| `vaxcer.data.redis.url` | None | Connection URL, for example `redis://host:6379/0`. Use `rediss://` for TLS or `redis://:password@host` for password authentication. Omitting the URL disables the Redis module |
| `vaxcer.data.redis.timeout` | `5s` | Command timeout |
| `vaxcer.data.redis.client-name` | None | Client name to set with `CLIENT SETNAME` |
| `vaxcer.data.redis.fail-fast` | `true` | Check the connection at startup. With `false`, connect on first use and retry on the next call after failure |

### vaxcer.data.kafka (vaxcer-data-kafka) {#data-kafka-vaxcer-data-kafka}

| Key | Default | Description |
|---|---|---|
| `vaxcer.data.kafka.bootstrap-servers` | None | Enable Kafka and set the default broker addresses. Accepts a list or a comma-separated string |
| `vaxcer.data.kafka.shutdown-timeout` | `10s` | Time to wait for an active handler during shutdown before requesting cancellation and waiting for cleanup |
| `vaxcer.data.kafka.retry-backoff` | `1s` | Delay before retrying a failed handler on the same partition. Must be finite and nonnegative |
| `vaxcer.data.kafka.client-properties` | Empty map | Shared Kafka properties. Use Kafka's own keys, as in `"security.protocol" = "SSL"` |
| `vaxcer.data.kafka.producer-properties` | Empty map | Producer properties, including `compression.type`, `linger.ms`, and `acks`. These override shared values for the same keys |
| `vaxcer.data.kafka.consumer-properties` | Empty map | Consumer properties, including `fetch.min.bytes`. Ordinary subscriptions can also set `isolation.level` and `auto.offset.reset`. These override shared values for the same keys |

For producer acknowledgments and offset handling in managed subscriptions, see [Messaging with Kafka](../guide/messaging).

## vaxcer.metrics (vaxcer-metrics) {#metrics-vaxcer-metrics}

| Key | Default | Description |
|---|---|---|
| `vaxcer.metrics.enabled` | `false` | Enable HTTP and messaging instrumentation and register the Prometheus scrape endpoint |
| `vaxcer.metrics.path` | `/metrics` | Fixed GET path for the scraper |
| `vaxcer.metrics.jvm` | `true` | Collect JVM memory, garbage collection, and thread metrics |

## vaxcer.security (vaxcer-security) {#security-vaxcer-security}

| Key | Default | Description |
|---|---|---|
| `vaxcer.security.enabled` | `false` | Apply access policies to routes |
| `vaxcer.security.issuer` | Required | Trusted JWT issuer |
| `vaxcer.security.audience` | Required | Audience value identifying this API |
| `vaxcer.security.jwks-uri` | Required | HTTPS endpoint for public signing keys |
| `vaxcer.security.roles-claim` | `roles` | Claim containing the list of roles |
| `vaxcer.security.routes` | Empty list | Access policies by registered method and path pattern. vaxcer denies access to handlers missing from the list |

For a policy example, see [Authentication and authorization](../guide/security).
