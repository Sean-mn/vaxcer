package io.vaxcer.web.json

import io.vaxcer.web.error.BindingException
import tools.jackson.core.JacksonException
import tools.jackson.databind.JavaType
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import java.lang.reflect.Type
import java.util.concurrent.ConcurrentHashMap

/** Encodes and decodes JSON request and response bodies. Register a [JsonCodec] Vaxel to replace the default Jackson codec. */
public interface JsonCodec {
    /** Throws [BindingException] for malformed input. */
    public fun read(bytes: ByteArray, type: Type): Any?

    public fun write(value: Any?): ByteArray

    public companion object {
        public const val CONTENT_TYPE: String = "application/json"

        public fun isJson(contentType: String?): Boolean {
            if (contentType == null) return false
            val mime = contentType.substringBefore(';').trim().lowercase()
            return mime == "application/json" || mime.endsWith("+json")
        }
    }
}

public class JacksonJsonCodec(private val mapper: JsonMapper) : JsonCodec {
    private val types = ConcurrentHashMap<Type, JavaType>()

    override fun read(bytes: ByteArray, type: Type): Any? {
        val javaType = types.computeIfAbsent(type) { mapper.typeFactory.constructType(it) }
        return try {
            mapper.readValue(bytes, javaType)
        } catch (e: JacksonException) {
            val path = e.path.joinToString(".") { it.propertyName ?: "[${it.index}]" }.replace(".[", "[")
            val reason = if (path.isEmpty()) "Invalid JSON in request body" else "Missing or invalid value at '$path' in request body"
            throw BindingException(reason, e)
        }
    }

    override fun write(value: Any?): ByteArray = mapper.writeValueAsBytes(value)
}

/** Default JsonMapper with the Kotlin module. Jackson 3 includes java.time support. */
public fun defaultJsonMapper(): JsonMapper =
    JsonMapper.builder()
        .addModule(KotlinModule.Builder().build())
        .build()
