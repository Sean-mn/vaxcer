package io.vaxcer.data.exposed

import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.InjectionPoint
import io.vaxcer.core.container.VaxelContainer
import io.vaxcer.core.container.VaxelDefinition
import io.vaxcer.data.DatabaseClient

public class ExposedModule : VaxcerModule {
    override val name: String = "data-exposed"

    override fun configure(container: VaxelContainer) {
        if (container.environment["vaxcer.data.datasource.url"] == null) return
        container.register(VaxelDefinition("exposedAdapter", ExposedAdapter::class, fallback = true, source = "vaxcer-data-exposed") { resolver ->
            ExposedAdapter(resolver.resolve(InjectionPoint(DatabaseClient::class))!!)
        })
    }
}
