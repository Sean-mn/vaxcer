package io.vaxcer.web

import io.vaxcer.web.error.DefaultErrorHandler
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.routing.Router
import io.vaxcer.web.routing.routes
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds

class WebHandlerTest {
    private val errors = DefaultErrorHandler(JacksonJsonCodec(defaultJsonMapper()))
    private val router = Router().routes {
        get("/hang") { awaitCancellation() }
        get("/ok") { HttpResponse.ok("ok") }
    }

    private fun request(method: HttpMethod, path: String) = object : HttpRequest {
        override val method = method
        override val path = path
        override val headers = HttpHeaders()
        override val queryParameters = emptyMap<String, List<String>>()
        override val pathVariables = emptyMap<String, String>()
        override val body = ByteArray(0)
    }

    @Test
    fun `returns 503 when the handler exceeds the request timeout`() = runBlocking {
        val handler = WebHandler(router, errors, emptyList(), null, requestTimeout = 50.milliseconds)
        assertEquals(503, handler.handle(request(HttpMethod.GET, "/hang")).status.code)
        assertEquals(200, handler.handle(request(HttpMethod.GET, "/ok")).status.code)
    }

    @Test
    fun `uses the not-found handler only for unmatched GET and HEAD requests`() = runBlocking {
        val handler = WebHandler(router, errors, emptyList(), null, notFound = { if (it.path == "/file") HttpResponse.ok("file") else null })
        assertEquals("file", String(handler.handle(request(HttpMethod.GET, "/file")).body))
        assertEquals(200, handler.handle(request(HttpMethod.HEAD, "/file")).status.code)
        assertEquals(404, handler.handle(request(HttpMethod.GET, "/other")).status.code)
        assertEquals(404, handler.handle(request(HttpMethod.POST, "/file")).status.code)
        assertEquals(405, handler.handle(request(HttpMethod.POST, "/ok")).status.code)
    }
}
