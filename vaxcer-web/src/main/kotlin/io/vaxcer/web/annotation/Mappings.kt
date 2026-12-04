package io.vaxcer.web.annotation

import io.vaxcer.core.Component

/** 반환값을 그대로 응답 본문으로 쓰는 컨트롤러. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@Component
public annotation class RestController(val name: String = "")

/** 클래스에 붙이면 경로 접두사, 메서드에 붙이면 임의 메서드 매핑. */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class RequestMapping(val path: String = "", val method: Array<String> = [])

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

/** 성공 시 기본 응답 상태 코드를 바꾼다. */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class ResponseStatus(val code: Int)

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
