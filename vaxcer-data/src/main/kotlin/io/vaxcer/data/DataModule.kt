package io.vaxcer.data

import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.BeanContainer
import io.vaxcer.core.container.BeanCreationException
import io.vaxcer.core.container.BeanDefinition
import io.vaxcer.core.container.InjectionPoint
import io.r2dbc.spi.ValidationDepth
import kotlinx.coroutines.reactive.awaitFirstOrNull
import kotlinx.coroutines.reactive.awaitSingle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** `datasource.url` 이 있으면 [Database] 와 [DatabaseClient] 빈을 등록한다. */
public class DataModule : VaxcerModule {
    override val name: String = "data"

    override fun configure(container: BeanContainer) {
        val environment = container.environment
        if (environment["datasource.url"] == null) return

        container.register(BeanDefinition("database", Database::class, fallback = true, source = "vaxcer-data") {
            val properties = environment.bind<DatabaseProperties>("datasource")
            val database = Database(properties)
            if (properties.failFast) verify(database, properties)
            database
        })
        container.register(BeanDefinition("databaseClient", DatabaseClient::class, fallback = true, source = "vaxcer-data") { resolver ->
            DatabaseClient(resolver.resolve(InjectionPoint(Database::class))!!)
        })
    }

    /** 시작 시점(메인 스레드)에 한 번 연결을 확인한다. */
    private fun verify(database: Database, properties: DatabaseProperties) {
        try {
            runBlocking {
                withTimeout(properties.pool.maxAcquireTime) {
                    val connection = database.connectionFactory.create().awaitSingle()
                    try {
                        check(connection.validate(ValidationDepth.REMOTE).awaitSingle()) { "연결 검증에 실패했습니다" }
                    } finally {
                        connection.close().awaitFirstOrNull()
                    }
                }
            }
        } catch (e: Throwable) {
            database.close()
            throw BeanCreationException("데이터베이스에 연결할 수 없습니다 (${database.displayUrl}): ${e.message}", e)
        }
    }
}
