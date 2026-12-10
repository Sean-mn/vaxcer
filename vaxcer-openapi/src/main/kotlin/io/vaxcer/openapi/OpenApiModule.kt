package io.vaxcer.openapi

import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.InjectionPoint
import io.vaxcer.core.container.VaxelContainer
import io.vaxcer.core.container.VaxelDefinition
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.json.JsonCodec
import io.vaxcer.web.routing.RouteContributor
import io.vaxcer.web.routing.RoutesBuilder

/**
 * Settings under `vaxcer.openapi.*`.
 * ```toml
 * [vaxcer.openapi]
 * enabled = true
 * title = "Orders API"
 * version = "1.3.0"
 * ui = true
 * ```
 */
public data class OpenApiProperties(
    val enabled: Boolean = false,
    val path: String = "/openapi.json",
    val title: String = "API",
    val version: String = "1.0.0",
    val description: String? = null,
    val servers: List<String> = emptyList(),
    /** Serves Swagger UI at [uiPath]. The page loads Swagger UI from the jsDelivr CDN. */
    val ui: Boolean = false,
    val uiPath: String = "/swagger-ui",
) {
    init {
        for (value in listOf(path, uiPath)) {
            require(value.startsWith("/") && value.none { it in "{}?#\"'<>\\ " }) { "vaxcer.openapi paths must be fixed paths starting with /: $value" }
        }
    }
}

/** Serves the generated document when `vaxcer.openapi.enabled` is true. */
public class OpenApiModule : VaxcerModule {
    override val name: String = "openapi"

    override fun configure(container: VaxelContainer) {
        val environment = container.environment
        if (environment.property<Boolean>("vaxcer.openapi.enabled") != true) return
        container.register(VaxelDefinition("openApiEndpoint", OpenApiEndpoint::class, source = "vaxcer-openapi") { resolver ->
            OpenApiEndpoint(environment.bind<OpenApiProperties>("vaxcer.openapi"), resolver.resolve(InjectionPoint(JsonCodec::class))!!)
        })
    }
}

/** Generates the document on the first request, after every route is registered. */
internal class OpenApiEndpoint(private val properties: OpenApiProperties, private val codec: JsonCodec) : RouteContributor {
    override fun register(routes: RoutesBuilder) {
        val document by lazy {
            val info = OpenApiInfo(properties.title, properties.version, properties.description, properties.servers)
            val excluded = if (properties.ui) setOf(properties.path, properties.uiPath) else setOf(properties.path)
            codec.write(OpenApiGenerator(info).generate(routes.registeredRoutes, excluded))
        }
        routes.get(properties.path) {
            HttpResponse(headers = HttpHeaders.of(HttpHeaders.CONTENT_TYPE to JsonCodec.CONTENT_TYPE), body = document)
        }
        if (properties.ui) {
            val page = swaggerUi(properties.title, properties.path).toByteArray(Charsets.UTF_8)
            routes.get(properties.uiPath) {
                HttpResponse(headers = HttpHeaders.of(HttpHeaders.CONTENT_TYPE to "text/html; charset=UTF-8"), body = page)
            }
        }
    }

    private fun swaggerUi(title: String, documentPath: String): String {
        val escaped = title.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <title>$escaped</title>
              <link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/swagger-ui-dist@5/swagger-ui.css">
            </head>
            <body>
              <div id="swagger-ui"></div>
              <script src="https://cdn.jsdelivr.net/npm/swagger-ui-dist@5/swagger-ui-bundle.js"></script>
              <script>SwaggerUIBundle({ url: "$documentPath", dom_id: "#swagger-ui" });</script>
            </body>
            </html>
        """.trimIndent()
    }
}
