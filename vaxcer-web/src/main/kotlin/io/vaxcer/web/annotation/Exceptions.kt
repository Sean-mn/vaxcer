package io.vaxcer.web.annotation

import io.vaxcer.core.Component
import kotlin.reflect.KClass

/**
 * 예외를 응답으로 바꾸는 메서드. 컨트롤러 안에 두면 그 컨트롤러에만, [ControllerAdvice] 안에 두면 전체에 적용된다.
 *
 * [value] 를 비우면 예외 파라미터의 타입을 쓴다. 여러 핸들러가 맞으면 가장 가까운 타입의 핸들러가 고른다.
 * 파라미터로는 예외, `HttpRequest`, `HttpHeaders`, `RequestContext` 를 받을 수 있다.
 * 반환값은 일반 핸들러와 같은 규칙으로 응답이 된다. 상태 코드는 `@ResponseStatus` 나 `ResponseEntity` 로 정한다.
 *
 * 프레임워크의 4xx (`ResponseStatusException` 계열: 404, 405, 바인딩/검증 실패) 는 그 타입을 직접 선언한 핸들러만 받는다.
 * `@ExceptionHandler fun all(e: Exception)` 이 404 를 500 으로 바꾸는 일은 없다.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class ExceptionHandler(vararg val value: KClass<out Throwable>)

/** 모든 컨트롤러에 적용되는 [ExceptionHandler] 를 담는 Vaxel. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@Component
public annotation class ControllerAdvice(val name: String = "")
