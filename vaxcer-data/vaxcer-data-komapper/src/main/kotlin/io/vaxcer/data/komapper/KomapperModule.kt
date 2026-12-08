package io.vaxcer.data.komapper

import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.InjectionPoint
import io.vaxcer.core.container.VaxelContainer
import io.vaxcer.core.container.VaxelDefinition
import io.vaxcer.data.DatabaseClient

public class KomapperModule : VaxcerModule {
    override val name: String = "data-komapper"

    override fun configure(container: VaxelContainer) {
        if (container.environment["vaxcer.data.datasource.url"] == null) return
        container.register(VaxelDefinition("komapperAdapter", KomapperAdapter::class, fallback = true, source = "vaxcer-data-komapper") { resolver ->
            KomapperAdapter(resolver.resolve(InjectionPoint(DatabaseClient::class))!!)
        })
    }
}
