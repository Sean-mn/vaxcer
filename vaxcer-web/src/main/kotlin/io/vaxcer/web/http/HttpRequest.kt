package io.vaxcer.web.http

/**
 * The request passed to a handler, independent of the underlying HTTP transport.
 *
 * [body] contains the full body for buffered routes. For streaming routes it is empty.
 * Read incoming chunks from [bodyStream] on streaming routes.
 */
public interface HttpRequest {
    public val method: HttpMethod

    /** Raw path without the query string, before decoding. */
    public val path: String

    public val headers: HttpHeaders

    public val queryParameters: Map<String, List<String>>

    /** Decoded path variables populated by the router. */
    public val pathVariables: Map<String, String>

    public val body: ByteArray

    /** Available only for routes that accept a streaming request body. */
    public val bodyStream: RequestBodyStream? get() = null

    public fun pathVariable(name: String): String =
        pathVariables[name] ?: throw IllegalArgumentException("Missing path variable: $name")

    public fun queryParameter(name: String): String? = queryParameters[name]?.firstOrNull()

    public fun bodyAsText(): String = body.toString(Charsets.UTF_8)
}
