package io.vaxcer.core.container

import io.vaxcer.core.env.Environment
import java.util.ServiceLoader
import kotlin.reflect.KClass
import kotlin.reflect.KType

/**
 * `vaxcer-ksp` 가 컴파일 시점에 만드는 Vaxel 정의 목록. 직접 구현하지 않는다.
 * 스캔 패키지에 생성된 정의가 있으면 클래스패스 스캔과 리플렉션 생성을 건너뛴다.
 */
public interface GeneratedVaxelRegistry {
    public val components: List<GeneratedComponent>

    /** 어노테이션이 붙은 인터페이스(`@HttpClient` 등)의 바이너리 이름. 생성 모드에서 클래스패스 스캔 대신 쓴다. */
    public val interfaces: List<String> get() = emptyList()
}

public class GeneratedComponent(
    public val packageName: String,
    public val className: String,
    public val definitions: (GeneratedVaxelContext) -> List<VaxelDefinition>,
)

/** 생성 코드가 쓰는 도우미. 리플렉션 경로와 같은 규칙([VaxelSupport])을 쓴다. 직접 쓰지 않는다. */
public class GeneratedVaxelContext internal constructor(public val environment: Environment) {
    public fun profile(vararg profiles: String): Boolean = VaxelSupport.profileMatches(environment, profiles)

    public fun property(name: String, havingValue: String, matchIfMissing: Boolean): Boolean =
        VaxelSupport.propertyMatches(environment, name, havingValue, matchIfMissing)

    public fun <T : Any> vaxel(resolver: VaxelResolver, type: KClass<T>, qualifier: String?, preferredName: String?, description: String): T =
        resolver.resolve(InjectionPoint(type, qualifier, preferredName = preferredName, description = description))!!

    public fun <T : Any> vaxelOrNull(resolver: VaxelResolver, type: KClass<T>, qualifier: String?, preferredName: String?, description: String): T? =
        resolver.resolve(InjectionPoint(type, qualifier, optional = true, preferredName = preferredName, description = description))

    public fun <T : Any> vaxels(resolver: VaxelResolver, type: KClass<T>, qualifier: String?, description: String): List<T> {
        @Suppress("UNCHECKED_CAST")
        return resolver.resolve(InjectionPoint(type, qualifier, multiple = true, description = description)) as List<T>
    }

    public fun value(expression: String, type: KType, description: String): Any? =
        VaxelSupport.value(environment, expression, type, optional = false, description = description)

    public fun <T : Any> properties(prefix: String, type: KClass<T>, name: String): T =
        VaxelSupport.properties(environment, prefix, type, name)

    /** 생성 코드로 만들 수 없는 클래스(private 생성자, 기본값 파라미터 등)는 리플렉션으로 만든다. */
    public fun reflective(type: KClass<*>): List<VaxelDefinition> = ReflectiveVaxels(environment).definitionsFor(type)

    public fun reflective(binaryName: String): List<VaxelDefinition> =
        reflective(Class.forName(binaryName, false, Thread.currentThread().contextClassLoader ?: javaClass.classLoader).kotlin)
}

internal object GeneratedRegistries {
    fun load(): List<GeneratedVaxelRegistry> {
        val loader = Thread.currentThread().contextClassLoader ?: GeneratedVaxelRegistry::class.java.classLoader
        return ServiceLoader.load(GeneratedVaxelRegistry::class.java, loader).toList()
    }

    fun inPackages(component: GeneratedComponent, packages: Array<out String>): Boolean = inPackages(component.packageName, packages)

    fun inPackages(packageName: String, packages: Array<out String>): Boolean =
        packages.any { packageName == it || packageName.startsWith("$it.") }

    /** GraalVM native image 안에서 실행 중인지. 클래스패스 스캔을 할 수 없다. */
    val inNativeImage: Boolean get() = System.getProperty("org.graalvm.nativeimage.imagecode") != null
}
