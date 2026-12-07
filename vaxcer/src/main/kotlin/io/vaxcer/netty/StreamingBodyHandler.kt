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
 * aggregator 앞에 놓인다. 요청 헤더가 스트리밍 본문 라우트에 해당하면 본문을 모으지 않고 [NettyBodyStream] 으로 넘긴다.
 * 그 밖의 요청은 그대로 aggregator 로 보낸다. 이벤트루프 스레드에서만 동작한다.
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
                if (!content.decoderResult().isSuccess) stream.fail(IOException("요청 본문을 해석할 수 없습니다", content.decoderResult().cause()))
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
        current?.fail(IOException("본문을 받는 중에 클라이언트 연결이 끊겼습니다"))
        current = null
        super.channelInactive(ctx)
    }
}
