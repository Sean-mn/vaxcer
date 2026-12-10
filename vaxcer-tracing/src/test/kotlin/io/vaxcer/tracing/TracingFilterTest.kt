package io.vaxcer.tracing

import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator
import io.opentelemetry.context.propagation.ContextPropagators
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.vaxcer.web.WebHandler
import io.vaxcer.web.error.DefaultErrorHandler
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.routing.Router
import io.vaxcer.web.routing.routes
import io.vaxcer.web.HttpExchangeObservation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Test
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.slf4j.MDCContext
import kotlin.test.assertEquals

class TracingFilterTest {
    private val exporter = InMemorySpanExporter.create()
    private val openTelemetry = OpenTelemetrySdk.builder()
        .setTracerProvider(SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(exporter)).build())
        .setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
        .build()

    private var mdcTraceId: String? = null
    private val router = Router().routes {
        get("/users/{id}") {
            // Read the coroutine's MDC element: the test classpath has no SLF4J provider, so MDC.get returns null.
            mdcTraceId = currentCoroutineContext()[MDCContext]?.contextMap?.get(TRACE_ID_MDC_KEY)
            HttpResponse.ok("user")
        }
        get("/fail") { HttpResponse.status(HttpStatus.INTERNAL_SERVER_ERROR) }
    }
    private val handler = WebHandler(router, DefaultErrorHandler(JacksonJsonCodec(defaultJsonMapper())), listOf(TracingFilter(openTelemetry)))

    private fun call(path: String, vararg headers: Pair<String, String>) = runBlocking {
        val request = object : HttpRequest {
            override val method = HttpMethod.GET
            override val path = path
            override val headers = HttpHeaders.of(*headers)
            override val queryParameters = emptyMap<String, List<String>>()
            override val pathVariables = emptyMap<String, String>()
            override val body = ByteArray(0)
            override val remoteAddress = "198.51.100.1"
        }
        withContext(HttpExchangeObservation(HttpMethod.GET)) { handler.handle(request) }
    }

    @Test
    fun `continues the incoming trace and names the span by route`() {
        val parent = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01"
        call("/users/42", "traceparent" to parent)
        val span = exporter.finishedSpanItems.single()
        assertEquals("GET /users/{id}", span.name)
        assertEquals(SpanKind.SERVER, span.kind)
        assertEquals("0af7651916cd43dd8448eb211c80319c", span.traceId)
        assertEquals("b7ad6b7169203331", span.parentSpanId)
        assertEquals("0af7651916cd43dd8448eb211c80319c", mdcTraceId)
        val attributes = span.attributes.asMap().mapKeys { it.key.key }
        assertEquals("/users/{id}", attributes["http.route"])
        assertEquals(200L, attributes["http.response.status_code"])
        assertEquals("198.51.100.1", attributes["client.address"])
    }

    @Test
    fun `marks server errors`() {
        call("/fail")
        val span = exporter.finishedSpanItems.single()
        assertEquals(StatusCode.ERROR, span.status.statusCode)
        assertEquals(500L, span.attributes.asMap().mapKeys { it.key.key }["http.response.status_code"])
    }
}
