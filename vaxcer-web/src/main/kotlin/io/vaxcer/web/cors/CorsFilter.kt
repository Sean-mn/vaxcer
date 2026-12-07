package io.vaxcer.web.cors

import io.vaxcer.core.Ordered
import io.vaxcer.web.filter.FilterChain
import io.vaxcer.web.filter.WebFilter
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.HttpStatus
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

public class CorsConfig(
    /** 정확한 origin(`https://app.example.com`) 이나 `*`. */
    public val allowedOrigins: Set<String> = setOf("*"),
    public val allowedMethods: Set<HttpMethod> = setOf(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.POST),
    /** `*` 면 프리플라이트가 요청한 헤더를 모두 허용한다. */
    public val allowedHeaders: Set<String> = setOf("*"),
    public val exposedHeaders: Set<String> = emptySet(),
    public val allowCredentials: Boolean = false,
    public val maxAge: Duration? = 30.minutes,
) {
    init {
        require(!(allowCredentials && "*" in allowedOrigins)) {
            "allowCredentials 가 true 면 allowedOrigins 에 '*' 를 쓸 수 없습니다. origin 을 명시하세요"
        }
        require(allowedOrigins.isNotEmpty()) { "allowedOrigins 가 비어 있습니다" }
    }

    internal val anyOrigin = "*" in allowedOrigins
    internal val anyHeader = "*" in allowedHeaders
    internal val allowedHeadersLower = allowedHeaders.mapTo(HashSet()) { it.lowercase() }
}

/**
 * CORS 처리 필터. 다른 필터보다 먼저 실행되어 프리플라이트(OPTIONS) 요청에 라우팅 없이 응답한다.
 * `@Vaxel` 으로 등록하거나 `runVaxcer { cors(CorsConfig(...)) }` 로 켠다.
 */
public class CorsFilter(private val config: CorsConfig) : WebFilter, Ordered {
    override val order: Int = Ordered.HIGHEST + 100

    override suspend fun filter(request: HttpRequest, chain: FilterChain): HttpResponse {
        val origin = request.headers[ORIGIN] ?: return chain.proceed(request)
        val allowed = config.anyOrigin || origin in config.allowedOrigins

        if (request.method == HttpMethod.OPTIONS && REQUEST_METHOD in request.headers) {
            return preflight(request, origin, allowed)
        }

        val response = chain.proceed(request)
        if (allowed) {
            val headers = response.headers
            headers[ALLOW_ORIGIN] = allowOriginValue(origin)
            if (config.allowCredentials) headers[ALLOW_CREDENTIALS] = "true"
            if (config.exposedHeaders.isNotEmpty()) headers[EXPOSE_HEADERS] = config.exposedHeaders.joinToString(", ")
            if (!config.anyOrigin || config.allowCredentials) headers.add(VARY, ORIGIN)
        }
        return response
    }

    private fun preflight(request: HttpRequest, origin: String, allowed: Boolean): HttpResponse {
        val method = HttpMethod.resolve(request.headers[REQUEST_METHOD].orEmpty())
        val requestedHeaders = request.headers[REQUEST_HEADERS].orEmpty()
            .split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val headersAllowed = config.anyHeader || requestedHeaders.all { it.lowercase() in config.allowedHeadersLower }

        if (!allowed || method == null || method !in config.allowedMethods || !headersAllowed) {
            return HttpResponse.status(HttpStatus.FORBIDDEN)
        }

        val response = HttpResponse.noContent()
        val headers = response.headers
        headers[ALLOW_ORIGIN] = allowOriginValue(origin)
        headers[ALLOW_METHODS] = config.allowedMethods.sorted().joinToString(", ")
        if (requestedHeaders.isNotEmpty()) {
            headers[ALLOW_HEADERS] = if (config.anyHeader) requestedHeaders.joinToString(", ") else config.allowedHeaders.joinToString(", ")
        }
        if (config.allowCredentials) headers[ALLOW_CREDENTIALS] = "true"
        config.maxAge?.let { headers[MAX_AGE] = it.inWholeSeconds.toString() }
        headers[VARY] = "$ORIGIN, $REQUEST_METHOD, $REQUEST_HEADERS"
        return response
    }

    /** credentials 가 없으면 `*` 를 그대로 쓰고, 있으면 origin 을 돌려준다. */
    private fun allowOriginValue(origin: String): String =
        if (config.anyOrigin && !config.allowCredentials) "*" else origin

    private companion object {
        const val ORIGIN = "Origin"
        const val VARY = "Vary"
        const val REQUEST_METHOD = "Access-Control-Request-Method"
        const val REQUEST_HEADERS = "Access-Control-Request-Headers"
        const val ALLOW_ORIGIN = "Access-Control-Allow-Origin"
        const val ALLOW_METHODS = "Access-Control-Allow-Methods"
        const val ALLOW_HEADERS = "Access-Control-Allow-Headers"
        const val ALLOW_CREDENTIALS = "Access-Control-Allow-Credentials"
        const val EXPOSE_HEADERS = "Access-Control-Expose-Headers"
        const val MAX_AGE = "Access-Control-Max-Age"
    }
}
