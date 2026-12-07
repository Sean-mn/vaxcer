package io.vaxcer.security

import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.VaxelContainer
import io.vaxcer.core.container.VaxelDefinition
import io.vaxcer.web.routing.RouteAccess

public class SecurityModule : VaxcerModule {
    override val name: String = "security"

    override fun configure(container: VaxelContainer) {
        val environment = container.environment
        if (environment.property<Boolean>("vaxcer.security.enabled") != true) return
        container.register(VaxelDefinition("jwtRouteAccess", JwtRouteAccess::class, fallbackFor = RouteAccess::class, source = "vaxcer-security") {
            JwtRouteAccess(environment.bind<SecurityProperties>("vaxcer.security"))
        })
    }
}
