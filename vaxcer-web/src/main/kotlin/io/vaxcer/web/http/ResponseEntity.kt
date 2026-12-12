package io.vaxcer.web.http

/**
 * A handler can return this type to set the status and headers. The body follows the usual serialization rules.
 */
public class ResponseEntity<out T>(
    public val body: T?,
    public val status: HttpStatus = HttpStatus.OK,
    public val headers: HttpHeaders = HttpHeaders(),
) {
    public fun header(name: String, value: String): ResponseEntity<T> = apply { headers.add(name, value) }
    public fun header(header: HttpHeader, value: String): ResponseEntity<T> = header(header.fieldName, value)

    /** Adds a `Set-Cookie` header. */
    public fun cookie(cookie: Cookie): ResponseEntity<T> = header(HttpHeader.SET_COOKIE, cookie.toSetCookieHeader())

    public companion object {
        public fun <T> ok(body: T): ResponseEntity<T> = ResponseEntity(body)

        public fun <T> created(location: String, body: T? = null): ResponseEntity<T> =
            ResponseEntity(body, HttpStatus.CREATED, HttpHeaders.of(HttpHeaders.LOCATION to location))

        public fun noContent(): ResponseEntity<Nothing> = ResponseEntity(null, HttpStatus.NO_CONTENT)

        public fun <T> status(status: HttpStatus, body: T? = null): ResponseEntity<T> = ResponseEntity(body, status)
    }
}
