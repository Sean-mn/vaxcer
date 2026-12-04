package io.vaxcer.netty

import io.netty.channel.Channel
import io.netty.util.AttributeKey

/**
 * 커넥션의 소켓 읽기(autoRead)를 여러 이유가 함께 멈출 수 있게 한다. 이유가 하나라도 남아 있으면 멈춘 상태다.
 * 파이프라이닝 큐가 가득 찬 경우와 스트리밍 본문 버퍼가 가득 찬 경우가 서로의 설정을 덮어쓰지 않도록 한다.
 * 이벤트루프 스레드에서만 호출한다.
 */
internal class ReadGate private constructor(private val channel: Channel) {
    enum class Reason { PIPELINE, BODY }

    private val reasons = java.util.EnumSet.noneOf(Reason::class.java)

    fun pause(reason: Reason) {
        if (reasons.add(reason)) channel.config().isAutoRead = false
    }

    fun resume(reason: Reason) {
        if (reasons.remove(reason) && reasons.isEmpty() && channel.isActive) {
            channel.config().isAutoRead = true
            channel.read()
        }
    }

    fun isPaused(reason: Reason): Boolean = reason in reasons

    companion object {
        private val KEY = AttributeKey.valueOf<ReadGate>("vaxcer.readGate")

        fun of(channel: Channel): ReadGate {
            val attribute = channel.attr(KEY)
            return attribute.get() ?: ReadGate(channel).also { attribute.set(it) }
        }
    }
}
