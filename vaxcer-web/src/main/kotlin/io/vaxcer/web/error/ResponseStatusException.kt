package io.vaxcer.web.error

import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpStatus

/**
 * 던지면 [status] 로 응답한다. [reason] 은 응답 본문의 message 로 클라이언트에 그대로 노출된다.
 */
public open class ResponseStatusException(
    public val status: HttpStatus,
    public val reason: String? = null,
    cause: Throwable? = null,
) : RuntimeException(reason ?: status.toString(), cause)

/** 요청 값을 핸들러 파라미터로 바꿀 수 없을 때 (400). */
public class BindingException(reason: String, cause: Throwable? = null) :
    ResponseStatusException(HttpStatus.BAD_REQUEST, reason, cause)

public class MethodNotAllowedException(public val allowed: Set<HttpMethod>) :
    ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED)
