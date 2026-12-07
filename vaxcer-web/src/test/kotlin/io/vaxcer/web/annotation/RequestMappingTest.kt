package io.vaxcer.web.annotation

import io.vaxcer.web.http.HttpMethod
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RequestMappingTest {
    @GetMapping("/items")
    @PostMapping("/items")
    private fun ambiguous() = Unit

    @Test
    fun `rejects multiple mapping annotations on the same function`() {
        val error = assertFailsWith<IllegalArgumentException> {
            ::ambiguous.resolveMapping { throw IllegalArgumentException(it) }
        }
        assertContains(error.message.orEmpty(), "only one mapping annotation")
    }

    @Test
    fun `combines methods declared as strings and enum values`() {
        val mapping = RequestMapping(method = arrayOf("get"), methods = arrayOf(HttpMethod.HEAD, HttpMethod.OPTIONS))
        assertEquals(listOf(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS), mapping.resolveMethods { error(it) })
    }

    @Test
    fun `rejects a method declared in both forms`() {
        val mapping = RequestMapping(method = arrayOf("get"), methods = arrayOf(HttpMethod.GET))
        assertFailsWith<IllegalStateException> { mapping.resolveMethods { error(it) } }
    }

    @Test
    fun `rejects an unknown method string even when a valid enum is present`() {
        val mapping = RequestMapping(method = arrayOf("unknown"), methods = arrayOf(HttpMethod.GET))
        assertFailsWith<IllegalStateException> { mapping.resolveMethods { error(it) } }
    }
}
