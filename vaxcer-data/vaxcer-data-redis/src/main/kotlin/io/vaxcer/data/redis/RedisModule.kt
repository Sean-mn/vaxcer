package io.vaxcer.data.redis

import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.VaxelContainer
import io.vaxcer.core.container.VaxelCreationException
import io.vaxcer.core.container.VaxelDefinition
import io.vaxcer.core.container.InjectionPoint

/** Registers [Redis] and [RedisOperations] when a URL is set. By default, verifies connectivity at startup. */
public class RedisModule : VaxcerModule {
    override val name: String = "redis"

    override fun configure(container: VaxelContainer) {
        val environment = container.environment
        if (environment["vaxcer.data.redis.url"] == null) return

        container.register(VaxelDefinition("redis", Redis::class, fallback = true, source = "vaxcer-data-redis") {
            try {
                Redis(
                    environment.bind<RedisProperties>("vaxcer.data.redis"),
                    failFast = environment.property<Boolean>("vaxcer.data.redis.fail-fast") ?: true,
                )
            } catch (e: IllegalStateException) {
                throw VaxelCreationException(e.message ?: "Could not connect to Redis", e)
            }
        })
        container.register(VaxelDefinition("redisOperations", RedisOperations::class, fallback = true, source = "vaxcer-data-redis") { resolver ->
            RedisOperations(resolver.resolve(InjectionPoint(Redis::class))!!)
        })
        container.register(VaxelDefinition("redisHealthIndicator", RedisHealthIndicator::class, source = "vaxcer-data-redis") { resolver ->
            RedisHealthIndicator(resolver.resolve(InjectionPoint(Redis::class))!!)
        })
    }
}
