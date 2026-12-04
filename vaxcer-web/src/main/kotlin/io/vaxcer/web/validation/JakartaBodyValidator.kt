package io.vaxcer.web.validation

import jakarta.validation.MessageInterpolator
import jakarta.validation.Validation
import jakarta.validation.Validator

/**
 * Jakarta Bean Validation 기반 [BodyValidator].
 * 이 클래스는 jakarta.validation 이 클래스패스에 있을 때만 로드해야 한다.
 */
public class JakartaBodyValidator(private val validator: Validator) : BodyValidator {

    override fun validate(value: Any): List<FieldError> =
        validator.validate(value)
            .map { FieldError(it.propertyPath.toString(), it.message) }
            .sortedWith(compareBy({ it.field }, { it.message }))

    public companion object {
        /**
         * 기본 Validator 를 만든다. Expression Language 구현이 없으면 hibernate-validator 의
         * ParameterMessageInterpolator 를 써서 EL 의존성 없이도 동작하게 한다.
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
