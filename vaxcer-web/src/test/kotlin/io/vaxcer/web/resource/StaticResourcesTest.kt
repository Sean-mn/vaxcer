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

    @Test
    fun `answers 304 to a matching ETag before checking the date`() = runBlocking {
        Files.writeString(root.resolve("a.txt"), "hello")
        val resources = StaticResources(listOf("file:$root"))
        val etag = resources.handle(get("/a.txt"))!!.headers["ETag"]!!
        assertEquals(304, resources.handle(get("/a.txt", "If-None-Match" to "\"other\", W/$etag"))!!.status.code)
        // A mismatching ETag wins over a matching date.
        val changed = resources.handle(get("/a.txt", "If-None-Match" to "\"other\"", "If-Modified-Since" to "Fri, 01 Jan 2100 00:00:00 GMT"))!!
        assertEquals(200, changed.status.code)
    }

    @Test
    fun `serves single byte ranges`() = runBlocking {
        Files.writeString(root.resolve("a.txt"), "0123456789")
        val resources = StaticResources(listOf("file:$root"))
        val full = resources.handle(get("/a.txt"))!!
        assertEquals("bytes", full.headers["Accept-Ranges"])

        val middle = resources.handle(get("/a.txt", "Range" to "bytes=2-4"))!!
        assertEquals(206, middle.status.code)
        assertEquals("234", String(middle.body))
        assertEquals("bytes 2-4/10", middle.headers["Content-Range"])
        assertEquals("789", String(resources.handle(get("/a.txt", "Range" to "bytes=-3"))!!.body))
        assertEquals("89", String(resources.handle(get("/a.txt", "Range" to "bytes=8-100"))!!.body))

        val outside = resources.handle(get("/a.txt", "Range" to "bytes=10-"))!!
        assertEquals(416, outside.status.code)
        assertEquals("bytes */10", outside.headers["Content-Range"])
        assertEquals(200, resources.handle(get("/a.txt", "Range" to "bytes=0-1,4-5"))!!.status.code)
        assertEquals(200, resources.handle(get("/a.txt", "Range" to "bytes=2-4", "If-Range" to "\"stale\""))!!.status.code)
        assertEquals(206, resources.handle(get("/a.txt", "Range" to "bytes=2-4", "If-Range" to full.headers["ETag"]!!))!!.status.code)
    }

    @Test
    fun `serves a precompressed variant that the client accepts`() = runBlocking {
        Files.writeString(root.resolve("app.js"), "plain")
        Files.writeString(root.resolve("app.js.gz"), "gzipped")
        Files.writeString(root.resolve("other.js.br"), "orphan")
        val resources = StaticResources(listOf("file:$root"), precompressed = true)

        val gzip = resources.handle(get("/app.js", "Accept-Encoding" to "br;q=0, gzip"))!!
        assertEquals("gzipped", String(gzip.body))
        assertEquals("gzip", gzip.headers["Content-Encoding"])
        assertEquals("text/javascript; charset=UTF-8", gzip.headers[HttpHeaders.CONTENT_TYPE])
        assertEquals("Accept-Encoding", gzip.headers["Vary"])
        assertNull(gzip.headers["Accept-Ranges"])

        val plain = resources.handle(get("/app.js"))!!
        assertEquals("plain", String(plain.body))
        assertNull(plain.headers["Content-Encoding"])
        assertNull(resources.handle(get("/other.js", "Accept-Encoding" to "br")))
        assertEquals(listOf("br", "gzip"), StaticResources.acceptedEncodings("gzip;q=0.5, br, deflate"))
    }
}
