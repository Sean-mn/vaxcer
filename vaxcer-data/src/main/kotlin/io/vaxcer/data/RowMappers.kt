package io.vaxcer.data

import kotlin.reflect.KClass
import kotlin.reflect.KParameter
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.jvm.isAccessible

/** 행을 객체로 바꾼다. */
public fun interface RowMapper<T : Any> {
    public fun map(row: Row): T
}

internal object RowMappers {
    private val SIMPLE: Set<KClass<*>> = setOf(
        String::class, Int::class, Long::class, Short::class, Byte::class, Double::class, Float::class, Boolean::class,
        java.math.BigDecimal::class, java.math.BigInteger::class, java.util.UUID::class, ByteArray::class,
        java.time.LocalDate::class, java.time.LocalDateTime::class, java.time.LocalTime::class,
        java.time.Instant::class, java.time.OffsetDateTime::class, java.time.ZonedDateTime::class,
    )

    private val cache = java.util.concurrent.ConcurrentHashMap<KClass<*>, RowMapper<*>>()

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> forType(type: KClass<T>): RowMapper<T> = cache.computeIfAbsent(type) { create(it) } as RowMapper<T>

    private fun <T : Any> create(type: KClass<T>): RowMapper<T> {
        if (type in SIMPLE || type.java.isEnum) {
            return RowMapper { row -> row.getOrNull(0, type) ?: throw IllegalStateException("첫 컬럼 값이 NULL 입니다") }
        }
        val constructor = type.primaryConstructor
            ?: throw IllegalArgumentException("${type.simpleName}: 주 생성자가 없어 행을 매핑할 수 없습니다. map { } 으로 직접 매핑하세요")
        constructor.isAccessible = true
        val parameters = constructor.parameters.map { parameter ->
            val classifier = parameter.type.classifier as? KClass<*>
                ?: throw IllegalArgumentException("${type.simpleName}.${parameter.name}: 타입 변수는 매핑할 수 없습니다")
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
                            "${type.simpleName}.$name 에 맞는 컬럼이 결과에 없습니다. 있는 컬럼: ${row.columnNames.joinToString()}",
                        )
                    }
                }
                val value = row.getOrNull(name, classifier)
                if (value == null && !parameter.type.isMarkedNullable) {
                    if (parameter.isOptional) continue
                    throw IllegalStateException("${type.simpleName}.$name 은 null 일 수 없는데 컬럼 값이 NULL 입니다")
                }
                arguments[parameter] = value
            }
            constructor.callBy(arguments)
        }
    }
}
