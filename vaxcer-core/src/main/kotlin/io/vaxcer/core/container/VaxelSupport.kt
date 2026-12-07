package io.vaxcer.core.container

import io.vaxcer.core.convert.StringConverters
import io.vaxcer.core.env.ConfigurationException
import io.vaxcer.core.env.Environment
import kotlin.reflect.KClass
import kotlin.reflect.KType

/** Common rules for reflective and generated Vaxel definitions. */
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
     * Resolves an `@Value` expression. Returns null for a missing property if the parameter is [optional] or nullable.
     */
    fun value(environment: Environment, expression: String, type: KType, optional: Boolean, description: String): Any? {
        try {
            // Bind a single placeholder directly so it can resolve to a list or object.
            val single = SINGLE_PLACEHOLDER.matchEntire(expression.trim())
            if (single != null) {
                val key = single.groupValues[1].trim()
                environment.getTyped<Any>(key, type)?.let { return it }
                val default = single.groups[2]?.value
                if (default == null) {
                    if (optional || type.isMarkedNullable) return null
                    throw VaxelCreationException("$description: missing property '$key'. Use \${$key:default} to supply a default")
                }
                return convert(environment.resolvePlaceholders(default), type, description)
            }
            return convert(environment.resolvePlaceholders(expression), type, description)
        } catch (e: ConfigurationException) {
            throw VaxelCreationException("$description: ${e.message}", e)
        }
    }

    private fun convert(text: String, type: KType, description: String): Any? {
        val classifier = type.classifier as? KClass<*> ?: throw VaxelCreationException("$description: cannot determine the type")
        if (classifier == List::class || classifier == Set::class || classifier == Collection::class) {
            val element = elementClass(type)?.let { StringConverters.converterFor(it) }
                ?: throw VaxelCreationException("$description: cannot convert a string to the element type")
            val items = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map(element)
            return if (classifier == Set::class) items.toSet() else items
        }
        val converter = StringConverters.converterFor(classifier)
            ?: throw VaxelCreationException("$description: cannot convert a string to ${classifier.simpleName}")
        return try {
            converter(text)
        } catch (e: Exception) {
            throw VaxelCreationException("$description: cannot convert '$text' to ${classifier.simpleName}", e)
        }
    }

    fun <T : Any> properties(environment: Environment, prefix: String, type: KClass<T>, name: String): T = try {
        environment.bind(prefix, type)
    } catch (e: ConfigurationException) {
        throw VaxelCreationException("Failed to bind configuration for Vaxel '$name': ${e.message}", e)
    }

    fun elementClass(type: KType): KClass<*>? = type.arguments.singleOrNull()?.type?.classifier as? KClass<*>
}
