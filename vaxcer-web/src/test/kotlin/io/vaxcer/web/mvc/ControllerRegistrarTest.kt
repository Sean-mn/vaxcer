package io.vaxcer.web.mvc

import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.routing.Router
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

class ControllerRegistrarTest {
    private val registrar = ControllerRegistrar(Router(), JacksonJsonCodec(defaultJsonMapper()))

    class WrongPathVariable {
        @GetMapping("/items/{id}")
        fun get(@PathVariable itemId: Long) = itemId
    }

    @Test
    fun `when a path parameter is absent from the route then registration identifies the missing variable`() {
        val error = assertFailsWith<IllegalStateException> { registrar.register(WrongPathVariable()) }
        assertContains(error.message.orEmpty(), "{itemId}")
    }

    class Unknown
    class UnbindableParameter {
        @GetMapping("/items")
        fun get(unknown: Unknown) = unknown.toString()
    }

    @Test
    fun `when no resolver can bind a parameter then registration identifies the parameter`() {
        val error = assertFailsWith<IllegalStateException> { registrar.register(UnbindableParameter()) }
        assertContains(error.message.orEmpty(), "unknown")
    }
}
