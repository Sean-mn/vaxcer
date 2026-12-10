package io.vaxcer.openapi

import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.InjectionPoint
import io.vaxcer.core.container.VaxelContainer
import io.vaxcer.core.container.VaxelDefinition
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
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
    /**
     * Declares a JWT bearer scheme and requires it on operations. Routes with a PUBLIC policy under `vaxcer.security.routes`
     * are marked as open. Leave unset to follow `vaxcer.security.enabled`.
     */
    val bearerAuth: Boolean? = null,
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
        val properties = environment.bind<OpenApiProperties>("vaxcer.openapi")
        val securityEnabled = environment.property<Boolean>("vaxcer.security.enabled") == true
        val bearerAuth = properties.bearerAuth ?: securityEnabled
        // Read the route policies without a dependency on vaxcer-security.
        val publicRoutes = if (bearerAuth && securityEnabled) {
            environment.bind<SecurityRoutes>("vaxcer.security").routes
                .filter { it.access.equals("public", ignoreCase = true) }
                .mapTo(HashSet()) { "${it.method.name} ${it.path}" }
        } else {
            emptySet()
        }
        val info = OpenApiInfo(properties.title, properties.version, properties.description, properties.servers, bearerAuth, publicRoutes)
        container.register(VaxelDefinition("openApiEndpoint", OpenApiEndpoint::class, source = "vaxcer-openapi") { resolver ->
            OpenApiEndpoint(properties, info, resolver.resolve(InjectionPoint(JsonCodec::class))!!)
        })
    }
}

/** The part of `vaxcer.security` that the document needs. */
internal data class SecurityRoutes(val routes: List<SecurityRoute> = emptyList())

internal data class SecurityRoute(val method: HttpMethod, val path: String, val access: String)

/** Generates the document on the first request, after every route is registered. */
internal class OpenApiEndpoint(
    private val properties: OpenApiProperties,
    private val info: OpenApiInfo,
    private val codec: JsonCodec,
) : RouteContributor {
    override fun register(routes: RoutesBuilder) {
        val document by lazy {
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
