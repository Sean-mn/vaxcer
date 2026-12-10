package io.vaxcer.netty

import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import io.netty.handler.codec.TooLongFrameException
import io.netty.handler.codec.http.websocketx.CloseWebSocketFrame
import io.netty.handler.codec.http.websocketx.PingWebSocketFrame
import io.netty.handler.codec.http.websocketx.PongWebSocketFrame
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame
import io.netty.handler.timeout.IdleStateEvent
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.websocket.WebSocketHandler
import io.vaxcer.web.websocket.WebSocketMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class WebSocketSessionHandlerTest {
    private val runtime = ServerRuntime(null)
    private val channel = EmbeddedChannel()

    private val request = object : HttpRequest {
        override val method = HttpMethod.GET
        override val path = "/ws"
        override val headers = HttpHeaders()
        override val queryParameters = emptyMap<String, List<String>>()
        override val pathVariables = emptyMap<String, String>()
        override val body = ByteArray(0)
    }

    @AfterEach
    fun tearDown() {
        runtime.scope.cancel()
        channel.finishAndReleaseAll()
    }

    private fun start(handler: WebSocketHandler) {
        val session = WebSocketSessionHandler(request, runtime, handler, channel.eventLoop().asCoroutineDispatcher())
        channel.pipeline().addLast(session)
        session.start()
        channel.runPendingTasks()
    }

    private fun inbound(frame: Any) {
        channel.writeInbound(frame)
        channel.runPendingTasks()
    }

    private fun closeCode(): Int = channel.readOutbound<CloseWebSocketFrame>().let { frame -> frame.statusCode().also { frame.release() } }

    @Test
    fun `delivers messages to the handler and sends replies`() {
        start { session -> for (message in session.incoming) session.send("echo:" + (message as WebSocketMessage.Text).text) }
        inbound(TextWebSocketFrame("hi"))
        val reply = channel.readOutbound<TextWebSocketFrame>()
        assertEquals("echo:hi", reply.text())
        reply.release()
    }

    @Test
    fun `answers pings and echoes a client close`() {
        start { session -> for (message in session.incoming) Unit }
        inbound(PingWebSocketFrame(Unpooled.wrappedBuffer(byteArrayOf(7))))
        val pong = channel.readOutbound<PongWebSocketFrame>()
        assertEquals(7, pong.content().getByte(0).toInt())
        pong.release()

        inbound(CloseWebSocketFrame(4000, "bye"))
        assertEquals(4000, closeCode())
        assertFalse(channel.isActive)
    }

    @Test
    fun `closes with a code that matches how the handler ended`() {
        start { }
        assertEquals(1000, closeCode())
    }

    @Test
    fun `closes with 1011 when the handler throws and truncates long reasons`() {
        start { error("boom") }
        assertEquals(1011, closeCode())

        val other = EmbeddedChannel()
        val session = WebSocketSessionHandler(request, runtime, { it.close(4001, "é".repeat(100)) }, other.eventLoop().asCoroutineDispatcher())
        other.pipeline().addLast(session)
        session.start()
        other.runPendingTasks()
        val frame = other.readOutbound<CloseWebSocketFrame>()
        assertEquals(4001, frame.statusCode())
        assertTrue(frame.reasonText().toByteArray().size <= 123)
        frame.release()
        other.finishAndReleaseAll()
    }

    @Test
    fun `maps frame errors to close codes`() {
        start { session -> for (message in session.incoming) Unit }
        channel.pipeline().fireExceptionCaught(TooLongFrameException("too long"))
        assertEquals(1009, closeCode())
    }

    @Test
    fun `pings an idle client and closes after a second idle period`() {
        start { session -> for (message in session.incoming) Unit }
        channel.pipeline().fireUserEventTriggered(IdleStateEvent.FIRST_READER_IDLE_STATE_EVENT)
        assertIs<PingWebSocketFrame>(channel.readOutbound<Any>()).release()
        assertTrue(channel.isActive)
        channel.pipeline().fireUserEventTriggered(IdleStateEvent.READER_IDLE_STATE_EVENT)
        assertFalse(channel.isActive)
    }

    @Test
    fun `pauses socket reads while the handler is not reading`() {
        val release = CompletableDeferred<Unit>()
        val received = mutableListOf<String>()
        start { session ->
            release.await()
            for (message in session.incoming) received += (message as WebSocketMessage.Text).text
        }
        repeat(20) { inbound(TextWebSocketFrame("m$it")) }
        assertFalse(channel.config().isAutoRead)

        release.complete(Unit)
        channel.runPendingTasks()
        assertTrue(channel.config().isAutoRead)
        assertEquals((0 until 20).map { "m$it" }, received)
    }
}
