---
description: Use RedisOperations and the Lettuce coroutine API with vaxcer-data-redis
---

# Redis

Add `vaxcer-data-redis` to connect to Redis.

```kotlin
dependencies {
    implementation("io.github.vaxcer:vaxcer-data-redis:1.4.0-SNAPSHOT")
}
```

```toml
[vaxcer.data.redis]
url = "redis://localhost:6379/0"      # Use rediss:// for TLS or redis://:password@host for password authentication.
timeout = "5s"
```

Setting `vaxcer.data.redis.url` registers `Redis` and `RedisOperations` as Vaxels. By default, the application connects to Redis at startup and fails to start if the connection fails.

To let the application start when Redis is unavailable, set `fail-fast = false` under `[vaxcer.data.redis]`. The first command opens the connection. Concurrent callers wait for the same connection attempt. If it fails, callers receive an error and the next call tries again. After a successful connection, the application shares one Lettuce connection.

## RedisOperations

Call common Redis commands as `suspend` functions. Keys and values are of type `String`.

```kotlin
import io.vaxcer.core.Service
import io.vaxcer.data.redis.RedisOperations
import kotlin.time.Duration.Companion.minutes

@Service
class SessionStore(private val redis: RedisOperations) {
    suspend fun save(id: String, json: String) = redis.set("session:$id", json, ttl = 30.minutes)
    suspend fun load(id: String): String? = redis.get("session:$id")
}
```

| Category | Functions |
|---|---|
| Strings and keys | `get`, `set(key, value, ttl)`, `setIfAbsent`, `getMany`, `setMany`, `getAndDelete`, `delete`, `exists`, `expire`, `ttl`, `scanKeys` |
| Counters | `increment(key, by)`, `decrement(key, by)` |
| Hashes | `hashGet`, `hashGetMany(key, vararg fields)`, `hashIncrement(key, field, by)`, `hashSet(key, map)`, `hashGetAll`, `hashDelete`, `scanHash` |
| Lists | `pushLeft`, `pushRight`, `popLeft`, `popRight`, `listLength`, `range` |
| Sets | `addToSet`, `removeFromSet`, `members`, `isMember`, `setSize`, `scanSet` |
| Sorted sets | `addScored`, `removeScored`, `score`, `rangeByRank`, `top(key, count)`, `rangeByScore`, `scanScored` |

`setMany(map)` writes multiple keys in one command. Overwriting an existing key also removes its expiration. [Redis MSET](https://redis.io/docs/latest/commands/mset/)

`getAndDelete(key)` reads a string value and deletes the key in the same command. It returns `null` if the key no longer exists. This command requires Redis 6.2 or later. [Redis GETDEL](https://redis.io/docs/latest/commands/getdel/)

Use a finite, positive TTL with `set` or `setIfAbsent`. Positive TTLs round up to the next whole millisecond. Passing zero or a negative duration to `expire` deletes the key immediately.

### Cursor scans

`scanKeys`, `scanHash`, `scanSet`, and `scanScored` read one page from Redis per call. Use `match` to supply a Redis glob pattern.

```kotlin
var cursor = "0"
while (true) {
    val page = redis.scanKeys(cursor, match = "session:*", count = 100)
    for (key in page.values) process(key)
    cursor = page.nextCursor ?: break
}
```

`count` is a hint for how many entries Redis should examine per call. Continue while `nextCursor` is present, even if a page is empty. A scan can return the same entry more than once. [Redis SCAN](https://redis.io/docs/latest/commands/scan/)

## Cache a lookup {#lookup-cache}

This example caches a product name for five minutes. If the key exists, `getOrLoad` returns its value without extending its expiration. If the key is missing, it calls `products.name(id)` and caches the result. Use a positive, finite `ttl`.

```kotlin
import io.vaxcer.core.Service
import io.vaxcer.data.redis.RedisOperations
import kotlin.time.Duration.Companion.minutes

@Service
class ProductNames(private val redis: RedisOperations, private val products: ProductRepository) {
    suspend fun name(id: Long): String =
        redis.getOrLoad("product:name:$id", ttl = 5.minutes) { products.name(id) }

    suspend fun invalidate(id: Long): Boolean = redis.invalidate("product:name:$id")
}
```

After committing a product name change, call `invalidate` to remove the old name. It returns `true` if it deleted the key or `false` if the key was already absent. If the product lookup throws, `getOrLoad` passes the error to the caller without caching a value. Redis errors also reach the caller.

If several requests miss the same key, each can look up the product name. A request that finishes later leaves any value already cached by another request in place. A lookup that started before `invalidate` can write the old name back after the deletion.

## Other commands

For other commands, call `Redis.awaitCommands()` from a coroutine. With lazy connections, accessing `Redis.connection` or `Redis.commands` directly blocks the calling thread while the first connection opens.

While `BLPOP` or `XREAD BLOCK` waits for a response, other commands on the same connection wait too. For blocking reads or `WATCH` and `MULTI` transactions, open a dedicated connection with `Redis.client` and close it when finished.

Lettuce's `RedisCoroutinesCommands<String, String>` is experimental. Annotate code that calls it with `@OptIn(ExperimentalLettuceCoroutinesApi::class)`.

```kotlin
@OptIn(ExperimentalLettuceCoroutinesApi::class)
suspend fun publish(redis: Redis, message: String) = redis.awaitCommands().publish("events", message)
```
