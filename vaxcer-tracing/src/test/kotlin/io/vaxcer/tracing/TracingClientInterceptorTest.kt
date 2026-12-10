package io.vaxcer.tracing

import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator
import io.opentelemetry.context.propagation.ContextPropagators
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.vaxcer.web.client.ClientInterceptor
import io.vaxcer.web.client.WebClient
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TracingClientInterceptorTest {
    private val exporter = InMemorySpanExporter.create()
    private val openTelemetry = OpenTelemetrySdk.builder()
        .setTracerProvider(SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(exporter)).build())
        .setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
        .build()

    @Test
    fun `starts a client span, sends traceparent, and marks failures`() {
        var traceparent: String? = null
        // Stands in for the network call so that the test needs no server.
        val transport = ClientInterceptor { request, _ ->
            traceparent = request.headerValue("traceparent")
            throw IOException("connection refused")
        }
        val client = WebClient.create(interceptors = listOf(TracingClientInterceptor(openTelemetry), transport))

        assertFailsWith<IOException> { runBlocking { client.get("https://api.example.com:8443/users").query("token", "secret").exchange() } }

        val span = exporter.finishedSpanItems.single()
        assertEquals(SpanKind.CLIENT, span.kind)
        assertEquals(StatusCode.ERROR, span.status.statusCode)
        // The flags depend on the SDK (sampled, and random trace ID in W3C Trace Context Level 2).
        assertEquals("00-${span.traceId}-${span.spanId}", traceparent!!.substringBeforeLast('-'))
        val attributes = span.attributes.asMap().mapKeys { it.key.key }
        assertEquals("https://api.example.com:8443/users", attributes["url.full"])
        assertEquals("api.example.com", attributes["server.address"])
        assertEquals(8443L, attributes["server.port"])
    }
}
