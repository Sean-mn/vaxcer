package io.vaxcer.web.resource

import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StaticResourcesTest {
    @TempDir
    lateinit var root: Path

    private fun get(path: String, vararg headers: Pair<String, String>) = object : HttpRequest {
        override val method = HttpMethod.GET
        override val path = path
        override val headers = HttpHeaders.of(*headers)
        override val queryParameters = emptyMap<String, List<String>>()
        override val pathVariables = emptyMap<String, String>()
        override val body = ByteArray(0)
    }

    @Test
    fun `maps request paths below the prefix and rejects traversal`() {
        val resources = StaticResources(listOf("classpath:static"), "/assets")
        assertEquals("app.js", resources.relativePath("/assets/app.js"))
        assertEquals("index.html", resources.relativePath("/assets"))
        assertEquals("docs/index.html", resources.relativePath("/assets/docs/"))
        assertEquals("a b.txt", resources.relativePath("/assets/a%20b.txt"))
        assertNull(resources.relativePath("/other/app.js"))
        assertNull(resources.relativePath("/assets/../secret"))
        assertNull(resources.relativePath("/assets/%2e%2e/secret"))
        assertNull(resources.relativePath("/assets/a%2Fb"))
        assertNull(resources.relativePath("/assets/a%5Cb"))
        assertNull(resources.relativePath("/assets/a%00b"))
    }

    @Test
    fun `serves files with type and last modified, and answers 304`() = runBlocking {
        Files.writeString(root.resolve("index.html"), "<p>home</p>")
        Files.createDirectory(root.resolve("css"))
        Files.writeString(root.resolve("css/site.css"), "body{}")
        val resources = StaticResources(listOf("file:$root"), cacheControl = "max-age=60")

        val home = resources.handle(get("/"))!!
        assertEquals("<p>home</p>", String(home.body))
        assertEquals("text/html; charset=UTF-8", home.headers[HttpHeaders.CONTENT_TYPE])
        assertEquals("max-age=60", home.headers["Cache-Control"])

        val css = resources.handle(get("/css/site.css"))!!
        assertEquals("text/css; charset=UTF-8", css.headers[HttpHeaders.CONTENT_TYPE])
        val notModified = resources.handle(get("/css/site.css", "If-Modified-Since" to css.headers["Last-Modified"]!!))!!
        assertEquals(304, notModified.status.code)

        assertNull(resources.handle(get("/css")))
        assertNull(resources.handle(get("/missing.txt")))
    }

    @Test
    fun `does not follow a symbolic link out of the root`() = runBlocking {
        val outside = Files.createTempFile("outside", ".txt")
        try {
            Files.createSymbolicLink(root.resolve("link.txt"), outside)
            assertNull(StaticResources(listOf("file:$root")).handle(get("/link.txt")))
        } finally {
            Files.deleteIfExists(outside)
        }
    }
}
