package io.vaxcer.web

import io.vaxcer.web.error.ErrorHandler
import io.vaxcer.web.error.MethodNotAllowedException
import io.vaxcer.web.error.ResponseStatusException
import io.vaxcer.web.filter.FilterChain
import io.vaxcer.web.filter.WebFilter
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.routing.RouteAccess
import io.vaxcer.web.routing.RouteMatch
import io.vaxcer.web.routing.Router
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * 요청 하나를 응답 하나로 바꾸는 진입점. 전송 계층은 바이트와 [HttpRequest]/[HttpResponse] 변환만 하고
 * 필터, 라우팅, 핸들러 실행, 에러 처리는 모두 여기서 한다. 네트워크 없이 테스트할 때도 이것을 직접 부른다.
 *
 * 처리 순서: 필터 체인 → 라우팅 → 핸들러. 핸들러 쪽 예외는 필터에 돌아가기 전에 응답으로 바뀐다.
 */
public class WebHandler(
    public val router: Router,
    private val errorHandler: ErrorHandler,
    filters: List<WebFilter>,
    private val access: RouteAccess?,
) {
    public constructor(router: Router, errorHandler: ErrorHandler, filters: List<WebFilter> = emptyList()) :
        this(router, errorHandler, filters, null)

    private val filters: Array<WebFilter> = filters.toTypedArray()

    /**
     * 이 요청의 본문을 모으지 않고 흘려보내야 하는지. 전송 계층이 요청 헤더를 받은 시점에 부른다.
     * 필터는 이 판단에 관여하지 않는다.
     */
    public fun acceptsStreamingBody(method: HttpMethod, path: String): Boolean = try {
        (router.match(method, path) as? RouteMatch.Found)?.route?.handler?.streamingBody == true
    } catch (_: RuntimeException) {
        false // 잘못된 경로는 일반 요청처럼 처리해서 400 을 돌려준다
    }

    public suspend fun handle(request: HttpRequest): HttpResponse =
        guarded(request) { filterAt(0, request) }

    private suspend fun filterAt(index: Int, request: HttpRequest): HttpResponse {
        if (index == filters.size) return guarded(request) { dispatch(request) }
        val next = FilterChain { filterAt(index + 1, it) }
        return filters[index].filter(request, next)
    }

    private suspend fun dispatch(request: HttpRequest): HttpResponse =
        when (val match = router.match(request.method, request.path)) {
            is RouteMatch.Found -> {
                currentCoroutineContext()[HttpExchangeObservation]?.route = match.route.pattern.raw
                val routed = RoutedRequest(request, match.pathVariables)
                access?.authorize(routed, match.route) ?: match.route.handler.handle(routed)
            }
            is RouteMatch.NotFound -> throw ResponseStatusException(HttpStatus.NOT_FOUND)
            is RouteMatch.MethodNotAllowed -> throw MethodNotAllowedException(match.allowed)
        }

    private suspend inline fun guarded(request: HttpRequest, block: () -> HttpResponse): HttpResponse =
        try {
            block()
        } catch (e: Throwable) {
            if (e is CancellationException) currentCoroutineContext().ensureActive()
            errorHandler.handle(request, e)
        }

    private class RoutedRequest(
        private val delegate: HttpRequest,
        override val pathVariables: Map<String, String>,
    ) : HttpRequest by delegate {
        // 위임은 기본 구현이 있는 멤버도 delegate 로 보내므로, pathVariables 를 읽는 멤버는 직접 구현한다.
        override fun pathVariable(name: String): String =
            pathVariables[name] ?: throw IllegalArgumentException("경로 변수가 없습니다: $name")

        override fun toString(): String = delegate.toString()
    }
}
