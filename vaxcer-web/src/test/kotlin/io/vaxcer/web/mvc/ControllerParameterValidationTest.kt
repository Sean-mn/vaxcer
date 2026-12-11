package io.vaxcer.web.mvc

import io.mockk.every
import io.mockk.mockk
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestHeader
import io.vaxcer.web.annotation.RequestParam
import io.vaxcer.web.error.BindingException
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.routing.Router
import io.vaxcer.web.validation.BodyValidator
import io.vaxcer.web.validation.JakartaBodyValidator
import io.vaxcer.web.validation.ValidationException
import jakarta.validation.Constraint
import jakarta.validation.ConstraintValidator
import jakarta.validation.ConstraintValidatorContext
import jakarta.validation.Payload as ConstraintPayload
import jakarta.validation.Valid
import jakarta.validation.constraintvalidation.SupportedValidationTarget
import jakarta.validation.constraintvalidation.ValidationTarget
import jakarta.validation.constraints.AssertTrue
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ControllerParameterValidationTest {
    class Controller {
        var calls = 0

        @GetMapping("/orders/{id}")
        suspend fun list(
            @PathVariable("id") @Positive(message = "Use a positive ID") order: Long,
            @RequestParam("limit") @Min(1, message = "Use at least one") size: Int = 10,
        ): String {
            calls++
            return "$order/$size"
        }
    }

    private val validator = JakartaBodyValidator.createDefaultValidator()
    private val controller = Controller()
    private val registrar = ControllerRegistrar(Router(), JacksonJsonCodec(defaultJsonMapper()))
    private val handler = registrar.run {
        validateParametersWith(validator)
        register(controller).single().handler
    }

    @AfterEach
    fun closeValidator() {
        (validator as AutoCloseable).close()
    }

    private fun request(id: String, limit: String?) = mockk<HttpRequest> {
        every { pathVariables } returns mapOf("id" to id)
        every { queryParameter("limit") } returns limit
    }

    @Test
    fun `when converted arguments violate constraints then validation reports HTTP names before invoking the handler`() = runTest {
        val error = assertFailsWith<ValidationException> { handler.handle(request("0", "0")) }
        assertEquals(listOf("id: Use a positive ID", "limit: Use at least one"), error.errors.map { it.toString() })
        assertEquals(0, controller.calls)
    }

    @Test
    fun `when a valid path is supplied then the suspend handler uses the converted value and its Kotlin default`() = runTest {
        assertEquals("3/10", handler.handle(request("3", null)).body.decodeToString())
        assertEquals("3/4", handler.handle(request("3", "4")).body.decodeToString())
    }

    @Test
    fun `when conversion fails then the handler keeps its existing binding error`() = runTest {
        assertFailsWith<BindingException> { handler.handle(request("abc", "1")) }
        assertEquals(0, controller.calls)
    }

    class RequiredInput {
        @GetMapping("/items/{id}")
        fun list(
            @RequestParam @NotNull(message = "Supply a limit") limit: Int = 10,
            @PathVariable @Positive(message = "Use a positive ID") id: Int,
        ): String = "$id/$limit"
    }

    @Test
    fun `when a constraint rejects an absent value then a Kotlin default does not hide invalid input`() = runTest {
        val routes = ControllerRegistrar(Router(), JacksonJsonCodec(defaultJsonMapper()))
        routes.validateParametersWith(validator)
        val handler = routes.register(RequiredInput()).single().handler
        val missing = assertFailsWith<ValidationException> { handler.handle(request("1", null)) }
        assertEquals(listOf("limit: Supply a limit"), missing.errors.map { it.toString() })
        val mixed = assertFailsWith<ValidationException> { handler.handle(request("0", null)) }
        assertEquals(listOf("id: Use a positive ID", "limit: Supply a limit"), mixed.errors.map { it.toString() })
    }

    @Target(AnnotationTarget.FUNCTION)
    @Retention(AnnotationRetention.RUNTIME)
    @Constraint(validatedBy = [ConsistencyCheck::class])
    annotation class Consistent(
        val message: String = "Inconsistent arguments",
        val groups: Array<KClass<*>> = [],
        val payload: Array<KClass<out ConstraintPayload>> = [],
    )

    @SupportedValidationTarget(ValidationTarget.PARAMETERS)
    class ConsistencyCheck : ConstraintValidator<Consistent, Array<Any?>> {
        override fun isValid(value: Array<Any?>?, context: ConstraintValidatorContext?): Boolean =
            error("Cross-parameter validators must not receive partially bound arguments")
    }

    class CrossParameterController {
        @GetMapping("/items/{id}")
        @Consistent
        fun list(@PathVariable @Positive id: Int, @RequestParam limit: Int = 10): String = "$id/$limit"
    }

    @Test
    fun `when method constraints compare multiple arguments then registration reports the unsupported target`() {
        assertContains(assertFailsWith<IllegalStateException> { registrar.register(CrossParameterController()) }.message.orEmpty(), "cross-parameter")
    }

    class Payload(val name: String) {
        @get:AssertTrue
        val valid: Boolean get() = error("The custom body validator owns this check")
    }

    class MixedController {
        @PostMapping("/items/{id}")
        suspend fun post(
            @PathVariable @Positive id: Int,
            @RequestHeader("X-Revision") revision: Int,
            @RequestBody @Valid payload: Payload,
            @RequestParam @Min(1) size: Int = 10,
        ): String = "$id/$revision/${payload.name}/$size"
    }

    @Test
    fun `when a suspend handler mixes request sources then the custom body validator runs once`() = runTest {
        var bodyCalls = 0
        val routes = ControllerRegistrar(Router(), JacksonJsonCodec(defaultJsonMapper()), validator = BodyValidator {
            bodyCalls++
            emptyList()
        })
        routes.validateParametersWith(validator)
        val handler = routes.register(MixedController()).single().handler
        val request = mockk<HttpRequest> {
            every { pathVariables } returns mapOf("id" to "1")
            every { queryParameter("size") } returns null
            every { headers } returns HttpHeaders.of("X-Revision" to "2", HttpHeaders.CONTENT_TYPE to "application/json")
            every { body } returns """{"name":"Ada"}""".encodeToByteArray()
        }
        assertEquals("1/2/Ada/10", handler.handle(request).body.decodeToString())
        assertEquals(1, bodyCalls)
    }
}
