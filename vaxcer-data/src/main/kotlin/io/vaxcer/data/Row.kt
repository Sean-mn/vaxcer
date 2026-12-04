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
 * 결과 행 하나. 컬럼 이름은 대소문자와 `_` 를 무시하고 찾는다 (`created_at` == `createdAt`).
 * 숫자, 불리언, enum, UUID 등은 DB 마다 다르게 돌아오는 표현을 요청한 타입으로 맞춰 준다.
 */
public class Row internal constructor(
    @PublishedApi internal val row: R2dbcRow,
    metadata: R2dbcRowMetadata,
) {
    private val columns: Map<String, String> = metadata.columnMetadatas.associate { canonical(it.name) to it.name }

    public val columnNames: Collection<String> get() = columns.values

    public fun has(column: String): Boolean = canonical(column) in columns

    public fun <T : Any> getOrNull(column: String, type: KClass<T>): T? {
        val name = columns[canonical(column)]
            ?: throw IllegalArgumentException("결과에 컬럼 '$column' 이 없습니다. 있는 컬럼: ${columns.values.joinToString()}")
        return convert(row.get(name), type, column)
    }

    public fun <T : Any> get(column: String, type: KClass<T>): T =
        getOrNull(column, type) ?: throw IllegalStateException("컬럼 '$column' 값이 NULL 입니다")

    public fun <T : Any> getOrNull(index: Int, type: KClass<T>): T? = convert(row.get(index), type, "#$index")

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
                "컬럼 '$column' 의 ${raw.javaClass.simpleName} 값을 ${type.simpleName} 으로 바꿀 수 없습니다",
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
                ?: throw IllegalStateException("'$value' 은 ${type.simpleName} 의 값이 아닙니다")
    }
}
