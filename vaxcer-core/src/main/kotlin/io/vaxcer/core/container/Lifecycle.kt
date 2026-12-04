package io.vaxcer.core.container

import io.vaxcer.core.PostConstruct
import io.vaxcer.core.PreDestroy
import kotlin.reflect.KFunction
import kotlin.reflect.full.hasAnnotation
import kotlin.reflect.full.memberFunctions
import kotlin.reflect.jvm.isAccessible

internal object Lifecycle {
    /** @PostConstruct 를 호출하고, 종료 시 실행할 콜백 목록을 돌려준다. */
    fun invokePostConstructAndCollectDestroy(definition: BeanDefinition, instance: Any): List<() -> Unit> {
        // 다른 빈이 등록한 인스턴스(컨테이너 자신 등)는 생명주기를 관리하지 않는다.
        if (instance is BeanContainer || instance is io.vaxcer.core.env.Environment) return emptyList()

        val functions = runCatching { instance::class.memberFunctions }.getOrDefault(emptyList())
        functions.filter { it.hasAnnotation<PostConstruct>() }.forEach { function ->
            invokeNoArg(definition, function, instance, "@PostConstruct")
        }

        val destroy = ArrayList<() -> Unit>()
        functions.filter { it.hasAnnotation<PreDestroy>() }.forEach { function ->
            validate(definition, function, "@PreDestroy")
            destroy += { invokeNoArg(definition, function, instance, "@PreDestroy") }
        }
        if (instance is AutoCloseable && destroy.isEmpty()) destroy += { instance.close() }
        return destroy
    }

    private fun invokeNoArg(definition: BeanDefinition, function: KFunction<*>, instance: Any, kind: String) {
        validate(definition, function, kind)
        function.isAccessible = true
        try {
            function.call(instance)
        } catch (e: Throwable) {
            val cause = unwrap(e)
            throw BeanCreationException("빈 $definition 의 $kind ${function.name}() 실패: ${cause.message}", cause)
        }
    }

    private fun validate(definition: BeanDefinition, function: KFunction<*>, kind: String) {
        if (function.parameters.size != 1 || function.isSuspend) {
            throw BeanCreationException("빈 $definition 의 $kind ${function.name}() 는 파라미터가 없는 일반 함수여야 합니다")
        }
    }
}
