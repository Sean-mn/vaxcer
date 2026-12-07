package io.vaxcer.data.redis

import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.VaxelContainer
import io.vaxcer.core.container.VaxelCreationException
import io.vaxcer.core.container.VaxelDefinition
import io.vaxcer.core.container.InjectionPoint

/** Registers [Redis] and [RedisOperations] Vaxels when `vaxcer.data.redis.url` is set. A connection failure aborts startup. */
public class RedisModule : VaxcerModule {
    override val name: String = "redis"

    override fun configure(container: VaxelContainer) {
        val environment = container.environment
        if (environment["vaxcer.data.redis.url"] == null) return

        container.register(VaxelDefinition("redis", Redis::class, fallback = true, source = "vaxcer-data-redis") {
            try {
                Redis(environment.bind<RedisProperties>("vaxcer.data.redis"))
            } catch (e: IllegalStateException) {
                throw VaxelCreationException(e.message ?: "Could not connect to Redis", e)
            }
        })
        container.register(VaxelDefinition("redisOperations", RedisOperations::class, fallback = true, source = "vaxcer-data-redis") { resolver ->
            RedisOperations(resolver.resolve(InjectionPoint(Redis::class))!!)
        })
    }
}
