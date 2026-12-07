package io.vaxcer.data

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * `vaxcer.data.datasource.*` 설정.
 * ```toml
 * [vaxcer.data.datasource]
 * url = "r2dbc:postgresql://localhost:5432/app"   # jdbc: 로 시작해도 된다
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
    /** true 면 시작할 때 연결을 확인하고, 실패하면 애플리케이션을 띄우지 않는다. */
    val failFast: Boolean = true,
)

public data class PoolProperties(
    val initialSize: Int = 2,
    val maxSize: Int = 10,
    val maxIdleTime: Duration = 30.minutes,
    /** 풀에서 연결을 얻기까지 기다리는 최대 시간. */
    val maxAcquireTime: Duration = 5.seconds,
    /** 연결을 꺼낼 때 실행할 검증 쿼리. 비우면 드라이버의 검증을 쓴다. */
    val validationQuery: String? = null,
)
