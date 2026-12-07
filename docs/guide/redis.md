---
description: vaxcer-redis 의 RedisOperations 와 Lettuce 코루틴 API
---

# Redis

```kotlin
dependencies {
    implementation("io.github.tmp-it-play:vaxcer-redis:1.1.0")
}
```

```yaml
redis:
  url: redis://localhost:6379/0      # rediss:// 는 TLS, redis://:password@host
  timeout: 5s
```

`redis.url`을 설정하면 `Redis`(Lettuce 연결)와 `RedisOperations`가 Vaxel로 등록됩니다. 애플리케이션 시작 시 Redis에 연결하며, 연결에 실패하면 시작을 중단합니다. 여러 스레드에서 같은 Lettuce 연결을 안전하게 사용할 수 있어 애플리케이션 전체가 연결 하나로 여러 명령을 주고받습니다.

## RedisOperations

자주 사용하는 Redis 명령은 `suspend` 함수로 호출할 수 있습니다. 저장하는 키와 값의 타입은 `String`입니다.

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

목록에 없는 명령은 `Redis.commands`로 호출할 수 있습니다. Lettuce의 `RedisCoroutinesCommands<String, String>`은 실험적 API이므로 호출하는 코드에 `@OptIn(ExperimentalLettuceCoroutinesApi::class)`를 붙이세요.

```kotlin
@OptIn(ExperimentalLettuceCoroutinesApi::class)
suspend fun publish(redis: Redis, message: String) = redis.commands.publish("events", message)
```
