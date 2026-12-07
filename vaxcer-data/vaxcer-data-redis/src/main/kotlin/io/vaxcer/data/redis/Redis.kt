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
 * Configuration under `vaxcer.data.redis.*`.
 * ```toml
 * [vaxcer.data.redis]
 * url = "redis://localhost:6379/0"     # Use rediss:// for TLS or redis://:password@host for password authentication.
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
 * A shared Redis connection. Lettuce multiplexes requests on a single thread-safe connection.
 * The application closes the connection on shutdown.
 */
public class Redis(properties: RedisProperties) : AutoCloseable {
    public val client: RedisClient
    public val connection: StatefulRedisConnection<String, String>

    /** Connection target for diagnostic logs. */
    public val displayUrl: String

    init {
        val uri = try {
            RedisURI.create(properties.url).apply {
                timeout = properties.timeout.toJavaDuration()
                properties.clientName?.let { clientName = it }
            }
        } catch (_: Exception) {
            // Parser exceptions can include the original URI.
            throw IllegalArgumentException("Invalid vaxcer.data.redis.url (example: redis://localhost:6379/0)")
        }
        displayUrl = uri.displayEndpoint()
        client = try {
            RedisClient.create(uri)
        } catch (e: Exception) {
            throw IllegalStateException("Could not create the Redis client ($displayUrl, ${e.javaClass.simpleName})")
        }
        connection = try {
            client.connect()
        } catch (e: Exception) {
            try {
                client.shutdown()
            } catch (shutdown: Exception) {
                log.warn("Could not close the Redis client after initialization failed ({}, {})", displayUrl, shutdown.javaClass.simpleName)
            }
            throw IllegalStateException("Could not connect to Redis ($displayUrl, ${e.javaClass.simpleName})")
        }
        log.info("Redis connected: {}", displayUrl)
    }

    /**
     * Provides all Lettuce coroutine commands. Lettuce marks this API experimental. Callers must use `@OptIn(ExperimentalLettuceCoroutinesApi::class)`.
     * [RedisOperations] exposes common commands without requiring opt-in.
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
