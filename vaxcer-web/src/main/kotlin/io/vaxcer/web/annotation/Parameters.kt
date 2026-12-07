package io.vaxcer.web.annotation

import io.vaxcer.web.http.HttpHeader

/** 이름을 비우면 파라미터 이름을 그대로 쓴다. */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class PathVariable(val name: String = "")

/**
 * 쿼리 파라미터. 파라미터 타입이 nullable 이거나 기본값이 있으면 선택값이 된다.
 * required 속성은 없고, 필수 여부는 Kotlin 타입으로 정한다.
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class RequestParam(val name: String = "")

/** 헤더 이름을 문자열이나 [HttpHeader]로 지정한다. 둘 다 생략하면 파라미터 이름을 사용한다. */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class RequestHeader(val name: String = "", val header: HttpHeader = HttpHeader.PARAMETER_NAME)

internal inline fun RequestHeader.resolveName(inferredName: () -> String): String {
    if (header == HttpHeader.PARAMETER_NAME) return name.ifBlank(inferredName)
    require(name.isEmpty()) { "@RequestHeader에는 name과 header 중 하나만 지정하세요" }
    return header.fieldName
}

/** 요청 본문을 역직렬화해서 받는다. 타입이 nullable 이면 빈 본문을 허용한다. */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class RequestBody
