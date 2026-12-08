package io.vaxcer.data

import kotlin.reflect.KClass
import kotlin.reflect.KParameter
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.jvm.isAccessible

/** Maps a result row to an object. */
public fun interface RowMapper<T : Any> {
    public fun map(row: Row): T
}

internal object RowMappers {
    private val SIMPLE: Set<KClass<*>> = setOf(
        String::class, Int::class, Long::class, Short::class, Byte::class, Double::class, Float::class, Boolean::class,
        java.math.BigDecimal::class, java.math.BigInteger::class, java.util.UUID::class, ByteArray::class,
        java.time.LocalDate::class, java.time.LocalDateTime::class, java.time.LocalTime::class,
        java.time.Instant::class, java.time.OffsetDateTime::class, java.time.ZonedDateTime::class, SqlJson::class,
    )

    private val cache = java.util.concurrent.ConcurrentHashMap<KClass<*>, RowMapper<*>>()

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> forType(type: KClass<T>): RowMapper<T> = cache.computeIfAbsent(type) { create(it) } as RowMapper<T>

    fun <T : Any> create(type: KClass<T>, json: Map<String, JsonColumns.Codec> = emptyMap()): RowMapper<T> {
        if (type in SIMPLE || type.java.isEnum) {
            return RowMapper { row -> row.getOrNull(0, type) ?: throw IllegalStateException("The first column is NULL") }
        }
        val constructor = type.primaryConstructor
            ?: throw IllegalArgumentException("Cannot map a row to ${type.simpleName} without a primary constructor. Supply a mapper with map { }")
        constructor.isAccessible = true
        val parameters = constructor.parameters.map { parameter ->
            val classifier = parameter.type.classifier as? KClass<*>
                ?: throw IllegalArgumentException("Cannot map the type parameter of ${type.simpleName}.${parameter.name}")
            Triple(parameter, parameter.name!!, classifier)
        }
        return RowMapper { row ->
            val arguments = HashMap<KParameter, Any?>()
            for ((parameter, name, classifier) in parameters) {
                if (!row.has(name)) {
                    when {
                        parameter.isOptional -> continue
                        parameter.type.isMarkedNullable -> { arguments[parameter] = null; continue }
                        else -> throw IllegalStateException(
                            "No result column matches ${type.simpleName}.$name. Available columns: ${row.columnNames.joinToString()}",
                        )
                    }
                }
                val codec = json[name]
                val value = if (codec == null) row.getOrNull(name, classifier)
                else row.getOrNull<SqlJson>(name)?.let { codec.decode(it.text) }
                if (value == null && !parameter.type.isMarkedNullable) {
                    if (parameter.isOptional) continue
                    throw IllegalStateException("The column for non-nullable parameter ${type.simpleName}.$name is NULL")
                }
                arguments[parameter] = value
            }
            constructor.callBy(arguments)
        }
    }
}
