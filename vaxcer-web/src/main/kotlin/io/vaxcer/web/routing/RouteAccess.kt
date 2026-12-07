package io.vaxcer.web.routing

import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse

/** 매칭된 라우트의 접근 정책. 허용하면 null, 거절하면 보낼 응답을 돌려준다. */
public fun interface RouteAccess {
    public suspend fun authorize(request: HttpRequest, route: Route): HttpResponse?
}
