package io.vaxcer.web.filter

import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse

/**
 * 모든 요청을 감싸는 필터. 라우팅 전에 실행되므로 404, 405 응답도 지나간다.
 * Vaxel로 등록하면 자동으로 적용되고, 순서는 `@Order` 나 `Ordered` 로 정한다(작을수록 바깥).
 *
 * 핸들러와 필터 안쪽에서 던진 예외는 이미 응답으로 바뀌어 [FilterChain.proceed] 가 돌려준다.
 * 필터 자신이 던진 예외도 에러 응답으로 바뀐다.
 *
 * ```
 * @Component
 * class TimingFilter : WebFilter {
 *     override suspend fun filter(request: HttpRequest, chain: FilterChain): HttpResponse {
 *         val start = System.nanoTime()
 *         return chain.proceed(request).also { log.info("{} {} {}ms", request.method, request.path, ...) }
 *     }
 * }
 * ```
 */
public fun interface WebFilter {
    public suspend fun filter(request: HttpRequest, chain: FilterChain): HttpResponse
}

public fun interface FilterChain {
    public suspend fun proceed(request: HttpRequest): HttpResponse
}
