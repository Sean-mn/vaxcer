package io.vaxcer.metrics

import io.prometheus.metrics.core.metrics.Counter
import io.prometheus.metrics.core.metrics.Gauge
import io.prometheus.metrics.core.metrics.Histogram
import io.prometheus.metrics.expositionformats.ExpositionFormats
import io.prometheus.metrics.model.registry.PrometheusRegistry
import io.vaxcer.messaging.MessageObserver
import io.vaxcer.messaging.SubscriptionLagObserver
import io.vaxcer.runtime.blocking
import io.vaxcer.web.HttpExchangeObserver
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.routing.RouteContributor
import io.vaxcer.web.routing.RoutesBuilder
import java.io.ByteArrayOutputStream

internal class VaxcerMetrics(
    private val registry: PrometheusRegistry,
    private val path: String,
) : HttpExchangeObserver, MessageObserver, SubscriptionLagObserver, RouteContributor {
    init {
        require(path.startsWith("/") && path.none { it in "{}?#" }) { "vaxcer.metrics.path must be a fixed path starting with /" }
    }

    private val formats = ExpositionFormats.init()
    private val http = Histogram.builder()
        .name("vaxcer_http_request_duration_seconds")
        .help("Time from dispatch until the final write or disconnect.")
        .labelNames("method", "route", "status", "outcome").register(registry)
    private val messages = Counter.builder()
        .name("vaxcer_message_attempts_total").help("Message handler attempts.")
        .labelNames("group", "destination", "outcome").register(registry)
    private val age = Histogram.builder()
        .name("vaxcer_message_age_seconds").help("Age of a message at successful processing.")
        .labelNames("group", "destination").register(registry)

    private val lag = Gauge.builder()
        .name("vaxcer_message_offset_lag").help("Distance from the durable next offset to the partition end.")
        .labelNames("group", "destination", "partition").register(registry)

    override fun lag(group: String, destination: String, partition: Int, offsetDistance: Long?) {
        val key = partition.toString()
        if (offsetDistance == null) lag.remove(group, destination, key)
        else lag.labelValues(group, destination, key).set(offsetDistance.toDouble())
    }

    override fun finished(method: HttpMethod, route: String?, status: Int?, completed: Boolean, elapsedNanos: Long) {
        http.labelValues(method.name, route ?: "UNMATCHED", status?.toString() ?: "UNKNOWN",
            if (completed) "complete" else "incomplete").observe(elapsedNanos / 1e9)
    }

    override fun processed(group: String, destination: String, recordAgeMillis: Long?) {
        messages.labelValues(group, destination, "success").inc()
        if (recordAgeMillis != null) age.labelValues(group, destination).observe(recordAgeMillis / 1000.0)
    }

    override fun failed(group: String, destination: String) {
        messages.labelValues(group, destination, "failure").inc()
    }

    override fun register(routes: RoutesBuilder) {
        routes.get(path) { request ->
            blocking {
                val writer = formats.findWriter(request.headers.getAll(HttpHeaders.ACCEPT).joinToString(","))
                val bytes = ByteArrayOutputStream()
                writer.write(bytes, registry.scrape())
                HttpResponse(headers = HttpHeaders.of(HttpHeaders.CONTENT_TYPE to writer.contentType), body = bytes.toByteArray())
            }
        }
    }
}
