package io.vaxcer.netty

import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufUtil
import io.vaxcer.web.error.ResponseStatusException
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.http.RequestBodyStream
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.FlowCollector
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Netty 가 받은 본문 청크를 핸들러 코루틴으로 넘기는 통로.
 *
 * 쓰는 쪽(offer/complete/fail/discard)은 커넥션의 이벤트루프 스레드, 읽는 쪽(collect)은 핸들러 코루틴이다.
 * 아직 읽지 않은 바이트가 [HIGH_WATER] 를 넘으면 소켓 읽기를 멈추고, [LOW_WATER] 아래로 내려가면 다시 읽는다.
 */
internal class NettyBodyStream(
    private val channel: io.netty.channel.Channel,
    override val contentLength: Long?,
    /** 음수면 제한 없음. */
    private val maxBytes: Long,
) : RequestBodyStream {
    private val chunks = Channel<ByteArray>(Channel.UNLIMITED)
    private val buffered = AtomicLong()
    private val collected = AtomicBoolean()
    private val gate = ReadGate.of(channel)
    private var received = 0L
    private var discarding = false
    /** 버리면서 받을 수 있는 최대 누적 바이트. 넘으면 연결을 닫는다. 음수면 버리기 한도 없음(아직 버리는 중이 아님). */
    private var swallowUntil = -1L

    /** 아직 핸들러가 읽지 않은 바이트 수. */
    internal val bufferedBytes: Long get() = buffered.get()

    /** 본문을 끝까지 받았는지. 다 받지 못한 채 응답하면 연결을 닫아야 한다. */
    @Volatile
    var completed: Boolean = false
        private set

    init {
        if (maxBytes >= 0 && contentLength != null && contentLength > maxBytes) {
            discarding = true
            chunks.close(tooLarge())
        }
    }

    fun offer(content: ByteBuf) {
        val size = content.readableBytes()
        if (size == 0) return
        received += size
        if (discarding) {
            if (swallowUntil >= 0 && received > swallowUntil) channel.close() // 버리기 한도를 넘었다
            return
        }
        if (maxBytes >= 0 && received > maxBytes) {
            discarding = true
            chunks.close(tooLarge())
            gate.resume(ReadGate.Reason.BODY)
            return
        }
        chunks.trySend(ByteBufUtil.getBytes(content))
        if (buffered.addAndGet(size.toLong()) > HIGH_WATER) gate.pause(ReadGate.Reason.BODY)
    }

    fun complete() {
        completed = true
        chunks.close()
        gate.resume(ReadGate.Reason.BODY)
    }

    fun fail(cause: Throwable) {
        chunks.close(cause)
        gate.resume(ReadGate.Reason.BODY)
    }

    /** 핸들러가 다 읽지 않고 응답했을 때. 남은 본문은 받는 대로 버린다. */
    fun discard() {
        discarding = true
        chunks.cancel()
        gate.resume(ReadGate.Reason.BODY)
    }

    /**
     * 남은 본문을 받는 대로 버리고 연결을 유지할 수 있으면 true.
     * - Content-Length 가 있으면 남은 양이 [limit] 이하일 때만
     * - chunked 면 일단 유지하고, [limit] 을 더 받거나 [SWALLOW_TIMEOUT_SECONDS] 안에 끝나지 않으면 연결을 닫는다
     */
    fun swallowRemaining(limit: Long = SWALLOW_LIMIT): Boolean {
        val length = contentLength
        if (length != null) {
            if (length - received > limit) return false
            discard()
            return true
        }
        // chunked: 남은 양을 모른다. 연결은 유지한 채 [limit] 까지 더 받아서 버리고, 넘거나 늦으면 닫는다.
        swallowUntil = received + limit
        discard()
        channel.eventLoop().schedule({ if (!completed) channel.close() }, SWALLOW_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
        return true
    }

    override suspend fun collect(collector: FlowCollector<ByteArray>) {
        check(collected.compareAndSet(false, true)) { "요청 본문 스트림은 한 번만 수집할 수 있습니다" }
        for (chunk in chunks) {
            if (buffered.addAndGet(-chunk.size.toLong()) < LOW_WATER && gate.isPaused(ReadGate.Reason.BODY)) {
                channel.eventLoop().execute { if (buffered.get() < LOW_WATER) gate.resume(ReadGate.Reason.BODY) }
            }
            collector.emit(chunk)
        }
    }

    private fun tooLarge() = ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "요청 본문이 ${maxBytes}바이트를 넘습니다")

    override fun toString(): String = "RequestBodyStream(contentLength=$contentLength, received=$received)"

    companion object {
        const val HIGH_WATER: Long = 1L shl 20
        const val LOW_WATER: Long = 256L shl 10
        const val SWALLOW_LIMIT: Long = 2L shl 20
        const val SWALLOW_TIMEOUT_SECONDS: Long = 5
    }
}

/** 스트리밍 본문을 가진 요청. 헤더만 먼저 dispatcher 로 간다. */
internal class StreamingRequest(val request: io.netty.handler.codec.http.HttpRequest, val body: NettyBodyStream)
