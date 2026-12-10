package io.vaxcer.data

import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.VaxelContainer
import io.vaxcer.core.container.VaxelCreationException
import io.vaxcer.core.container.VaxelDefinition
import io.vaxcer.core.container.InjectionPoint
import io.r2dbc.spi.ValidationDepth
import kotlinx.coroutines.reactive.awaitFirstOrNull
import kotlinx.coroutines.reactive.awaitSingle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Registers the [Database] and [DatabaseClient] Vaxels when `vaxcer.data.datasource.url` is set. */
public class DataModule : VaxcerModule {
    override val name: String = "data"

    override fun configure(container: VaxelContainer) {
        val environment = container.environment
        if (environment["vaxcer.data.datasource.url"] == null) return

        container.register(VaxelDefinition("database", Database::class, fallback = true, source = "vaxcer-data") {
            val properties = environment.bind<DatabaseProperties>("vaxcer.data.datasource")
            val database = Database(properties)
            if (properties.failFast) verify(database, properties)
            database
        })
        container.register(VaxelDefinition("databaseClient", DatabaseClient::class, fallback = true, source = "vaxcer-data") { resolver ->
            DatabaseClient(resolver.resolve(InjectionPoint(Database::class))!!)
        })
        container.register(VaxelDefinition("databaseHealthIndicator", DatabaseHealthIndicator::class, source = "vaxcer-data") { resolver ->
            DatabaseHealthIndicator(resolver.resolve(InjectionPoint(Database::class))!!)
        })
    }

    /** Checks the connection once on the main thread during startup. */
    private fun verify(database: Database, properties: DatabaseProperties) {
        try {
            runBlocking {
                withTimeout(properties.pool.maxAcquireTime) {
                    val connection = database.connectionFactory.create().awaitSingle()
                    try {
                        check(connection.validate(ValidationDepth.REMOTE).awaitSingle()) { "Database connection validation failed" }
                    } finally {
                        connection.close().awaitFirstOrNull()
                    }
                }
            }
        } catch (e: Throwable) {
            database.close()
            throw VaxelCreationException("Could not connect to the database (${database.displayUrl}): ${e.message}", e)
        }
    }
}
