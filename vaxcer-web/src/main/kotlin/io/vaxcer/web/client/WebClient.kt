package io.vaxcer.web.client

import io.vaxcer.runtime.currentRequestContextOrNull
import io.vaxcer.web.http.HttpHeader
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.JsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import kotlinx.coroutines.future.await
import java.io.IOException
import java.lang.reflect.Type
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.net.http.HttpTimeoutException
import java.nio.charset.StandardCharsets
import kotlin.reflect.javaType
import kotlin.reflect.typeOf
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration
import java.net.http.HttpClient as JdkHttpClient
import java.net.http.HttpRequest as JdkHttpRequest

public data class WebClientOptions(
    val connectTimeout: Duration = 5.seconds,
    /** JDK 25에서는 응답 헤더를 받을 때까지, JDK 26부터는 본문을 다 받을 때까지 적용된다. 요청마다 [ClientRequest.timeout]으로 바꿀 수 있다. */
    val readTimeout: Duration = 30.seconds,
    /** 요청 처리 중에 호출하면 현재 요청의 `X-Request-Id` 를 그대로 보낸다. 서비스 사이 로그를 한 ID 로 추적할 수 있다. */
    val propagateRequestId: Boolean = true,
    val followRedirects: Boolean = true,
)

/**
 * 논블로킹 HTTP 클라이언트. 모든 호출은 suspend 이며 이벤트루프 스레드를 막지 않는다.
 * 스레드 안전하고 연결을 재사용하므로 하나를 만들어 공유한다.
 *
 * ```
 * val user = client.get("https://api.example.com/users/{id}", id).retrieve<User>()
 * val created = client.post("/users").body(CreateUser("kim")).retrieve<User>()
 * val maybe = client.get("/users/{id}", id).retrieveOrNull<User>()   // 404 면 null
 * ```
 */
public class WebClient private constructor(
    private val http: JdkHttpClient,
    private val owner: Boolean,
    public val baseUrl: String?,
    @PublishedApi internal val codec: JsonCodec,
    private val defaultHeaders: Map<String, String>,
    public val options: WebClientOptions,
) : AutoCloseable {

    /** 같은 연결 풀을 공유하면서 기본 URL 만 다른 클라이언트. */
    public fun withBaseUrl(baseUrl: String): WebClient =
        WebClient(http, false, validateBaseUrl(baseUrl), codec, defaultHeaders, options)

    /** 같은 연결 풀을 공유하면서 모든 요청에 [name] 헤더를 붙이는 클라이언트. 인증 토큰 등에 쓴다. */
    public fun withHeader(name: String, value: String): WebClient =
        WebClient(http, false, baseUrl, codec, defaultHeaders + (name to value), options)

    public fun withHeader(header: HttpHeader, value: String): WebClient = withHeader(header.fieldName, value)

    /** [uriVariables] 는 경로의 `{이름}` 자리를 순서대로 채운다. 값은 인코딩된다. */
    public fun get(uri: String, vararg uriVariables: Any): ClientRequest = method(HttpMethod.GET, uri, *uriVariables)
    public fun post(uri: String, vararg uriVariables: Any): ClientRequest = method(HttpMethod.POST, uri, *uriVariables)
    public fun put(uri: String, vararg uriVariables: Any): ClientRequest = method(HttpMethod.PUT, uri, *uriVariables)
    public fun patch(uri: String, vararg uriVariables: Any): ClientRequest = method(HttpMethod.PATCH, uri, *uriVariables)
    public fun delete(uri: String, vararg uriVariables: Any): ClientRequest = method(HttpMethod.DELETE, uri, *uriVariables)
    public fun head(uri: String, vararg uriVariables: Any): ClientRequest = method(HttpMethod.HEAD, uri, *uriVariables)

    public fun method(method: HttpMethod, uri: String, vararg uriVariables: Any): ClientRequest {
        var index = 0
        val expanded = VARIABLE.replace(uri) {
            require(index < uriVariables.size) { "'$uri' 의 {${it.groupValues[1]}} 에 넣을 값이 없습니다" }
            encodePath(uriVariables[index++].toString())
        }
        require(index == uriVariables.size) { "'$uri' 의 변수는 ${index}개인데 값은 ${uriVariables.size}개입니다" }
        return ClientRequest(this, method, expanded).apply { defaultHeaders.forEach { (k, v) -> header(k, v) } }
    }

    internal fun resolve(path: String): URI {
        if (path.startsWith("http://") || path.startsWith("https://")) return URI.create(path)
        val base = requireNotNull(baseUrl) { "기본 URL 이 없는 클라이언트에는 절대 URL 을 써야 합니다: $path" }
        return URI.create(base.trimEnd('/') + "/" + path.trimStart('/'))
    }

    internal suspend fun send(request: ClientRequest): ClientResponse {
        val uri = request.uri()
        val builder = JdkHttpRequest.newBuilder(uri).timeout((request.timeout ?: options.readTimeout).toJavaDuration())
        request.headers.forEach { name, value -> builder.header(name, value) }
        if (options.propagateRequestId && REQUEST_ID !in request.headers) {
            currentRequestContextOrNull()?.let { builder.header(REQUEST_ID, it.requestId) }
        }
        val body = request.body
        builder.method(request.method.name, if (body == null) BodyPublishers.noBody() else BodyPublishers.ofByteArray(body))

        val response = try {
            // await 는 코루틴이 취소되면 요청도 취소한다
            http.sendAsync(builder.build(), BodyHandlers.ofByteArray()).await()
        } catch (e: HttpTimeoutException) {
            throw WebClientRequestException(request.method, uri, "응답 시간 초과 (${request.timeout ?: options.readTimeout})", e)
        } catch (e: IOException) {
            throw WebClientRequestException(request.method, uri, e.message ?: e.javaClass.simpleName, e)
        }
        val headers = HttpHeaders.of()
        response.headers().map().forEach { (name, values) -> if (!name.startsWith(":")) values.forEach { headers.add(name, it) } }
        return ClientResponse(request.method, uri, HttpStatus.valueOf(response.statusCode()), headers, response.body() ?: EMPTY, codec)
    }

    /** 이 클라이언트가 연결 풀의 주인일 때만 닫는다. [withBaseUrl] 로 만든 클라이언트는 닫지 않는다. */
    override fun close() {
        if (owner) http.close()
    }

    override fun toString(): String = "WebClient(${baseUrl ?: "기본 URL 없음"})"

    public companion object {
        public const val REQUEST_ID: String = "X-Request-Id"
        private val VARIABLE = Regex("\\{([^}/]+)}")
        private val EMPTY = ByteArray(0)

        public fun create(
            baseUrl: String? = null,
            codec: JsonCodec = JacksonJsonCodec(defaultJsonMapper()),
            options: WebClientOptions = WebClientOptions(),
        ): WebClient {
            val http = JdkHttpClient.newBuilder()
                .connectTimeout(options.connectTimeout.toJavaDuration())
                .followRedirects(if (options.followRedirects) JdkHttpClient.Redirect.NORMAL else JdkHttpClient.Redirect.NEVER)
                .build()
            return WebClient(http, true, baseUrl?.let(::validateBaseUrl), codec, emptyMap(), options)
        }

        private fun validateBaseUrl(url: String): String {
            require(url.startsWith("http://") || url.startsWith("https://")) { "기본 URL 은 http:// 나 https:// 로 시작해야 합니다: '$url'" }
            return url
        }

        internal fun encodePath(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20")
        internal fun encodeQuery(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20")
    }
}

/** 보내기 전의 요청. 한 번 만들어 한 번 보낸다. */
public class ClientRequest internal constructor(
    private val client: WebClient,
    public val method: HttpMethod,
    private val path: String,
) {
    internal val headers: HttpHeaders = HttpHeaders.of()
    private val query = ArrayList<Pair<String, String>>()
    internal var body: ByteArray? = null
        private set
    internal var timeout: Duration? = null
        private set

    public fun header(name: String, value: String): ClientRequest = apply { headers[name] = value }
    public fun header(header: HttpHeader, value: String): ClientRequest = header(header.fieldName, value)

    /** 쿼리 파라미터. null 이면 넣지 않고, 컬렉션이면 같은 이름으로 여러 번 넣는다. */
    public fun query(name: String, value: Any?): ClientRequest = apply {
        when (value) {
            null -> Unit
            is Iterable<*> -> value.filterNotNull().forEach { query += name to it.toString() }
            is Array<*> -> value.filterNotNull().forEach { query += name to it.toString() }
            else -> query += name to value.toString()
        }
    }

    /** 객체를 JSON 으로 보낸다. */
    public fun body(value: Any): ClientRequest = apply {
        body = client.codec.write(value)
        if (HttpHeaders.CONTENT_TYPE !in headers) headers[HttpHeaders.CONTENT_TYPE] = JsonCodec.CONTENT_TYPE
    }

    public fun body(bytes: ByteArray, contentType: String): ClientRequest = apply {
        body = bytes
        headers[HttpHeaders.CONTENT_TYPE] = contentType
    }

    public fun textBody(text: String, contentType: String = "text/plain; charset=utf-8"): ClientRequest =
        body(text.toByteArray(StandardCharsets.UTF_8), contentType)

    /** 이 요청만 응답 대기 시간을 바꾼다. */
    public fun timeout(timeout: Duration): ClientRequest = apply { this.timeout = timeout }

    internal fun uri(): URI {
        val base = client.resolve(path)
        if (query.isEmpty()) return base
        val encoded = query.joinToString("&") { (k, v) -> WebClient.encodeQuery(k) + "=" + WebClient.encodeQuery(v) }
        val separator = if (base.rawQuery == null) "?" else "&"
        return URI.create(base.toString() + separator + encoded)
    }

    /** 상태 코드와 상관없이 응답을 받는다. */
    public suspend fun exchange(): ClientResponse {
        if (HttpHeaders.ACCEPT !in headers) headers[HttpHeaders.ACCEPT] = "application/json, */*;q=0.5"
        return client.send(this)
    }

    /** 2xx 가 아니면 [WebClientResponseException]. 본문을 [type] 으로 읽는다. */
    public suspend fun retrieve(type: Type): Any? = exchange().requireSuccess().bodyAs(type)

    public suspend inline fun <reified T> retrieve(): T {
        @OptIn(ExperimentalStdlibApi::class)
        @Suppress("UNCHECKED_CAST")
        return retrieve(typeOf<T>().javaType) as T
    }

    /** 404 면 null, 그 밖의 2xx 가 아닌 응답은 [WebClientResponseException]. */
    public suspend fun retrieveOrNull(type: Type): Any? {
        val response = exchange()
        if (response.status.code == 404) return null
        return response.requireSuccess().bodyAs(type)
    }

    public suspend inline fun <reified T : Any> retrieveOrNull(): T? {
        @OptIn(ExperimentalStdlibApi::class)
        @Suppress("UNCHECKED_CAST")
        return retrieveOrNull(typeOf<T>().javaType) as T?
    }

    override fun toString(): String = "$method $path"
}

public class ClientResponse internal constructor(
    public val method: HttpMethod,
    public val uri: URI,
    public val status: HttpStatus,
    public val headers: HttpHeaders,
    public val body: ByteArray,
    private val codec: JsonCodec,
) {
    public val isSuccess: Boolean get() = status.code in 200..299

    public fun bodyAsString(): String = String(body, StandardCharsets.UTF_8)

    /** `Unit` 이면 본문을 버린다. `String` 이면 그대로, `ByteArray` 면 바이트 그대로, 그 밖에는 JSON. */
    public fun bodyAs(type: Type): Any? = when (type) {
        Unit::class.java, Void::class.java, Void.TYPE -> Unit
        String::class.java -> bodyAsString()
        ByteArray::class.java -> body
        else -> {
            check(body.isNotEmpty()) { "$method $uri 응답 본문이 비어 있습니다" }
            codec.read(body, type)
        }
    }

    public inline fun <reified T> body(): T {
        @OptIn(ExperimentalStdlibApi::class)
        @Suppress("UNCHECKED_CAST")
        return bodyAs(typeOf<T>().javaType) as T
    }

    public fun requireSuccess(): ClientResponse {
        if (!isSuccess) throw WebClientResponseException(method, uri, status, headers, bodyAsString())
        return this
    }

    override fun toString(): String = "$status ($method $uri)"
}

public open class WebClientException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** 연결 실패, 시간 초과처럼 응답을 받지 못했을 때. */
public class WebClientRequestException(
    public val method: HttpMethod,
    public val uri: URI,
    reason: String,
    cause: Throwable,
) : WebClientException("$method $uri 요청 실패: $reason", cause)

/** 2xx 가 아닌 응답. 본문은 앞부분만 메시지에 넣는다. */
public class WebClientResponseException(
    public val method: HttpMethod,
    public val uri: URI,
    public val status: HttpStatus,
    public val headers: HttpHeaders,
    public val body: String,
) : WebClientException("$method $uri 응답이 $status 입니다" + if (body.isBlank()) "" else ": ${body.take(300)}")
