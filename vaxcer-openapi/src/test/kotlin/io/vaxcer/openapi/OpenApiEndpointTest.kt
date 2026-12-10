package io.vaxcer.openapi

import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.routing.RouteMatch
import io.vaxcer.web.routing.Router
import io.vaxcer.web.routing.routes
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class OpenApiEndpointTest {
    private val router = Router()

    private fun get(path: String): HttpResponse = runBlocking {
        val request = object : HttpRequest {
            override val method = HttpMethod.GET
            override val path = path
            override val headers = HttpHeaders()
            override val queryParameters = emptyMap<String, List<String>>()
            override val pathVariables = emptyMap<String, String>()
            override val body = ByteArray(0)
        }
        (router.match(HttpMethod.GET, path) as RouteMatch.Found).route.handler.handle(request)
    }

    @Test
    fun `serves a document that lists later routes but not its own paths`() {
        val endpoint = OpenApiEndpoint(OpenApiProperties(ui = true, title = "<Shop>"), OpenApiInfo(title = "<Shop>"), JacksonJsonCodec(defaultJsonMapper()))
        router.routes(endpoint::register)
        router.routes { get("/items") { HttpResponse.ok("") } }

        val document = String(get("/openapi.json").body)
        assertContains(document, "\"/items\"")
        assertFalse(document.contains("/swagger-ui"), document)
        assertFalse(document.contains("\"/openapi.json\""), document)

        val page = get("/swagger-ui")
        assertEquals("text/html; charset=UTF-8", page.headers[HttpHeaders.CONTENT_TYPE])
        assertContains(String(page.body), "<title>&lt;Shop&gt;</title>")
    }
}
