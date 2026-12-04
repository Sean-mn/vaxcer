package io.vaxcer.core.container

/** 빈 등록 또는 생성 실패. 시작 시점에 던져진다. */
public open class BeanCreationException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

public class NoSuchBeanException(message: String) : BeanCreationException(message)

public class NoUniqueBeanException(message: String) : BeanCreationException(message)

public class CircularDependencyException(message: String) : BeanCreationException(message)
