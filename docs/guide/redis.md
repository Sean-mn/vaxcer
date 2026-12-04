---
description: vaxcer-redis 의 RedisOperations 와 Lettuce 코루틴 API
---

# Redis

```kotlin
dependencies {
    implementation("io.github.tmp-it-play:vaxcer-redis:1.0.0")
}
```

```yaml
redis:
  url: redis://localhost:6379/0      # rediss:// 는 TLS, redis://:password@host
  timeout: 5s
```

테스트는 Redis 8 에서 돌립니다.

`redis.url` 이 있으면 `Redis`(Lettuce 연결)와 `RedisOperations` 빈이 생깁니다. 시작할 때 연결하고, 실패하면 시작하지 않습니다. 연결 하나를 애플리케이션 전체가 공유합니다(Lettuce 연결은 스레드 안전하고 명령을 다중화합니다).

## RedisOperations

자주 쓰는 명령을 `suspend` 함수로 감쌌습니다. 값은 모두 `String`.

```kotlin
@Service
class SessionStore(private val redis: RedisOperations) {
    suspend fun save(id: String, json: String) = redis.set("session:$id", json, ttl = 30.minutes)
    suspend fun load(id: String): String? = redis.get("session:$id")
    suspend fun lock(key: String): Boolean = redis.setIfAbsent("lock:$key", "1", ttl = 10.seconds)
}
```

| 종류 | 함수 |
|---|---|
| 문자열 | `get`, `set(key, value, ttl)`, `setIfAbsent`, `getMany`, `delete`, `exists`, `expire`, `ttl` |
| 카운터 | `increment(key, by)`, `decrement(key, by)` |
| 해시 | `hashGet`, `hashSet(key, map)`, `hashGetAll`, `hashDelete` |
| 리스트 | `pushLeft`, `pushRight`, `popLeft`, `popRight`, `range` |
| 셋 | `addToSet`, `removeFromSet`, `members`, `isMember` |
| 정렬 셋 | `addScored`, `score`, `rangeByRank`, `top(key, count)`, `rangeByScore` |

## 그 밖의 명령

`Redis.commands` 는 Lettuce 의 `RedisCoroutinesCommands<String, String>` 입니다. Lettuce 가 이 API 를 실험 단계로 두므로 `@OptIn(ExperimentalLettuceCoroutinesApi::class)` 가 필요합니다.

```kotlin
@OptIn(ExperimentalLettuceCoroutinesApi::class)
suspend fun publish(redis: Redis, message: String) = redis.commands.publish("events", message)
```
