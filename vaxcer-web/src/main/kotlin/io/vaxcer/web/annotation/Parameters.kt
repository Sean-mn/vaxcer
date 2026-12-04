package io.vaxcer.web.annotation

/** 이름을 비우면 파라미터 이름을 그대로 쓴다. */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class PathVariable(val name: String = "")

/**
 * 쿼리 파라미터. 파라미터 타입이 nullable 이거나 기본값이 있으면 선택값이 된다.
 * Spring 의 required 속성 대신 Kotlin 타입 시스템을 따른다.
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class RequestParam(val name: String = "")

@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class RequestHeader(val name: String = "")

/** 요청 본문을 역직렬화해서 받는다. 타입이 nullable 이면 빈 본문을 허용한다. */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class RequestBody
