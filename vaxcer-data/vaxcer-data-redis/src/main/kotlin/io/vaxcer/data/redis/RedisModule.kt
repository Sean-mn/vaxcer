package io.vaxcer.data.redis

import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.VaxelContainer
import io.vaxcer.core.container.VaxelCreationException
import io.vaxcer.core.container.VaxelDefinition
import io.vaxcer.core.container.InjectionPoint

/** `vaxcer.data.redis.url` 이 있으면 [Redis] 와 [RedisOperations] Vaxel을 등록한다. 시작할 때 연결하고, 실패하면 시작하지 않는다. */
public class RedisModule : VaxcerModule {
    override val name: String = "redis"

    override fun configure(container: VaxelContainer) {
        val environment = container.environment
        if (environment["vaxcer.data.redis.url"] == null) return

        container.register(VaxelDefinition("redis", Redis::class, fallback = true, source = "vaxcer-data-redis") {
            try {
                Redis(environment.bind<RedisProperties>("vaxcer.data.redis"))
            } catch (e: IllegalStateException) {
                throw VaxelCreationException(e.message ?: "Redis 연결 실패", e)
            }
        })
        container.register(VaxelDefinition("redisOperations", RedisOperations::class, fallback = true, source = "vaxcer-data-redis") { resolver ->
            RedisOperations(resolver.resolve(InjectionPoint(Redis::class))!!)
        })
    }
}
