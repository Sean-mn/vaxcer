package io.vaxcer.openapi

import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestMapping
import io.vaxcer.web.annotation.RequestParam
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.mvc.ControllerRegistrar
import io.vaxcer.web.routing.Router
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OpenApiDocumentationTest {
    @Schema(description = "A product")
    data class Product(
        @param:Schema(description = "Stock keeping unit", example = "SKU-1") val sku: String,
        @param:Schema(example = "3") val stock: Int,
    )
    data class Problem(val message: String)

    @RequestMapping("/products")
    class ProductController {
        @GetMapping
        @ApiOperation(summary = "List products", description = "Sorted by SKU.", tags = ["catalog"])
        fun list(@RequestParam @Schema(description = "Page size", example = "20") limit: Int): List<Product> = error("unused")

        @PostMapping
        @ApiResponse(status = 409, description = "Duplicate SKU", type = Problem::class)
        @ApiResponse(status = 200, description = "Created or updated")
        @Deprecated("Use PUT")
        fun create(@RequestBody product: Product): Product = error("unused")
    }

    private fun document(info: OpenApiInfo): Map<String, Any?> {
        val router = Router()
        ControllerRegistrar(router, JacksonJsonCodec(defaultJsonMapper())).register(ProductController())
        return OpenApiGenerator(info).generate(router.routes)
    }

    @Suppress("UNCHECKED_CAST")
    private fun Map<String, Any?>.at(vararg keys: String): Any? = keys.fold(this as Any?) { node, key -> (node as Map<String, Any?>)[key] }

    @Test
    fun `adds operation text, parameter examples, and schema descriptions`() {
        val document = document(OpenApiInfo())
        assertEquals("List products", document.at("paths", "/products", "get", "summary"))
        assertEquals("Sorted by SKU.", document.at("paths", "/products", "get", "description"))
        assertEquals(listOf("catalog"), document.at("paths", "/products", "get", "tags"))
        assertEquals(
            mapOf("name" to "limit", "in" to "query", "description" to "Page size", "required" to true,
                "schema" to mapOf("type" to "integer", "format" to "int32"), "example" to 20.toBigInteger()),
            (document.at("paths", "/products", "get", "parameters") as List<*>).single(),
        )
        assertEquals("A product", document.at("components", "schemas", "Product", "description"))
        assertEquals(
            mapOf("type" to "string", "description" to "Stock keeping unit", "examples" to listOf("SKU-1")),
            document.at("components", "schemas", "Product", "properties", "sku"),
        )
        assertEquals(listOf(3.toBigInteger()), document.at("components", "schemas", "Product", "properties", "stock", "examples"))
    }

    @Test
    fun `documents extra responses and deprecation`() {
        val document = document(OpenApiInfo())
        assertEquals(true, document.at("paths", "/products", "post", "deprecated"))
        assertEquals("Created or updated", document.at("paths", "/products", "post", "responses", "200", "description"))
        assertNull(document.at("paths", "/products", "post", "responses", "200", "content"))
        assertEquals(
            mapOf("\$ref" to "#/components/schemas/Problem"),
            document.at("paths", "/products", "post", "responses", "409", "content", "application/json", "schema"),
        )
        assertEquals(listOf("200", "400", "409"), (document.at("paths", "/products", "post", "responses") as Map<*, *>).keys.toList())
    }

    @Test
    fun `declares bearer auth and opens public routes`() {
        val document = document(OpenApiInfo(bearerAuth = true, publicRoutes = setOf("GET /products")))
        assertEquals(listOf(mapOf("bearerAuth" to emptyList<String>())), document["security"])
        assertEquals(
            mapOf("type" to "http", "scheme" to "bearer", "bearerFormat" to "JWT"),
            document.at("components", "securitySchemes", "bearerAuth"),
        )
        assertEquals(emptyList<Any>(), document.at("paths", "/products", "get", "security"))
        assertNull(document.at("paths", "/products", "get", "responses", "401"))
        assertNull(document.at("paths", "/products", "post", "security"))
        assertEquals("Missing or invalid bearer token", document.at("paths", "/products", "post", "responses", "401", "description"))
    }
}
