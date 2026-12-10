package io.vaxcer.web.mvc

import io.vaxcer.web.annotation.CookieValue
import io.vaxcer.web.annotation.FormField
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.http.FilePart
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.routing.RouteMatch
import io.vaxcer.web.routing.Router
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ParameterBindingTest {
    class Controller {
        @GetMapping("/cookie")
        fun cookie(@CookieValue session: String, @CookieValue("theme") color: String = "light") = "$session/$color"

        @PostMapping("/form")
        fun form(@FormField name: String, @FormField count: Int, @FormField file: FilePart?, @FormField tags: List<String> = emptyList()) =
            "$name/$count/${file?.filename}/$tags"
    }

    private val router = Router().also { ControllerRegistrar(it, JacksonJsonCodec(defaultJsonMapper())).register(Controller()) }

    private fun call(method: HttpMethod, path: String, body: String = "", vararg headers: Pair<String, String>): String = runBlocking {
        val request = object : HttpRequest {
            override val method = method
            override val path = path
            override val headers = HttpHeaders.of(*headers)
            override val queryParameters = emptyMap<String, List<String>>()
            override val pathVariables = emptyMap<String, String>()
            override val body = body.toByteArray()
        }
        val match = router.match(method, path) as RouteMatch.Found
        String(match.route.handler.handle(request).body)
    }

    @Test
    fun `binds cookies and uses defaults for missing ones`() {
        assertEquals("abc/light", call(HttpMethod.GET, "/cookie", headers = arrayOf("Cookie" to "session=abc")))
        assertEquals("abc/dark", call(HttpMethod.GET, "/cookie", headers = arrayOf("Cookie" to "theme=dark; session=abc")))
    }

    @Test
    fun `binds url-encoded and multipart form fields`() {
        assertEquals(
            "kim/3/null/[a, b]",
            call(HttpMethod.POST, "/form", "name=kim&count=3&tags=a&tags=b", "Content-Type" to "application/x-www-form-urlencoded"),
        )
        val multipart = "--z\r\nContent-Disposition: form-data; name=\"name\"\r\n\r\nlee\r\n--z\r\nContent-Disposition: form-data; name=\"count\"\r\n\r\n1\r\n" +
            "--z\r\nContent-Disposition: form-data; name=\"file\"; filename=\"f.png\"\r\nContent-Type: image/png\r\n\r\nPNG\r\n--z--\r\n"
        assertEquals("lee/1/f.png/[]", call(HttpMethod.POST, "/form", multipart, "Content-Type" to "multipart/form-data; boundary=z"))
    }
}
