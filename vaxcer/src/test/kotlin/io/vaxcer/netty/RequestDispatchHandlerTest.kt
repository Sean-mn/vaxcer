package io.vaxcer.netty

import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import io.netty.handler.codec.http.HttpObjectAggregator
import io.netty.handler.codec.http.HttpServerCodec
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame
import io.netty.handler.codec.http.websocketx.WebSocket13FrameDecoder
import io.netty.handler.codec.http.websocketx.WebSocket13FrameEncoder
import io.netty.handler.timeout.IdleStateEvent
import io.vaxcer.web.WebHandler
import io.vaxcer.web.error.DefaultErrorHandler
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.routing.Router
import io.vaxcer.web.routing.routes
import io.vaxcer.web.server.ServerConfig
import io.vaxcer.web.websocket.WebSocketMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RequestDispatchHandlerTest {
    private val runtime = ServerRuntime(null)
    private val gate = CompletableDeferred<Unit>()
    private val router = Router().routes {
        get("/ok") { HttpResponse.ok("ok") }
        get("/wait") { gate.await(); HttpResponse.ok("done") }
        get("/scheme") { request -> HttpResponse.ok("${request.scheme} ${request.remoteAddress}") }
        get("/ws-anyway") { HttpResponse.webSocket { } }
        webSocket("/echo") { session ->
            for (message in session.incoming) session.send("echo:" + (message as WebSocketMessage.Text).text)
        }
    }
    private val handler = WebHandler(router, DefaultErrorHandler(JacksonJsonCodec(defaultJsonMapper())), emptyList(), null)
    private val channel = EmbeddedChannel().apply {
        pipeline().addLast(NettyHttpServer.CODEC, HttpServerCodec())
        pipeline().addLast(NettyHttpServer.AGGREGATOR, HttpObjectAggregator(1 shl 20))
        pipeline().addLast(NettyHttpServer.DISPATCHER, RequestDispatchHandler(handler, runtime, null, ServerConfig()))
    }

    @AfterEach
    fun tearDown() {
        runtime.scope.cancel()
        channel.finishAndReleaseAll()
    }

    private fun send(raw: String) {
        channel.writeInbound(Unpooled.copiedBuffer(raw, Charsets.ISO_8859_1))
        channel.runPendingTasks()
    }

    private fun get(path: String, vararg headers: String) = send("GET $path HTTP/1.1\r\nHost: example.com\r\n" + headers.joinToString("") { "$it\r\n" } + "\r\n")

    private fun output(): String = buildString {
        while (true) {
            val buffer = channel.readOutbound<ByteBuf>() ?: break
            append(buffer.toString(Charsets.ISO_8859_1))
            buffer.release()
        }
    }

    @Test
    fun `responds to a request with plain http scheme on a socket without TLS`() {
        get("/scheme")
        val response = output()
        assertContains(response, "HTTP/1.1 200 OK")
        assertTrue(response.endsWith("http null"), response)
    }

    @Test
    fun `closes an idle connection only when no request is running`() {
        get("/wait")
        channel.pipeline().fireUserEventTriggered(IdleStateEvent.ALL_IDLE_STATE_EVENT)
        assertTrue(channel.isActive)

        gate.complete(Unit)
        channel.runPendingTasks()
        assertContains(output(), "done")
        channel.pipeline().fireUserEventTriggered(IdleStateEvent.ALL_IDLE_STATE_EVENT)
        assertFalse(channel.isActive)
    }

    @Test
    fun `answers 426 to a plain GET on a WebSocket route and 400 to an invalid upgrade`() {
        get("/echo")
        val plain = output()
        assertContains(plain, "HTTP/1.1 426")
        assertContains(plain, "upgrade: websocket", ignoreCase = true)

        get("/ws-anyway")
        assertContains(output(), "HTTP/1.1 400")
    }

    @Test
    fun `upgrades a handshake and runs the session`() {
        get("/echo", "Upgrade: websocket", "Connection: Upgrade", "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==", "Sec-WebSocket-Version: 13")
        val handshake = output()
        assertContains(handshake, "HTTP/1.1 101 Switching Protocols")
        assertContains(handshake, "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=")
        assertNull(channel.pipeline().get(NettyHttpServer.DISPATCHER))

        val client = EmbeddedChannel(WebSocket13FrameEncoder(true))
        client.writeOutbound(TextWebSocketFrame("hi"))
        channel.writeInbound(client.readOutbound<ByteBuf>())
        channel.runPendingTasks()

        val decoder = EmbeddedChannel(WebSocket13FrameDecoder(false, false, 1 shl 16))
        while (true) decoder.writeInbound(channel.readOutbound<ByteBuf>() ?: break)
        val reply = decoder.readInbound<TextWebSocketFrame>()
        assertEquals("echo:hi", reply.text())
        reply.release()
        client.finishAndReleaseAll()
        decoder.finishAndReleaseAll()
    }
}
