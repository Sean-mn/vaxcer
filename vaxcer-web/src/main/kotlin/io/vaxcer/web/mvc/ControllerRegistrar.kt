package io.vaxcer.web.mvc

import io.vaxcer.web.annotation.Blocking
import io.vaxcer.web.annotation.DeleteMapping
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PatchMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.PutMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestMapping
import io.vaxcer.web.annotation.ResponseStatus
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.error.ErrorHandler
import io.vaxcer.web.json.JsonCodec
import io.vaxcer.web.validation.BodyValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import io.vaxcer.web.routing.PathPattern
import io.vaxcer.web.routing.Route
import io.vaxcer.web.routing.RouteHandler
import io.vaxcer.web.routing.Router
import org.slf4j.LoggerFactory
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.hasAnnotation
import kotlin.reflect.full.memberFunctions
import kotlin.reflect.jvm.isAccessible

/**
 * 컨트롤러 인스턴스의 매핑 메서드를 [Router] 에 등록한다. 모든 검증은 등록 시점(서버 시작 전)에 끝난다.
 *
 * 핸들러는 이벤트루프에서 실행된다. `@Blocking` 이 붙은 핸들러(또는 클래스)만 블로킹 워커 풀에서 실행된다.
 */
public class ControllerRegistrar(
    private val router: Router,
    private val codec: JsonCodec,
    customResolvers: List<ArgumentResolver> = emptyList(),
    private val interceptors: List<HandlerInterceptor> = emptyList(),
    validator: BodyValidator? = null,
    /** `vaxcer-ksp` 가 만든 직접 호출 코드. 없는 핸들러는 리플렉션으로 부른다. */
    private val invokers: GeneratedInvokers = GeneratedInvokers.EMPTY,
) {
    /** 등록한 핸들러(매핑 메서드와 @ExceptionHandler) 수와 그중 생성된 호출 코드를 쓰는 수. */
    public var handlerCount: Int = 0
        private set
    public var generatedHandlerCount: Int = 0
        private set

    private fun count(generated: Boolean) {
        handlerCount++
        if (generated) generatedHandlerCount++
    }

    private val resolvers: List<ArgumentResolver> = customResolvers + BuiltinArgumentResolver(codec, validator)
    private val adviceHandlers = mutableListOf<ExceptionHandlerMethod>()

    /** `@ControllerAdvice` Vaxel의 `@ExceptionHandler` 를 전역 핸들러로 등록한다. */
    public fun registerAdvice(advice: Any) {
        adviceHandlers += ExceptionHandlerMethod.collect(advice, codec, invokers).onEach { count(it.isGenerated) }
    }

    /** 등록된 advice 를 먼저 적용하고, 맞는 핸들러가 없으면 [fallback] 을 쓰는 [ErrorHandler]. */
    public fun errorHandler(fallback: ErrorHandler): ErrorHandler {
        val resolver = ExceptionHandlerResolver(adviceHandlers.toList(), "@ControllerAdvice")
        return if (resolver.isEmpty) fallback else AdviceErrorHandler(resolver, fallback)
    }

    public fun register(controller: Any): List<Route> {
        val type = controller::class
        val prefix = type.findAnnotation<RequestMapping>()?.path.orEmpty()
        val classBlocking = type.hasAnnotation<Blocking>()
        val localHandlers = ExceptionHandlerResolver(
            ExceptionHandlerMethod.collect(controller, codec, invokers).onEach { count(it.isGenerated) },
            type.simpleName ?: "controller",
        )

        val routes = ArrayList<Route>()
        for (function in type.memberFunctions.sortedBy { it.name }) {
            val mapping = mappingOf(function, type.simpleName) ?: continue
            val path = join(prefix, mapping.path)
            val description = "${type.simpleName}.${function.name}()"
            val handler = createHandler(controller, function, path, description, classBlocking, localHandlers)
            for (method in mapping.methods) {
                routes += router.add(method, path, handler)
                log.debug("Mapped {} {} -> {}", method, path, description)
            }
        }
        return routes
    }

    private fun createHandler(
        controller: Any,
        function: KFunction<*>,
        path: String,
        description: String,
        classBlocking: Boolean,
        localHandlers: ExceptionHandlerResolver,
    ): RouteHandler {
        function.isAccessible = true
        val parameters = function.parameters.filter { it.kind == KParameter.Kind.VALUE }.map { MethodParameter(it, description) }
        validatePathVariables(parameters, path, description)

        val binders = parameters.map { parameter ->
            resolvers.firstNotNullOfOrNull { it.binderFor(parameter) }
                ?: throw IllegalStateException(
                    "$parameter 에 넣을 값을 알 수 없습니다. @RequestBody, @RequestParam, @PathVariable, @RequestHeader 중 하나를 붙이세요",
                )
        }.toTypedArray()

        val offload = classBlocking || function.hasAnnotation<Blocking>()
        val invoker = MethodInvoker(controller, function, offload, invokers.find(controller, function))
        count(invoker.isGenerated)
        val status = function.findAnnotation<ResponseStatus>()?.let { HttpStatus.valueOf(it.code) } ?: HttpStatus.OK
        val writer = ReturnValueWriter(codec, status, function.returnType)

        val invoke = HandlerChain { request ->
            val args = arrayOfNulls<Any?>(binders.size)
            for (i in binders.indices) args[i] = binders[i].bind(request)
            writer.write(invoker.invoke(args), request)
        }
        val withLocalHandlers = if (localHandlers.isEmpty) invoke else HandlerChain { request ->
            try {
                invoke.proceed(request)
            } catch (e: Throwable) {
                if (e is CancellationException) currentCoroutineContext().ensureActive()
                val method = localHandlers.find(e) ?: throw e
                method.handle(request, e)
            }
        }

        val info = HandlerInfo(controller, function, path)
        val applicable = interceptors.filter { it.appliesTo(info) }
        val chain = applicable.foldRight(withLocalHandlers) { interceptor, next ->
            HandlerChain { request -> interceptor.intercept(request, info, next) }
        }
        val streaming = parameters.any { it.annotation<RequestBody>() != null && it.classifier in STREAMING_BODY_TYPES }
        return if (streaming) RouteHandler.streaming { chain.proceed(it) } else RouteHandler { chain.proceed(it) }
    }

    private fun validatePathVariables(parameters: List<MethodParameter>, path: String, description: String) {
        val declared = PathPattern.parse(path).variableNames.toSet()
        for (parameter in parameters) {
            val annotation = parameter.annotation<PathVariable>() ?: continue
            val name = annotation.name.ifBlank { parameter.name }
            check(name in declared) { "$description: 경로 '$path' 에 {$name} 이 없습니다" }
        }
    }

    private class Mapping(val methods: List<HttpMethod>, val path: String)

    private fun mappingOf(function: KFunction<*>, owner: String?): Mapping? {
        val found = buildList {
            function.findAnnotation<GetMapping>()?.let { add(Mapping(listOf(HttpMethod.GET), it.path)) }
            function.findAnnotation<PostMapping>()?.let { add(Mapping(listOf(HttpMethod.POST), it.path)) }
            function.findAnnotation<PutMapping>()?.let { add(Mapping(listOf(HttpMethod.PUT), it.path)) }
            function.findAnnotation<PatchMapping>()?.let { add(Mapping(listOf(HttpMethod.PATCH), it.path)) }
            function.findAnnotation<DeleteMapping>()?.let { add(Mapping(listOf(HttpMethod.DELETE), it.path)) }
            function.findAnnotation<RequestMapping>()?.let { annotation ->
                check(annotation.method.isNotEmpty()) { "$owner.${function.name}(): @RequestMapping 에는 method 를 지정하세요" }
                val methods = annotation.method.map {
                    HttpMethod.resolve(it) ?: throw IllegalStateException("$owner.${function.name}(): 알 수 없는 HTTP 메서드 '$it'")
                }
                add(Mapping(methods, annotation.path))
            }
        }
        check(found.size <= 1) { "$owner.${function.name}(): 매핑 어노테이션은 하나만 붙일 수 있습니다" }
        return found.firstOrNull()
    }

    private fun join(prefix: String, path: String): String {
        val segments = listOf(prefix, path).flatMap { it.split('/') }.filter { it.isNotEmpty() }
        return "/" + segments.joinToString("/")
    }

    private companion object {
        private val log = LoggerFactory.getLogger(ControllerRegistrar::class.java)
        val STREAMING_BODY_TYPES: Set<kotlin.reflect.KClass<*>> = setOf(kotlinx.coroutines.flow.Flow::class, io.vaxcer.web.http.RequestBodyStream::class)
    }
}
