package io.vaxcer.web.mvc

import io.mockk.every
import io.mockk.mockk
import io.vaxcer.runtime.RequestContext
import io.vaxcer.web.annotation.CookieValue
import io.vaxcer.web.annotation.FormField
import io.vaxcer.web.error.BindingException
import io.vaxcer.web.http.FilePart
import io.vaxcer.web.http.Form
import io.vaxcer.web.http.HttpRequest
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Test
import kotlin.reflect.KFunction
import kotlin.reflect.full.valueParameters
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class ParameterBindingTest {
    private val resolver = BuiltinArgumentResolver(mockk(), null)

    @Suppress("UNUSED_PARAMETER")
    private fun cookies(@CookieValue session: String, @CookieValue("theme") color: String = "light") {}

    @Suppress("UNUSED_PARAMETER")
    private fun fields(@FormField count: Int, @FormField file: FilePart?, @FormField tags: List<String>) {}

    private fun binder(function: KFunction<*>, name: String): ArgumentBinder {
        val parameter = function.valueParameters.single { it.name == name }
        return requireNotNull(resolver.binderFor(MethodParameter(parameter, function.name)))
    }

    @Test
    fun `when a cookie is absent then its declared default is requested`() = runTest {
        val request = mockk<HttpRequest> { every { cookies } returns mapOf("session" to "abc") }

        assertEquals("abc", binder(::cookies, "session").bind(request))
        assertSame(ArgumentBinder.Missing, binder(::cookies, "color").bind(request))
    }

    @Test
    fun `when a required cookie is absent then binding fails`() = runTest {
        val request = mockk<HttpRequest> { every { cookies } returns emptyMap() }
        assertFailsWith<BindingException> { binder(::cookies, "session").bind(request) }
    }

    @Test
    fun `when form fields have several values then binding uses the parameter type`() = runTest {
        val file = FilePart("file", "photo.png", "image/png", byteArrayOf(1))
        val context = RequestContext("test")
        context[Form.ATTRIBUTE] = Form(mapOf("count" to listOf("3"), "tags" to listOf("a", "b")), mapOf("file" to listOf(file)))
        val request = mockk<HttpRequest>()
        withContext(context) {
            assertEquals(3, binder(::fields, "count").bind(request))
            assertEquals(listOf("a", "b"), binder(::fields, "tags").bind(request))
            assertSame(file, binder(::fields, "file").bind(request))
        }
    }

    @Test
    fun `when a nullable upload is absent then binding returns null`() = runTest {
        val context = RequestContext("test")
        context[Form.ATTRIBUTE] = Form.EMPTY
        withContext(context) { assertNull(binder(::fields, "file").bind(mockk())) }
    }
}
