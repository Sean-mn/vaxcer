package io.vaxcer.web.http

/**
 * 상태 코드와 헤더를 직접 정하고 싶을 때 핸들러가 반환한다. 본문은 일반 반환값과 같은 규칙으로 직렬화된다.
 */
public class ResponseEntity<out T>(
    public val body: T?,
    public val status: HttpStatus = HttpStatus.OK,
    public val headers: HttpHeaders = HttpHeaders(),
) {
    public fun header(name: String, value: String): ResponseEntity<T> = apply { headers.add(name, value) }
    public fun header(header: HttpHeader, value: String): ResponseEntity<T> = header(header.fieldName, value)

    public companion object {
        public fun <T> ok(body: T): ResponseEntity<T> = ResponseEntity(body)

        public fun <T> created(location: String, body: T? = null): ResponseEntity<T> =
            ResponseEntity(body, HttpStatus.CREATED, HttpHeaders.of(HttpHeaders.LOCATION to location))

        public fun noContent(): ResponseEntity<Nothing> = ResponseEntity(null, HttpStatus.NO_CONTENT)

        public fun <T> status(status: HttpStatus, body: T? = null): ResponseEntity<T> = ResponseEntity(body, status)
    }
}
