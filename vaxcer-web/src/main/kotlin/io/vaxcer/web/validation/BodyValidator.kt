package io.vaxcer.web.validation

import io.vaxcer.web.error.ResponseStatusException
import io.vaxcer.web.http.HttpStatus

/**
 * `@Valid @RequestBody` 파라미터를 검증한다. hibernate-validator 가 클래스패스에 있으면 기본 구현이 등록된다.
 * 같은 타입의 Vaxel을 등록하면 대체된다.
 */
public fun interface BodyValidator {
    /** 문제가 없으면 빈 리스트. */
    public fun validate(value: Any): List<FieldError>
}

public class FieldError(public val field: String, public val message: String) {
    override fun toString(): String = "$field: $message"
}

/** 검증 실패 (400). 기본 에러 응답에 `errors` 배열로 실린다. */
public class ValidationException(public val errors: List<FieldError>) :
    ResponseStatusException(HttpStatus.BAD_REQUEST, "요청 값 검증에 실패했습니다")
