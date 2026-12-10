package io.vaxcer.data

import io.mockk.every
import io.mockk.mockk
import io.r2dbc.spi.ColumnMetadata
import io.r2dbc.spi.RowMetadata
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.reflect.KClass
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import io.r2dbc.spi.Row as R2dbcRow

class RowTest {
    private data class Columns(val a_b: Int, val ab: Int, val createdAt: Int)

    @Test
    fun `when several columns normalize to the same name then mapping requires an exact match`() {
        val row = rowOf("a_b" to 10, "ab" to 20, "created_at" to 30)
        assertEquals(Columns(10, 20, 30), RowMappers.forType(Columns::class).map(row))
        assertContains(assertFailsWith<IllegalArgumentException> { row.get<Int>("aB") }.message.orEmpty(), "Ambiguous")
    }

    @Test
    fun `when aliases differ only by case then each exact name reads its own column`() {
        val row = rowOf("id" to 1, "ID" to 2)
        assertEquals(1, row.get<Int>("id"))
        assertEquals(2, row.get<Int>("ID"))
    }

    @Test
    fun `when a join projects JSON columns then lookup uses local names and positions`() {
        val row = rowOf("l_0" to 8, "right_present" to 1, "r_0" to 42, "r_1" to null)
        val right = row.projection(mapOf("payload" to "r_0", "optional" to "r_1"), 2)
        assertEquals(SqlJson("42"), right.get<SqlJson>("pay_load"))
        assertEquals(SqlJson("42"), right.getOrNull(0, SqlJson::class))
        assertNull(right.getOrNull<SqlJson>("optional"))
        assertFalse(right.has("l_0"))
        assertFailsWith<IllegalArgumentException> { right.get<Int>("l_0") }
    }

    @Test
    fun `when a number fits its integer target exactly then conversion preserves its value`() {
        assertEquals(Byte.MIN_VALUE, Row.convert(-128L, Byte::class, "n"))
        assertEquals(Short.MAX_VALUE, Row.convert(32767.0f, Short::class, "n"))
        assertEquals(Int.MAX_VALUE, Row.convert(BigDecimal("2147483647.00"), Int::class, "n"))
        assertEquals(Long.MIN_VALUE, Row.convert(Long.MIN_VALUE.toDouble(), Long::class, "n"))
        assertEquals(BigInteger.ONE.shiftLeft(64), Row.convert(Math.scalb(1.0, 64), BigInteger::class, "n"))
    }

    @Test
    fun `when a number cannot be represented exactly then the error names the column and target`() {
        fun reject(value: Number, type: KClass<*>) {
            val failure = assertFailsWith<IllegalStateException> { Row.convert(value, type, "amount") }
            assertContains(failure.message.orEmpty(), "amount")
            assertContains(failure.message.orEmpty(), type.simpleName!!)
        }
        reject(128, Byte::class)
        reject(-32769, Short::class)
        reject(2147483648L, Int::class)
        reject(BigInteger.ONE.shiftLeft(63), Long::class)
        reject(Long.MAX_VALUE.toDouble(), Long::class)
        reject(BigDecimal("1.5"), Int::class)
        reject(BigDecimal("1.5"), BigInteger::class)
        reject(Float.NaN, Int::class)
        reject(Double.POSITIVE_INFINITY, BigInteger::class)
    }

    private fun rowOf(vararg columns: Pair<String, Int?>): Row {
        val columnMetadata = columns.map { (label, _) -> mockk<ColumnMetadata> { every { name } returns label } }
        val metadata = mockk<RowMetadata> { every { columnMetadatas } returns columnMetadata }
        val row = mockk<R2dbcRow>()
        columns.forEachIndexed { index, (_, value) ->
            every { row.get(index) } returns value
            every { row.get(index, String::class.java) } returns value?.toString()
        }
        return Row(row, metadata)
    }
}
