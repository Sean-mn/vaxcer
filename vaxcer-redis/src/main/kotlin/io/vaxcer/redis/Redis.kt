package io.vaxcer.redis

import io.lettuce.core.ExperimentalLettuceCoroutinesApi
import io.lettuce.core.RedisClient
import io.lettuce.core.RedisURI
import io.lettuce.core.api.StatefulRedisConnection
import io.lettuce.core.api.coroutines
import io.lettuce.core.api.coroutines.RedisCoroutinesCommands
import org.slf4j.LoggerFactory
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/**
 * `redis.*` 설정.
 * ```yaml
 * redis:
 *   url: redis://localhost:6379/0     # rediss:// 는 TLS, redis://:password@host 로 비밀번호
 *   timeout: 5s
 * ```
 */
public data class RedisProperties(
    val url: String,
    val timeout: Duration = 5.seconds,
    val clientName: String? = null,
)

/**
 * Redis 연결. Lettuce 연결 하나는 스레드 안전하고 여러 요청을 다중화하므로 애플리케이션 전체가 공유한다.
 * 애플리케이션이 종료될 때 닫힌다.
 */
public class Redis(properties: RedisProperties) : AutoCloseable {
    public val client: RedisClient
    public val connection: StatefulRedisConnection<String, String>

    /** 비밀번호를 가린 URL. 로그용. */
    public val displayUrl: String = properties.url.replace(Regex("//([^@/]*):([^@/]+)@"), "//$1:****@")

    init {
        val uri = try {
            RedisURI.create(properties.url).apply {
                timeout = properties.timeout.toJavaDuration()
                properties.clientName?.let { clientName = it }
            }
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("redis.url 형식이 잘못되었습니다: $displayUrl (예: redis://localhost:6379/0)", e)
        }
        client = RedisClient.create(uri)
        connection = try {
            client.connect()
        } catch (e: Exception) {
            client.shutdown()
            throw IllegalStateException("Redis 에 연결할 수 없습니다 ($displayUrl): ${e.message}", e)
        }
        log.info("Redis connected: {}", displayUrl)
    }

    /**
     * Lettuce 코루틴 명령 전체. Lettuce 에서 실험 API 라서 쓰는 곳에 `@OptIn(ExperimentalLettuceCoroutinesApi::class)` 가 필요하다.
     * 자주 쓰는 명령은 [RedisOperations] 로 opt-in 없이 쓸 수 있다.
     */
    @ExperimentalLettuceCoroutinesApi
    public val commands: RedisCoroutinesCommands<String, String> get() = connection.coroutines()

    override fun close() {
        connection.close()
        client.shutdown()
        log.info("Redis closed: {}", displayUrl)
    }

    private companion object {
        private val log = LoggerFactory.getLogger(Redis::class.java)
    }
}
