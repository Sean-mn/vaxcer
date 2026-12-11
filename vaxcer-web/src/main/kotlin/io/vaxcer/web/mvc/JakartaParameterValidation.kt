package io.vaxcer.web.mvc

import io.vaxcer.web.validation.FieldError
import io.vaxcer.web.validation.ValidationException
import jakarta.validation.ElementKind
import jakarta.validation.Path
import jakarta.validation.Validator
import java.lang.reflect.Method

/** Enables Jakarta constraints on converted path and query parameters of subsequently registered controllers. */
public fun ControllerRegistrar.validateParametersWith(validator: Validator) {
    parameterValidation = JakartaParameterValidation(validator)
}

internal class JakartaParameterValidation(private val validator: Validator) {
    fun bind(controller: Any, method: Method, names: List<String?>): ((Array<Any?>) -> Unit)? {
        val descriptor = validator.getConstraintsForClass(controller.javaClass)
            .getConstraintsForMethod(method.name, *method.parameterTypes)
            ?: return null
        val constrained = descriptor.parameterDescriptors.filter { it.hasConstraints() || it.constrainedContainerElementTypes.isNotEmpty() }
        if (constrained.none { names.getOrNull(it.index) != null }) return null
        check(!descriptor.crossParameterDescriptor.hasConstraints()) {
            "${method.name}: cross-parameter constraints are unsupported on HTTP handlers"
        }
        // The provider validates every parameter. Never pass a fabricated value to an unrelated constraint.
        val cascaded = descriptor.parameterDescriptors.filter { it.isCascaded }.map { it.index }
        check(constrained.all { names.getOrNull(it.index) != null }) {
            "${method.name}: place direct parameter constraints on @PathVariable or @RequestParam"
        }
        val executable = validator.forExecutables()
        return { arguments ->
            // A suspend JVM method has one extra slot for its continuation. Kotlin resolves defaults at invocation.
            val values = arguments.copyOf(method.parameterCount)
            for (i in arguments.indices) if (arguments[i] === ArgumentBinder.Missing) values[i] = null
            // The body binder already applied the application's BodyValidator (per record for a stream).
            for (i in cascaded) if (names.getOrNull(i) == null) values[i] = null
            val errors = executable.validateParameters(controller, method, values).mapNotNull { violation ->
                val node = violation.propertyPath.firstOrNull { it.kind == ElementKind.PARAMETER }
                val index = node?.`as`(Path.ParameterNode::class.java)?.parameterIndex ?: return@mapNotNull null
                val name = names.getOrNull(index) ?: return@mapNotNull null
                FieldError(name, violation.message)
            }.sortedWith(compareBy({ it.field }, { it.message }))
            if (errors.isNotEmpty()) throw ValidationException(errors)
        }
    }
}
