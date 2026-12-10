package io.vaxcer.netty

import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import io.netty.handler.codec.http.DefaultFullHttpRequest
import io.netty.handler.codec.http.DefaultFullHttpResponse
import io.netty.handler.codec.http.HttpHeaderNames
import io.netty.handler.codec.http.HttpMethod
import io.netty.handler.codec.http.HttpResponse
import io.netty.handler.codec.http.HttpResponseStatus
import io.netty.handler.codec.http.HttpVersion
import io.vaxcer.web.server.CompressionConfig
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ResponseCompressorTest {
    private fun encodingOf(contentType: String, size: Int, contentEncoding: String? = null, acceptEncoding: String = "gzip, deflate"): String? {
        val channel = EmbeddedChannel(ResponseCompressor(CompressionConfig(minResponseSize = 100)))
        channel.writeInbound(DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/").apply {
            headers().set(HttpHeaderNames.ACCEPT_ENCODING, acceptEncoding)
        })
        channel.readInbound<Any>().let(io.netty.util.ReferenceCountUtil::release)
        val response = DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK, Unpooled.wrappedBuffer(ByteArray(size) { 'a'.code.toByte() }))
        response.headers().set(HttpHeaderNames.CONTENT_TYPE, contentType).set(HttpHeaderNames.CONTENT_LENGTH, size)
        contentEncoding?.let { response.headers().set(HttpHeaderNames.CONTENT_ENCODING, it) }
        channel.writeOutbound(response)
        val head = channel.readOutbound<HttpResponse>()
        val encoding = head.headers().get(HttpHeaderNames.CONTENT_ENCODING)
        channel.finishAndReleaseAll()
        io.netty.util.ReferenceCountUtil.release(head)
        return encoding
    }

    @Test
    fun `compresses a listed media type above the minimum size`() {
        assertEquals("gzip", encodingOf("application/json", 500))
        assertEquals("deflate", encodingOf("text/html; charset=UTF-8", 500, acceptEncoding = "deflate"))
    }

    @Test
    fun `leaves other, small, and already encoded responses unchanged`() {
        assertNull(encodingOf("image/png", 500))
        assertNull(encodingOf("text/event-stream", 500))
        assertNull(encodingOf("application/json", 50))
        assertEquals("br", encodingOf("application/json", 500, contentEncoding = "br"))
        assertNull(encodingOf("application/json", 500, acceptEncoding = "identity"))
    }
}
