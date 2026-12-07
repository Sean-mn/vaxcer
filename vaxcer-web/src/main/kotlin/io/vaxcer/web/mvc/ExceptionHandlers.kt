package io.vaxcer.web.mvc

import io.vaxcer.runtime.RequestContext
import io.vaxcer.runtime.currentRequestContext
import io.vaxcer.web.annotation.Blocking
import io.vaxcer.web.annotation.ExceptionHandler
import io.vaxcer.web.annotation.ResponseStatus
import io.vaxcer.web.annotation.resolveStatus
import io.vaxcer.web.error.ErrorHandler
import io.vaxcer.web.error.ResponseStatusException
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.json.JsonCodec
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.hasAnnotation
import kotlin.reflect.full.isSubclassOf
import kotlin.reflect.full.memberFunctions
import kotlin.reflect.jvm.isAccessible

/** `@ExceptionHandler` 메서드 하나. */
internal class ExceptionHandlerMethod(target: Any, function: KFunction<*>, codec: JsonCodec, invokers: GeneratedInvokers = GeneratedInvokers.EMPTY) {
    private val description = "${target::class.simpleName}.${function.name}()"
    val exceptionTypes: List<Class<out Throwable>>
    private val arguments: Array<suspend (HttpRequest, Throwable) -> Any?>
    private val invoker: MethodInvoker
    val isGenerated: Boolean get() = invoker.isGenerated
    private val writer: ReturnValueWriter

    init {
        function.isAccessible = true
        val parameters = function.parameters.filter { it.kind == KParameter.Kind.VALUE }
        val exceptionParameter = parameters.singleOrNull { (it.type.classifier as? KClass<*>)?.isSubclassOf(Throwable::class) == true }

        val declared = function.findAnnotation<ExceptionHandler>()!!.value.map { it.java }
        exceptionTypes = declared.ifEmpty {
            @Suppress("UNCHECKED_CAST")
            listOfNotNull((exceptionParameter?.type?.classifier as? KClass<out Throwable>)?.java)
        }
        check(exceptionTypes.isNotEmpty()) { "$description: 처리할 예외 타입을 @ExceptionHandler(...) 나 예외 파라미터로 지정하세요" }

        exceptionParameter?.let { parameter ->
            val parameterType = (parameter.type.classifier as KClass<*>).java
            val incompatible = exceptionTypes.filterNot { parameterType.isAssignableFrom(it) }
            check(incompatible.isEmpty()) {
                "$description: 파라미터 타입 ${parameterType.simpleName} 으로 ${incompatible.joinToString { it.simpleName }} 를 받을 수 없습니다"
            }
        }

        arguments = parameters.map<KParameter, suspend (HttpRequest, Throwable) -> Any?> { parameter ->
            val type = parameter.type.classifier as? KClass<*>
            when {
                parameter == exceptionParameter -> { _, error -> error }
                type == HttpRequest::class -> { request, _ -> request }
                type == HttpHeaders::class -> { request, _ -> request.headers }
                type == RequestContext::class -> { _, _ -> currentRequestContext() }
                else -> throw IllegalStateException(
                    "$description: 파라미터 '${parameter.name}' 에 넣을 값을 알 수 없습니다. 예외, HttpRequest, HttpHeaders, RequestContext 만 받을 수 있습니다",
                )
            }
        }.toTypedArray()

        val offload = function.hasAnnotation<Blocking>() || target::class.hasAnnotation<Blocking>()
        invoker = MethodInvoker(target, function, offload, invokers.find(target, function))
        val status = function.findAnnotation<ResponseStatus>()?.resolveStatus() ?: HttpStatus.OK
        writer = ReturnValueWriter(codec, status, function.returnType)
    }

    suspend fun handle(request: HttpRequest, error: Throwable): HttpResponse {
        val args = arrayOfNulls<Any?>(arguments.size)
        for (i in arguments.indices) args[i] = arguments[i](request, error)
        return writer.write(invoker.invoke(args), request)
    }

    override fun toString(): String = description

    companion object {
        fun collect(target: Any, codec: JsonCodec, invokers: GeneratedInvokers = GeneratedInvokers.EMPTY): List<ExceptionHandlerMethod> =
            target::class.memberFunctions
                .filter { it.hasAnnotation<ExceptionHandler>() }
                .sortedBy { it.name }
                .map { ExceptionHandlerMethod(target, it, codec, invokers) }
    }
}

/**
 * 예외 타입에 가장 가까운 핸들러를 고른다. 결과는 예외 클래스별로 캐시한다.
 *
 * [ResponseStatusException] (404, 405, 400 바인딩/검증 실패 등) 은 그 계열 타입을 직접 선언한 핸들러만 처리한다.
 * `RuntimeException` 이나 `Exception` 같은 넓은 핸들러가 프레임워크의 4xx 응답을 500 으로 덮어쓰지 않게 하기 위해서다.
 */
internal class ExceptionHandlerResolver(private val methods: List<ExceptionHandlerMethod>, scope: String) {
    private val cache = ConcurrentHashMap<Class<*>, Any>()

    init {
        val seen = HashMap<Class<*>, ExceptionHandlerMethod>()
        for (method in methods) {
            for (type in method.exceptionTypes) {
                val previous = seen.put(type, method)
                check(previous == null) { "$scope: ${type.simpleName} 의 @ExceptionHandler 가 둘입니다 ($previous, $method)" }
            }
        }
    }

    val isEmpty: Boolean get() = methods.isEmpty()

    fun find(error: Throwable): ExceptionHandlerMethod? {
        val found = cache.computeIfAbsent(error.javaClass) { type -> closest(type) ?: NONE }
        return found as? ExceptionHandlerMethod
    }

    private fun closest(type: Class<*>): ExceptionHandlerMethod? {
        val statusException = ResponseStatusException::class.java.isAssignableFrom(type)
        var best: ExceptionHandlerMethod? = null
        var bestDistance = Int.MAX_VALUE
        for (method in methods) {
            for (declared in method.exceptionTypes) {
                if (!declared.isAssignableFrom(type)) continue
                if (statusException && !ResponseStatusException::class.java.isAssignableFrom(declared)) continue
                val distance = distance(type, declared)
                if (distance < bestDistance) {
                    best = method
                    bestDistance = distance
                }
            }
        }
        return best
    }

    /** 클래스 계층에서 몇 단계 위인지. 인터페이스는 클래스보다 멀게 친다. */
    private fun distance(type: Class<*>, declared: Class<*>): Int {
        if (declared.isInterface) return 10_000
        var current: Class<*>? = type
        var steps = 0
        while (current != null && current != declared) {
            current = current.superclass
            steps++
        }
        return steps
    }

    private companion object {
        val NONE = Any()
    }
}

/** `@ControllerAdvice` 핸들러를 먼저 찾고, 없으면 [fallback] 에 넘긴다. */
internal class AdviceErrorHandler(
    private val resolver: ExceptionHandlerResolver,
    private val fallback: ErrorHandler,
) : ErrorHandler {
    override suspend fun handle(request: HttpRequest, error: Throwable): HttpResponse {
        val method = resolver.find(error) ?: return fallback.handle(request, error)
        return try {
            method.handle(request, error)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e !== error) e.addSuppressed(error)
            fallback.handle(request, e)
        }
    }
}
