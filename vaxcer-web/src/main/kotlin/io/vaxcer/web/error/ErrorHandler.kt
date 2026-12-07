package io.vaxcer.web.error

import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.json.JsonCodec
import io.vaxcer.web.routing.InvalidPathException
import io.vaxcer.web.validation.ValidationException
import org.slf4j.LoggerFactory

/** 처리되지 않은 예외를 응답으로 바꾼다. 같은 타입의 Vaxel을 등록하면 기본 구현을 대체한다. */
public fun interface ErrorHandler {
    public suspend fun handle(request: HttpRequest, error: Throwable): HttpResponse
}

/**
 * 기본 에러 응답:
 * `{"status":404,"error":"Not Found","message":"...","path":"/users/1"}`
 * 검증 실패면 `"errors":[{"field":"name","message":"..."}]` 가 추가된다.
 *
 * 5xx 의 원인 메시지는 응답에 넣지 않고 로그로만 남긴다.
 */
public class DefaultErrorHandler(private val codec: JsonCodec) : ErrorHandler {

    override suspend fun handle(request: HttpRequest, error: Throwable): HttpResponse {
        val (status, message) = when (error) {
            is ResponseStatusException -> error.status to error.reason
            is InvalidPathException -> HttpStatus.BAD_REQUEST to error.message
            else -> HttpStatus.INTERNAL_SERVER_ERROR to null
        }
        if (status.code >= 500) {
            log.error("요청 처리 실패: {} {}", request.method, request.path, error)
        } else {
            log.debug("요청 처리 실패 ({}): {} {}: {}", status.code, request.method, request.path, error.message)
        }

        val body = LinkedHashMap<String, Any>()
        body["status"] = status.code
        body["error"] = status.reason
        if (message != null) body["message"] = message
        body["path"] = request.path
        if (error is ValidationException) {
            body["errors"] = error.errors.map { mapOf("field" to it.field, "message" to it.message) }
        }

        val headers = HttpHeaders.of(HttpHeaders.CONTENT_TYPE to JsonCodec.CONTENT_TYPE)
        if (error is MethodNotAllowedException) {
            headers[HttpHeaders.ALLOW] = error.allowed.sorted().joinToString(", ")
        }
        return HttpResponse(status, headers, codec.write(body))
    }

    private companion object {
        private val log = LoggerFactory.getLogger(DefaultErrorHandler::class.java)
    }
}
