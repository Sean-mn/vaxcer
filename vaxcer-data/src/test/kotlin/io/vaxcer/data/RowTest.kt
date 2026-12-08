package io.vaxcer.data

import io.r2dbc.spi.ColumnMetadata
import io.r2dbc.spi.RowMetadata
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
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
    fun `DTO mapping prefers exact columns and accepts a unique normalized name`() {
        val row = rowOf("a_b" to 10, "ab" to 20, "created_at" to 30)
        assertEquals(Columns(10, 20, 30), RowMappers.forType(Columns::class).map(row))
        assertContains(assertFailsWith<IllegalArgumentException> { row.get<Int>("aB") }.message.orEmpty(), "Ambiguous")
    }

    @Test
    fun `exact aliases that differ only by case read their physical positions`() {
        val row = rowOf("id" to 1, "ID" to 2)
        assertEquals(1, row.get<Int>("id"))
        assertEquals(2, row.get<Int>("ID"))
    }

    @Test
    fun `a join projection reads JSON by property name and relative position`() {
        val row = rowOf("l_0" to 8, "right_present" to 1, "r_0" to 42, "r_1" to null)
        val right = row.projection(mapOf("payload" to "r_0", "optional" to "r_1"), 2)
        assertEquals(SqlJson("42"), right.get<SqlJson>("pay_load"))
        assertEquals(SqlJson("42"), right.getOrNull(0, SqlJson::class))
        assertNull(right.getOrNull<SqlJson>("optional"))
        assertFalse(right.has("l_0"))
        assertFailsWith<IllegalArgumentException> { right.get<Int>("l_0") }
    }

    @Test
    fun `integer conversions preserve exact values at the boundaries`() {
        assertEquals(Byte.MIN_VALUE, Row.convert(-128L, Byte::class, "n"))
        assertEquals(Short.MAX_VALUE, Row.convert(32767.0f, Short::class, "n"))
        assertEquals(Int.MAX_VALUE, Row.convert(BigDecimal("2147483647.00"), Int::class, "n"))
        assertEquals(Long.MIN_VALUE, Row.convert(Long.MIN_VALUE.toDouble(), Long::class, "n"))
        assertEquals(BigInteger.ONE.shiftLeft(64), Row.convert(Math.scalb(1.0, 64), BigInteger::class, "n"))
    }

    @Test
    fun `inexact integer conversions identify the column and target type`() {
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
        val names = columns.map { (name, _) -> stub<ColumnMetadata> { _, _ -> name } }
        val metadata = stub<RowMetadata> { _, _ -> names }
        val row = stub<R2dbcRow> { method, args ->
            check(method == "get")
            val value = when (val key = args[0]) {
                is Int -> columns[key].second
                is String -> columns.first { it.first.equals(key, ignoreCase = true) }.second
                else -> error("Unexpected column key: $key")
            }
            if (args.getOrNull(1) == String::class.java) value?.toString() else value
        }
        return Row(row, metadata)
    }

    private inline fun <reified T> stub(crossinline call: (String, Array<out Any?>) -> Any?): T {
        val type = T::class.java
        return type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            call(method.name, args.orEmpty())
        })
    }
}
