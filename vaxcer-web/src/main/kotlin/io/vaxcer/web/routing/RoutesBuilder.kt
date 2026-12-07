package io.vaxcer.web.routing

import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse

@DslMarker
public annotation class VaxcerDsl

/**
 * Registers routes with lambdas. Use it in tests or applications that define routes without controller annotations.
 *
 * ```
 * routes {
 *     get("/hello") { HttpResponse.ok("hello") }
 *     prefix("/users") {
 *         get("/{id}") { req -> HttpResponse.ok(req.pathVariable("id")) }
 *     }
 * }
 * ```
 */
@VaxcerDsl
public class RoutesBuilder internal constructor(
    private val router: Router,
    private val basePath: String,
) {
    /** When [streamingBody] is true, the transport delivers incoming chunks through [HttpRequest.bodyStream]. */
    public fun route(method: HttpMethod, path: String, streamingBody: Boolean = false, handler: suspend (HttpRequest) -> HttpResponse) {
        val routeHandler = if (streamingBody) RouteHandler.streaming(handler) else RouteHandler { handler(it) }
        router.add(method, join(basePath, path), routeHandler)
    }

    public fun get(path: String, handler: suspend (HttpRequest) -> HttpResponse): Unit = route(HttpMethod.GET, path, false, handler)
    public fun post(path: String, streamingBody: Boolean = false, handler: suspend (HttpRequest) -> HttpResponse): Unit =
        route(HttpMethod.POST, path, streamingBody, handler)
    public fun put(path: String, streamingBody: Boolean = false, handler: suspend (HttpRequest) -> HttpResponse): Unit =
        route(HttpMethod.PUT, path, streamingBody, handler)
    public fun patch(path: String, streamingBody: Boolean = false, handler: suspend (HttpRequest) -> HttpResponse): Unit =
        route(HttpMethod.PATCH, path, streamingBody, handler)
    public fun delete(path: String, handler: suspend (HttpRequest) -> HttpResponse): Unit = route(HttpMethod.DELETE, path, false, handler)

    public fun prefix(path: String, block: RoutesBuilder.() -> Unit) {
        RoutesBuilder(router, join(basePath, path)).block()
    }

    private fun join(base: String, path: String): String {
        val b = base.trimEnd('/')
        val p = if (path.startsWith("/")) path else "/$path"
        return if (b.isEmpty()) p else b + p
    }
}

public fun Router.routes(block: RoutesBuilder.() -> Unit): Router = apply { RoutesBuilder(this, "").block() }
