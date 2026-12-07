package io.vaxcer.web.routing

import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse

/** A handler registered with the router. Annotated controller methods are converted into this form. */
public fun interface RouteHandler {
    public suspend fun handle(request: HttpRequest): HttpResponse

    /** When true, the transport exposes the body through [HttpRequest.bodyStream] as chunks arrive. */
    public val streamingBody: Boolean get() = false

    public companion object {
        /** A handler that accepts a streaming request body. */
        public fun streaming(handler: suspend (HttpRequest) -> HttpResponse): RouteHandler = object : RouteHandler {
            override val streamingBody: Boolean get() = true
            override suspend fun handle(request: HttpRequest): HttpResponse = handler(request)
        }
    }
}
