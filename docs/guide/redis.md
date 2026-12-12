---
description: vaxcer-data-redis의 RedisOperations와 Lettuce 코루틴 API
---

# Redis

Redis에 연결하려면 `vaxcer-data-redis` 모듈을 추가하세요.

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

`vaxcer.data.redis.url`을 지정하면 `Redis`와 `RedisOperations`가 Vaxel로 등록됩니다. 기본 설정에서는 앱이 시작할 때 Redis에 연결합니다. 연결에 실패하면 앱 시작을 중단합니다.

Redis가 응답하지 않아도 앱을 시작해야 한다면 `[vaxcer.data.redis]`에 `fail-fast = false`를 지정하세요. 첫 명령을 보낼 때 연결을 엽니다. 이때 여러 요청이 들어오면 같은 연결 시도를 기다립니다. 연결에 실패하면 호출자에게 오류를 전달하고 다음 호출에서 다시 시도합니다. 연결에 성공하면 앱 전체가 같은 Lettuce 연결을 사용합니다.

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

`setMany(map)`은 여러 키를 한 번에 저장합니다. 기존 키를 덮어쓰면 만료 시간도 해제됩니다. [Redis MSET](https://redis.io/docs/latest/commands/mset/)

`getAndDelete(key)`는 문자열 값을 읽고 같은 명령에서 키를 삭제합니다. 이미 삭제된 키이면 `null`을 반환합니다. 이 명령은 Redis 6.2 이상에서 사용할 수 있습니다. [Redis GETDEL](https://redis.io/docs/latest/commands/getdel/)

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

## 조회 결과 캐시하기 {#lookup-cache}

다음 예제는 상품 이름을 5분 동안 캐시합니다. `getOrLoad`는 Redis에 값이 있으면 만료 시각을 바꾸지 않고 그 값을 반환합니다. 키가 없으면 `products.name(id)`로 이름을 읽어 저장합니다. 만료 시간(`ttl`)에는 유한한 양수를 지정하세요.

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

상품 이름 변경을 커밋한 뒤 `invalidate`로 이전 이름을 캐시에서 삭제하세요. 키를 삭제하면 `true`, 이미 없으면 `false`를 반환합니다. 상품 이름을 읽다가 예외가 발생하면 `getOrLoad`는 값을 저장하지 않고 예외를 호출자에게 전달합니다. Redis 오류도 호출자에게 전달합니다.

캐시에 값이 없을 때 여러 요청이 동시에 들어오면 각 요청이 상품 이름을 조회할 수 있습니다. 다른 요청이 먼저 저장한 값은 덮어쓰지 않습니다. `invalidate`를 호출하기 전에 시작된 조회가 삭제한 키에 이전 이름을 다시 저장할 수 있습니다.

## 그 밖의 명령

목록에 없는 명령은 코루틴에서 `Redis.awaitCommands()`로 호출하세요. 지연 연결을 사용할 때 `Redis.connection`이나 `Redis.commands`에 직접 접근하면 첫 연결을 여는 동안 호출 스레드가 멈춥니다.

`BLPOP`이나 `XREAD BLOCK`이 응답을 기다리는 동안에는 같은 연결의 다른 명령도 기다립니다. 블로킹 읽기나 `WATCH`·`MULTI` 트랜잭션에는 `Redis.client`로 전용 연결을 열고 작업이 끝나면 닫으세요.

Lettuce의 `RedisCoroutinesCommands<String, String>`은 실험적 API입니다. 이 API를 호출하는 코드에 `@OptIn(ExperimentalLettuceCoroutinesApi::class)`를 붙이세요.

```kotlin
@OptIn(ExperimentalLettuceCoroutinesApi::class)
suspend fun publish(redis: Redis, message: String) = redis.awaitCommands().publish("events", message)
```
