package io.vaxcer.netty

import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import io.netty.handler.codec.http.DefaultFullHttpRequest
import io.netty.handler.codec.http.HttpMethod
import io.netty.handler.codec.http.HttpVersion
import io.netty.handler.codec.http2.Http2FrameCodecBuilder
import io.netty.handler.timeout.IdleStateEvent
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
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
        val channel = EmbeddedChannel(codec, Http2IdleCloser(codec))
        codec.connection().remote().createStream(3, false)
        channel.pipeline().fireUserEventTriggered(IdleStateEvent.ALL_IDLE_STATE_EVENT)
        assertTrue(channel.isActive)

        codec.connection().stream(3).close()
        channel.pipeline().fireUserEventTriggered(IdleStateEvent.ALL_IDLE_STATE_EVENT)
        assertFalse(channel.isActive)
        channel.finishAndReleaseAll()
    }
}
