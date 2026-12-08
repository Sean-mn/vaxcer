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
 * A result row. Column names match regardless of case or underscores (`created_at` matches `createdAt`).
 * Converts driver-specific representations of numbers, booleans, enums, and UUIDs to the requested type.
 */
public class Row private constructor(
    @PublishedApi internal val row: R2dbcRow,
    private val columns: Map<String, String>,
    private val offset: Int,
) {
    internal constructor(row: R2dbcRow, metadata: R2dbcRowMetadata) :
        this(row, metadata.columnMetadatas.associate { canonical(it.name) to it.name }, 0)

    internal fun projection(labels: Map<String, String>, start: Int): Row = Row(row, labels, start)

    public val columnNames: Collection<String> get() = columns.values

    public fun has(column: String): Boolean = canonical(column) in columns

    public fun <T : Any> getOrNull(column: String, type: KClass<T>): T? {
        val name = columns[canonical(column)]
            ?: throw IllegalArgumentException("No result column named '$column'. Available columns: ${columns.values.joinToString()}")
        return if (type == SqlJson::class) convert(row.get(name, String::class.java)?.let(::SqlJson), type, column)
        else convert(row.get(name), type, column)
    }

    public fun <T : Any> get(column: String, type: KClass<T>): T =
        getOrNull(column, type) ?: throw IllegalStateException("Column '$column' is NULL")

    public fun <T : Any> getOrNull(index: Int, type: KClass<T>): T? =
        if (type == SqlJson::class) convert(row.get(offset + index, String::class.java)?.let(::SqlJson), type, "#$index")
        else convert(row.get(offset + index), type, "#$index")

    public inline fun <reified T : Any> get(column: String): T = get(column, T::class)
    public inline fun <reified T : Any> getOrNull(column: String): T? = getOrNull(column, T::class)

    internal companion object {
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

        private fun number(value: Number, type: KClass<*>): Any? = when (type) {
            Int::class -> value.toInt()
            Long::class -> value.toLong()
            Short::class -> value.toShort()
            Byte::class -> value.toByte()
            Double::class -> value.toDouble()
            Float::class -> value.toFloat()
            Boolean::class -> value.toLong() != 0L // MySQL TINYINT(1)
            BigDecimal::class -> if (value is BigInteger) BigDecimal(value) else BigDecimal(value.toString())
            BigInteger::class -> if (value is BigDecimal) value.toBigInteger() else BigInteger.valueOf(value.toLong())
            else -> null
        }

        private fun enumValue(type: Class<*>, value: String): Any =
            type.enumConstants.firstOrNull { (it as Enum<*>).name == value }
                ?: type.enumConstants.firstOrNull { (it as Enum<*>).name.equals(value, ignoreCase = true) }
                ?: throw IllegalStateException("'$value' is not a member of ${type.simpleName}")
    }
}
