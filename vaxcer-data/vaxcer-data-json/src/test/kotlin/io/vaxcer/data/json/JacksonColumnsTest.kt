package io.vaxcer.data.json

import io.vaxcer.data.SqlJson
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class JacksonColumnsTest {
    data class Tag(val label: String)

    @Test
    fun `nested generic values retain their element type`() {
        val value = mapOf("tags" to listOf(Tag("a.b")))
        val document = value.toSqlJson()
        assertEquals(value, document.decode<Map<String, List<Tag>>>())
    }

    @Test
    fun `JSON null can be decoded to a nullable target`() {
        val document = (null as String?).toSqlJson()
        assertEquals(SqlJson("null"), document)
        assertNull(document.decode<String?>())
        assertFailsWith<IllegalArgumentException> { document.decode<String>() }
    }
}
