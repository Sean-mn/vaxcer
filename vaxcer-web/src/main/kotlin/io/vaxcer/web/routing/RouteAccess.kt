package io.vaxcer.web.routing

import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse

/** Access policy for a matched route. Returns null to permit the request or a response to deny it. */
public fun interface RouteAccess {
    public suspend fun authorize(request: HttpRequest, route: Route): HttpResponse?
}
