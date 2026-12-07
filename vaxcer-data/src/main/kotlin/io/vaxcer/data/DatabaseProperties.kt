package io.vaxcer.data

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Configuration under `vaxcer.data.datasource.*`.
 * ```toml
 * [vaxcer.data.datasource]
 * url = "r2dbc:postgresql://localhost:5432/app"   # A jdbc: URL also works.
 * username = "app"
 * password = "${DB_PASSWORD}"
 *
 * [vaxcer.data.datasource.pool]
 * max-size = 20
 * ```
 */
public data class DatabaseProperties(
    val url: String,
    val username: String? = null,
    val password: String? = null,
    val pool: PoolProperties = PoolProperties(),
    /** Checks the connection on startup and aborts startup if the check fails. */
    val failFast: Boolean = true,
)

public data class PoolProperties(
    val initialSize: Int = 2,
    val maxSize: Int = 10,
    val maxIdleTime: Duration = 30.minutes,
    /** Maximum time to wait for a connection from the pool. */
    val maxAcquireTime: Duration = 5.seconds,
    /** Query to run when acquiring a connection. If omitted, the pool uses driver validation. */
    val validationQuery: String? = null,
)
