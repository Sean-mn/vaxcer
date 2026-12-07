package io.vaxcer.core.container

import io.vaxcer.core.convert.StringConverters
import io.vaxcer.core.env.ConfigurationException
import io.vaxcer.core.env.Environment
import kotlin.reflect.KClass
import kotlin.reflect.KType

/** 리플렉션 경로와 생성 코드 경로가 함께 쓰는 규칙. 두 경로의 동작이 같아야 한다. */
internal object VaxelSupport {
    private val SINGLE_PLACEHOLDER = Regex("""^\$\{([^:}]+)(?::(.*))?}$""")

    fun profileMatches(environment: Environment, profiles: Array<out String>): Boolean = environment.acceptsProfiles(*profiles)

    fun propertyMatches(environment: Environment, name: String, havingValue: String, matchIfMissing: Boolean): Boolean {
        val value = environment[name]
        return when {
            value == null -> matchIfMissing
            havingValue.isEmpty() -> !value.equals("false", ignoreCase = true)
            else -> value.equals(havingValue, ignoreCase = true)
        }
    }

    /**
     * `@Value` 값. [optional] 은 기본값이 있거나 nullable 이라서 설정이 없어도 되는 경우. 없으면 null 을 돌려준다.
     */
    fun value(environment: Environment, expression: String, type: KType, optional: Boolean, description: String): Any? {
        try {
            // `${key}` 나 `${key:default}` 하나뿐이면 키를 직접 바인딩해서 리스트/객체도 받을 수 있게 한다.
            val single = SINGLE_PLACEHOLDER.matchEntire(expression.trim())
            if (single != null) {
                val key = single.groupValues[1].trim()
                environment.getTyped<Any>(key, type)?.let { return it }
                val default = single.groups[2]?.value
                if (default == null) {
                    if (optional || type.isMarkedNullable) return null
                    throw VaxelCreationException("$description: 설정 '$key' 이 없습니다. 기본값은 \${$key:기본값} 으로 줄 수 있습니다")
                }
                return convert(environment.resolvePlaceholders(default), type, description)
            }
            return convert(environment.resolvePlaceholders(expression), type, description)
        } catch (e: ConfigurationException) {
            throw VaxelCreationException("$description: ${e.message}", e)
        }
    }

    private fun convert(text: String, type: KType, description: String): Any? {
        val classifier = type.classifier as? KClass<*> ?: throw VaxelCreationException("$description: 타입을 알 수 없습니다")
        if (classifier == List::class || classifier == Set::class || classifier == Collection::class) {
            val element = elementClass(type)?.let { StringConverters.converterFor(it) }
                ?: throw VaxelCreationException("$description: 원소 타입을 문자열에서 바꿀 수 없습니다")
            val items = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map(element)
            return if (classifier == Set::class) items.toSet() else items
        }
        val converter = StringConverters.converterFor(classifier)
            ?: throw VaxelCreationException("$description: ${classifier.simpleName} 은 문자열에서 바꿀 수 없습니다")
        return try {
            converter(text)
        } catch (e: Exception) {
            throw VaxelCreationException("$description: 값 '$text' 을(를) ${classifier.simpleName} 으로 바꿀 수 없습니다", e)
        }
    }

    fun <T : Any> properties(environment: Environment, prefix: String, type: KClass<T>, name: String): T = try {
        environment.bind(prefix, type)
    } catch (e: ConfigurationException) {
        throw VaxelCreationException("Vaxel '$name' 설정 바인딩 실패: ${e.message}", e)
    }

    fun elementClass(type: KType): KClass<*>? = type.arguments.singleOrNull()?.type?.classifier as? KClass<*>
}
