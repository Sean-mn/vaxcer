package io.vaxcer.netty

import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import io.netty.channel.ChannelFuture
import io.netty.channel.ChannelFutureListener
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInboundHandlerAdapter
import io.netty.util.ReferenceCountUtil
import io.netty.handler.codec.TooLongFrameException
import io.netty.handler.codec.http.DefaultFullHttpResponse
import io.netty.handler.codec.http.DefaultHttpContent
import io.netty.handler.codec.http.DefaultHttpResponse
import io.netty.handler.codec.http.LastHttpContent
import io.netty.handler.codec.http.FullHttpRequest
import io.netty.handler.codec.http.HttpHeaderNames
import io.netty.handler.codec.http.HttpResponseStatus
import io.netty.handler.codec.http.HttpUtil
import io.netty.handler.codec.http.HttpVersion
import io.netty.handler.codec.http.QueryStringDecoder
import io.vaxcer.web.HttpExchangeObservation
import io.vaxcer.web.HttpExchangeObserver
import io.vaxcer.web.WebHandler
import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpResponse
import io.vaxcer.web.http.HttpStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import org.slf4j.LoggerFactory
import java.io.IOException

/**
 * 커넥션 하나에 하나씩 붙는 핸들러. Netty 요청을 [HttpRequest] 로 옮기고 [WebHandler] 를 코루틴으로 실행한다.
 *
 * - 코루틴은 이 커넥션의 이벤트루프 디스패처에서 즉시(UNDISPATCHED) 시작한다.
 *   suspend 없이 끝나는 핸들러는 스레드 전환 비용이 없다.
 * - HTTP/1.1 파이프라이닝에서도 응답 순서를 지키기 위해 커넥션당 요청을 하나씩 처리하고, 나머지는 큐에 쌓는다.
 *   큐가 [MAX_PENDING] 에 닿으면 읽기를 멈춘다(백프레셔). 평소에는 계속 읽어야 연결 끊김(EOF)을 감지할 수 있다.
 * - 클라이언트가 연결을 끊으면 진행 중인 핸들러 코루틴을 취소한다.
 *
 * 이 클래스의 상태는 전부 커넥션의 이벤트루프 스레드에서만 접근한다.
 */
internal class RequestDispatchHandler(
    private val webHandler: WebHandler,
    private val runtime: ServerRuntime,
    private val observer: HttpExchangeObserver?,
) : ChannelInboundHandlerAdapter() {

    private var inFlight: Job? = null
    private var exchange: HttpExchangeObservation? = null
    private var busy = false
    /** [FullHttpRequest] 또는 [StreamingRequest]. */
    private val pending = ArrayDeque<Any>()

    override fun channelRead(ctx: ChannelHandlerContext, msg: Any) {
        if (msg !is FullHttpRequest && msg !is StreamingRequest) {
            ctx.fireChannelRead(msg)
            return
        }
        if (busy) {
            pending.addLast(msg)
            if (pending.size >= MAX_PENDING) ReadGate.of(ctx.channel()).pause(ReadGate.Reason.PIPELINE)
            return
        }
        busy = true
        handle(ctx, msg)
    }

    private fun handle(ctx: ChannelHandlerContext, msg: Any) {
        when (msg) {
            is FullHttpRequest -> try {
                process(ctx, msg)
            } finally {
                msg.release()
            }
            is StreamingRequest -> processStreaming(ctx, msg)
        }
    }

    /** 응답을 다 쓴 뒤 이벤트루프에서 호출된다. 큐에 쌓인 다음 요청을 처리한다. */
    private fun onResponseWritten(ctx: ChannelHandlerContext) {
        busy = false
        val next = pending.removeFirstOrNull()
        if (next != null) {
            busy = true
            handle(ctx, next)
        }
        if (pending.size < MAX_PENDING) ReadGate.of(ctx.channel()).resume(ReadGate.Reason.PIPELINE)
    }

    private fun process(ctx: ChannelHandlerContext, msg: FullHttpRequest) {
        val keepAlive = HttpUtil.isKeepAlive(msg)
        if (!msg.decoderResult().isSuccess) {
            respond(ctx, HttpResponse.status(HttpStatus.BAD_REQUEST), keepAlive = false, head = false, body = null)
            return
        }
        val method = HttpMethod.resolve(msg.method().name())
        if (method == null) {
            respond(ctx, HttpResponse.status(HttpStatus.NOT_IMPLEMENTED), keepAlive, head = false, body = null)
            return
        }
        val query = QueryStringDecoder(msg.uri())
        // msg 는 이 메서드가 끝나면 해제되므로 필요한 값은 지금 전부 복사한다.
        val request = NettyHttpRequest(
            method = method,
            path = query.rawPath(),
            headers = copyHeaders(msg),
            queryParameters = query.parameters(),
            pathVariables = emptyMap(),
            body = ByteBufUtil.getBytes(msg.content()),
        )
        dispatch(ctx, request, keepAlive, head = method == HttpMethod.HEAD, body = null)
    }

    /** 본문은 [StreamingRequest.body] 로 계속 들어온다. 헤더만 가지고 핸들러를 시작한다. */
    private fun processStreaming(ctx: ChannelHandlerContext, msg: StreamingRequest) {
        val head = msg.request
        val query = QueryStringDecoder(head.uri())
        val request = NettyHttpRequest(
            method = HttpMethod.resolve(head.method().name())!!,
            path = query.rawPath(),
            headers = copyHeaders(head),
            queryParameters = query.parameters(),
            pathVariables = emptyMap(),
            body = EMPTY,
            bodyStream = msg.body,
        )
        dispatch(ctx, request, HttpUtil.isKeepAlive(head), head = false, body = msg.body)
    }

    private fun dispatch(ctx: ChannelHandlerContext, request: NettyHttpRequest, keepAlive: Boolean, head: Boolean, body: NettyBodyStream?) {
        val requestId = request.headers[REQUEST_ID_HEADER]?.takeIf { it.isValidRequestId() } ?: runtime.nextRequestId()
        val baseContext = runtime.requestContext(ctx.channel().eventLoop(), requestId)
        val observation = observer?.let { HttpExchangeObservation(request.method) }
        exchange = observation
        val context = if (observation == null) baseContext else baseContext + observation

        // UNDISPATCHED: 첫 suspend 지점까지는 지금 이 호출 안에서 실행된다. 이 구간도 블로킹 감지 대상이다.
        val job = monitored {
            runtime.scope.launch(context, start = CoroutineStart.UNDISPATCHED) {
                val response = try {
                    webHandler.handle(request)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // WebHandler 가 예외를 응답으로 바꾸므로 여기 오는 것은 ErrorHandler 자체의 실패다.
                    log.error("요청 처리 실패: {}", request, e)
                    HttpResponse.status(HttpStatus.INTERNAL_SERVER_ERROR)
                }
                observation?.status = response.status.code
                if (REQUEST_ID_HEADER !in response.headers) response.headers[REQUEST_ID_HEADER] = requestId
                val stream = response.stream
                if (stream == null) respond(ctx, response, keepAlive, head, body) else respondStreaming(ctx, response, stream, keepAlive, head, body)
            }
        }
        runtime.track(job)
        inFlight = job
        job.invokeOnCompletion { cause ->
            if (inFlight === job) inFlight = null
            if (cause != null) ctx.close()
        }
    }

    private inline fun <T> monitored(block: () -> T): T = runtime.monitor?.monitored(block) ?: block()

    /** 로그와 응답 헤더에 그대로 쓰이므로 길이와 문자를 제한한다. */
    private fun String.isValidRequestId(): Boolean =
        length in 1..128 && all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' || it == ':' }

    /**
     * 요청 본문을 다 받지 못한 채 응답할 때: 남은 본문을 2MB 까지 받아서 버리고 연결을 유지한다.
     * Content-Length 로 남은 양이 그보다 크다고 알면 바로, chunked 면 버리다가 한도를 넘으면 연결을 닫는다.
     */
    private fun keepAliveAfter(keepAlive: Boolean, body: NettyBodyStream?): Boolean {
        if (body == null || body.completed) return keepAlive
        if (body.swallowRemaining()) return keepAlive // 남은 본문이 작으면 버리고 연결은 유지한다
        body.discard()
        return false
    }

    private fun respond(ctx: ChannelHandlerContext, response: HttpResponse, keepAlive: Boolean, head: Boolean, body: NettyBodyStream?) {
        val channel = ctx.channel()
        if (!channel.isActive) return
        val keep = keepAliveAfter(keepAlive, body)
        val nettyResponse = DefaultFullHttpResponse(
            HttpVersion.HTTP_1_1,
            HttpResponseStatus.valueOf(response.status.code, response.status.reason),
            if (head || response.body.isEmpty()) Unpooled.EMPTY_BUFFER else Unpooled.wrappedBuffer(response.body),
        )
        val headers = nettyResponse.headers()
        response.headers.forEach { name, value -> headers.add(name, value) }
        // HEAD 응답은 본문이 없어도 GET 과 같은 Content-Length 를 보낸다.
        headers.set(HttpHeaderNames.CONTENT_LENGTH, response.body.size)
        HttpUtil.setKeepAlive(nettyResponse, keep)

        ctx.writeAndFlush(nettyResponse).addListener(written(ctx, keep))
    }

    private fun reportExchange(completed: Boolean) {
        val current = exchange ?: return
        exchange = null
        try {
            observer?.finished(current.method, current.route, current.status, completed, System.nanoTime() - current.startedAt)
        } catch (e: Exception) {
            log.warn("HTTP 관측 콜백 실패", e)
        }
    }

    private fun written(ctx: ChannelHandlerContext, keep: Boolean) = ChannelFutureListener { future ->
        reportExchange(future.isSuccess)
        if (future.isSuccess) {
            if (keep) onResponseWritten(ctx) else ctx.close()
        } else {
            log.debug("응답 쓰기 실패", future.cause())
            future.channel().close()
        }
    }

    /**
     * 청크 응답. 헤더를 먼저 보내고 스트림의 요소를 받는 대로 보낸다.
     * 소켓 버퍼가 차면(isWritable=false) 쓰기가 끝날 때까지 수집을 멈춘다(백프레셔).
     * 중간에 실패하면 상태 코드를 바꿀 수 없으므로 연결을 닫아 클라이언트가 불완전한 응답임을 알게 한다.
     */
    private suspend fun respondStreaming(
        ctx: ChannelHandlerContext,
        response: HttpResponse,
        stream: Flow<ByteArray>,
        keepAlive: Boolean,
        head: Boolean,
        body: NettyBodyStream?,
    ) {
        val channel = ctx.channel()
        if (!channel.isActive) return
        // 응답 스트림이 요청 본문을 읽으면서 만들어질 수 있으므로(업로드를 받으며 결과를 흘려보내는 경우)
        // 본문 처리 여부는 응답을 다 보낸 뒤에 판단한다.
        val start = DefaultHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.valueOf(response.status.code, response.status.reason))
        response.headers.forEach { name, value -> start.headers().add(name, value) }
        start.headers().remove(HttpHeaderNames.CONTENT_LENGTH)
        HttpUtil.setTransferEncodingChunked(start, true)
        HttpUtil.setKeepAlive(start, keepAlive)
        if (head) {
            ctx.write(start)
            finish(ctx, keepAlive, body)
            return
        }
        ctx.writeAndFlush(start)
        try {
            stream.collect { bytes ->
                if (bytes.isEmpty()) return@collect
                val future = ctx.writeAndFlush(DefaultHttpContent(Unpooled.wrappedBuffer(bytes)))
                if (!channel.isWritable) future.awaitWritten()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.warn("스트리밍 응답 중 오류가 나서 연결을 닫습니다", e)
            ctx.close()
            return
        }
        finish(ctx, keepAlive, body)
    }

    /** 청크 응답을 끝낸다. 요청 본문이 덜 들어왔으면 남은 본문을 버리고 연결을 닫는다. */
    private fun finish(ctx: ChannelHandlerContext, keepAlive: Boolean, body: NettyBodyStream?) {
        val keep = keepAliveAfter(keepAlive, body)
        val future = ctx.writeAndFlush(LastHttpContent.EMPTY_LAST_CONTENT)
        future.addListener(written(ctx, keep))
    }

    private suspend fun ChannelFuture.awaitWritten() {
        if (isDone) {
            if (!isSuccess) throw IOException("응답 쓰기 실패", cause())
            return
        }
        suspendCancellableCoroutine { continuation ->
            addListener(ChannelFutureListener { future ->
                if (future.isSuccess) continuation.resume(Unit) else continuation.resumeWithException(IOException("응답 쓰기 실패", future.cause()))
            })
        }
    }

    private fun copyHeaders(msg: io.netty.handler.codec.http.HttpRequest): HttpHeaders {
        val headers = HttpHeaders()
        for ((name, value) in msg.headers().iteratorCharSequence()) {
            headers.add(name.toString(), value.toString())
        }
        return headers
    }

    override fun channelInactive(ctx: ChannelHandlerContext) {
        reportExchange(false)
        inFlight?.cancel(CancellationException("클라이언트 연결 종료"))
        while (pending.isNotEmpty()) ReferenceCountUtil.release(pending.removeFirst())
        super.channelInactive(ctx)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
        when (cause) {
            is IOException -> log.debug("커넥션 I/O 오류: {}", cause.message)
            is TooLongFrameException -> log.debug("요청이 너무 큼: {}", cause.message)
            else -> log.warn("채널 파이프라인 예외", cause)
        }
        ctx.close()
    }

    private companion object {
        private val log = LoggerFactory.getLogger(RequestDispatchHandler::class.java)
        private const val REQUEST_ID_HEADER = "X-Request-Id"
        private const val MAX_PENDING = 32
        private val EMPTY = ByteArray(0)
    }
}
