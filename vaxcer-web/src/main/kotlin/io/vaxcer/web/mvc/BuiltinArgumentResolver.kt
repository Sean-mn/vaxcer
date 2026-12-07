package io.vaxcer.web.mvc

import io.vaxcer.core.convert.StringConverters
import io.vaxcer.runtime.currentRequestContext
import io.vaxcer.runtime.RequestContext
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestHeader
import io.vaxcer.web.annotation.resolveName
import io.vaxcer.web.annotation.RequestParam
import io.vaxcer.web.error.BindingException
import io.vaxcer.web.error.ResponseStatusException
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.http.RequestBodyStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import io.vaxcer.web.json.JsonCodec
import io.vaxcer.web.validation.BodyValidator
import io.vaxcer.web.validation.FieldError
import io.vaxcer.web.validation.ValidationException
import kotlin.reflect.KClass
import kotlin.reflect.jvm.javaType

/**
 * 기본 파라미터 바인딩.
 *
 * - `@PathVariable`, `@RequestParam`, `@RequestHeader`, `@RequestBody` (`@Valid` 와 함께 쓰면 검증)
 * - 어노테이션 없는 `HttpRequest`, `HttpHeaders`, `RequestContext`
 * - 어노테이션 없는 단순 타입(String, 숫자, enum, UUID, 날짜 등)은 같은 이름의 쿼리 파라미터
 *
 * 값이 없을 때: 기본값이 있으면 기본값, nullable 이면 null, 둘 다 아니면 400.
 */
internal class BuiltinArgumentResolver(
    private val codec: JsonCodec,
    private val validator: BodyValidator?,
) : ArgumentResolver {

    override fun binderFor(parameter: MethodParameter): ArgumentBinder? {
        val type = parameter.classifier ?: return null

        parameter.annotation<PathVariable>()?.let { annotation ->
            val name = annotation.name.ifBlank { parameter.name }
            return single(parameter, type, "경로 변수 '$name'") { it.pathVariables[name] }
        }
        parameter.annotation<RequestParam>()?.let { annotation ->
            return requestParam(parameter, type, annotation.name.ifBlank { parameter.name })
        }
        parameter.annotation<RequestHeader>()?.let { annotation ->
            val name = annotation.resolveName { toHeaderName(parameter.name) }
            return if (type in COLLECTIONS) {
                multiple(parameter, "헤더 '$name'") { it.headers.getAll(name) }
            } else {
                single(parameter, type, "헤더 '$name'") { it.headers[name] }
            }
        }
        if (parameter.annotation<RequestBody>() != null) return body(parameter, type)

        when (type) {
            HttpRequest::class -> return ArgumentBinder { it }
            HttpHeaders::class -> return ArgumentBinder { it.headers }
            RequestContext::class -> return ArgumentBinder { currentRequestContext() }
        }
        if (StringConverters.isSimple(type) || (type in COLLECTIONS && elementType(parameter)?.let(StringConverters::isSimple) == true)) {
            return requestParam(parameter, type, parameter.name)
        }
        return null
    }

    private fun requestParam(parameter: MethodParameter, type: KClass<*>, name: String): ArgumentBinder =
        if (type in COLLECTIONS) {
            multiple(parameter, "쿼리 파라미터 '$name'") { it.queryParameters[name].orEmpty() }
        } else {
            single(parameter, type, "쿼리 파라미터 '$name'") { it.queryParameter(name) }
        }

    private fun single(
        parameter: MethodParameter,
        type: KClass<*>,
        description: String,
        read: (HttpRequest) -> String?,
    ): ArgumentBinder {
        val converter = StringConverters.converterFor(type)
            ?: throw IllegalStateException("$parameter: ${type.simpleName} 타입은 문자열에서 변환할 수 없습니다")
        val isString = type == String::class
        return ArgumentBinder { request ->
            val raw = read(request)
            if (raw == null || (raw.isEmpty() && !isString)) {
                missing(parameter, description)
            } else {
                convert(converter, raw, type, description)
            }
        }
    }

    private fun multiple(parameter: MethodParameter, description: String, read: (HttpRequest) -> List<String>): ArgumentBinder {
        val element = elementType(parameter)
            ?: throw IllegalStateException("$parameter: 컬렉션 원소 타입을 알 수 없습니다")
        val converter = StringConverters.converterFor(element)
            ?: throw IllegalStateException("$parameter: ${element.simpleName} 타입은 문자열에서 변환할 수 없습니다")
        val asSet = parameter.classifier == Set::class
        return ArgumentBinder { request ->
            val raw = read(request)
            if (raw.isEmpty() && (parameter.hasDefault || parameter.isNullable)) {
                missing(parameter, description)
            } else {
                val values = raw.map { convert(converter, it, element, description) }
                if (asSet) values.toSet() else values
            }
        }
    }

    private fun body(parameter: MethodParameter, type: KClass<*>): ArgumentBinder {
        when (type) {
            RequestBodyStream::class -> return ArgumentBinder { streamOf(it) }
            Flow::class -> return flowBody(parameter)
            String::class -> return ArgumentBinder { if (it.body.isEmpty()) missing(parameter, "요청 본문") else it.bodyAsText() }
            ByteArray::class -> return ArgumentBinder { if (it.body.isEmpty()) missing(parameter, "요청 본문") else it.body }
        }
        val javaType = parameter.type.javaType
        val validate = parameter.parameter.annotations.any { it.annotationClass.qualifiedName == VALID }
        if (validate && validator == null) {
            throw IllegalStateException("$parameter: @Valid 를 쓰려면 hibernate-validator 의존성을 추가하세요")
        }
        return ArgumentBinder { request ->
            if (request.body.isEmpty()) return@ArgumentBinder missing(parameter, "요청 본문")
            val contentType = request.headers[HttpHeaders.CONTENT_TYPE]
            if (contentType != null && !JsonCodec.isJson(contentType)) {
                throw ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 Content-Type: $contentType")
            }
            val value = codec.read(request.body, javaType)
                ?: return@ArgumentBinder if (parameter.isNullable) null else throw BindingException("요청 본문이 필요합니다")
            if (validate) {
                val errors = validator!!.validate(value)
                if (errors.isNotEmpty()) throw ValidationException(errors)
            }
            value
        }
    }

    /** 전송 계층이 스트리밍을 지원하지 않으면(예: 테스트에서 WebHandler 를 직접 호출) 모인 본문을 한 청크로 준다. */
    private fun streamOf(request: HttpRequest): RequestBodyStream = request.bodyStream ?: object : RequestBodyStream {
        override val contentLength: Long = request.body.size.toLong()
        override suspend fun collect(collector: FlowCollector<ByteArray>) {
            if (request.body.isNotEmpty()) collector.emit(request.body)
        }
    }

    /**
     * `Flow<ByteArray>`: 받은 청크 그대로
     * `Flow<String>`: UTF-8 줄 단위
     * `Flow<T>`: 줄마다 JSON 하나 (NDJSON, `application/x-ndjson`). `@Valid` 면 원소마다 검증한다.
     */
    private fun flowBody(parameter: MethodParameter): ArgumentBinder {
        val element = parameter.type.arguments.singleOrNull()?.type
            ?: throw IllegalStateException("$parameter: Flow 의 원소 타입을 알 수 없습니다")
        val elementClass = element.classifier as? KClass<*>
        if (elementClass == ByteArray::class) return ArgumentBinder { streamOf(it) }
        if (elementClass == String::class) return ArgumentBinder { request -> lines(streamOf(request)).map { it.toString(Charsets.UTF_8) } }

        val javaType = element.javaType
        val validate = parameter.parameter.annotations.any { it.annotationClass.qualifiedName == VALID }
        if (validate && validator == null) {
            throw IllegalStateException("$parameter: @Valid 를 쓰려면 hibernate-validator 의존성을 추가하세요")
        }
        return ArgumentBinder { request ->
            val contentType = request.headers[HttpHeaders.CONTENT_TYPE]
            if (contentType != null && contentType.substringBefore(';').trim().lowercase() !in NDJSON_TYPES) {
                throw ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "줄 단위 JSON 은 Content-Type 이 application/x-ndjson 이어야 합니다: $contentType")
            }
            var line = 0
            lines(streamOf(request)).map { bytes ->
                line++
                val value = try {
                    codec.read(bytes, javaType)
                } catch (e: BindingException) {
                    throw BindingException("요청 본문 ${line}번째 줄: ${e.message}", e)
                } ?: throw BindingException("요청 본문 ${line}번째 줄이 null 입니다")
                if (validate) {
                    val errors = validator!!.validate(value)
                    if (errors.isNotEmpty()) throw ValidationException(errors.map { FieldError("[$line].${it.field}", it.message) })
                }
                value
            }
        }
    }

    /** 바이트 청크를 줄로 나눈다. 빈 줄은 건너뛰고 끝의 \r 은 뗀다. 한 줄이 [MAX_LINE] 을 넘으면 413. */
    private fun lines(source: Flow<ByteArray>): Flow<ByteArray> = flow {
        val current = java.io.ByteArrayOutputStream()
        suspend fun flushLine() {
            var bytes = current.toByteArray()
            current.reset()
            if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes = bytes.copyOf(bytes.size - 1)
            if (bytes.any { it != ' '.code.toByte() && it != '\t'.code.toByte() }) emit(bytes)
        }
        source.collect { chunk ->
            var start = 0
            for (i in chunk.indices) {
                if (chunk[i] == '\n'.code.toByte()) {
                    current.write(chunk, start, i - start)
                    flushLine()
                    start = i + 1
                }
            }
            current.write(chunk, start, chunk.size - start)
            if (current.size() > MAX_LINE) throw ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "요청 본문의 한 줄이 ${MAX_LINE}바이트를 넘습니다")
        }
        flushLine()
    }

    private fun missing(parameter: MethodParameter, description: String): Any? = when {
        parameter.hasDefault -> ArgumentBinder.Missing
        parameter.isNullable -> null
        else -> throw BindingException("필수 $description 가 없습니다")
    }

    private fun convert(converter: (String) -> Any, raw: String, type: KClass<*>, description: String): Any =
        try {
            converter(raw)
        } catch (e: Exception) {
            val shown = if (raw.length > 64) raw.take(64) + "..." else raw
            throw BindingException("$description 값 '$shown' 을(를) ${type.simpleName} 으로 변환할 수 없습니다", e)
        }

    private fun elementType(parameter: MethodParameter): KClass<*>? =
        parameter.type.arguments.singleOrNull()?.type?.classifier as? KClass<*>

    private companion object {
        const val VALID = "jakarta.validation.Valid"
        val COLLECTIONS: Set<KClass<*>> = setOf(List::class, Collection::class, Iterable::class, Set::class)
        val NDJSON_TYPES = setOf("application/x-ndjson", "application/jsonl", "application/json-lines")
        const val MAX_LINE = 10 * 1024 * 1024

        /** `userAgent` -> `user-agent`. 헤더 이름은 대소문자를 구분하지 않는다. */
        fun toHeaderName(name: String): String = name.replace(Regex("([a-z0-9])([A-Z])"), "$1-$2").lowercase()
    }
}
