package io.vaxcer.web.client

import io.vaxcer.web.annotation.DeleteMapping
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PatchMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.PutMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestHeader
import io.vaxcer.web.annotation.resolveName
import io.vaxcer.web.annotation.RequestMapping
import io.vaxcer.web.annotation.RequestParam
import io.vaxcer.web.annotation.resolveMethods
import io.vaxcer.web.http.HttpMethod
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.lang.reflect.Type
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.startCoroutineUninterceptedOrReturn
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.jvm.javaMethod
import kotlin.reflect.jvm.javaType

/**
 * 인터페이스로 선언하는 HTTP 클라이언트. 컨트롤러와 같은 어노테이션을 쓴다. 스캔 패키지 안에 있으면 Vaxel로 등록된다.
 *
 * ```
 * @HttpClient(url = "\${services.user.url}")
 * interface UserClient {
 *     @GetMapping("/users/{id}")
 *     suspend fun find(@PathVariable id: Long): User?          // 404 면 null
 *
 *     @PostMapping("/users")
 *     suspend fun create(@RequestBody request: CreateUser): User
 * }
 * ```
 *
 * 모든 메서드는 suspend 여야 한다. 반환 타입:
 * - 일반 타입: 2xx 가 아니면 [WebClientResponseException]
 * - nullable 타입: 404 면 null
 * - `Unit`: 본문을 버린다
 * - [ClientResponse]: 상태 코드와 상관없이 응답 그대로
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class HttpClient(
    /** 기본 URL. `${설정키}` 를 쓸 수 있다. */
    val url: String,
    /** Vaxel 이름. 비우면 인터페이스 이름 (첫 글자 소문자). */
    val name: String = "",
)

public object HttpInterfaceClients {
    /** [type] 인터페이스의 구현을 만든다. 잘못 선언된 메서드가 있으면 여기서 실패한다. */
    public fun <T : Any> create(type: KClass<T>, client: WebClient): T {
        require(type.java.isInterface) { "${type.qualifiedName} 은 인터페이스가 아닙니다" }
        val prefix = type.findAnnotation<RequestMapping>()?.path.orEmpty()
        val calls = type.members.filterIsInstance<KFunction<*>>()
            .filter { it.javaMethod?.declaringClass?.isInterface == true && it.javaMethod?.declaringClass != Any::class.java }
            .associate { function -> function.javaMethod!! to MethodCall.of(type, function, prefix) }
        val handler = Handler(type, client, calls)
        return type.java.cast(Proxy.newProxyInstance(type.java.classLoader, arrayOf(type.java), handler))
    }

    private class Handler(
        private val type: KClass<*>,
        private val client: WebClient,
        private val calls: Map<Method, MethodCall>,
    ) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
            if (method.declaringClass == Any::class.java) {
                return when (method.name) {
                    "toString" -> "HttpClient(${type.simpleName}, ${client.baseUrl})"
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.get(0)
                    else -> throw UnsupportedOperationException(method.name)
                }
            }
            val call = calls[method] ?: throw UnsupportedOperationException("${type.simpleName}.${method.name}")
            val arguments = args!!
            @Suppress("UNCHECKED_CAST")
            val continuation = arguments.last() as Continuation<Any?>
            val values = arguments.copyOfRange(0, arguments.size - 1)
            // suspend 함수의 프록시: 마지막 인자인 Continuation 으로 코루틴을 이어서 실행한다
            val block: suspend () -> Any? = { call.execute(client, values) }
            return block.startCoroutineUninterceptedOrReturn(continuation)
        }
    }

    private sealed interface Arg {
        data class Path(val name: String) : Arg
        data class Query(val name: String) : Arg
        data class Header(val name: String) : Arg
        data object Body : Arg
    }

    private class MethodCall(
        private val method: HttpMethod,
        private val path: String,
        private val args: List<Arg>,
        private val returnType: Type,
        private val kind: Kind,
    ) {
        enum class Kind { BODY, NULLABLE_BODY, UNIT, RESPONSE }

        suspend fun execute(client: WebClient, values: Array<out Any?>): Any? {
            var resolvedPath = path
            args.forEachIndexed { i, arg ->
                if (arg is Arg.Path) {
                    val value = requireNotNull(values[i]) { "경로 변수 {${arg.name}} 는 null 일 수 없습니다" }
                    resolvedPath = resolvedPath.replace("{${arg.name}}", WebClient.encodePath(value.toString()))
                }
            }
            val request = client.method(method, resolvedPath)
            args.forEachIndexed { i, arg ->
                val value = values[i]
                when (arg) {
                    is Arg.Path -> Unit
                    is Arg.Query -> request.query(arg.name, value)
                    is Arg.Header -> if (value != null) request.header(arg.name, value.toString())
                    Arg.Body -> if (value != null) request.body(value)
                }
            }
            return when (kind) {
                Kind.RESPONSE -> request.exchange()
                Kind.UNIT -> { request.exchange().requireSuccess(); Unit }
                Kind.NULLABLE_BODY -> request.retrieveOrNull(returnType)
                Kind.BODY -> request.retrieve(returnType)
            }
        }

        companion object {
            fun of(type: KClass<*>, function: KFunction<*>, prefix: String): MethodCall {
                val where = "${type.simpleName}.${function.name}"
                require(function.isSuspend) {
                    "$where: @HttpClient 의 메서드는 suspend 여야 합니다. 일반 함수는 응답을 기다리는 동안 스레드를 막습니다"
                }
                val (method, path) = mapping(function) ?: throw IllegalArgumentException(
                    "$where: @GetMapping, @PostMapping 같은 매핑 어노테이션이 없습니다",
                )
                val fullPath = joinPath(prefix, path)
                val args = function.parameters.filter { it.kind == KParameter.Kind.VALUE }.map { argument(where, it) }
                require(args.count { it == Arg.Body } <= 1) { "$where: @RequestBody 는 하나만 쓸 수 있습니다" }
                val declared = Regex("\\{([^}]+)}").findAll(fullPath).map { it.groupValues[1] }.toSet()
                val bound = args.filterIsInstance<Arg.Path>().map { it.name }.toSet()
                require(declared == bound) { "$where: 경로 '$fullPath' 의 변수 $declared 와 @PathVariable $bound 가 맞지 않습니다" }

                val returns = function.returnType
                val classifier = returns.classifier
                val kind = when {
                    classifier == Unit::class -> Kind.UNIT
                    classifier == ClientResponse::class -> Kind.RESPONSE
                    returns.isMarkedNullable -> Kind.NULLABLE_BODY
                    else -> Kind.BODY
                }
                return MethodCall(method, fullPath, args, returns.javaType, kind)
            }

            private fun mapping(function: KFunction<*>): Pair<HttpMethod, String>? {
                function.findAnnotation<GetMapping>()?.let { return HttpMethod.GET to it.path }
                function.findAnnotation<PostMapping>()?.let { return HttpMethod.POST to it.path }
                function.findAnnotation<PutMapping>()?.let { return HttpMethod.PUT to it.path }
                function.findAnnotation<PatchMapping>()?.let { return HttpMethod.PATCH to it.path }
                function.findAnnotation<DeleteMapping>()?.let { return HttpMethod.DELETE to it.path }
                function.findAnnotation<RequestMapping>()?.let { mapping ->
                    val method = mapping.resolveMethods { throw IllegalArgumentException("${function.name}: $it") }.singleOrNull()
                        ?: throw IllegalArgumentException("${function.name}: @RequestMapping 에는 메서드를 하나만 지정하세요")
                    return method to mapping.path
                }
                return null
            }

            private fun argument(where: String, parameter: KParameter): Arg {
                val name = parameter.name ?: "arg${parameter.index}"
                parameter.findAnnotation<PathVariable>()?.let { return Arg.Path(it.name.ifEmpty { name }) }
                parameter.findAnnotation<RequestParam>()?.let { return Arg.Query(it.name.ifEmpty { name }) }
                parameter.findAnnotation<RequestHeader>()?.let { return Arg.Header(it.resolveName { name }) }
                parameter.findAnnotation<RequestBody>()?.let { return Arg.Body }
                throw IllegalArgumentException(
                    "$where: 파라미터 '$name' 에 @PathVariable, @RequestParam, @RequestHeader, @RequestBody 중 하나를 붙이세요",
                )
            }

            private fun joinPath(prefix: String, path: String): String {
                val joined = "/" + listOf(prefix, path).map { it.trim('/') }.filter { it.isNotEmpty() }.joinToString("/")
                return joined
            }
        }
    }
}
