package io.vaxcer.data

import java.math.BigDecimal
import java.math.BigInteger
import java.nio.ByteBuffer
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.util.UUID
import kotlin.reflect.KClass
import io.r2dbc.spi.Row as R2dbcRow
import io.r2dbc.spi.RowMetadata as R2dbcRowMetadata

/**
 * A result row. Exact column names take precedence. A unique name can also match regardless of case or underscores.
 * Converts driver-specific representations of numbers, booleans, enums, and UUIDs to the requested type.
 */
public class Row internal constructor(
    @PublishedApi internal val row: R2dbcRow,
    metadata: R2dbcRowMetadata,
) {
    private val columns = metadata.columnMetadatas.map { it.name }
    private val indices = buildMap<String, Int> {
        columns.forEachIndexed { index, name -> merge(canonical(name), index) { _, _ -> AMBIGUOUS } }
    }

    public val columnNames: Collection<String> get() = columns

    public fun has(column: String): Boolean = canonical(column) in indices

    public fun <T : Any> getOrNull(column: String, type: KClass<T>): T? {
        val match = indices[canonical(column)]
            ?: throw IllegalArgumentException("No result column named '$column'. Available columns: ${columns.joinToString()}")
        val index = if (match == AMBIGUOUS) columns.indexOf(column) else match
        require(index >= 0) { "Ambiguous result column '$column'. Use an exact column name: ${columns.joinToString()}" }
        return convert(row.get(index), type, column)
    }

    public fun <T : Any> get(column: String, type: KClass<T>): T =
        getOrNull(column, type) ?: throw IllegalStateException("Column '$column' is NULL")

    public fun <T : Any> getOrNull(index: Int, type: KClass<T>): T? = convert(row.get(index), type, "#$index")

    public inline fun <reified T : Any> get(column: String): T = get(column, T::class)
    public inline fun <reified T : Any> getOrNull(column: String): T? = getOrNull(column, T::class)

    internal companion object {
        private const val AMBIGUOUS = -1

        fun canonical(name: String): String = name.lowercase().replace("_", "")

        @Suppress("UNCHECKED_CAST")
        fun <T : Any> convert(raw: Any?, type: KClass<T>, column: String): T? {
            if (raw == null) return null
            val target = type.javaObjectType
            if (target.isInstance(raw)) return raw as T
            val converted: Any? = when {
                raw is Number -> number(raw, type)
                raw is Boolean && type == Int::class -> if (raw) 1 else 0
                raw is String && type.java.isEnum -> enumValue(type.java, raw)
                raw is String && type == UUID::class -> UUID.fromString(raw)
                raw is ByteBuffer && type == ByteArray::class -> ByteArray(raw.remaining()).also { raw.duplicate().get(it) }
                raw is OffsetDateTime && type == Instant::class -> raw.toInstant()
                raw is ZonedDateTime && type == Instant::class -> raw.toInstant()
                raw is OffsetDateTime && type == LocalDateTime::class -> raw.toLocalDateTime()
                type == String::class -> raw.toString()
                else -> null
            }
            return converted as T? ?: throw IllegalStateException(
                "Cannot convert column '$column' from ${raw.javaClass.simpleName} to ${type.simpleName}",
            )
        }

        private fun number(value: Number, type: KClass<*>): Any? = try {
            when (type) {
                Int::class -> value.exactDecimal()?.intValueExact()
                Long::class -> value.exactDecimal()?.longValueExact()
                Short::class -> value.exactDecimal()?.shortValueExact()
                Byte::class -> value.exactDecimal()?.byteValueExact()
                BigInteger::class -> value.exactDecimal()?.toBigIntegerExact()
                Double::class -> value.toDouble()
                Float::class -> value.toFloat()
                Boolean::class -> value.toLong() != 0L // MySQL TINYINT(1)
                BigDecimal::class -> if (value is BigInteger) BigDecimal(value) else BigDecimal(value.toString())
                else -> null
            }
        } catch (_: ArithmeticException) {
            null
        }

        private fun Number.exactDecimal(): BigDecimal? = when (this) {
            is BigDecimal -> this
            is BigInteger -> BigDecimal(this)
            is Byte, is Short, is Int, is Long -> BigDecimal.valueOf(toLong())
            is Float, is Double -> toDouble().takeIf { it.isFinite() }?.let { BigDecimal(it) }
            else -> toString().toBigDecimalOrNull()
        }

        private fun enumValue(type: Class<*>, value: String): Any =
            type.enumConstants.firstOrNull { (it as Enum<*>).name == value }
                ?: type.enumConstants.firstOrNull { (it as Enum<*>).name.equals(value, ignoreCase = true) }
                ?: throw IllegalStateException("'$value' is not a member of ${type.simpleName}")
    }
}
