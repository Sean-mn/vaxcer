package io.vaxcer.web.annotation

import io.vaxcer.core.Component
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.http.StandardHttpStatus

/** 반환값을 그대로 응답 본문으로 쓰는 컨트롤러. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@Component
public annotation class RestController(val name: String = "")

/** 클래스에서는 경로 접두사를 지정한다. 함수에서는 [method]와 [methods]로 처리할 HTTP 메서드를 지정한다. */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class RequestMapping(
    val path: String = "",
    val method: Array<String> = [],
    val methods: Array<HttpMethod> = [],
)

internal inline fun RequestMapping.resolveMethods(invalid: (String) -> Nothing): List<HttpMethod> {
    val resolved = method.map { HttpMethod.resolve(it) ?: invalid("알 수 없는 HTTP 메서드 '$it'") } + methods
    if (resolved.size != resolved.distinct().size) invalid("@RequestMapping 에 같은 메서드를 두 번 지정했습니다")
    return resolved
}

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class GetMapping(val path: String = "")

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class PostMapping(val path: String = "")

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class PutMapping(val path: String = "")

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class PatchMapping(val path: String = "")

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class DeleteMapping(val path: String = "")

private const val NO_STATUS_CODE = Int.MIN_VALUE

/** 핸들러의 기본 응답 상태. 숫자 [code] 또는 표준 [status] 중 하나를 지정한다. */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class ResponseStatus(
    val code: Int = NO_STATUS_CODE,
    val status: StandardHttpStatus = StandardHttpStatus.FROM_CODE,
)

internal fun ResponseStatus.resolveStatus(): HttpStatus {
    if (status == StandardHttpStatus.FROM_CODE) {
        require(code != NO_STATUS_CODE) { "@ResponseStatus에 code 또는 status를 지정하세요" }
        return HttpStatus.valueOf(code)
    }
    require(code == NO_STATUS_CODE) { "@ResponseStatus에 code와 status를 함께 지정할 수 없습니다" }
    return status.httpStatus
}

/**
 * 이 핸들러는 블로킹 코드(JDBC, 파일 I/O, Thread.sleep 등)를 호출한다는 표시.
 * 프레임워크가 이벤트루프 대신 블로킹 전용 워커 풀에서 실행한다. 클래스에 붙이면 모든 핸들러에 적용된다.
 *
 * 이 어노테이션이 없는 핸들러는 suspend 여부와 상관없이 이벤트루프에서 실행된다.
 * 블로킹 코드를 이벤트루프에서 부르면 그 루프에 붙은 모든 커넥션이 멈춘다.
 */
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class Blocking
