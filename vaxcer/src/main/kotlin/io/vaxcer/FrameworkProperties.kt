package io.vaxcer

import io.vaxcer.core.convert.DataSize
import io.vaxcer.runtime.BlockingDispatcher
import io.vaxcer.runtime.BlockingMonitor
import io.vaxcer.web.cors.CorsConfig
import io.vaxcer.web.http.HttpMethod
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * `vaxcer.server.*` 설정.
 * ```toml
 * [vaxcer.server]
 * port = 8080
 * max-content-length = "10MB"
 * shutdown-grace-period = "10s"
 *
 * [vaxcer.server.cors]
 * enabled = true
 * allowed-origins = ["https://app.example.com"]
 * ```
 */
internal data class ServerProperties(
    val host: String = "0.0.0.0",
    val port: Int = 8080,
    val ioThreads: Int = 0,
    val maxContentLength: DataSize = DataSize.ofMegabytes(10),
    val shutdownGracePeriod: Duration = 10.seconds,
    val cors: CorsProperties = CorsProperties(),
    /** auto, nio, epoll, kqueue, io_uring */
    val transport: io.vaxcer.web.server.Transport = io.vaxcer.web.server.Transport.AUTO,
    /** 스트리밍 본문(`@RequestBody body: Flow<...>`)의 최대 크기. 비우면 제한 없음. */
    val maxStreamingContentLength: DataSize? = null,
)

internal data class CorsProperties(
    val enabled: Boolean = false,
    val allowedOrigins: List<String> = listOf("*"),
    val allowedMethods: List<HttpMethod> = listOf(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.POST),
    val allowedHeaders: List<String> = listOf("*"),
    val exposedHeaders: List<String> = emptyList(),
    val allowCredentials: Boolean = false,
    val maxAge: Duration = 30.minutes,
) {
    fun toConfig() = CorsConfig(
        allowedOrigins = allowedOrigins.toSet(),
        allowedMethods = allowedMethods.toSet(),
        allowedHeaders = allowedHeaders.toSet(),
        exposedHeaders = exposedHeaders.toSet(),
        allowCredentials = allowCredentials,
        maxAge = maxAge,
    )
}

/**
 * `vaxcer.*` 설정.
 * ```toml
 * [vaxcer.profiles]
 * active = "prod"
 *
 * [vaxcer.blocking]
 * threads = 64             # @Blocking 워커 풀 크기
 * detection = true         # 이벤트루프 블로킹 감지
 * warn-threshold = "200ms"
 * ```
 */
internal data class VaxcerProperties(
    val blocking: BlockingProperties = BlockingProperties(),
)

internal data class BlockingProperties(
    val threads: Int = BlockingDispatcher.DEFAULT_PARALLELISM,
    val detection: Boolean = true,
    val warnThreshold: Duration = BlockingMonitor.DEFAULT_THRESHOLD,
)

/** `vaxcer.http.client.*`: 기본 [io.vaxcer.web.client.WebClient] 와 `@HttpClient` 인터페이스가 쓰는 설정. */
internal data class HttpClientProperties(
    val connectTimeout: Duration = 5.seconds,
    val readTimeout: Duration = 30.seconds,
    val propagateRequestId: Boolean = true,
    val followRedirects: Boolean = true,
) {
    internal fun toOptions() = io.vaxcer.web.client.WebClientOptions(connectTimeout, readTimeout, propagateRequestId, followRedirects)
}
