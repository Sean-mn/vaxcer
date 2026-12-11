package io.vaxcer.web.mvc

import java.lang.reflect.AnnotatedArrayType
import java.lang.reflect.AnnotatedParameterizedType
import java.lang.reflect.AnnotatedType
import java.lang.reflect.AnnotatedWildcardType
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.reflect.KClass
import kotlin.reflect.KType
import kotlin.reflect.full.allSupertypes
import kotlin.reflect.jvm.jvmErasure

internal data class ConstrainedBinding(val method: Method, val index: Int)

private val jakartaAvailable = runCatching {
    Class.forName("jakarta.validation.Constraint", false, ControllerRegistrar::class.java.classLoader)
}.isSuccess

/** Locate an annotated binding before asking Jakarta to inspect the entire controller. */
internal fun firstConstrainedBinding(controller: KClass<*>, method: Method, names: List<String?>): ConstrainedBinding? {
    if (!jakartaAvailable) return null
    fun constrainedBinding(candidate: Method): ConstrainedBinding? {
        val parameters = candidate.parameters
        val index = names.indices.firstOrNull { index ->
            names[index] != null && (parameters[index].annotations.any { it.isConstraint() } || parameters[index].annotatedType.hasConstraint())
        } ?: return null
        return ConstrainedBinding(candidate, index)
    }
    constrainedBinding(method)?.let { return it }
    val supertypes by lazy { controller.allSupertypes.associateBy { it.jvmErasure.java } }
    val visited = mutableSetOf<Class<*>>()
    fun inherited(type: Class<*>): ConstrainedBinding? {
        if (type == Any::class.java || !visited.add(type)) return null
        for (candidate in type.declaredMethods) {
            if (candidate.name != method.name || candidate.parameterCount != method.parameterCount ||
                candidate.isBridge || Modifier.isStatic(candidate.modifiers) || Modifier.isPrivate(candidate.modifiers)
            ) continue
            val binding = constrainedBinding(candidate) ?: continue
            if (candidate.parameterTypes.contentEquals(method.parameterTypes)) return binding
            // JVM bridges erase specialized arguments. Match the inherited declaration in this controller's type context.
            if (candidate.declaringClass.typeParameters.isNotEmpty() &&
                supertypes[type]?.let { method.overrides(candidate, it) } == true
            ) return binding
        }
        return type.interfaces.firstNotNullOfOrNull(::inherited) ?: type.superclass?.let(::inherited)
    }
    return controller.java.interfaces.firstNotNullOfOrNull(::inherited) ?: controller.java.superclass?.let(::inherited)
}

private fun Method.overrides(parentMethod: Method, parentType: KType): Boolean {
    val inherited = parentMethod.genericParameterTypes
    val variables = parentMethod.declaringClass.typeParameters
    return parameterTypes.indices.all { index ->
        val variableIndex = variables.indexOf(inherited[index])
        if (variableIndex < 0) parameterTypes[index] == parentMethod.parameterTypes[index]
        else parentType.arguments[variableIndex].type?.jvmErasure == parameterTypes[index].kotlin
    }
}

private fun Annotation.isConstraint(): Boolean {
    fun Class<*>.isConstraintType() = annotations.any { it.annotationClass.qualifiedName == "jakarta.validation.Constraint" }
    val type = annotationClass.java
    if (type.isConstraintType()) return true
    val repeated = type.declaredMethods.singleOrNull { it.name == "value" }?.returnType?.componentType
    return repeated?.isAnnotation == true && repeated.isConstraintType()
}

private fun AnnotatedType.hasConstraint(): Boolean = annotations.any { it.isConstraint() } || when (this) {
    is AnnotatedParameterizedType -> annotatedActualTypeArguments.any { it.hasConstraint() }
    is AnnotatedArrayType -> annotatedGenericComponentType.hasConstraint()
    is AnnotatedWildcardType -> (annotatedLowerBounds + annotatedUpperBounds).any { it.hasConstraint() }
    else -> false
}
