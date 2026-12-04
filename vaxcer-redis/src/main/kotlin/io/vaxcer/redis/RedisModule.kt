package io.vaxcer.redis

import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.BeanContainer
import io.vaxcer.core.container.BeanCreationException
import io.vaxcer.core.container.BeanDefinition
import io.vaxcer.core.container.InjectionPoint

/** `redis.url` 이 있으면 [Redis] 와 [RedisOperations] 빈을 등록한다. 시작할 때 연결하고, 실패하면 시작하지 않는다. */
public class RedisModule : VaxcerModule {
    override val name: String = "redis"

    override fun configure(container: BeanContainer) {
        val environment = container.environment
        if (environment["redis.url"] == null) return

        container.register(BeanDefinition("redis", Redis::class, fallback = true, source = "vaxcer-redis") {
            try {
                Redis(environment.bind<RedisProperties>("redis"))
            } catch (e: IllegalStateException) {
                throw BeanCreationException(e.message ?: "Redis 연결 실패", e)
            }
        })
        container.register(BeanDefinition("redisOperations", RedisOperations::class, fallback = true, source = "vaxcer-redis") { resolver ->
            RedisOperations(resolver.resolve(InjectionPoint(Redis::class))!!)
        })
    }
}
