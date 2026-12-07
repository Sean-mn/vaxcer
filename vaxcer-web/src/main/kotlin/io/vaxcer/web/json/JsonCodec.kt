package io.vaxcer.web.json

import io.vaxcer.web.error.BindingException
import tools.jackson.core.JacksonException
import tools.jackson.databind.JavaType
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import java.lang.reflect.Type
import java.util.concurrent.ConcurrentHashMap

/** 요청/응답 본문의 JSON 변환. 같은 타입의 Vaxel을 등록하면 기본 구현(Jackson)을 대체한다. */
public interface JsonCodec {
    /** 형식이 잘못된 입력이면 [BindingException]. */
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
            val reason = if (path.isEmpty()) "요청 본문 JSON 형식이 잘못되었습니다" else "요청 본문의 '$path' 값이 없거나 잘못되었습니다"
            throw BindingException(reason, e)
        }
    }

    override fun write(value: Any?): ByteArray = mapper.writeValueAsBytes(value)
}

/** 프레임워크 기본 JsonMapper. Kotlin 모듈이 등록되어 있다. java.time 은 Jackson 3 에 내장되어 있다. */
public fun defaultJsonMapper(): JsonMapper =
    JsonMapper.builder()
        .addModule(KotlinModule.Builder().build())
        .build()
