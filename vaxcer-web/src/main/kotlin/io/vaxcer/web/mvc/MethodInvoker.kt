package io.vaxcer.web.mvc

import io.vaxcer.runtime.BlockingDispatcher
import kotlinx.coroutines.withContext
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.jvm.javaMethod

/**
 * 핸들러 메서드 호출기. `vaxcer-ksp` 가 만든 [GeneratedInvoker] 가 있으면 그것으로 직접 부르고(리플렉션 없음),
 * 없으면 Java [Method] 를 부른다. 어느 쪽이든 요청 처리 경로에서 kotlin-reflect 는 쓰지 않는다.
 *
 * - suspend 함수: 컴파일된 시그니처 끝의 [Continuation] 파라미터에 현재 continuation 을 넘긴다.
 * - 기본값 파라미터: 값이 [ArgumentBinder.Missing] 이면 컴파일러가 만든 `name$default` 정적 메서드를 비트마스크와 함께 부른다.
 * - [offload] 가 true 면 블로킹 워커 풀에서 실행한다.
 */
internal class MethodInvoker(
    private val target: Any,
    function: KFunction<*>,
    private val offload: Boolean,
    private val generated: GeneratedInvoker? = null,
) {
    val isGenerated: Boolean get() = generated != null

    private val method: Method = function.javaMethod
        ?: throw IllegalStateException("${function.name}: JVM 메서드를 찾을 수 없습니다")
    private val isSuspend = function.isSuspend
    private val valueParameterCount = function.parameters.count { it.kind == KParameter.Kind.VALUE }
    private val defaultsMethod: Method? =
        if (function.parameters.any { it.isOptional }) findDefaultsMethod() else null

    init {
        method.isAccessible = true
        defaultsMethod?.isAccessible = true
    }

    suspend fun invoke(args: Array<Any?>): Any? =
        if (offload) withContext(BlockingDispatcher.dispatcher) { call(args) } else call(args)

    private suspend fun call(args: Array<Any?>): Any? =
        if (generated != null) {
            generated.invoke(target, args)
        } else if (isSuspend) {
            suspendCoroutineUninterceptedOrReturn { continuation -> reflectCall(args, continuation) }
        } else {
            reflectCall(args, null)
        }

    private fun reflectCall(args: Array<Any?>, continuation: Continuation<*>?): Any? {
        try {
            if (args.none { it === ArgumentBinder.Missing }) {
                val full = if (continuation == null) args else arrayOf(*args, continuation)
                return method.invoke(target, *full)
            }
            return callWithDefaults(args, continuation)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    }

    private fun callWithDefaults(args: Array<Any?>, continuation: Continuation<*>?): Any? {
        val defaults = defaultsMethod ?: throw IllegalStateException("${method.name}: 기본값 메서드가 없습니다")
        val maskCount = (valueParameterCount + 31) / 32
        val masks = IntArray(maskCount)
        val parameterTypes = method.parameterTypes
        val callArgs = arrayOfNulls<Any?>(1 + args.size + (if (continuation != null) 1 else 0) + maskCount + 1)
        callArgs[0] = target
        for (i in args.indices) {
            if (args[i] === ArgumentBinder.Missing) {
                masks[i / 32] = masks[i / 32] or (1 shl (i % 32))
                callArgs[1 + i] = zeroValue(parameterTypes[i])
            } else {
                callArgs[1 + i] = args[i]
            }
        }
        var index = 1 + args.size
        if (continuation != null) callArgs[index++] = continuation
        for (mask in masks) callArgs[index++] = mask
        callArgs[index] = null
        return defaults.invoke(null, *callArgs)
    }

    private fun findDefaultsMethod(): Method {
        val maskCount = (valueParameterCount + 31) / 32
        val types = buildList {
            add(method.declaringClass)
            addAll(method.parameterTypes)
            repeat(maskCount) { add(Int::class.javaPrimitiveType!!) }
            add(Any::class.java)
        }
        return try {
            method.declaringClass.getDeclaredMethod("${method.name}\$default", *types.toTypedArray())
        } catch (e: NoSuchMethodException) {
            throw IllegalStateException("${method.declaringClass.simpleName}.${method.name}: 기본값 메서드를 찾을 수 없습니다", e)
        }
    }

    private companion object {
        private val ZERO: Map<Class<*>, Any> = mapOf(
            Int::class.javaPrimitiveType!! to 0,
            Long::class.javaPrimitiveType!! to 0L,
            Short::class.javaPrimitiveType!! to 0.toShort(),
            Byte::class.javaPrimitiveType!! to 0.toByte(),
            Double::class.javaPrimitiveType!! to 0.0,
            Float::class.javaPrimitiveType!! to 0f,
            Boolean::class.javaPrimitiveType!! to false,
            Char::class.javaPrimitiveType!! to 0.toChar(),
        )

        fun zeroValue(type: Class<*>): Any? = if (type.isPrimitive) ZERO[type] else null
    }
}
