package io.vaxcer

import io.vaxcer.core.container.VaxelDefinition
import io.vaxcer.core.container.InjectionPoint
import io.vaxcer.web.validation.BodyValidator
import io.vaxcer.web.validation.JakartaBodyValidator
import jakarta.validation.Validator

/**
 * Keeps optional Jakarta Validation references in one object.
 * Load this object only when a validation provider is on the classpath.
 */
internal object ValidationSupport {
    fun isAvailable(): Boolean =
        isPresent("jakarta.validation.Validation") && isPresent("org.hibernate.validator.HibernateValidator")

    /** Uses the application's Validator Vaxel if present, or the default Validator otherwise. */
    fun defaultDefinition(): VaxelDefinition =
        VaxelDefinition("bodyValidator", JakartaBodyValidator::class, fallbackFor = BodyValidator::class, source = "Vaxcer default") { resolver ->
            val custom = resolver.resolve(InjectionPoint(Validator::class, optional = true))
            if (custom != null) JakartaBodyValidator(custom) else JakartaBodyValidator.createDefault()
        }

    private fun isPresent(className: String): Boolean =
        runCatching { Class.forName(className, false, ValidationSupport::class.java.classLoader) }.isSuccess
}
