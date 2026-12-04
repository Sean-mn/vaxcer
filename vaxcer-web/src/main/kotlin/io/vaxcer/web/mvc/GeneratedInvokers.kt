package io.vaxcer.web.mvc

import java.util.ServiceLoader
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter

/**
 * 핸들러를 직접 부르는 생성 코드 하나. `vaxcer-ksp` 가 만든다. 직접 구현하지 않는다.
 * [args] 는 값 파라미터 순서이고, 값이 [ArgumentBinder.Missing] 이면 기본값을 쓴다.
 */
public fun interface GeneratedInvoker {
    public suspend fun invoke(target: Any, args: Array<Any?>): Any?
}

/** `vaxcer-ksp` 가 만드는 호출 코드 목록. 키는 [GeneratedInvokers.key] 형식이다. */
public interface GeneratedInvokerRegistry {
    public val invokers: Map<String, GeneratedInvoker>
}

/** 클래스패스의 생성된 호출 코드를 모은다. */
public class GeneratedInvokers private constructor(private val invokers: Map<String, GeneratedInvoker>) {
    public val size: Int get() = invokers.size
    public val keys: Set<String> get() = invokers.keys

    internal fun find(target: Any, function: KFunction<*>): GeneratedInvoker? = invokers[key(target.javaClass, function)]

    public companion object {
        public val EMPTY: GeneratedInvokers = GeneratedInvokers(emptyMap())

        public fun load(classLoader: ClassLoader? = Thread.currentThread().contextClassLoader): GeneratedInvokers {
            val loader = classLoader ?: GeneratedInvokerRegistry::class.java.classLoader
            val all = HashMap<String, GeneratedInvoker>()
            ServiceLoader.load(GeneratedInvokerRegistry::class.java, loader).forEach { all.putAll(it.invokers) }
            return if (all.isEmpty()) EMPTY else GeneratedInvokers(all)
        }

        /** `com.example.UserController#get(id,verbose)`. 중첩 클래스는 `$` 로 잇는다. */
        public fun key(type: Class<*>, function: KFunction<*>): String =
            key(type.name, function.name, function.parameters.filter { it.kind == KParameter.Kind.VALUE }.map { it.name ?: "_" })

        public fun key(binaryClassName: String, functionName: String, parameterNames: List<String>): String =
            "$binaryClassName#$functionName(${parameterNames.joinToString(",")})"
    }
}
