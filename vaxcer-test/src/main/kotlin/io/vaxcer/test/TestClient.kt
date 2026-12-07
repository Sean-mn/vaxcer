package io.vaxcer.test

import org.opentest4j.AssertionFailedError
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import kotlin.reflect.javaType
import kotlin.reflect.typeOf

/**
 * Synchronous HTTP client for tests. Each call waits for the response.
 *
 * ```
 * client.post("/users", CreateUser("kim"))
 *     .expectStatus(201)
 *     .expectJson("/name", "kim")
 * val user = client.get("/users/1").expectStatus(200).body<User>()
 * ```
 */
public class TestClient(
    public val baseUrl: String,
    @PublishedApi internal val mapper: JsonMapper,
) {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()

    public fun get(path: String, configure: TestRequest.() -> Unit = {}): TestResponse = request("GET", path, null, configure)
    public fun delete(path: String, configure: TestRequest.() -> Unit = {}): TestResponse = request("DELETE", path, null, configure)
    public fun head(path: String, configure: TestRequest.() -> Unit = {}): TestResponse = request("HEAD", path, null, configure)

    /** Sends [body] as JSON. Use [TestRequest.rawBody] to send a string verbatim. */
    public fun post(path: String, body: Any? = null, configure: TestRequest.() -> Unit = {}): TestResponse =
        request("POST", path, body, configure)

    public fun put(path: String, body: Any? = null, configure: TestRequest.() -> Unit = {}): TestResponse =
        request("PUT", path, body, configure)

    public fun patch(path: String, body: Any? = null, configure: TestRequest.() -> Unit = {}): TestResponse =
        request("PATCH", path, body, configure)

    public fun request(method: String, path: String, body: Any? = null, configure: TestRequest.() -> Unit = {}): TestResponse {
        val request = TestRequest().apply {
            if (body != null) {
                rawBody = mapper.writeValueAsString(body)
                header("Content-Type", "application/json")
            }
            configure()
        }
        val uri = URI.create(baseUrl + path + request.queryString())
        val builder = HttpRequest.newBuilder(uri).timeout(request.timeout)
        request.headers.forEach { (name, value) -> builder.header(name, value) }
        val publisher = request.rawBody?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()
        builder.method(method, publisher)
        val response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        return TestResponse("$method $path", response.statusCode(), response.headers().map(), response.body() ?: "", mapper)
    }
}

public class TestRequest internal constructor() {
    internal val headers = ArrayList<Pair<String, String>>()
    private val query = ArrayList<Pair<String, String>>()
    public var rawBody: String? = null
    public var timeout: Duration = Duration.ofSeconds(30)

    public fun header(name: String, value: String) {
        headers.removeAll { it.first.equals(name, ignoreCase = true) }
        headers += name to value
    }

    public fun query(name: String, value: Any) {
        query += name to value.toString()
    }

    public fun bearer(token: String): Unit = header("Authorization", "Bearer $token")

    internal fun queryString(): String =
        if (query.isEmpty()) "" else query.joinToString("&", prefix = "?") { (k, v) -> encode(k) + "=" + encode(v) }

    private fun encode(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20")
}

public class TestResponse internal constructor(
    private val request: String,
    public val status: Int,
    private val headers: Map<String, List<String>>,
    /** The response body as a string. */
    public val body: String,
    @PublishedApi internal val mapper: JsonMapper,
) {
    /** The response body as JSON. */
    public val json: JsonNode by lazy {
        try {
            mapper.readTree(body)
        } catch (e: Exception) {
            throw AssertionFailedError("Response body for $request is not JSON: $body", e)
        }
    }

    public fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()

    public inline fun <reified T> body(): T {
        @OptIn(ExperimentalStdlibApi::class)
        val type = mapper.typeFactory.constructType(typeOf<T>().javaType)
        return mapper.readValue(body, type)
    }

    public fun expectStatus(expected: Int): TestResponse = apply {
        if (status != expected) throw AssertionFailedError("Unexpected response status for $request. Body: ${body.take(500)}", expected, status)
    }

    public fun expectHeader(name: String, expected: String): TestResponse = apply {
        val actual = header(name)
        if (actual != expected) throw AssertionFailedError("Unexpected value for response header '$name' on $request", expected, actual)
    }

    /**
     * Compares the value at JSON Pointer [pointer], such as `/name` or `/items/0/id`.
     * Converts [expected] to JSON before comparing. This supports data classes and lists and treats equivalent numeric values as equal.
     */
    public fun expectJson(pointer: String, expected: Any?): TestResponse = apply {
        val actual = json.at(pointer)
        if (actual.isMissingNode) throw AssertionFailedError("Response JSON for $request has no value at '$pointer'. Body: ${body.take(500)}")
        val expectedNode: JsonNode = mapper.valueToTree(expected)
        if (!sameJson(expectedNode, actual)) {
            throw AssertionFailedError("Unexpected JSON value at '$pointer' in the response to $request", expectedNode.toString(), actual.toString())
        }
    }

    /** Compares the entire JSON response body. */
    public fun expectBody(expected: Any?): TestResponse = expectJson("", expected)

    override fun toString(): String = "$request -> $status $body"

    private companion object {
        fun sameJson(a: JsonNode, b: JsonNode): Boolean = when {
            a.isNumber && b.isNumber -> a.decimalValue().compareTo(b.decimalValue()) == 0
            a.isArray && b.isArray -> a.size() == b.size() && (0 until a.size()).all { sameJson(a.get(it), b.get(it)) }
            a.isObject && b.isObject -> {
                val left = a.properties().associate { it.key to it.value }
                val right = b.properties().associate { it.key to it.value }
                left.keys == right.keys && left.all { (k, v) -> sameJson(v, right.getValue(k)) }
            }
            else -> a == b
        }
    }
}
