package io.vaxcer

import io.vaxcer.core.ApplicationWorker
import io.vaxcer.core.container.VaxelContainer
import io.vaxcer.web.server.HttpServer
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.time.Duration

class VaxcerApplicationTest {
    private val events = mutableListOf<String>()
    private val container = VaxelContainer().apply {
        registerInstance("resource", AutoCloseable { events += "close resource" })
        refresh()
    }
    private val server = object : HttpServer {
        override val port = 0
        override var isRunning = true
        override fun start(): HttpServer = this
        override fun awaitTermination() {}
        override fun stop(gracePeriod: Duration) {
            events += "stop server"
            isRunning = false
        }
    }
    private val app = VaxcerApplication(container, server, Duration.ZERO, AtomicBoolean(false))

    private fun worker(name: String, failure: RuntimeException? = null) = object : ApplicationWorker {
        override fun start() {
            events += "start $name"
            if (failure != null) throw failure
        }

        override fun beginShutdown() {
            events += "quiesce $name"
        }

        override fun stop() {
            events += "stop $name"
        }
    }

    @Test
    fun `starts workers in registration order and stops them once in reverse order`() {
        app.startWorkers(listOf(worker("first"), worker("second")))
        app.stop()
        app.stop()

        assertEquals(listOf(
            "start first", "start second",
            "quiesce second", "quiesce first", "stop server",
            "stop second", "stop first", "close resource",
        ), events)
    }

    @Test
    fun `cleans up through the failing worker and does not start subsequent workers`() {
        val failure = IllegalStateException("failed to start")
        val thrown = assertFailsWith<IllegalStateException> {
            app.startWorkers(listOf(worker("ready"), worker("failed", failure), worker("pending")))
        }

        assertSame(failure, thrown)
        assertEquals(listOf(
            "start ready", "start failed",
            "quiesce failed", "quiesce ready", "stop server",
            "stop failed", "stop ready", "close resource",
        ), events)
    }
}
