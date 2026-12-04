package io.vaxcer.web.http

import kotlinx.coroutines.flow.Flow

/**
 * 응답. [stream] 이 있으면 [body] 대신 청크 단위로 보낸다 (Transfer-Encoding: chunked).
 * 스트림은 응답을 쓰는 동안 수집되고, 클라이언트가 연결을 끊으면 취소된다.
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

        /** 바이트 청크를 그대로 흘려보낸다. 큰 파일 다운로드나 직접 만든 형식에 쓴다. */
        public fun stream(
            chunks: Flow<ByteArray>,
            contentType: String = "application/octet-stream",
            status: HttpStatus = HttpStatus.OK,
        ): HttpResponse = HttpResponse(status, HttpHeaders.of(HttpHeaders.CONTENT_TYPE to contentType), stream = chunks)
    }
}
