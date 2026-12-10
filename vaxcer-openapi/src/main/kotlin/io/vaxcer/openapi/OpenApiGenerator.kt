package io.vaxcer.openapi

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonProperty
import io.vaxcer.core.convert.StringConverters
import io.vaxcer.web.annotation.CookieValue
import io.vaxcer.web.annotation.FormField
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestHeader
import io.vaxcer.web.annotation.RequestParam
import io.vaxcer.web.annotation.ResponseStatus
import io.vaxcer.web.http.FilePart
import io.vaxcer.web.http.HttpHeader
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.ResponseEntity
import io.vaxcer.web.http.ServerSentEvent
import io.vaxcer.web.http.StandardHttpStatus
import io.vaxcer.web.mvc.HandlerInfo
import io.vaxcer.web.routing.Route
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.util.UUID
import kotlin.reflect.KClass
import kotlin.reflect.KParameter
import kotlin.reflect.KType
import kotlin.reflect.KTypeParameter
import kotlin.reflect.KVisibility
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.findAnnotations
import kotlin.reflect.full.isSubclassOf
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.full.starProjectedType
import kotlin.reflect.jvm.javaField

/**
 * Document metadata for [OpenApiGenerator].
 *
 * With [bearerAuth], the document declares a `bearerAuth` HTTP bearer scheme and requires it on every operation,
 * except routes in [publicRoutes]. Write each public route as `GET /path`, with the registered path pattern.
 */
public data class OpenApiInfo(
    val title: String = "API",
    val version: String = "1.0.0",
    val description: String? = null,
    val servers: List<String> = emptyList(),
    val bearerAuth: Boolean = false,
    val publicRoutes: Set<String> = emptySet(),
)

/**
 * Builds an OpenAPI 3.1 document from registered routes.
 *
 * - Controller routes contribute parameters, request bodies, and response schemas from their Kotlin signatures.
 * - Lambda routes contribute their method, path, and path variables only.
 * - Classes become schemas under `components/schemas`, with properties named as Jackson serializes them.
 * - [ApiOperation], [ApiResponse], and [Schema] add descriptions, extra responses, and examples. `@Deprecated` marks an operation deprecated.
 */
public class OpenApiGenerator(private val info: OpenApiInfo = OpenApiInfo()) {
    private val schemas = sortedMapOf<String, Map<String, Any?>>()
    private val componentNames = HashMap<String, String>()

    /** Returns the document as maps and lists, ready for JSON serialization. [exclude] lists paths to leave out. */
    public fun generate(routes: List<Route>, exclude: Set<String> = emptySet()): Map<String, Any?> {
        schemas.clear()
        componentNames.clear()
        val paths = sortedMapOf<String, MutableMap<String, Any?>>()
        for (route in routes) {
            val path = route.pattern.raw
            if (path in exclude) continue
            paths.getOrPut(path) { linkedMapOf() }[route.method.name.lowercase()] = operation(route)
        }
        return buildMap {
            put("openapi", "3.1.0")
            put("info", buildMap {
                put("title", info.title)
                put("version", info.version)
                info.description?.let { put("description", it) }
            })
            if (info.servers.isNotEmpty()) put("servers", info.servers.map { mapOf("url" to it) })
            put("paths", paths)
            if (info.bearerAuth) put("security", listOf(mapOf(BEARER_SCHEME to emptyList<String>())))
            val components = buildMap {
                if (schemas.isNotEmpty()) put("schemas", schemas)
                if (info.bearerAuth) put("securitySchemes", mapOf(BEARER_SCHEME to mapOf("type" to "http", "scheme" to "bearer", "bearerFormat" to "JWT")))
            }
            if (components.isNotEmpty()) put("components", components)
        }
    }

    private fun operation(route: Route): Map<String, Any?> {
        val handler = route.handler.handlerInfo
        val operation = linkedMapOf<String, Any?>()
        val parameters = mutableListOf<Map<String, Any?>>()
        val bound = HashSet<String>()
        var hasInput = false

        if (handler != null) {
            val documented = handler.function.findAnnotation<ApiOperation>()
            documented?.summary?.takeIf { it.isNotEmpty() }?.let { operation["summary"] = it }
            documented?.description?.takeIf { it.isNotEmpty() }?.let { operation["description"] = it }
            operation["operationId"] = "${handler.controllerType.simpleName}.${handler.function.name}"
            operation["tags"] = documented?.tags?.takeIf { it.isNotEmpty() }?.toList() ?: listOf(handler.controllerType.simpleName)
            if (handler.function.annotations.any { it is Deprecated || it is java.lang.Deprecated }) operation["deprecated"] = true
            val form = linkedMapOf<String, Any?>()
            val formRequired = mutableListOf<String>()
            var multipart = false
            for (parameter in handler.function.parameters) {
                if (parameter.kind != KParameter.Kind.VALUE) continue
                val name = parameter.name ?: continue
                val required = !parameter.type.isMarkedNullable && !parameter.isOptional
                val classifier = parameter.type.classifier as? KClass<*>
                val doc = parameter.findAnnotation<Schema>()
                parameter.findAnnotation<PathVariable>()?.let {
                    val variable = it.name.ifBlank { name }
                    bound += variable
                    parameters += parameter(variable, "path", true, schema(parameter.type), doc)
                    return@let
                } ?: parameter.findAnnotation<RequestParam>()?.let {
                    parameters += parameter(it.name.ifBlank { name }, "query", required, schema(parameter.type), doc)
                } ?: parameter.findAnnotation<RequestHeader>()?.let {
                    val header = if (it.header == HttpHeader.PARAMETER_NAME) it.name.ifBlank { headerName(name) } else it.header.fieldName
                    parameters += parameter(header, "header", required, schema(parameter.type), doc)
                } ?: parameter.findAnnotation<CookieValue>()?.let {
                    parameters += parameter(it.name.ifBlank { name }, "cookie", required, schema(parameter.type), doc)
                } ?: parameter.findAnnotation<FormField>()?.let {
                    val field = it.name.ifBlank { name }
                    form[field] = documentSchema(schema(parameter.type), doc)
                    if (required) formRequired += field
                    if (classifier == FilePart::class || parameter.type.arguments.firstOrNull()?.type?.classifier == FilePart::class) multipart = true
                } ?: parameter.findAnnotation<RequestBody>()?.let {
                    operation["requestBody"] = mapOf("required" to required, "content" to requestContent(parameter.type))
                } ?: run {
                    if (classifier != null && isSimpleOrCollection(parameter.type)) {
                        parameters += parameter(name, "query", required, schema(parameter.type), doc)
                    }
                }
                hasInput = true
            }
            if (form.isNotEmpty()) {
                val type = if (multipart) "multipart/form-data" else "application/x-www-form-urlencoded"
                val schema = buildMap {
                    put("type", "object")
                    put("properties", form)
                    if (formRequired.isNotEmpty()) put("required", formRequired)
                }
                operation["requestBody"] = mapOf("required" to formRequired.isNotEmpty(), "content" to mapOf(type to mapOf("schema" to schema)))
            }
        }
        for (variable in route.pattern.variableNames) {
            if (variable !in bound) parameters.add(0, parameter(variable, "path", true, mapOf("type" to "string")))
        }
        if (parameters.isNotEmpty()) operation["parameters"] = parameters
        val secured = info.bearerAuth && "${route.method.name} ${route.pattern.raw}" !in info.publicRoutes
        if (info.bearerAuth && !secured) operation["security"] = emptyList<Any>()
        operation["responses"] = responses(handler, hasInput, secured)
        return operation
    }

    private fun parameter(name: String, location: String, required: Boolean, schema: Map<String, Any?>, doc: Schema? = null) = buildMap {
        put("name", name)
        put("in", location)
        doc?.description?.takeIf { it.isNotEmpty() }?.let { put("description", it) }
        put("required", required)
        put("schema", schema)
        doc?.example?.takeIf { it.isNotEmpty() }?.let { put("example", example(it, schema)) }
    }

    /** Adds the description and example of [doc] to [schema]. */
    private fun documentSchema(schema: Map<String, Any?>, doc: Schema?): Map<String, Any?> {
        if (doc == null || doc.description.isEmpty() && doc.example.isEmpty()) return schema
        return buildMap {
            putAll(schema)
            doc.description.takeIf { it.isNotEmpty() }?.let { put("description", it) }
            doc.example.takeIf { it.isNotEmpty() }?.let { put("examples", listOf(example(it, schema))) }
        }
    }

    private fun example(value: String, schema: Map<String, Any?>): Any {
        val type = (schema["type"] as? List<*>)?.firstOrNull() ?: schema["type"]
        return when (type) {
            "integer" -> value.toBigIntegerOrNull()
            "number" -> value.toBigDecimalOrNull()
            "boolean" -> value.toBooleanStrictOrNull()
            else -> null
        } ?: value
    }

    private fun requestContent(type: KType): Map<String, Any?> {
        val classifier = type.classifier as? KClass<*>
        return when {
            classifier == String::class -> mapOf("text/plain" to mapOf("schema" to mapOf("type" to "string")))
            classifier == ByteArray::class || classifier?.qualifiedName == "io.vaxcer.web.http.RequestBodyStream" ->
                mapOf("application/octet-stream" to mapOf("schema" to BINARY))
            classifier == Flow::class -> {
                val element = type.arguments.firstOrNull()?.type
                when (element?.classifier) {
                    ByteArray::class -> mapOf("application/octet-stream" to mapOf("schema" to BINARY))
                    String::class -> mapOf("text/plain" to mapOf("schema" to mapOf("type" to "string")))
                    else -> mapOf("application/x-ndjson" to mapOf("schema" to (element?.let(::schema) ?: emptyMap())))
                }
            }
            else -> mapOf("application/json" to mapOf("schema" to schema(type)))
        }
    }

    private fun responses(handler: HandlerInfo?, hasInput: Boolean, secured: Boolean): Map<String, Any?> {
        val responses = linkedMapOf<String, Any?>()
        if (handler == null) {
            responses["default"] = mapOf("description" to "Response")
            if (secured) addSecurityResponses(responses)
            return responses
        }
        val status = handler.function.findAnnotation<ResponseStatus>()?.let {
            if (it.status != StandardHttpStatus.FROM_CODE) it.status.httpStatus.code else it.code
        } ?: 200
        val returnType = handler.function.returnType
        val content = responseContent(returnType)
        responses[status.toString()] = if (content == null) mapOf("description" to describe(status))
        else mapOf("description" to describe(status), "content" to content)
        if (hasInput) responses["400"] = mapOf("description" to "Invalid request")
        if (secured) addSecurityResponses(responses)
        for (documented in handler.function.findAnnotations<ApiResponse>()) {
            val description = documented.description.ifEmpty { describe(documented.status) }
            responses[documented.status.toString()] = if (documented.type == Unit::class) mapOf("description" to description)
            else mapOf("description" to description, "content" to mapOf("application/json" to mapOf("schema" to schema(documented.type.starProjectedType))))
        }
        return responses.toSortedMap(compareBy { it.toIntOrNull() ?: Int.MAX_VALUE })
    }

    private fun addSecurityResponses(responses: MutableMap<String, Any?>) {
        responses["401"] = mapOf("description" to "Missing or invalid bearer token")
        responses["403"] = mapOf("description" to "Insufficient scope or role")
    }

    /** Returns response content by media type, or null for an empty body. */
    private fun responseContent(type: KType): Map<String, Any?>? {
        val classifier = type.classifier as? KClass<*> ?: return mapOf("application/json" to mapOf("schema" to emptyMap<String, Any?>()))
        return when {
            classifier == Unit::class || classifier == Nothing::class -> null
            classifier == HttpResponse::class -> mapOf("*/*" to emptyMap<String, Any?>())
            classifier == ResponseEntity::class -> type.arguments.firstOrNull()?.type?.let(::responseContent)
            classifier == String::class -> mapOf("text/plain" to mapOf("schema" to mapOf("type" to "string")))
            classifier == ByteArray::class -> mapOf("application/octet-stream" to mapOf("schema" to BINARY))
            classifier == Flow::class -> {
                val element = type.arguments.firstOrNull()?.type
                when (element?.classifier) {
                    ServerSentEvent::class -> mapOf("text/event-stream" to mapOf("schema" to mapOf("type" to "string")))
                    String::class -> mapOf("text/plain" to mapOf("schema" to mapOf("type" to "string")))
                    ByteArray::class -> mapOf("application/octet-stream" to mapOf("schema" to BINARY))
                    else -> mapOf("application/json" to mapOf("schema" to mapOf("type" to "array", "items" to (element?.let(::schema) ?: emptyMap()))))
                }
            }
            else -> mapOf("application/json" to mapOf("schema" to schema(type)))
        }
    }

    private fun describe(status: Int): String = io.vaxcer.web.http.HttpStatus.valueOf(status).reason.takeIf { it != "Unknown" } ?: "Response"

    private fun isSimpleOrCollection(type: KType): Boolean {
        val classifier = type.classifier as? KClass<*> ?: return false
        if (StringConverters.isSimple(classifier)) return true
        val element = type.arguments.singleOrNull()?.type?.classifier as? KClass<*> ?: return false
        return classifier in COLLECTIONS && StringConverters.isSimple(element)
    }

    /** Returns the JSON schema of [type], registering class schemas as components. */
    internal fun schema(type: KType, bindings: Map<KTypeParameter, KType?> = emptyMap()): Map<String, Any?> {
        val parameter = type.classifier as? KTypeParameter
        if (parameter != null) return bindings[parameter]?.let { schema(it) } ?: emptyMap()
        val classifier = type.classifier as? KClass<*> ?: return emptyMap()
        simpleSchema(classifier)?.let { return it }
        if (classifier.java.isEnum) {
            return mapOf("type" to "string", "enum" to classifier.java.enumConstants.map { (it as Enum<*>).name })
        }
        val arguments = type.arguments.map { it.type?.let { argument -> substitute(argument, bindings) } }
        if (classifier.java.isArray) return mapOf("type" to "array", "items" to (arguments.firstOrNull()?.let { schema(it) } ?: emptyMap()))
        if (classifier == Flow::class || classifier.isSubclassOf(Iterable::class)) {
            val items = arguments.firstOrNull()?.let { schema(it) } ?: emptyMap()
            return if (classifier.isSubclassOf(Set::class)) mapOf("type" to "array", "items" to items, "uniqueItems" to true)
            else mapOf("type" to "array", "items" to items)
        }
        if (classifier.isSubclassOf(Map::class)) {
            return mapOf("type" to "object", "additionalProperties" to (arguments.getOrNull(1)?.let { schema(it) } ?: emptyMap()))
        }
        if (classifier == Any::class || classifier.java.isInterface && classifier.typeParameters.isEmpty() && classifier.memberProperties.isEmpty()) {
            return emptyMap()
        }
        return mapOf("\$ref" to "#/components/schemas/${component(classifier, arguments)}")
    }

    private fun substitute(type: KType, bindings: Map<KTypeParameter, KType?>): KType =
        (type.classifier as? KTypeParameter)?.let { bindings[it] } ?: type

    private fun component(classifier: KClass<*>, arguments: List<KType?>): String {
        val key = classifier.qualifiedName + arguments.joinToString(",", "<", ">") { it.toString() }
        componentNames[key]?.let { return it }
        val base = (classifier.simpleName ?: "Object") + arguments.joinToString("") { (it?.classifier as? KClass<*>)?.simpleName ?: "" }
        var name = base
        var suffix = 2
        while (schemas.containsKey(name)) name = base + suffix++
        componentNames[key] = name
        schemas[name] = emptyMap() // Reserve the name so that recursive types refer to it.

        val bindings = classifier.typeParameters.zip(arguments).toMap()
        val constructorParameters = classifier.primaryConstructor?.parameters.orEmpty().associateBy { it.name }
        val properties = linkedMapOf<String, Any?>()
        val required = mutableListOf<String>()
        for (property in classifier.memberProperties) {
            if (property.visibility != KVisibility.PUBLIC) continue
            val constructorParameter = constructorParameters[property.name]
            // Jackson reads these annotations from the constructor parameter, the property, its getter, or its field.
            val annotations = listOfNotNull(constructorParameter?.annotations, property.annotations, property.getter.annotations,
                property.javaField?.annotations?.toList()).flatten()
            if (annotations.any { it is JsonIgnore && it.value }) continue
            val jsonName = annotations.filterIsInstance<JsonProperty>().firstOrNull()?.value?.takeIf { it.isNotEmpty() } ?: property.name
            val propertyType = property.returnType
            var propertySchema = schema(propertyType, bindings)
            if (propertyType.isMarkedNullable) propertySchema = nullable(propertySchema)
            propertySchema = documentSchema(propertySchema, annotations.filterIsInstance<Schema>().firstOrNull())
            properties[jsonName] = propertySchema
            if (!propertyType.isMarkedNullable && constructorParameter?.isOptional != true) required += jsonName
        }
        schemas[name] = buildMap {
            put("type", "object")
            classifier.findAnnotation<Schema>()?.description?.takeIf { it.isNotEmpty() }?.let { put("description", it) }
            put("properties", properties)
            if (required.isNotEmpty()) put("required", required)
        }
        return name
    }

    private fun nullable(schema: Map<String, Any?>): Map<String, Any?> = when (val type = schema["type"]) {
        is String -> schema + ("type" to listOf(type, "null"))
        null -> if (schema.isEmpty()) schema else mapOf("anyOf" to listOf(schema, mapOf("type" to "null")))
        else -> schema
    }

    private fun simpleSchema(classifier: KClass<*>): Map<String, Any?>? = when (classifier) {
        String::class, Char::class -> mapOf("type" to "string")
        Int::class, Short::class, Byte::class -> mapOf("type" to "integer", "format" to "int32")
        Long::class -> mapOf("type" to "integer", "format" to "int64")
        Float::class -> mapOf("type" to "number", "format" to "float")
        Double::class -> mapOf("type" to "number", "format" to "double")
        BigDecimal::class -> mapOf("type" to "number")
        BigInteger::class -> mapOf("type" to "integer")
        Boolean::class -> mapOf("type" to "boolean")
        UUID::class -> mapOf("type" to "string", "format" to "uuid")
        LocalDate::class -> mapOf("type" to "string", "format" to "date")
        LocalTime::class -> mapOf("type" to "string", "format" to "time")
        Instant::class, OffsetDateTime::class, ZonedDateTime::class, LocalDateTime::class -> mapOf("type" to "string", "format" to "date-time")
        java.time.Duration::class, kotlin.time.Duration::class -> mapOf("type" to "string", "format" to "duration")
        ByteArray::class -> mapOf("type" to "string", "contentEncoding" to "base64")
        FilePart::class -> BINARY
        else -> null
    }

    private companion object {
        val BINARY: Map<String, Any?> = mapOf("type" to "string", "format" to "binary")
        const val BEARER_SCHEME = "bearerAuth"
        val COLLECTIONS: Set<KClass<*>> = setOf(List::class, Collection::class, Iterable::class, Set::class)

        fun headerName(name: String): String = name.replace(Regex("([a-z0-9])([A-Z])"), "$1-$2").lowercase()
    }
}
