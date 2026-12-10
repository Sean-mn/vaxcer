package io.vaxcer.web.resource

import io.vaxcer.runtime.BlockingDispatcher
import io.vaxcer.web.WebHandler
import io.vaxcer.web.http.HttpHeader
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.routing.PathDecoder
import io.vaxcer.web.routing.PathPattern
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.net.JarURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Serves files for GET and HEAD requests that match no route.
 *
 * - [locations] are searched in order. Use `classpath:static` for resources packaged with the application
 *   or `file:/var/www` for a directory.
 * - [pathPrefix] is the URL path where the files start, for example `/` or `/assets`.
 * - A request for a directory path, such as `/`, serves its `index.html`.
 * - Paths with `.` or `..` segments, backslashes, or NUL characters return 404, so a request cannot leave a location.
 * - Responses carry `Last-Modified` when the source knows it, and `If-Modified-Since` returns 304.
 */
public class StaticResources(
    locations: List<String>,
    pathPrefix: String = "/",
    private val cacheControl: String? = null,
    private val classLoader: ClassLoader = Thread.currentThread().contextClassLoader ?: StaticResources::class.java.classLoader,
) : WebHandler.NotFoundHandler {
    private val prefix: List<String> = PathPattern.parse(pathPrefix.ifEmpty { "/" }).raw.split('/').filter { it.isNotEmpty() }
    private val sources: List<Source> = locations.map(::source)

    override suspend fun handle(request: HttpRequest): HttpResponse? {
        val relative = relativePath(request.path) ?: return null
        val resource = withContext(BlockingDispatcher.dispatcher) { sources.firstNotNullOfOrNull { it.find(relative) } } ?: return null

        val headers = HttpHeaders.of(HttpHeaders.CONTENT_TYPE to contentType(relative.substringAfterLast('/')))
        cacheControl?.let { headers[HttpHeader.CACHE_CONTROL] = it }
        resource.lastModified?.let { modified ->
            headers["Last-Modified"] = HTTP_DATE.format(modified)
            val since = request.headers["If-Modified-Since"]?.let { runCatching { ZonedDateTime.parse(it, HTTP_DATE).toInstant() }.getOrNull() }
            if (since != null && !modified.truncatedTo(ChronoUnit.SECONDS).isAfter(since)) {
                resource.close()
                return HttpResponse(HttpStatus.NOT_MODIFIED, headers)
            }
        }
        if (resource.length in 0..BUFFERED_LIMIT) {
            val bytes = withContext(BlockingDispatcher.dispatcher) { resource.open().use(InputStream::readAllBytes) }
            return HttpResponse(HttpStatus.OK, headers, bytes)
        }
        val chunks = flow {
            resource.open().use { input ->
                val buffer = ByteArray(CHUNK)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read > 0) emit(buffer.copyOf(read))
                }
            }
        }.flowOn(BlockingDispatcher.dispatcher)
        return HttpResponse(HttpStatus.OK, headers, stream = chunks)
    }

    /** Returns the decoded path below [prefix], or null if the request is outside it or has an unsafe segment. */
    internal fun relativePath(rawPath: String): String? {
        val segments = try {
            rawPath.split('/').filter { it.isNotEmpty() }.map(PathDecoder::decode)
        } catch (_: RuntimeException) {
            return null
        }
        if (segments.size < prefix.size || segments.subList(0, prefix.size) != prefix) return null
        val rest = segments.drop(prefix.size)
        if (rest.any { it == "." || it == ".." || '/' in it || '\\' in it || '\u0000' in it }) return null
        val directory = rest.isEmpty() || rawPath.endsWith("/")
        return (rest + if (directory) listOf("index.html") else emptyList()).joinToString("/")
    }

    private fun source(location: String): Source = when {
        location.startsWith("classpath:") -> ClasspathSource(location.removePrefix("classpath:").trim('/'), classLoader)
        location.startsWith("file:") -> FileSource(Path.of(location.removePrefix("file:")).toAbsolutePath().normalize())
        else -> throw IllegalArgumentException("Static resource location must start with classpath: or file: ($location)")
    }

    private interface Source {
        fun find(relative: String): Resource?
    }

    private interface Resource {
        /** Size in bytes, or -1 if unknown. */
        val length: Long
        val lastModified: Instant?
        fun open(): InputStream
        fun close() {}
    }

    private class FileSource(private val root: Path) : Source {
        override fun find(relative: String): Resource? {
            val file = try {
                root.resolve(relative).normalize()
            } catch (_: java.nio.file.InvalidPathException) {
                return null
            }
            if (!file.startsWith(root) || !Files.isRegularFile(file)) return null
            // Reject a symbolic link that points outside the root.
            if (!file.toRealPath().startsWith(root.toRealPath())) return null
            return object : Resource {
                override val length = Files.size(file)
                override val lastModified: Instant = Files.getLastModifiedTime(file).toInstant()
                override fun open(): InputStream = Files.newInputStream(file)
            }
        }
    }

    private class ClasspathSource(private val base: String, private val loader: ClassLoader) : Source {
        override fun find(relative: String): Resource? {
            val url: URL = loader.getResource(if (base.isEmpty()) relative else "$base/$relative") ?: return null
            val connection = url.openConnection()
            // A classpath directory also resolves to a URL. Serve regular files only.
            val isFile = when {
                url.protocol == "file" -> Files.isRegularFile(Path.of(url.toURI()))
                connection is JarURLConnection -> connection.jarEntry?.isDirectory == false
                else -> true
            }
            if (!isFile) return null
            return object : Resource {
                override val length = connection.contentLengthLong
                override val lastModified: Instant? = connection.lastModified.takeIf { it > 0 }?.let(Instant::ofEpochMilli)
                override fun open(): InputStream = connection.getInputStream()
                override fun close() {
                    if (connection is JarURLConnection && !connection.useCaches) runCatching { connection.jarFile.close() }
                }
            }
        }
    }

    public companion object {
        private const val BUFFERED_LIMIT = 1024L * 1024
        private const val CHUNK = 64 * 1024
        private val HTTP_DATE: DateTimeFormatter = DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC)

        private val TYPES = mapOf(
            "html" to "text/html; charset=UTF-8", "htm" to "text/html; charset=UTF-8",
            "css" to "text/css; charset=UTF-8", "js" to "text/javascript; charset=UTF-8", "mjs" to "text/javascript; charset=UTF-8",
            "json" to "application/json", "map" to "application/json", "txt" to "text/plain; charset=UTF-8",
            "xml" to "application/xml", "svg" to "image/svg+xml", "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg",
            "gif" to "image/gif", "webp" to "image/webp", "avif" to "image/avif", "ico" to "image/x-icon",
            "woff" to "font/woff", "woff2" to "font/woff2", "ttf" to "font/ttf", "otf" to "font/otf",
            "pdf" to "application/pdf", "wasm" to "application/wasm", "mp4" to "video/mp4", "webm" to "video/webm",
            "mp3" to "audio/mpeg", "wav" to "audio/wav", "csv" to "text/csv; charset=UTF-8", "webmanifest" to "application/manifest+json",
        )

        /** Returns the media type for a file name from its extension, or `application/octet-stream`. */
        public fun contentType(fileName: String): String =
            TYPES[fileName.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"
    }
}
