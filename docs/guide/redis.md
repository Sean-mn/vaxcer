---
description: vaxcer-data-redis의 RedisOperations와 Lettuce 코루틴 API
---

# Redis

현재 소스 트리에서는 다음 Gradle 프로젝트를 추가하세요. 새 아티팩트 이름 `io.github.vaxcer:vaxcer-data-redis`는 `v1.2.0` 이후에 적용됐습니다.

```kotlin
dependencies {
    implementation(project(":vaxcer-data:vaxcer-data-redis"))
}
```

```toml
[vaxcer.data.redis]
url = "redis://localhost:6379/0"      # Use rediss:// for TLS or redis://:password@host for password authentication.
timeout = "5s"
```

`vaxcer.data.redis.url`을 설정하면 `Redis`와 `RedisOperations`가 Vaxel로 등록됩니다. 기본값에서는 앱 시작 시 Redis에 연결하며, 연결에 실패하면 시작을 중단합니다.

캐시 없이도 기동해야 하는 앱은 `[vaxcer.data.redis]`에 `fail-fast = false`를 설정하세요. 첫 명령에서 연결을 열고, 동시에 들어온 요청들은 그 연결 시도를 공유합니다. 연결 실패는 호출자에게 전달되며 다음 호출에서 다시 연결할 수 있습니다. 연결 후에는 앱 전체가 같은 Lettuce 연결을 사용합니다.

## RedisOperations

자주 사용하는 Redis 명령은 `suspend` 함수로 호출할 수 있습니다. 저장하는 키와 값의 타입은 `String`입니다.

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

| 종류 | 함수 |
|---|---|
| 문자열과 키 | `get`, `set(key, value, ttl)`, `setIfAbsent`, `getMany`, `setMany`, `getAndDelete`, `delete`, `exists`, `expire`, `ttl`, `scanKeys` |
| 카운터 | `increment(key, by)`, `decrement(key, by)` |
| 해시 | `hashGet`, `hashGetMany(key, vararg fields)`, `hashIncrement(key, field, by)`, `hashSet(key, map)`, `hashGetAll`, `hashDelete`, `scanHash` |
| 리스트 | `pushLeft`, `pushRight`, `popLeft`, `popRight`, `listLength`, `range` |
| 셋 | `addToSet`, `removeFromSet`, `members`, `isMember`, `setSize`, `scanSet` |
| 정렬 셋 | `addScored`, `removeScored`, `score`, `rangeByRank`, `top(key, count)`, `rangeByScore`, `scanScored` |

`setMany(map)`은 여러 키를 한 번에 저장합니다. 기존 키를 덮어쓰면 그 키의 만료 시간도 해제합니다. `getAndDelete(key)`는 문자열 값을 읽고 같은 명령에서 키를 삭제합니다. 이미 삭제된 키를 읽으면 `null`을 반환합니다. Redis 6.2 이상에서 사용할 수 있습니다. [MSET](https://redis.io/docs/latest/commands/mset/) · [GETDEL](https://redis.io/docs/latest/commands/getdel/)

`set`과 `setIfAbsent`에 TTL을 지정할 때는 유한한 양수를 사용하세요. 양수 TTL은 밀리초 단위로 올림합니다. `expire`에 0이나 음수를 주면 키를 즉시 삭제합니다.

### 커서 조회

`scanKeys`, `scanHash`, `scanSet`, `scanScored`는 호출할 때마다 Redis에서 한 페이지를 읽습니다. `match`에는 Redis 글로브 패턴을 지정할 수 있습니다.

```kotlin
var cursor = "0"
while (true) {
    val page = redis.scanKeys(cursor, match = "session:*", count = 100)
    for (key in page.values) process(key)
    cursor = page.nextCursor ?: break
}
```

`count`는 Redis가 한 번에 조사할 대략적인 항목 수입니다. 결과가 없더라도 `nextCursor`가 있으면 계속 읽으세요. 순회 중 같은 항목을 여러 번 받을 수 있습니다. [Redis SCAN 문서](https://redis.io/docs/latest/commands/scan/)

## 그 밖의 명령

목록에 없는 명령은 코루틴에서 `Redis.awaitCommands()`로 호출하세요. 지연 연결을 사용하면 `Redis.connection`과 `Redis.commands`는 첫 연결이 열리는 동안 호출 스레드를 차단합니다. `BLPOP`이나 `XREAD BLOCK`은 응답을 기다리는 동안 같은 연결의 다른 명령도 멈춥니다. 블로킹 읽기나 `WATCH`·`MULTI` 트랜잭션에는 `Redis.client`로 전용 연결을 열고 작업이 끝나면 닫으세요. Lettuce의 `RedisCoroutinesCommands<String, String>`은 실험적 API이므로 호출하는 코드에 `@OptIn(ExperimentalLettuceCoroutinesApi::class)`를 붙이세요.

```kotlin
@OptIn(ExperimentalLettuceCoroutinesApi::class)
suspend fun publish(redis: Redis, message: String) = redis.awaitCommands().publish("events", message)
```
