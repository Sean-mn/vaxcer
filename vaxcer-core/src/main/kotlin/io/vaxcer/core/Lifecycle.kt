package io.vaxcer.core

/** 의존성 주입이 끝난 직후 호출된다. 파라미터가 없어야 한다. */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class PostConstruct

/**
 * 컨테이너가 닫힐 때, 생성 역순으로 호출된다. 파라미터가 없어야 한다.
 * [AutoCloseable] Vaxel은 이 어노테이션이 없어도 close() 가 호출된다.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class PreDestroy
