package io.vaxcer.netty

import io.netty.buffer.Unpooled
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInboundHandlerAdapter
import io.netty.handler.codec.http.DefaultFullHttpResponse
import io.netty.handler.codec.http.FullHttpRequest
import io.netty.handler.codec.http.HttpContent
import io.netty.handler.codec.http.HttpHeaderNames
import io.netty.handler.codec.http.HttpRequest
import io.netty.handler.codec.http.HttpResponseStatus
import io.netty.handler.codec.http.HttpUtil
import io.netty.handler.codec.http.HttpVersion
import io.netty.handler.codec.http.LastHttpContent
import io.netty.handler.codec.http.QueryStringDecoder
import io.netty.util.ReferenceCountUtil
import io.vaxcer.web.WebHandler
import io.vaxcer.web.http.HttpMethod
import java.io.IOException

/**
 * Runs before the aggregator and sends matching request bodies to [NettyBodyStream] as chunks arrive.
 * Forwards other requests to the aggregator. Runs only on the event-loop thread.
 */
internal class StreamingBodyHandler(
    private val webHandler: WebHandler,
    private val maxStreamingContentLength: Long,
) : ChannelInboundHandlerAdapter() {
    private var current: NettyBodyStream? = null

    override fun channelRead(ctx: ChannelHandlerContext, msg: Any) {
        if (msg is HttpRequest && msg !is FullHttpRequest && isStreaming(msg)) {
            if (HttpUtil.is100ContinueExpected(msg)) {
                ctx.writeAndFlush(DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.CONTINUE, Unpooled.EMPTY_BUFFER))
                msg.headers().remove(HttpHeaderNames.EXPECT)
            }
            val length = HttpUtil.getContentLength(msg, -1L).takeIf { it >= 0 }
            val stream = NettyBodyStream(ctx.channel(), length, maxStreamingContentLength)
            current = stream
            ctx.fireChannelRead(StreamingRequest(msg, stream))
            if (msg is HttpContent) receive(msg)
            return
        }
        if (current != null && msg is HttpContent) {
            receive(msg)
            return
        }
        ctx.fireChannelRead(msg)
    }

    private fun receive(content: HttpContent) {
        val stream = current ?: return ReferenceCountUtil.release(content).let { }
        try {
            stream.offer(content.content())
            if (content is LastHttpContent) {
                if (!content.decoderResult().isSuccess) stream.fail(IOException("Failed to decode the request body", content.decoderResult().cause()))
                else stream.complete()
                current = null
            }
        } finally {
            content.release()
        }
    }

    private fun isStreaming(request: HttpRequest): Boolean {
        if (!request.decoderResult().isSuccess) return false
        val method = HttpMethod.resolve(request.method().name()) ?: return false
        return webHandler.acceptsStreamingBody(method, QueryStringDecoder(request.uri()).rawPath())
    }

    override fun channelInactive(ctx: ChannelHandlerContext) {
        current?.fail(IOException("Client disconnected while sending the request body"))
        current = null
        super.channelInactive(ctx)
    }
}
