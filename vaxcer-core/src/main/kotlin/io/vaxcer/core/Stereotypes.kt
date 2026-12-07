package io.vaxcer.core

/**
 * 컨테이너가 관리하는 Vaxel임을 표시한다. 컴포넌트 스캔 대상이 된다.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.ANNOTATION_CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class Component(val name: String = "")

/** 비즈니스 로직 계층의 [Component]. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@Component
public annotation class Service(val name: String = "")

/** 데이터 접근 계층의 [Component]. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@Component
public annotation class Repository(val name: String = "")

/** [Vaxel] 팩토리 메서드를 담는 설정 클래스. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@Component
public annotation class Configuration

/** [Configuration] 클래스 안에서 Vaxel을 생성하는 팩토리 메서드. */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class Vaxel(val name: String = "")

/** 같은 타입의 Vaxel이 여러 개일 때 우선 주입될 Vaxel. */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class Primary

/** 이름으로 주입할 Vaxel을 지정한다. */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class Qualifier(val value: String)
