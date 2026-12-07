package io.vaxcer.core.container

/** Vaxel 등록 또는 생성 실패. 시작 시점에 던져진다. */
public open class VaxelCreationException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

public class NoSuchVaxelException(message: String) : VaxelCreationException(message)

public class NoUniqueVaxelException(message: String) : VaxelCreationException(message)

public class CircularDependencyException(message: String) : VaxelCreationException(message)
