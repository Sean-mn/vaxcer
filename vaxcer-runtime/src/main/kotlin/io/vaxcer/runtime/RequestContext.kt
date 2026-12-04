package io.vaxcer.runtime

import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * 요청 하나의 수명 동안 유지되는 컨텍스트.
 *
 * 코루틴은 suspend 될 때마다 스레드를 옮겨 다닐 수 있으므로 ThreadLocal 대신
 * [CoroutineContext] 원소로 전파한다.
 */
public class RequestContext(
    public val requestId: String,
) : AbstractCoroutineContextElement(Key) {

    private val attributes = ConcurrentHashMap<String, Any>()

    public operator fun get(name: String): Any? = attributes[name]

    public operator fun set(name: String, value: Any) {
        attributes[name] = value
    }

    public fun remove(name: String): Any? = attributes.remove(name)

    override fun toString(): String = "RequestContext($requestId)"

    public companion object Key : CoroutineContext.Key<RequestContext>
}

/** 현재 코루틴의 [RequestContext]. 요청 처리 중이 아니면 null. */
@Suppress("DEPRECATION")
public suspend fun currentRequestContextOrNull(): RequestContext? = coroutineContext[RequestContext]

/** 현재 코루틴의 [RequestContext]. 요청 처리 중이 아니면 예외. */
public suspend fun currentRequestContext(): RequestContext =
    currentRequestContextOrNull() ?: error("요청 처리 중인 코루틴이 아닙니다")
