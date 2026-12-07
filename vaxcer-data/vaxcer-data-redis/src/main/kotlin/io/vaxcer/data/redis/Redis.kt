package io.vaxcer.data.redis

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
 * `vaxcer.data.redis.*` 설정.
 * ```toml
 * [vaxcer.data.redis]
 * url = "redis://localhost:6379/0"     # rediss:// 는 TLS, redis://:password@host 로 비밀번호
 * timeout = "5s"
 * ```
 */
public data class RedisProperties(
    val url: String,
    val timeout: Duration = 5.seconds,
    val clientName: String? = null,
) {
    override fun toString(): String = "RedisProperties(timeout=$timeout)"
}

/**
 * Redis 연결. Lettuce 연결 하나는 스레드 안전하고 여러 요청을 다중화하므로 애플리케이션 전체가 공유한다.
 * 애플리케이션이 종료될 때 닫힌다.
 */
public class Redis(properties: RedisProperties) : AutoCloseable {
    public val client: RedisClient
    public val connection: StatefulRedisConnection<String, String>

    /** 로그에 기록할 접속 대상. */
    public val displayUrl: String

    init {
        val uri = try {
            RedisURI.create(properties.url).apply {
                timeout = properties.timeout.toJavaDuration()
                properties.clientName?.let { clientName = it }
            }
        } catch (_: Exception) {
            // 파서 예외 메시지에도 원본 URI가 들어갈 수 있다.
            throw IllegalArgumentException("vaxcer.data.redis.url 형식이 잘못되었습니다 (예: redis://localhost:6379/0)")
        }
        displayUrl = uri.displayEndpoint()
        client = try {
            RedisClient.create(uri)
        } catch (e: Exception) {
            throw IllegalStateException("Redis 클라이언트를 만들 수 없습니다 ($displayUrl, ${e.javaClass.simpleName})")
        }
        connection = try {
            client.connect()
        } catch (e: Exception) {
            try {
                client.shutdown()
            } catch (shutdown: Exception) {
                log.warn("Redis 클라이언트 초기화 후 정리 실패 ({}, {})", displayUrl, shutdown.javaClass.simpleName)
            }
            throw IllegalStateException("Redis 에 연결할 수 없습니다 ($displayUrl, ${e.javaClass.simpleName})")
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

internal fun RedisURI.displayEndpoint(): String {
    fun address(uri: RedisURI): String {
        val host = uri.host?.removeSurrounding("[", "]") ?: return "Unix socket"
        return if (':' in host) "[$host]:${uri.port}" else "$host:${uri.port}"
    }
    return when {
        sentinels.isNotEmpty() -> "redis-sentinel://${sentinels.joinToString(",") { address(it) }}/$database"
        socket != null -> "Redis Unix socket (db=$database)"
        else -> "${if (isSsl) "rediss" else "redis"}://${address(this)}/$database"
    }
}
