package io.vaxcer.web.routing

import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse

@DslMarker
public annotation class VaxcerDsl

/**
 * 람다로 라우트를 등록하는 DSL. 어노테이션 컨트롤러 없이 쓰거나 테스트에 쓴다.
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
    /** [streamingBody] 가 true 면 본문을 모으지 않고 [HttpRequest.bodyStream] 으로 받는다. */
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
