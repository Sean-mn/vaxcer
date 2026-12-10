package io.vaxcer.web.http

import io.vaxcer.runtime.currentRequestContextOrNull
import io.vaxcer.web.error.ResponseStatusException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/** A file uploaded in a `multipart/form-data` request. */
public class FilePart(
    /** The form field name. */
    public val name: String,
    /** The file name that the client sent. Do not use it as a path without validation. */
    public val filename: String,
    /** The part's `Content-Type`, or `application/octet-stream` if the client did not send one. */
    public val contentType: String,
    public val content: ByteArray,
) {
    public val size: Int get() = content.size

    override fun toString(): String = "FilePart($name, $filename, $contentType, $size bytes)"
}

/**
 * Fields and files of an `application/x-www-form-urlencoded` or `multipart/form-data` request body.
 * Read it with [HttpRequest.form] or bind single values with `@FormField`.
 */
public class Form(
    public val fields: Map<String, List<String>>,
    public val files: Map<String, List<FilePart>> = emptyMap(),
) {
    public fun field(name: String): String? = fields[name]?.firstOrNull()
    public fun file(name: String): FilePart? = files[name]?.firstOrNull()

    override fun toString(): String = "Form(fields=${fields.keys}, files=${files.keys})"

    public companion object {
        public val EMPTY: Form = Form(emptyMap())
        private const val ATTRIBUTE = "io.vaxcer.web.form"

        /** Parses [body] by its [contentType]. Throws a 415 response exception for other media types and a 400 exception for a malformed body. */
        public fun parse(contentType: String?, body: ByteArray): Form {
            val type = contentType?.substringBefore(';')?.trim()?.lowercase()
            return when (type) {
                "application/x-www-form-urlencoded" -> parseUrlEncoded(body)
                "multipart/form-data" -> {
                    val boundary = MediaTypes.parameter(contentType, "boundary")
                        ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "The multipart Content-Type has no boundary")
                    MultipartParser(body, boundary).parse()
                }
                else -> throw ResponseStatusException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "Expected application/x-www-form-urlencoded or multipart/form-data, got ${contentType ?: "no Content-Type"}",
                )
            }
        }

        internal fun parseUrlEncoded(body: ByteArray): Form {
            if (body.isEmpty()) return EMPTY
            val fields = LinkedHashMap<String, MutableList<String>>()
            var count = 0
            for (pair in String(body, StandardCharsets.ISO_8859_1).split('&')) {
                if (pair.isEmpty()) continue
                if (++count > MAX_FIELDS) throw ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "The form has more than $MAX_FIELDS fields")
                val eq = pair.indexOf('=')
                val name = decode(if (eq < 0) pair else pair.substring(0, eq))
                val value = if (eq < 0) "" else decode(pair.substring(eq + 1))
                fields.getOrPut(name) { mutableListOf() }.add(value)
            }
            return Form(fields)
        }

        private fun decode(text: String): String = try {
            // The body was read as ISO-8859-1, so convert the raw bytes back before percent-decoding them as UTF-8.
            URLDecoder.decode(String(text.toByteArray(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8), StandardCharsets.UTF_8)
        } catch (e: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Malformed form encoding")
        }

        internal suspend fun cached(request: HttpRequest): Form {
            val context = currentRequestContextOrNull()
            (context?.get(ATTRIBUTE) as? Form)?.let { return it }
            return parse(request.headers[HttpHeaders.CONTENT_TYPE], request.body).also { context?.set(ATTRIBUTE, it) }
        }

        internal const val MAX_FIELDS = 1000
    }
}

/**
 * Parses the request body as a form. Within a request, repeated calls reuse the first result.
 * The body must be buffered: a streaming route has an empty [HttpRequest.body].
 */
public suspend fun HttpRequest.form(): Form = Form.cached(this)

internal object MediaTypes {
    /** Returns a parameter of a media type such as `multipart/form-data; boundary="abc"`. */
    fun parameter(contentType: String, name: String): String? {
        for (part in contentType.split(';').drop(1)) {
            val eq = part.indexOf('=')
            if (eq < 0 || !part.substring(0, eq).trim().equals(name, ignoreCase = true)) continue
            val value = part.substring(eq + 1).trim()
            return if (value.length >= 2 && value.startsWith('"') && value.endsWith('"')) value.substring(1, value.length - 1) else value
        }
        return null
    }
}

/** Parses a buffered `multipart/form-data` body (RFC 7578). Searches for delimiters in linear time. */
internal class MultipartParser(private val body: ByteArray, boundary: String) {
    private val delimiter = "\r\n--$boundary".toByteArray(StandardCharsets.ISO_8859_1)
    private val failure = KmpTable(delimiter)

    init {
        if (boundary.isEmpty() || boundary.length > 200) throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid multipart boundary")
    }

    fun parse(): Form {
        val fields = LinkedHashMap<String, MutableList<String>>()
        val files = LinkedHashMap<String, MutableList<FilePart>>()
        // The first delimiter may appear at the start of the body without the leading CRLF.
        var position = if (startsWith(0, delimiter, 2)) delimiter.size - 2 else find(0).let { if (it < 0) malformed("no boundary found") else it + delimiter.size }
        var parts = 0
        while (true) {
            if (startsWith(position, DASH_DASH)) return Form(fields, files)
            if (!startsWith(position, CRLF)) malformed("expected CRLF after a boundary")
            position += 2
            val headerEnd = indexOf(HEADER_END, position)
            if (headerEnd < 0) malformed("part headers are not terminated")
            val headers = parseHeaders(String(body, position, headerEnd - position, StandardCharsets.UTF_8))
            val contentStart = headerEnd + HEADER_END.size
            val contentEnd = findDelimiter(contentStart)
            if (++parts > Form.MAX_FIELDS) throw ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "The form has more than ${Form.MAX_FIELDS} parts")

            val disposition = headers["content-disposition"] ?: malformed("a part has no Content-Disposition")
            if (disposition.substringBefore(';').trim().equals("form-data", ignoreCase = true)) {
                val name = MediaTypes.parameter(disposition, "name") ?: malformed("a part has no name")
                val filename = filename(disposition)
                val content = body.copyOfRange(contentStart, contentEnd)
                if (filename != null) {
                    val type = headers["content-type"] ?: "application/octet-stream"
                    files.getOrPut(name) { mutableListOf() }.add(FilePart(name, filename, type, content))
                } else {
                    fields.getOrPut(name) { mutableListOf() }.add(String(content, StandardCharsets.UTF_8))
                }
            }
            position = contentEnd + delimiter.size
        }
    }

    /** Prefers the RFC 5987 `filename*` parameter, then `filename`. */
    private fun filename(disposition: String): String? {
        MediaTypes.parameter(disposition, "filename*")?.let { encoded ->
            val quote = encoded.indexOf("''")
            if (quote > 0 && encoded.substring(0, quote).equals("UTF-8", ignoreCase = true)) {
                runCatching { return URLDecoder.decode(encoded.substring(quote + 2).replace("+", "%2B"), StandardCharsets.UTF_8) }
            }
        }
        return MediaTypes.parameter(disposition, "filename")
    }

    private fun parseHeaders(block: String): Map<String, String> {
        val headers = HashMap<String, String>()
        for (line in block.split("\r\n")) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        return headers
    }

    /** Returns the start of the next delimiter followed by `--` or CRLF. Other matches are part of the content. */
    private fun findDelimiter(from: Int): Int {
        var start = from
        while (true) {
            val index = find(start)
            if (index < 0) malformed("the closing boundary is missing")
            val after = index + delimiter.size
            if (startsWith(after, DASH_DASH) || startsWith(after, CRLF)) return index
            start = index + 1
        }
    }

    /** Returns the index of the next delimiter at or after [from], or -1. */
    private fun find(from: Int): Int {
        var matched = 0
        for (i in from until body.size) {
            while (matched > 0 && body[i] != delimiter[matched]) matched = failure.table[matched - 1]
            if (body[i] == delimiter[matched]) matched++
            if (matched == delimiter.size) return i - delimiter.size + 1
        }
        return -1
    }

    private fun indexOf(pattern: ByteArray, from: Int): Int {
        for (i in from..body.size - pattern.size) if (startsWith(i, pattern)) return i
        return -1
    }

    private fun startsWith(position: Int, prefix: ByteArray, offset: Int = 0): Boolean {
        val length = prefix.size - offset
        if (position < 0 || position + length > body.size) return false
        for (i in 0 until length) if (body[position + i] != prefix[offset + i]) return false
        return true
    }

    private fun malformed(reason: String): Nothing = throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Malformed multipart body: $reason")

    private class KmpTable(pattern: ByteArray) {
        val table = IntArray(pattern.size)

        init {
            var k = 0
            for (i in 1 until pattern.size) {
                while (k > 0 && pattern[i] != pattern[k]) k = table[k - 1]
                if (pattern[i] == pattern[k]) k++
                table[i] = k
            }
        }
    }

    private companion object {
        val CRLF = "\r\n".toByteArray()
        val DASH_DASH = "--".toByteArray()
        val HEADER_END = "\r\n\r\n".toByteArray()
    }
}
