package io.vaxcer.core.env

import kotlin.reflect.KClass
import kotlin.reflect.KType
import kotlin.reflect.full.createType
import kotlin.reflect.typeOf

/**
 * 병합된 설정. [sources] 는 우선순위가 높은 것부터 온다.
 *
 * - 같은 키는 우선순위가 높은 소스가 이긴다. 키 비교는 표기(kebab/camel/snake, 대소문자)를 무시한다.
 * - 리스트는 통째로 덮어쓴다. 높은 소스가 `a[0]` 을 정의하면 낮은 소스의 `a[*]` 는 모두 버린다.
 * - 값의 `${key}`, `${key:기본값}` 은 읽을 때 치환된다. 환경변수 이름(`${DB_PASSWORD}`)도 쓸 수 있다.
 */
public class Environment internal constructor(
    sources: List<PropertySource>,
    public val activeProfiles: List<String>,
    private val environmentVariables: Map<String, String>,
) {
    internal class Entry(val key: String, val value: String, val source: String, val order: Int)

    private val entries = LinkedHashMap<String, Entry>()

    init {
        val replacedLists = HashSet<String>()
        for (source in sources) {
            val definedLists = HashSet<String>()
            for ((key, value) in source.properties) {
                val canonical = PropertyKeys.canonical(key)
                if (canonical in entries || canonical in replacedLists) continue
                val roots = PropertyKeys.listRoots(key)
                if (roots.any { it in replacedLists || it in entries }) continue
                entries[canonical] = Entry(key, value, source.name, entries.size)
                definedLists += roots
            }
            replacedLists += definedLists
        }
    }

    internal val root: PropertyNode by lazy { PropertyNode.build(entries.values) }

    /** 치환까지 끝난 값. 없으면 null. */
    public operator fun get(key: String): String? = raw(key)?.let { resolvePlaceholders(it.value, key) }

    public fun getOrDefault(key: String, default: String): String = get(key) ?: default

    public fun require(key: String): String = get(key) ?: throw ConfigurationException("필수 설정 '$key' 이 없습니다")

    public fun containsKey(key: String): Boolean = raw(key) != null || node(key)?.isEmpty == false

    /** 값을 [type] 으로 바꿔 읽는다. 리스트, 맵, 객체도 된다. 없으면 null. */
    public fun <T : Any> get(key: String, type: KClass<T>): T? {
        @Suppress("UNCHECKED_CAST")
        return PropertyBinder(this).bindOrNull(key, node(key), type.createType()) as T?
    }

    public inline fun <reified T : Any> property(key: String): T? = getTyped(key, typeOf<T>())

    @PublishedApi
    internal fun <T> getTyped(key: String, type: KType): T? {
        @Suppress("UNCHECKED_CAST")
        return PropertyBinder(this).bindOrNull(key, node(key), type) as T?
    }

    /** [prefix] 아래 값을 [type] 의 주 생성자에 바인딩한다. 값이 하나도 없어도 기본값으로 만든다. */
    public fun <T : Any> bind(prefix: String, type: KClass<T>): T {
        @Suppress("UNCHECKED_CAST")
        return PropertyBinder(this).bindObject(prefix, node(prefix), type) as T
    }

    public inline fun <reified T : Any> bind(prefix: String): T = bind(prefix, T::class)

    /** 프로필 식이 하나라도 맞으면 true. `!prod` 는 prod 가 활성 상태가 아닐 때. */
    public fun acceptsProfiles(vararg expressions: String): Boolean = expressions.any { expression ->
        val trimmed = expression.trim()
        if (trimmed.startsWith("!")) trimmed.substring(1).trim() !in activeProfiles else trimmed in activeProfiles
    }

    /** `${key}` / `${key:기본값}` 을 치환한다. */
    public fun resolvePlaceholders(text: String): String = resolvePlaceholders(text, null)

    internal fun node(key: String): PropertyNode? = if (key.isEmpty()) root else root.find(PropertyKeys.segments(key))

    private fun raw(key: String): Entry? = entries[PropertyKeys.canonical(key)]

    internal fun sourceOf(key: String): String? = raw(key)?.source

    private fun resolvePlaceholders(text: String, owner: String?, resolving: MutableSet<String> = HashSet()): String {
        if (!text.contains("\${")) return text
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val start = text.indexOf("\${", i)
            if (start < 0) {
                out.append(text, i, text.length)
                break
            }
            out.append(text, i, start)
            val end = matchingBrace(text, start + 2)
                ?: throw ConfigurationException("닫히지 않은 \${ 가 있습니다: '$text'${owner?.let { " ($it)" } ?: ""}")
            val body = text.substring(start + 2, end)
            val colon = body.indexOf(':')
            val key = (if (colon >= 0) body.substring(0, colon) else body).trim()
            val default = if (colon >= 0) body.substring(colon + 1) else null

            if (!resolving.add(key)) throw ConfigurationException("설정 치환이 순환합니다: ${resolving.joinToString(" -> ")} -> $key")
            val value = environmentVariables[key]?.takeIf { raw(key) == null }
                ?: raw(key)?.value
                ?: default
                ?: throw ConfigurationException("설정 '$key' 을 찾을 수 없습니다${owner?.let { " ('$it' 에서 참조)" } ?: ""}")
            out.append(resolvePlaceholders(value, key, resolving))
            resolving.remove(key)
            i = end + 1
        }
        return out.toString()
    }

    private fun matchingBrace(text: String, from: Int): Int? {
        var depth = 1
        var i = from
        while (i < text.length) {
            when {
                text.startsWith("\${", i) -> { depth++; i += 2; continue }
                text[i] == '}' -> { depth--; if (depth == 0) return i }
            }
            i++
        }
        return null
    }

    override fun toString(): String = "Environment(profiles=$activeProfiles, ${entries.size} keys)"

    public companion object {
        public fun empty(): Environment = Environment(emptyList(), emptyList(), emptyMap())

        /** 테스트용: 주어진 값만 가진 환경. */
        public fun of(vararg properties: Pair<String, String>, profiles: List<String> = emptyList()): Environment =
            Environment(listOf(PropertySource("inline", properties.toMap())), profiles, emptyMap())
    }
}

/** 키를 세그먼트 트리로 만든 것. 바인딩할 때 쓴다. */
internal class PropertyNode {
    var entry: Environment.Entry? = null
    val names = LinkedHashMap<String, Pair<String, PropertyNode>>() // canonical -> (원래 이름, 노드)
    val indices = java.util.TreeMap<Int, PropertyNode>()

    val isEmpty: Boolean get() = entry == null && names.isEmpty() && indices.isEmpty()

    fun find(segments: List<PropertyKeys.Segment>): PropertyNode? {
        var node: PropertyNode = this
        for (segment in segments) {
            node = when (segment) {
                is PropertyKeys.Segment.Name -> node.names[segment.canonical]?.second
                is PropertyKeys.Segment.Index -> node.indices[segment.index]
            } ?: return null
        }
        return node
    }

    companion object {
        fun build(entries: Collection<Environment.Entry>): PropertyNode {
            val root = PropertyNode()
            for (entry in entries) {
                var node = root
                for (segment in PropertyKeys.segments(entry.key)) {
                    node = when (segment) {
                        is PropertyKeys.Segment.Name -> node.names.getOrPut(segment.canonical) { segment.original to PropertyNode() }.second
                        is PropertyKeys.Segment.Index -> node.indices.getOrPut(segment.index) { PropertyNode() }
                    }
                }
                // 대괄호 표기가 달라도 같은 노드이면 먼저 읽은 설정이 우선한다.
                if (node.entry == null) node.entry = entry
            }
            return root
        }
    }
}
