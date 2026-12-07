package io.vaxcer.core.env

import io.vaxcer.core.convert.StringConverters
import kotlin.reflect.KClass
import kotlin.reflect.KParameter
import kotlin.reflect.KType
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.jvm.isAccessible

/** 설정 트리를 Kotlin 타입으로 바꾼다. 오류 메시지에는 전체 키 경로가 들어간다. */
internal class PropertyBinder(private val environment: Environment) {

    /** 노드가 없으면 null. */
    fun bindOrNull(path: String, node: PropertyNode?, type: KType): Any? {
        if (node == null || node.isEmpty) return null
        return bind(path, node, type)
    }

    fun bindObject(path: String, node: PropertyNode?, type: KClass<*>): Any = constructObject(path, node, type)

    private fun bind(path: String, node: PropertyNode, type: KType): Any? {
        val classifier = type.classifier as? KClass<*>
            ?: throw ConfigurationException("설정 '$path': 타입 변수에는 바인딩할 수 없습니다")

        StringConverters.converterFor(classifier)?.let { converter ->
            val text = scalar(path, node) ?: return null
            if (text.isEmpty() && classifier != String::class) return null
            return convert(path, text, classifier, converter)
        }

        return when (classifier) {
            List::class, Collection::class, Iterable::class -> bindCollection(path, node, type)
            Set::class -> bindCollection(path, node, type).toSet()
            Map::class -> bindMap(path, node, type)
            else -> constructObject(path, node, classifier)
        }
    }

    private fun scalar(path: String, node: PropertyNode): String? {
        val entry = node.entry
        if (entry == null) {
            if (node.isEmpty) return null
            throw ConfigurationException("설정 '$path' 는 단일 값이어야 하는데 하위 키가 있습니다")
        }
        return environment.resolvePlaceholders(entry.value)
    }

    private fun bindCollection(path: String, node: PropertyNode, type: KType): List<Any?> {
        val elementType = type.arguments.singleOrNull()?.type
            ?: throw ConfigurationException("설정 '$path': 리스트 원소 타입을 알 수 없습니다")
        if (node.indices.isNotEmpty()) {
            return node.indices.map { (index, child) -> bind("$path[$index]", child, elementType) }
        }
        // `a,b,c` 형태의 단일 값도 리스트로 받는다. 환경변수에서 리스트를 넘길 때 쓴다.
        val text = node.entry?.let { environment.resolvePlaceholders(it.value) }
            ?: throw ConfigurationException("설정 '$path' 는 리스트여야 합니다")
        if (text.isBlank()) return emptyList()
        val elementClass = elementType.classifier as? KClass<*>
        val converter = elementClass?.let { StringConverters.converterFor(it) }
            ?: throw ConfigurationException("설정 '$path': 쉼표로 구분된 값은 단순 타입 리스트에만 쓸 수 있습니다")
        return text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            .mapIndexed { i, item -> convert("$path[$i]", item, elementClass, converter) }
    }

    private fun bindMap(path: String, node: PropertyNode, type: KType): Map<String, Any?> {
        val keyClass = type.arguments.getOrNull(0)?.type?.classifier
        if (keyClass != String::class) throw ConfigurationException("설정 '$path': 맵의 키는 String 이어야 합니다")
        val valueType = type.arguments.getOrNull(1)?.type
            ?: throw ConfigurationException("설정 '$path': 맵 값 타입을 알 수 없습니다")
        if (valueType.classifier == String::class) return bindStringMap(path, node)
        val result = LinkedHashMap<String, Any?>()
        for ((_, pair) in node.names) {
            val (name, child) = pair
            result[name] = bind("$path.$name", child, valueType)
        }
        for ((index, child) in node.indices) result[index.toString()] = bind("$path[$index]", child, valueType)
        return result
    }

    private fun bindStringMap(path: String, node: PropertyNode): Map<String, String> {
        val entries = LinkedHashMap<String, Pair<String, Environment.Entry>>()
        fun collect(name: String, child: PropertyNode) {
            child.entry?.let { entry ->
                val canonical = PropertyKeys.canonical(name)
                val previous = entries[canonical]
                if (previous == null || entry.order < previous.second.order) entries[canonical] = name to entry
            }
            if (child.entry == null && child.indices.isNotEmpty()) {
                throw ConfigurationException("설정 '$path.$name' 은 문자열이어야 하는데 리스트입니다")
            }
            for ((part, nested) in child.names.values) collect("$name.$part", nested)
        }
        for ((name, child) in node.names.values) collect(name, child)
        for ((index, child) in node.indices) collect(index.toString(), child)
        return entries.values.associate { (name, entry) -> name to environment.resolvePlaceholders(entry.value) }
    }

    private fun constructObject(path: String, node: PropertyNode?, type: KClass<*>): Any {
        type.objectInstance?.let { return it }
        val constructor = type.primaryConstructor
            ?: throw ConfigurationException("설정 '$path': ${type.simpleName} 에 주 생성자가 없어 바인딩할 수 없습니다")
        constructor.isAccessible = true
        if (node?.entry != null && node.names.isEmpty()) {
            throw ConfigurationException("설정 '$path' 는 ${type.simpleName} 객체여야 하는데 단일 값입니다")
        }

        val arguments = HashMap<KParameter, Any?>()
        for (parameter in constructor.parameters) {
            val name = parameter.name ?: continue
            val childPath = if (path.isEmpty()) name else "$path.${toKebab(name)}"
            val child = node?.names?.get(PropertyKeys.canonical(name))?.second
            val value = if (child == null || child.isEmpty) {
                defaultForMissing(childPath, parameter) ?: continue
            } else {
                bind(childPath, child, parameter.type)
            }
            if (value === NULL) arguments[parameter] = null else arguments[parameter] = value
        }
        return try {
            constructor.callBy(arguments)
        } catch (e: java.lang.reflect.InvocationTargetException) {
            val cause = e.targetException
            throw ConfigurationException("설정 '$path' 로 ${type.simpleName} 을 만들 수 없습니다: ${cause.message}", cause)
        }
    }

    /** 값이 없을 때: 기본값이 있으면 null(=생략), nullable 이면 NULL, 객체면 빈 객체, 그 외는 오류. */
    private fun defaultForMissing(path: String, parameter: KParameter): Any? {
        if (parameter.isOptional) return null
        if (parameter.type.isMarkedNullable) return NULL
        val classifier = parameter.type.classifier as? KClass<*>
        when (classifier) {
            List::class, Collection::class, Iterable::class -> return emptyList<Any>()
            Set::class -> return emptySet<Any>()
            Map::class -> return emptyMap<String, Any>()
        }
        if (classifier != null && !StringConverters.isSimple(classifier) && classifier.primaryConstructor?.parameters?.all { it.isOptional || it.type.isMarkedNullable } == true) {
            return constructObject(path, null, classifier)
        }
        throw ConfigurationException("필수 설정 '$path' 이 없습니다")
    }

    private fun convert(path: String, text: String, type: KClass<*>, converter: (String) -> Any): Any =
        try {
            converter(text)
        } catch (e: Exception) {
            val shown = if (text.length > 64) text.take(64) + "..." else text
            throw ConfigurationException("설정 '$path' 값 '$shown' 을(를) ${type.simpleName} 으로 바꿀 수 없습니다: ${e.message}", e)
        }

    private fun toKebab(name: String) = name.replace(Regex("([a-z0-9])([A-Z])"), "$1-$2").lowercase()

    private companion object {
        val NULL = Any()
    }
}
