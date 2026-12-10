package io.vaxcer.netty

import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import io.netty.handler.codec.http.DefaultFullHttpRequest
import io.netty.handler.codec.http.DefaultHttpContent
import io.netty.handler.codec.http.DefaultHttpRequest
import io.netty.handler.codec.http.HttpMethod
import io.netty.handler.codec.http.HttpVersion
import io.netty.handler.codec.http2.Http2Exception
import io.netty.handler.codec.http2.Http2FrameCodecBuilder
import io.netty.handler.timeout.IdleStateEvent
import io.vaxcer.web.WebHandler
import io.vaxcer.web.error.DefaultErrorHandler
import io.vaxcer.web.error.ResponseStatusException
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.routing.Router
import io.vaxcer.web.routing.routes
import io.vaxcer.web.server.ServerConfig
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectionTimeoutsTest {
    private fun timedChannel(): EmbeddedChannel {
        val timer = RequestReadTimer(TimeUnit.SECONDS.toNanos(1))
        // Freeze the clock so that real time spent in the test does not count toward the timeout.
        return EmbeddedChannel(timer.start, timer.end).also { it.freezeTime() }
    }

    @Test
    fun `closes a connection whose request does not arrive in time`() {
        val channel = timedChannel()
        channel.writeInbound(Unpooled.copiedBuffer("GET / HTTP/1.1\r\n", Charsets.US_ASCII))
        channel.advanceTimeBy(999, TimeUnit.MILLISECONDS)
        channel.runScheduledPendingTasks()
        assertTrue(channel.isActive)
        channel.advanceTimeBy(1, TimeUnit.MILLISECONDS)
        channel.runScheduledPendingTasks()
        assertFalse(channel.isActive)
    }

    @Test
    fun `stops the timer when a complete request arrives and rearms on the next bytes`() {
        val channel = timedChannel()
        channel.writeInbound(Unpooled.copiedBuffer("GET", Charsets.US_ASCII))
        channel.writeInbound(DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/"))
        channel.advanceTimeBy(5, TimeUnit.SECONDS)
        channel.runScheduledPendingTasks()
        assertTrue(channel.isActive)

        channel.writeInbound(Unpooled.copiedBuffer("GET", Charsets.US_ASCII))
        channel.advanceTimeBy(1, TimeUnit.SECONDS)
        channel.runScheduledPendingTasks()
        assertFalse(channel.isActive)
        channel.finishAndReleaseAll()
    }

    @Test
    fun `does not start the timer for an empty read`() {
        val channel = timedChannel()
        channel.writeInbound(Unpooled.EMPTY_BUFFER)
        channel.advanceTimeBy(5, TimeUnit.SECONDS)
        channel.runScheduledPendingTasks()
        assertTrue(channel.isActive)
    }

    @Test
    fun `closes an idle HTTP 2 connection only without active streams`() {
        val codec = Http2FrameCodecBuilder.forServer().build()
        val channel = EmbeddedChannel(codec, Http2ConnectionCloser(codec))
        codec.connection().remote().createStream(3, false)
        channel.pipeline().fireUserEventTriggered(IdleStateEvent.ALL_IDLE_STATE_EVENT)
        assertTrue(channel.isActive)

        codec.connection().stream(3).close()
        channel.pipeline().fireUserEventTriggered(IdleStateEvent.ALL_IDLE_STATE_EVENT)
        assertFalse(channel.isActive)
        channel.finishAndReleaseAll()
    }

    @Test
    fun `drain closes an HTTP 2 connection through the codec`() {
        val codec = Http2FrameCodecBuilder.forServer().build()
        val channel = EmbeddedChannel(codec, Http2ConnectionCloser(codec))
        channel.pipeline().fireUserEventTriggered(DrainEvent)
        assertFalse(channel.isActive)
        channel.finishAndReleaseAll()
    }

    @Test
    fun `limits concurrent HTTP 2 streams before the client acknowledges the settings`() {
        val server = NettyHttpServer(ServerConfig(http2MaxConcurrentStreams = 2), WebHandler(Router(), DefaultErrorHandler(JacksonJsonCodec(defaultJsonMapper()))))
        val codec = server.http2FrameCodec()
        val channel = EmbeddedChannel(codec)
        codec.connection().remote().createStream(1, false)
        codec.connection().remote().createStream(3, false)
        assertFailsWith<Http2Exception> { codec.connection().remote().createStream(5, false) }
        channel.finishAndReleaseAll()
    }

    @Test
    fun `fails a stalled streaming body with 408 and closes the connection`() {
        val router = Router().routes { post("/upload", streamingBody = true) { HttpResponse.ok("ok") } }
        val handler = StreamingBodyHandler(WebHandler(router, DefaultErrorHandler(JacksonJsonCodec(defaultJsonMapper()))), -1, TimeUnit.SECONDS.toNanos(5))
        val channel = EmbeddedChannel(handler)
        channel.freezeTime()
        channel.writeInbound(DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.POST, "/upload").apply { headers().set("Content-Length", 10) })
        val request = channel.readInbound<StreamingRequest>()

        channel.writeInbound(DefaultHttpContent(Unpooled.wrappedBuffer(byteArrayOf(1, 2))))
        channel.advanceTimeBy(5, TimeUnit.SECONDS)
        channel.runScheduledPendingTasks()
        assertTrue(channel.isActive, "data arrived in the first period")

        channel.advanceTimeBy(5, TimeUnit.SECONDS)
        channel.runScheduledPendingTasks()
        assertFalse(channel.isActive)
        val error = assertFailsWith<ResponseStatusException> { runBlocking { request.body.collect { } } }
        assertEquals(408, error.status.code)
        channel.finishAndReleaseAll()
    }
}
