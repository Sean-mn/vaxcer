package io.vaxcer.web.validation

import jakarta.validation.MessageInterpolator
import jakarta.validation.Validation
import jakarta.validation.Validator
import jakarta.validation.ValidatorFactory
import java.util.concurrent.atomic.AtomicReference

/** Validates request bodies with Jakarta Validation. An injected [validator] remains owned by the caller. */
public class JakartaBodyValidator private constructor(
    private val validator: Validator,
    private val ownedValidator: AutoCloseable?,
) : BodyValidator, AutoCloseable {
    public constructor(validator: Validator) : this(validator, null)

    internal fun uses(validator: Validator): Boolean = this.validator === validator

    override fun validate(value: Any): List<FieldError> =
        validator.validate(value)
            .map { FieldError(it.propertyPath.toString(), it.message) }
            .sortedWith(compareBy({ it.field }, { it.message }))

    override fun close() {
        ownedValidator?.close()
    }

    public companion object {
        /** Creates a body validator that owns its factory. Close it after use. */
        public fun createDefault(): JakartaBodyValidator {
            val managed = newManagedValidator()
            return JakartaBodyValidator(managed, managed)
        }

        /** Creates a container-managed validator. Its [AutoCloseable.close] releases the underlying factory. */
        public fun createDefaultValidator(): Validator = newManagedValidator()

        private fun newManagedValidator(): ManagedValidator {
            val configuration = Validation.byDefaultProvider().configure()
            if (!isPresent("jakarta.el.ExpressionFactory")) {
                parameterInterpolator()?.let { configuration.messageInterpolator(it) }
            }
            val factory = configuration.buildValidatorFactory()
            return try {
                ManagedValidator(factory.validator, factory)
            } catch (failure: Throwable) {
                try {
                    factory.close()
                } catch (closeFailure: Throwable) {
                    failure.addSuppressed(closeFailure)
                }
                throw failure
            }
        }

        private fun parameterInterpolator(): MessageInterpolator? = runCatching {
            Class.forName("org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator")
                .getDeclaredConstructor().newInstance() as MessageInterpolator
        }.getOrNull()

        private fun isPresent(className: String): Boolean =
            runCatching { Class.forName(className, false, JakartaBodyValidator::class.java.classLoader) }.isSuccess
    }

    internal class ManagedValidator(validator: Validator, factory: ValidatorFactory) : Validator by validator, AutoCloseable {
        private val ownedFactory = AtomicReference<ValidatorFactory?>(factory)

        override fun close() {
            ownedFactory.getAndSet(null)?.close()
        }
    }
}
