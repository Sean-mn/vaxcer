package io.vaxcer

import io.vaxcer.core.container.VaxelDefinition
import io.vaxcer.core.container.InjectionPoint
import io.vaxcer.web.validation.BodyValidator
import io.vaxcer.web.validation.JakartaBodyValidator
import jakarta.validation.Validator

/**
 * Jakarta Validation은 선택 기능이다. jakarta.validation 클래스는 이 객체 안에서만 참조하고,
 * 이 객체는 구현체가 클래스패스에 있을 때만 쓴다.
 */
internal object ValidationSupport {
    fun isAvailable(): Boolean =
        isPresent("jakarta.validation.Validation") && isPresent("org.hibernate.validator.HibernateValidator")

    /** 사용자가 jakarta Validator Vaxel을 만들었으면 그것을, 아니면 기본 Validator 를 쓴다. */
    fun defaultDefinition(): VaxelDefinition =
        VaxelDefinition("bodyValidator", JakartaBodyValidator::class, fallbackFor = BodyValidator::class, source = "vaxcer 기본값") { resolver ->
            val custom = resolver.resolve(InjectionPoint(Validator::class, optional = true))
            if (custom != null) JakartaBodyValidator(custom) else JakartaBodyValidator.createDefault()
        }

    private fun isPresent(className: String): Boolean =
        runCatching { Class.forName(className, false, ValidationSupport::class.java.classLoader) }.isSuccess
}
