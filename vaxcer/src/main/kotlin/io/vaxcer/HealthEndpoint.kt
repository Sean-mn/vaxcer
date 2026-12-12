package io.vaxcer

import io.vaxcer.core.health.Health
import io.vaxcer.core.health.HealthIndicator
import io.vaxcer.core.health.HealthStatus
import io.vaxcer.web.http.HttpHeader
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.json.JsonCodec
import io.vaxcer.web.routing.RouteContributor
import io.vaxcer.web.routing.RoutesBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration

/**
 * Registers health endpoints for load balancers and orchestrators such as Kubernetes.
 *
 * - `{path}/live` answers 200 while the server can handle requests. It runs no checks.
 * - `{path}/ready` and `{path}` run every [HealthIndicator] concurrently. They answer 200 if all checks are UP, otherwise 503.
 *   After the application starts to stop, they answer 503 with `OUT_OF_SERVICE` without running checks,
 *   so that a load balancer stops sending new requests during the graceful shutdown.
 */
internal class HealthEndpoint(
    private val indicators: List<HealthIndicator>,
    private val path: String,
    private val timeout: Duration,
    private val codec: JsonCodec,
    private val stopping: AtomicBoolean = AtomicBoolean(false),
) : RouteContributor {
    init {
        require(path.startsWith("/") && path.none { it in "{}?#" }) { "vaxcer.health.path must be a fixed path starting with /" }
        require(timeout.isPositive()) { "vaxcer.health.timeout must be positive" }
    }

    /** The readiness, explicit readiness, and liveness paths, in that order. */
    val paths: List<String> = path.trimEnd('/').let { base -> listOf(base.ifEmpty { "/" }, "$base/ready", "$base/live") }

    override fun register(routes: RoutesBuilder) {
        routes.get(paths[0]) { readiness() }
        routes.get(paths[1]) { readiness() }
        routes.get(paths[2]) { json(HttpStatus.OK, mapOf("status" to HealthStatus.UP.name)) }
    }

    private suspend fun readiness(): HttpResponse {
        if (stopping.get()) return json(HttpStatus.SERVICE_UNAVAILABLE, mapOf("status" to OUT_OF_SERVICE))
        val results = coroutineScope { indicators.map { indicator -> async { indicator.name to check(indicator) } }.awaitAll() }
        val up = results.all { it.second.status == HealthStatus.UP }
        val checks = LinkedHashMap<String, Any>()
        for ((name, health) in results) {
            checks[name] = if (health.details.isEmpty()) mapOf("status" to health.status.name)
            else mapOf("status" to health.status.name, "details" to health.details)
        }
        val status = if (up) HealthStatus.UP else HealthStatus.DOWN
        return json(if (up) HttpStatus.OK else HttpStatus.SERVICE_UNAVAILABLE, mapOf("status" to status.name, "checks" to checks))
    }

    private suspend fun check(indicator: HealthIndicator): Health = try {
        withTimeout(timeout) { indicator.check() }
    } catch (_: TimeoutCancellationException) {
        Health.down(mapOf("error" to "timed out after $timeout"))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Report the exception type only. Messages can contain hosts or credentials.
        Health.down(mapOf("error" to e.javaClass.name))
    }

    private fun json(status: HttpStatus, body: Any): HttpResponse =
        HttpResponse(
            status,
            HttpHeaders.of(HttpHeaders.CONTENT_TYPE to JsonCodec.CONTENT_TYPE, HttpHeader.CACHE_CONTROL.fieldName to "no-store"),
            codec.write(body),
        )

    private companion object {
        const val OUT_OF_SERVICE = "OUT_OF_SERVICE"
    }
}
