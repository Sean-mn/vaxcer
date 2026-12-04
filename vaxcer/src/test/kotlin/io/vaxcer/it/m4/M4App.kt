package io.vaxcer.it.m4

import io.vaxcer.core.Component
import io.vaxcer.core.Order
import io.vaxcer.web.annotation.ControllerAdvice
import io.vaxcer.web.annotation.ExceptionHandler
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestMapping
import io.vaxcer.web.annotation.ResponseStatus
import io.vaxcer.web.annotation.RestController
import io.vaxcer.web.error.MethodNotAllowedException
import io.vaxcer.web.filter.FilterChain
import io.vaxcer.web.filter.WebFilter
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.http.ResponseEntity
import io.vaxcer.web.mvc.HandlerChain
import io.vaxcer.web.mvc.HandlerInfo
import io.vaxcer.web.mvc.HandlerInterceptor
import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank

class M4App

class OutOfStockException(val item: String) : RuntimeException("out of stock: $item")
class LocalException : RuntimeException("local")

data class ErrorBody(val code: String, val detail: String)

@ControllerAdvice
class GlobalAdvice {
    @ExceptionHandler
    @ResponseStatus(409)
    suspend fun outOfStock(e: OutOfStockException, request: HttpRequest): ErrorBody =
        ErrorBody("OUT_OF_STOCK", "${e.item} @ ${request.path}")

    @ExceptionHandler(IllegalArgumentException::class, IllegalStateException::class)
    fun illegal(e: RuntimeException): ResponseEntity<ErrorBody> =
        ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY, ErrorBody("ILLEGAL", e.message.orEmpty()))

    @ExceptionHandler
    @ResponseStatus(500)
    fun generic(e: RuntimeException): ErrorBody = ErrorBody("GENERIC", e.javaClass.simpleName)

    @ExceptionHandler
    @ResponseStatus(400)
    fun local(e: LocalException): ErrorBody = ErrorBody("GLOBAL_LOCAL", "advice")

    /** 프레임워크 4xx 는 명시적으로 선언하면 잡을 수 있다. */
    @ExceptionHandler
    fun methodNotAllowed(e: MethodNotAllowedException): ResponseEntity<ErrorBody> =
        ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED, ErrorBody("NO_METHOD", e.allowed.sorted().joinToString()))
}

data class Signup(
    @NotBlank val name: String,
    @Email val email: String,
    @Min(14) val age: Int,
)

@RestController
@RequestMapping("/shop")
class ShopController {
    @GetMapping("/out")
    suspend fun out(): String = throw OutOfStockException("apple")

    @GetMapping("/illegal")
    suspend fun illegal(): String = throw IllegalArgumentException("bad input")

    @GetMapping("/generic")
    suspend fun generic(): String = throw UnsupportedOperationException("nope")

    @GetMapping("/local")
    suspend fun local(): String = throw LocalException()

    @ExceptionHandler
    @ResponseStatus(418)
    suspend fun handleLocal(e: LocalException): ErrorBody = ErrorBody("LOCAL", "controller")

    @PostMapping("/signup")
    @ResponseStatus(201)
    suspend fun signup(@Valid @RequestBody body: Signup): Signup = body

    @GetMapping("/admin")
    @RequireRole("admin")
    suspend fun admin(): String = "admin area"

    @GetMapping("/open")
    suspend fun open(): String = "open"

    @GetMapping("/data")
    suspend fun data(): Map<String, Int> = mapOf("a" to 1)
}

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class RequireRole(val value: String)

@Component
class RoleInterceptor : HandlerInterceptor {
    override fun appliesTo(handler: HandlerInfo): Boolean = handler.findAnnotation<RequireRole>() != null

    override suspend fun intercept(request: HttpRequest, handler: HandlerInfo, chain: HandlerChain): HttpResponse {
        val required = handler.findAnnotation<RequireRole>()!!.value
        if (request.headers["X-Role"] != required) return HttpResponse.text("forbidden", HttpStatus.FORBIDDEN)
        return chain.proceed(request).also { it.headers["X-Intercepted"] = handler.toString() }
    }
}

@Component
@Order(1)
class OuterFilter : WebFilter {
    override suspend fun filter(request: HttpRequest, chain: FilterChain): HttpResponse {
        val response = chain.proceed(request)
        response.headers.add("X-Filters", "outer")
        response.headers["X-Seen-Status"] = response.status.code.toString()
        return response
    }
}

@Component
@Order(2)
class InnerFilter : WebFilter {
    override suspend fun filter(request: HttpRequest, chain: FilterChain): HttpResponse {
        if (request.path == "/blocked") return HttpResponse.text("blocked by filter", HttpStatus.UNAUTHORIZED)
        val response = chain.proceed(request)
        response.headers.add("X-Filters", "inner")
        return response
    }
}
