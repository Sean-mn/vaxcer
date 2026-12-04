package io.vaxcer.web.http

public class HttpStatus(public val code: Int, public val reason: String) {
    init {
        require(code in 100..599) { "잘못된 HTTP 상태 코드: $code" }
    }

    public val isError: Boolean get() = code >= 400

    override fun equals(other: Any?): Boolean = other is HttpStatus && other.code == code
    override fun hashCode(): Int = code
    override fun toString(): String = "$code $reason"

    public companion object {
        public val OK: HttpStatus = HttpStatus(200, "OK")
        public val CREATED: HttpStatus = HttpStatus(201, "Created")
        public val ACCEPTED: HttpStatus = HttpStatus(202, "Accepted")
        public val NO_CONTENT: HttpStatus = HttpStatus(204, "No Content")
        public val MOVED_PERMANENTLY: HttpStatus = HttpStatus(301, "Moved Permanently")
        public val FOUND: HttpStatus = HttpStatus(302, "Found")
        public val NOT_MODIFIED: HttpStatus = HttpStatus(304, "Not Modified")
        public val BAD_REQUEST: HttpStatus = HttpStatus(400, "Bad Request")
        public val UNAUTHORIZED: HttpStatus = HttpStatus(401, "Unauthorized")
        public val FORBIDDEN: HttpStatus = HttpStatus(403, "Forbidden")
        public val NOT_FOUND: HttpStatus = HttpStatus(404, "Not Found")
        public val METHOD_NOT_ALLOWED: HttpStatus = HttpStatus(405, "Method Not Allowed")
        public val CONFLICT: HttpStatus = HttpStatus(409, "Conflict")
        public val PAYLOAD_TOO_LARGE: HttpStatus = HttpStatus(413, "Payload Too Large")
        public val UNSUPPORTED_MEDIA_TYPE: HttpStatus = HttpStatus(415, "Unsupported Media Type")
        public val UNPROCESSABLE_ENTITY: HttpStatus = HttpStatus(422, "Unprocessable Entity")
        public val INTERNAL_SERVER_ERROR: HttpStatus = HttpStatus(500, "Internal Server Error")
        public val NOT_IMPLEMENTED: HttpStatus = HttpStatus(501, "Not Implemented")
        public val SERVICE_UNAVAILABLE: HttpStatus = HttpStatus(503, "Service Unavailable")

        private val known = listOf(
            OK, CREATED, ACCEPTED, NO_CONTENT, MOVED_PERMANENTLY, FOUND, NOT_MODIFIED,
            BAD_REQUEST, UNAUTHORIZED, FORBIDDEN, NOT_FOUND, METHOD_NOT_ALLOWED, CONFLICT,
            PAYLOAD_TOO_LARGE, UNSUPPORTED_MEDIA_TYPE, UNPROCESSABLE_ENTITY,
            INTERNAL_SERVER_ERROR, NOT_IMPLEMENTED, SERVICE_UNAVAILABLE,
        ).associateBy { it.code }

        public fun valueOf(code: Int): HttpStatus = known[code] ?: HttpStatus(code, "Unknown")
    }
}
