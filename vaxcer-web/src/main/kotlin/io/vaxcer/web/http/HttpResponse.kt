package io.vaxcer.web.http

import kotlinx.coroutines.flow.Flow

/**
 * An HTTP response. When [stream] is set, it takes precedence over [body] and uses chunked transfer encoding.
 * The transport collects the stream while writing the response and cancels it if the client disconnects.
 */
public class HttpResponse(
    public val status: HttpStatus = HttpStatus.OK,
    public val headers: HttpHeaders = HttpHeaders(),
    public val body: ByteArray = EMPTY,
    public val stream: Flow<ByteArray>? = null,
) {
    override fun toString(): String =
        if (stream != null) "HttpResponse($status, streaming)" else "HttpResponse($status, ${body.size} bytes)"

    public companion object {
        private val EMPTY = ByteArray(0)
        private const val TEXT_PLAIN = "text/plain; charset=UTF-8"

        public fun text(text: String, status: HttpStatus = HttpStatus.OK): HttpResponse =
            HttpResponse(
                status = status,
                headers = HttpHeaders.of(HttpHeaders.CONTENT_TYPE to TEXT_PLAIN),
                body = text.toByteArray(Charsets.UTF_8),
            )

        public fun ok(text: String): HttpResponse = text(text)

        public fun status(status: HttpStatus): HttpResponse = HttpResponse(status = status)

        public fun noContent(): HttpResponse = status(HttpStatus.NO_CONTENT)

        /** Streams raw byte chunks, for example for a large file or a custom format. */
        public fun stream(
            chunks: Flow<ByteArray>,
            contentType: String = "application/octet-stream",
            status: HttpStatus = HttpStatus.OK,
        ): HttpResponse = HttpResponse(status, HttpHeaders.of(HttpHeaders.CONTENT_TYPE to contentType), stream = chunks)
    }
}
