package io.vaxcer.core.container

import io.vaxcer.core.Component
import io.vaxcer.core.env.Environment
import org.slf4j.LoggerFactory
import kotlin.reflect.KClass

/**
 * 싱글톤 Vaxel 컨테이너.
 *
 * 사용 순서: [register] 들 → [refresh] (모든 Vaxel을 즉시 생성) → [get] → [close].
 * 등록과 refresh 는 시작 스레드 하나에서만 한다. refresh 이후의 조회는 여러 스레드에서 해도 안전하다.
 */
public class VaxelContainer(
    public val environment: Environment = Environment.empty(),
) : VaxelResolver, AutoCloseable {
    private val definitions = LinkedHashMap<String, VaxelDefinition>()
    private val instances = HashMap<String, Any>()
    private val creating = LinkedHashSet<String>()
    private val created = ArrayList<CreatedVaxel>()

    @Volatile
    private var state = State.REGISTERING

    private enum class State { REGISTERING, REFRESHING, READY, CLOSED }

    private class CreatedVaxel(val definition: VaxelDefinition, val instance: Any, val destroy: List<() -> Unit>)

    init {
        registerInstance("vaxelContainer", this)
        registerInstance("environment", environment)
    }

    // ---------- 등록 ----------

    public fun register(definition: VaxelDefinition) {
        check(state == State.REGISTERING) { "refresh 이후에는 Vaxel을 등록할 수 없습니다: $definition" }
        val existing = definitions[definition.name]
        when {
            existing == null -> definitions[definition.name] = definition
            existing.fallback && !definition.fallback -> definitions[definition.name] = definition
            !existing.fallback && definition.fallback -> Unit
            else -> throw VaxelCreationException(
                "Vaxel 이름 '${definition.name}' 이 중복됩니다: ${existing.source} 와 ${definition.source}. " +
                    "@Component(name = \"...\") 이나 @Vaxel(name = \"...\") 으로 이름을 바꾸세요",
            )
        }
    }

    public fun registerInstance(name: String, instance: Any, fallback: Boolean = false) {
        register(VaxelDefinition(name, instance::class, fallback = fallback, source = "등록된 인스턴스") { instance })
    }

    /**
     * 클래스 하나를 Vaxel로 등록한다. @Configuration 이면 @Vaxel 메서드도 함께 등록한다.
     * `@Profile`, `@ConditionalOnProperty` 가 맞지 않으면 등록하지 않는다.
     */
    public fun registerClass(type: KClass<*>) {
        ReflectiveVaxels(environment).definitionsFor(type).forEach(::register)
    }

    /**
     * 패키지 아래의 컴포넌트를 등록한다. `vaxcer-ksp` 로 생성된 정의가 그 패키지에 있으면 그것을 쓰고
     * 클래스패스 스캔을 건너뛴다. `vaxcer.di.mode` 로 바꿀 수 있다: auto (기본), generated (생성 정의 필수), reflection.
     */
    public fun scan(vararg packages: String) {
        val mode = environment["vaxcer.di.mode"]?.lowercase() ?: "auto"
        require(mode in setOf("auto", "generated", "reflection")) { "vaxcer.di.mode 는 auto, generated, reflection 중 하나입니다: $mode" }
        if (mode != "reflection") {
            val registries = GeneratedRegistries.load()
            val components = registries.flatMap { it.components }.filter { GeneratedRegistries.inPackages(it, packages) }
            val generatedOnly = mode == "generated" || GeneratedRegistries.inNativeImage
            val hasGeneratedClients = generatedOnly && registries.any { registry ->
                registry.interfaces.any { GeneratedRegistries.inPackages(it.substringBeforeLast('.', ""), packages) }
            }
            if (components.isNotEmpty() || hasGeneratedClients) {
                val context = GeneratedVaxelContext(environment)
                components.forEach { component -> component.definitions(context).forEach(::register) }
                definitionMode = "generated"
                log.info("컴파일 시점에 생성된 Vaxel 정의 {}개를 씁니다 (클래스패스 스캔 생략)", components.size)
                return
            }
            check(mode != "generated") { "vaxcer.di.mode=generated 인데 ${packages.joinToString()} 에 생성된 Vaxel 정의가 없습니다. vaxcer-ksp 를 적용했는지 확인하세요" }
        }
        check(!GeneratedRegistries.inNativeImage) {
            "네이티브 이미지에서는 클래스패스 스캔을 할 수 없습니다. ${packages.joinToString()} 의 컴포넌트를 vaxcer-ksp 로 생성하세요"
        }
        ComponentScanner.scan(*packages).forEach(::registerClass)
        definitionMode = "reflection"
    }

    /** 마지막 [scan] 이 어떤 방식으로 Vaxel 정의를 만들었는지: generated, reflection. 스캔 전이면 null. */
    public var definitionMode: String? = null
        private set

    /**
     * [type] 으로 주입받을 수 있는 기존 Vaxel 정의를 모두 지우고 [instance] 를 등록한다.
     * 테스트에서 실제 구현 대신 가짜 구현을 넣을 때 쓴다.
     */
    public fun replace(type: KClass<*>, instance: Any, name: String? = null) {
        check(state == State.REGISTERING) { "refresh 이후에는 Vaxel을 바꿀 수 없습니다" }
        require(type.isInstance(instance)) { "${instance::class.simpleName} 은 ${type.simpleName} 타입이 아닙니다" }
        val removed = definitions.values.filter { type.javaObjectType.isAssignableFrom(it.type.javaObjectType) && it.name != "vaxelContainer" && it.name != "environment" }
        removed.forEach { definitions.remove(it.name) }
        val vaxelName = name ?: removed.firstOrNull()?.name ?: (type.simpleName ?: "vaxel").replaceFirstChar { it.lowercase() }
        register(VaxelDefinition(vaxelName, instance::class, source = "replace(${type.simpleName})") { instance })
    }

    /** [packages] 아래에서 [annotation] 이 붙은 인터페이스를 찾는다. 선언형 클라이언트처럼 프록시로 Vaxel을 만드는 기능이 쓴다. */
    public fun findInterfaces(annotation: KClass<out Annotation>, vararg packages: String): List<KClass<*>> {
        if (definitionMode == "generated") {
            val loader = Thread.currentThread().contextClassLoader ?: javaClass.classLoader
            return GeneratedRegistries.load().flatMap { it.interfaces }
                .filter { GeneratedRegistries.inPackages(it.substringBeforeLast('.', ""), packages) }
                .map { Class.forName(it, false, loader).kotlin }
                .filter { type -> type.java.isAnnotationPresent(annotation.java) }
                .distinct()
        }
        return ComponentScanner.interfacesAnnotatedWith(annotation, packages)
    }

    // ---------- 시작 ----------

    public fun refresh() {
        check(state == State.REGISTERING) { "이미 refresh 된 컨테이너입니다" }
        state = State.REFRESHING
        dropShadowedFallbacks()
        try {
            definitions.values.toList().forEach(::instanceOf)
        } catch (e: Throwable) {
            destroyCreated()
            state = State.CLOSED
            throw e
        }
        state = State.READY
        log.debug("Vaxel {}개 생성 완료", created.size)
    }

    /** 같은 타입의 사용자 Vaxel이 있으면 프레임워크 기본 Vaxel을 버린다. */
    private fun dropShadowedFallbacks() {
        val fallbacks = definitions.values.filter { it.fallback }
        for (fallback in fallbacks) {
            val shadowed = definitions.values.any {
                !it.fallback && fallback.fallbackType.javaObjectType.isAssignableFrom(it.type.javaObjectType)
            }
            if (shadowed) definitions.remove(fallback.name)
        }
    }

    private fun instanceOf(definition: VaxelDefinition): Any {
        instances[definition.name]?.let { return it }
        if (definition.name in creating) {
            val path = (creating.dropWhile { it != definition.name } + definition.name).joinToString(" -> ")
            throw CircularDependencyException("순환 의존성: $path")
        }
        creating += definition.name
        try {
            val instance = try {
                definition.factory(this)
            } catch (e: VaxelCreationException) {
                throw e
            } catch (e: Throwable) {
                val cause = unwrap(e)
                if (cause is VaxelCreationException) throw cause
                throw VaxelCreationException("Vaxel $definition 생성 실패: ${cause.message}", cause)
            }
            val destroy = Lifecycle.invokePostConstructAndCollectDestroy(definition, instance)
            instances[definition.name] = instance
            created += CreatedVaxel(definition, instance, destroy)
            return instance
        } finally {
            creating -= definition.name
        }
    }

    // ---------- 조회 ----------

    override fun <T : Any> resolve(point: InjectionPoint<T>): T? {
        check(state == State.REFRESHING || state == State.READY) { "refresh 전에는 Vaxel을 조회할 수 없습니다" }
        val target = point.type.javaObjectType
        val candidates = definitions.values.filter { target.isAssignableFrom(it.type.javaObjectType) }
            .let { all -> if (point.qualifier != null) all.filter { it.name == point.qualifier } else all }

        if (point.multiple) {
            @Suppress("UNCHECKED_CAST")
            return candidates.map { target.cast(instanceOf(it)) } as T
        }

        val chosen = when (candidates.size) {
            0 -> if (point.optional) return null else throw NoSuchVaxelException(noCandidateMessage(point))
            1 -> candidates.single()
            else -> choose(point, candidates)
        }
        return target.cast(instanceOf(chosen))
    }

    private fun choose(point: InjectionPoint<*>, candidates: List<VaxelDefinition>): VaxelDefinition {
        candidates.filter { it.primary }.let { if (it.size == 1) return it.single() }
        candidates.firstOrNull { it.name == point.preferredName }?.let { return it }
        throw NoUniqueVaxelException(
            "${point.description} 에 주입할 Vaxel이 ${candidates.size}개입니다: ${candidates.joinToString()}. " +
                "@Primary 나 @Qualifier 로 하나를 지정하세요",
        )
    }

    private fun noCandidateMessage(point: InjectionPoint<*>): String =
        if (point.qualifier != null) {
            "${point.description} 에 주입할 이름 '${point.qualifier}' 의 Vaxel이 없습니다"
        } else {
            "${point.description} 에 주입할 Vaxel이 없습니다. 클래스에 @Component/@Service 가 있는지, 스캔 패키지 안에 있는지 확인하세요"
        }

    public fun <T : Any> get(type: KClass<T>, qualifier: String? = null): T =
        resolve(InjectionPoint(type, qualifier = qualifier))!!

    public fun <T : Any> getOrNull(type: KClass<T>, qualifier: String? = null): T? =
        resolve(InjectionPoint(type, qualifier = qualifier, optional = true))

    public fun <T : Any> getAll(type: KClass<T>): List<T> {
        @Suppress("UNCHECKED_CAST")
        return resolve(InjectionPoint(type, multiple = true)) as List<T>
    }

    public inline fun <reified T : Any> get(qualifier: String? = null): T = get(T::class, qualifier)
    public inline fun <reified T : Any> getOrNull(qualifier: String? = null): T? = getOrNull(T::class, qualifier)
    public inline fun <reified T : Any> getAll(): List<T> = getAll(T::class)

    /** [annotation] 이 붙은 클래스의 Vaxel들. 생성 순서대로. */
    public fun vaxelsAnnotatedWith(annotation: KClass<out Annotation>): List<Any> {
        check(state == State.READY) { "refresh 전에는 Vaxel을 조회할 수 없습니다" }
        return created.filter { it.instance::class.java.isAnnotationPresent(annotation.java) }.map { it.instance }
    }

    public val vaxelNames: Set<String> get() = definitions.keys.toSet()

    // ---------- 종료 ----------

    override fun close() {
        if (state == State.CLOSED) return
        state = State.CLOSED
        destroyCreated()
    }

    private fun destroyCreated() {
        for (vaxel in created.asReversed()) {
            for (callback in vaxel.destroy) {
                try {
                    callback()
                } catch (e: Throwable) {
                    log.warn("Vaxel {} 종료 중 오류", vaxel.definition, e)
                }
            }
        }
        created.clear()
        instances.clear()
    }

    private companion object {
        private val log = LoggerFactory.getLogger(VaxelContainer::class.java)
    }
}

internal fun unwrap(e: Throwable): Throwable =
    if (e is java.lang.reflect.InvocationTargetException && e.targetException != null) unwrap(e.targetException) else e

internal fun KClass<*>.componentName(): String? {
    for (annotation in annotations) {
        val type = annotation.annotationClass.java
        if (!type.isComponentAnnotation(HashSet())) continue
        val name = runCatching {
            val method = type.getMethod("name")
            method.trySetAccessible()
            method.invoke(annotation) as? String
        }.getOrNull()
        if (!name.isNullOrBlank()) return name
    }
    return null
}

private fun Class<out Annotation>.isComponentAnnotation(seen: MutableSet<Class<out Annotation>>): Boolean {
    if (this == Component::class.java) return true
    if (name.startsWith("kotlin.") || name.startsWith("java.") || !seen.add(this)) return false
    return declaredAnnotations.any { it.annotationClass.java.isComponentAnnotation(seen) }
}
