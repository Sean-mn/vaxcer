package io.vaxcer.openapi

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonProperty
import io.vaxcer.web.annotation.CookieValue
import io.vaxcer.web.annotation.FormField
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestHeader
import io.vaxcer.web.annotation.RequestMapping
import io.vaxcer.web.annotation.ResponseStatus
import io.vaxcer.web.http.FilePart
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.StandardHttpStatus
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.mvc.ControllerRegistrar
import io.vaxcer.web.routing.Router
import io.vaxcer.web.routing.routes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals

class OpenApiGeneratorTest {
    enum class Status { ACTIVE, CLOSED }
    data class Page<T>(val items: List<T>, val next: String?)
    data class User(
        val id: UUID,
        @param:JsonProperty("display_name") val name: String,
        val status: Status,
        val createdAt: Instant,
        val manager: User? = null,
        val tags: Set<String> = emptySet(),
        @get:JsonIgnore val internal: String = "",
    )
    data class CreateUser(val name: String, val age: Int?)

    @RequestMapping("/users")
    class UserController {
        @GetMapping("/{id}")
        fun get(@PathVariable id: UUID, @RequestHeader("X-Tenant") tenant: String?, @CookieValue session: String): User = error("unused")

        @GetMapping
        fun list(limit: Int = 20, status: List<Status>): Page<User> = error("unused")

        @PostMapping
        @ResponseStatus(status = StandardHttpStatus.CREATED)
        suspend fun create(@RequestBody body: CreateUser): User = error("unused")

        @PostMapping("/{id}/avatar")
        fun avatar(@PathVariable id: UUID, @FormField file: FilePart, @FormField note: String?) = Unit

        @GetMapping("/stream")
        fun stream(): Flow<User> = emptyFlow()
    }

    private val document: Map<String, Any?> = run {
        val router = Router()
        ControllerRegistrar(router, JacksonJsonCodec(defaultJsonMapper())).register(UserController())
        router.routes { get("/lambda/{name}") { HttpResponse.ok("") } }
        OpenApiGenerator(OpenApiInfo(title = "Users", version = "2")).generate(router.routes)
    }

    @Suppress("UNCHECKED_CAST")
    private fun at(vararg keys: String): Any? = keys.fold(document as Any?) { node, key -> (node as Map<String, Any?>)[key] }

    @Test
    fun `describes parameters by location and requirement`() {
        assertEquals(
            listOf(
                mapOf("name" to "id", "in" to "path", "required" to true, "schema" to mapOf("type" to "string", "format" to "uuid")),
                mapOf("name" to "X-Tenant", "in" to "header", "required" to false, "schema" to mapOf("type" to "string")),
                mapOf("name" to "session", "in" to "cookie", "required" to true, "schema" to mapOf("type" to "string")),
            ),
            at("paths", "/users/{id}", "get", "parameters"),
        )
        assertEquals(
            listOf(
                mapOf("name" to "limit", "in" to "query", "required" to false, "schema" to mapOf("type" to "integer", "format" to "int32")),
                mapOf("name" to "status", "in" to "query", "required" to true, "schema" to mapOf("type" to "array", "items" to mapOf("type" to "string", "enum" to listOf("ACTIVE", "CLOSED")))),
            ),
            at("paths", "/users", "get", "parameters"),
        )
    }

    @Test
    fun `builds component schemas with Jackson names, nullability, and generics`() {
        assertEquals(
            mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "id" to mapOf("type" to "string", "format" to "uuid"),
                    "display_name" to mapOf("type" to "string"),
                    "status" to mapOf("type" to "string", "enum" to listOf("ACTIVE", "CLOSED")),
                    "createdAt" to mapOf("type" to "string", "format" to "date-time"),
                    "manager" to mapOf("anyOf" to listOf(mapOf("\$ref" to "#/components/schemas/User"), mapOf("type" to "null"))),
                    "tags" to mapOf("type" to "array", "items" to mapOf("type" to "string"), "uniqueItems" to true),
                ),
                "required" to listOf("id", "display_name", "status", "createdAt"),
            ),
            at("components", "schemas", "User"),
        )
        assertEquals(
            mapOf("type" to "array", "items" to mapOf("\$ref" to "#/components/schemas/User")),
            at("components", "schemas", "PageUser", "properties", "items"),
        )
    }

    @Test
    fun `describes request bodies and responses`() {
        assertEquals(mapOf("\$ref" to "#/components/schemas/CreateUser"), at("paths", "/users", "post", "requestBody", "content", "application/json", "schema"))
        assertEquals(setOf("201", "400"), (at("paths", "/users", "post", "responses") as Map<*, *>).keys)
        assertEquals(
            mapOf("type" to "object", "properties" to mapOf("file" to mapOf("type" to "string", "format" to "binary"), "note" to mapOf("type" to "string")), "required" to listOf("file")),
            at("paths", "/users/{id}/avatar", "post", "requestBody", "content", "multipart/form-data", "schema"),
        )
        assertEquals(mapOf("description" to "OK"), at("paths", "/users/{id}/avatar", "post", "responses", "200"))
        assertEquals("array", at("paths", "/users/stream", "get", "responses", "200", "content", "application/json", "schema", "type"))
    }

    @Test
    fun `includes lambda routes with their path variables`() {
        assertEquals(
            listOf(mapOf("name" to "name", "in" to "path", "required" to true, "schema" to mapOf("type" to "string"))),
            at("paths", "/lambda/{name}", "get", "parameters"),
        )
        assertEquals("3.1.0", document["openapi"])
        assertEquals(mapOf("title" to "Users", "version" to "2"), document["info"])
    }
}
