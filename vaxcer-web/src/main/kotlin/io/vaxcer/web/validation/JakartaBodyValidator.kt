package io.vaxcer.web.validation

import jakarta.validation.MessageInterpolator
import jakarta.validation.Validation
import jakarta.validation.Validator

/**
 * [BodyValidator] backed by Jakarta Validation.
 * Load this class only when jakarta.validation is on the classpath.
 */
public class JakartaBodyValidator(private val validator: Validator) : BodyValidator {

    override fun validate(value: Any): List<FieldError> =
        validator.validate(value)
            .map { FieldError(it.propertyPath.toString(), it.message) }
            .sortedWith(compareBy({ it.field }, { it.message }))

    public companion object {
        /**
         * Creates the default Validator. If no Expression Language implementation is available, Hibernate Validator's
         * ParameterMessageInterpolator provides message interpolation without an EL dependency.
         */
        public fun createDefault(): JakartaBodyValidator {
            val configuration = Validation.byDefaultProvider().configure()
            if (!isPresent("jakarta.el.ExpressionFactory")) {
                parameterInterpolator()?.let { configuration.messageInterpolator(it) }
            }
            return JakartaBodyValidator(configuration.buildValidatorFactory().validator)
        }

        private fun parameterInterpolator(): MessageInterpolator? = runCatching {
            Class.forName("org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator")
                .getDeclaredConstructor().newInstance() as MessageInterpolator
        }.getOrNull()

        private fun isPresent(className: String): Boolean =
            runCatching { Class.forName(className, false, JakartaBodyValidator::class.java.classLoader) }.isSuccess
    }
}
