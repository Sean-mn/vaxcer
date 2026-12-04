package io.vaxcer.core.container

import io.github.classgraph.ClassGraph
import io.vaxcer.core.Component
import kotlin.reflect.KClass

/** 패키지 아래에서 @Component(메타 어노테이션 포함)가 붙은 구체 클래스를 찾는다. */
internal object ComponentScanner {
    fun scan(vararg packages: String): List<KClass<*>> =
        scan(packages) { result, loader ->
            result.getClassesWithAnnotation(Component::class.java)
                .filter { !it.isInterfaceOrAnnotation && !it.isAbstract && !it.isAnonymousClass && !it.isLocalClass }
                .filter { !it.isNestedClass || it.isStatic }
                .map { Class.forName(it.name, false, loader).kotlin }
        }

    fun interfacesAnnotatedWith(annotation: KClass<out Annotation>, packages: Array<out String>): List<KClass<*>> =
        scan(packages) { result, loader ->
            result.getClassesWithAnnotation(annotation.java)
                .filter { it.isInterface && !it.isAnnotation }
                .map { Class.forName(it.name, false, loader).kotlin }
        }

    private fun scan(
        packages: Array<out String>,
        select: (io.github.classgraph.ScanResult, ClassLoader) -> List<KClass<*>>,
    ): List<KClass<*>> {
        require(packages.isNotEmpty()) { "스캔할 패키지가 없습니다" }
        val loader = Thread.currentThread().contextClassLoader ?: ComponentScanner::class.java.classLoader
        // ClassGraph 6 은 스캔 소스를 명시해야 한다. 클래스를 로드할 클래스로더(와 그 부모들)를 스캔한다.
        ClassGraph()
            .enableClassLoaders(loader)
            .enableClassInfo()
            .enableAnnotationInfo()
            .acceptPackages(*packages)
            .scan()
            .use { result -> return select(result, loader).sortedBy { it.java.name } }
    }
}
