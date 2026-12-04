package io.vaxcer.core.container

import io.vaxcer.core.Bean
import io.vaxcer.core.ConditionalOnProperty
import io.vaxcer.core.ConfigurationProperties
import io.vaxcer.core.Profile
import io.vaxcer.core.Value
import io.vaxcer.core.env.Environment
import io.vaxcer.core.Configuration
import io.vaxcer.core.Primary
import io.vaxcer.core.Qualifier
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.KType
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.hasAnnotation
import kotlin.reflect.full.memberFunctions
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.jvm.isAccessible

/** 리플렉션으로 [BeanDefinition] 을 만든다. 시작 시점에만 쓰인다. */
internal class ReflectiveBeans(private val environment: Environment) {

    fun definitionsFor(type: KClass<*>): List<BeanDefinition> {
        if (!conditionsMatch(type.annotations)) return emptyList()
        val main = forClass(type)
        if (!type.hasAnnotation<Configuration>()) return listOf(main)
        val beanMethods = type.memberFunctions
            .filter { it.hasAnnotation<Bean>() && conditionsMatch(it.annotations) }
            .map { forBeanMethod(main, it) }
        return listOf(main) + beanMethods
    }

    private fun conditionsMatch(annotations: List<Annotation>): Boolean {
        for (annotation in annotations) {
            when (annotation) {
                is Profile -> if (!BeanSupport.profileMatches(environment, annotation.value)) return false
                is ConditionalOnProperty ->
                    if (!BeanSupport.propertyMatches(environment, annotation.name, annotation.havingValue, annotation.matchIfMissing)) return false
            }
        }
        return true
    }

    private fun forClass(type: KClass<*>): BeanDefinition {
        if (type.isAbstract || type.java.isInterface) throw BeanCreationException("추상 클래스나 인터페이스는 빈이 될 수 없습니다: ${type.qualifiedName}")
        val name = type.componentName() ?: defaultName(type)
        val source = type.qualifiedName ?: type.toString()

        type.findAnnotation<ConfigurationProperties>()?.let { annotation ->
            return BeanDefinition(name, type, primary = type.hasAnnotation<Primary>(), source = source) {
                BeanSupport.properties(environment, annotation.prefix, type, name)
            }
        }

        type.objectInstance?.let { instance ->
            return BeanDefinition(name, type, primary = type.hasAnnotation<Primary>(), source = source) { instance }
        }

        val constructor = type.primaryConstructor
            ?: type.constructors.singleOrNull()
            ?: throw BeanCreationException("$source: 생성자가 여러 개입니다. 주 생성자(primary constructor)를 하나 두세요")
        constructor.isAccessible = true
        val parameters = constructor.parameters.map { it to injectionPointFor(it, "$source 의 생성자 파라미터") }

        return BeanDefinition(name, type, primary = type.hasAnnotation<Primary>(), source = source) { resolver ->
            constructor.callBy(resolveArguments(resolver, parameters))
        }
    }

    private fun forBeanMethod(configuration: BeanDefinition, function: KFunction<*>): BeanDefinition {
        val source = "${configuration.source}.${function.name}()"
        if (function.isSuspend) throw BeanCreationException("$source: @Bean 메서드는 suspend 일 수 없습니다")
        if (function.returnType.isMarkedNullable) throw BeanCreationException("$source: @Bean 메서드는 nullable 타입을 반환할 수 없습니다")
        val returnType = function.returnType.classifier as? KClass<*>
            ?: throw BeanCreationException("$source: 반환 타입을 알 수 없습니다")
        val name = function.findAnnotation<Bean>()!!.name.ifBlank { function.name }
        function.isAccessible = true

        val instanceParameter = function.parameters.first { it.kind == KParameter.Kind.INSTANCE }
        val parameters = function.parameters.filter { it.kind == KParameter.Kind.VALUE }
            .map { it to injectionPointFor(it, "$source 의 파라미터") }

        return BeanDefinition(name, returnType, primary = function.hasAnnotation<Primary>(), source = source) { resolver ->
            val config = resolver.resolve(InjectionPoint(configuration.type, qualifier = configuration.name))!!
            val arguments = resolveArguments(resolver, parameters) + (instanceParameter to config)
            function.callBy(arguments) ?: throw BeanCreationException("$source 가 null 을 반환했습니다")
        }
    }

    private fun resolveArguments(
        resolver: BeanResolver,
        parameters: List<Pair<KParameter, InjectionPoint<*>>>,
    ): Map<KParameter, Any?> {
        val arguments = HashMap<KParameter, Any?>()
        for ((parameter, point) in parameters) {
            val value = if (point is ValuePoint) resolveValue(parameter, point) else resolver.resolve(point)
            when {
                value != null -> arguments[parameter] = value
                parameter.isOptional -> Unit // 기본값 사용
                else -> arguments[parameter] = null // nullable
            }
        }
        return arguments
    }

    private fun injectionPointFor(parameter: KParameter, owner: String): InjectionPoint<*> {
        val description = "$owner '${parameter.name}: ${parameter.type}'"
        parameter.findAnnotation<Value>()?.let { return ValuePoint(it.expression, description) }
        val qualifier = parameter.findAnnotation<Qualifier>()?.value
        val type = parameter.type
        val classifier = type.classifier as? KClass<*>
            ?: throw BeanCreationException("$description: 타입 변수는 주입할 수 없습니다")

        if (classifier in COLLECTION_TYPES) {
            val element = elementClass(type)
                ?: throw BeanCreationException("$description: 컬렉션의 원소 타입을 알 수 없습니다")
            return InjectionPoint(element, qualifier, multiple = true, description = description)
        }
        return InjectionPoint(
            type = classifier,
            qualifier = qualifier,
            optional = type.isMarkedNullable || parameter.isOptional,
            preferredName = parameter.name,
            description = description,
        )
    }

    /** `@Value` 파라미터. 빈이 아니라 설정에서 값을 찾는다. */
    private class ValuePoint(val expression: String, description: String) :
        InjectionPoint<Any>(Any::class, description = description)

    private fun resolveValue(parameter: KParameter, point: ValuePoint): Any? =
        BeanSupport.value(environment, point.expression, parameter.type, optional = parameter.isOptional, description = point.description)

    private fun elementClass(type: KType): KClass<*>? = BeanSupport.elementClass(type)

    private fun defaultName(type: KClass<*>): String {
        val simple = type.simpleName ?: return type.java.name
        return simple.replaceFirstChar { it.lowercase() }
    }

    private companion object {
        val COLLECTION_TYPES: Set<KClass<*>> = setOf(List::class, Collection::class, Iterable::class)
    }
}
