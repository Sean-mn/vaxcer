package io.vaxcer.web.mvc

import kotlin.reflect.KClass
import kotlin.reflect.KParameter
import kotlin.reflect.KType
import kotlin.reflect.full.findAnnotation

/** 핸들러 메서드의 파라미터 하나. 시작 시점에 [ArgumentResolver] 가 바인더를 고를 때 쓴다. */
public class MethodParameter internal constructor(
    public val parameter: KParameter,
    /** 오류 메시지용 핸들러 설명. 예: `UserController.get()` */
    public val handlerDescription: String,
) {
    public val name: String get() = parameter.name ?: "arg${parameter.index}"
    public val type: KType get() = parameter.type
    public val classifier: KClass<*>? get() = parameter.type.classifier as? KClass<*>
    public val isNullable: Boolean get() = parameter.type.isMarkedNullable

    /** 기본값이 있는 파라미터. 값이 없으면 [ArgumentBinder.Missing] 을 돌려주면 기본값이 쓰인다. */
    public val hasDefault: Boolean get() = parameter.isOptional

    public inline fun <reified A : Annotation> annotation(): A? = parameter.findAnnotation<A>()

    override fun toString(): String = "$handlerDescription 의 파라미터 '$name: $type'"
}
