package io.vaxcer.data.kafka

import io.vaxcer.messaging.SubscriptionLagObserver
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.errors.TimeoutException
import org.slf4j.LoggerFactory
import java.time.Duration

/** 구독을 맡은 poll 루프에서만 호출한다. 브로커에서 읽은 위치는 핸들러의 완료보다 앞설 수 있다. */
internal class KafkaLag(
    private val consumer: Consumer<ByteArray, ByteArray>,
    private val subscription: KafkaSubscription,
    private val observers: List<SubscriptionLagObserver>,
    private val clock: () -> Long = System::nanoTime,
) {
    private val next = mutableMapOf<TopicPartition, Long?>()
    private var lastSample: Long? = null

    fun assigned(partitions: Collection<TopicPartition>) {
        for (partition in partitions) next[partition] = null
        lastSample = null
    }

    fun advanced(partition: TopicPartition, offset: Long) {
        if (partition in next) next[partition] = offset
    }

    fun revoked(partitions: Collection<TopicPartition>) {
        for (partition in partitions) {
            if (partition in next) {
                next.remove(partition)
                notify(partition, null)
            }
        }
    }

    fun clear() = revoked(next.keys.toList())

    fun sample(inFlight: ConsumerRecord<ByteArray, ByteArray>? = null) {
        val now = clock()
        if (next.isEmpty() || lastSample?.let { now - it < INTERVAL_NANOS } == true) return
        lastSample = now
        try {
            // 아직 처리한 레코드가 없는 일반 구독은 재시작 위치를 한 번 조회한다.
            val unknown = next.filterValues { it == null }.keys
            val committed = if (unknown.isEmpty()) emptyMap() else consumer.committed(unknown, TIMEOUT)
            val ends = consumer.endOffsets(next.keys.toSet(), TIMEOUT)
            for ((partition, end) in ends) {
                if (partition !in next) continue
                val initial = next[partition] ?: committed[partition]?.offset() ?: when {
                    inFlight?.partition() == partition.partition() -> inFlight.offset()
                    else -> try {
                        consumer.position(partition, Duration.ZERO)
                    } catch (_: TimeoutException) {
                        continue
                    }
                }
                next[partition] = initial
                notify(partition, (end - initial).coerceAtLeast(0))
            }
        } catch (e: Exception) {
            // 메트릭 조회 실패가 레코드 처리나 커밋 결과를 바꾸면 안 된다.
            log.debug("Kafka 지연 조회 실패: {} ({})", subscription.topic, subscription.group, e)
        }
    }

    private fun notify(partition: TopicPartition, distance: Long?) {
        for (observer in observers) {
            try {
                observer.lag(subscription.group, subscription.topic, partition.partition(), distance)
            } catch (e: Exception) {
                log.warn("Kafka 지연 메트릭 기록 실패", e)
            }
        }
    }

    private companion object {
        const val INTERVAL_NANOS: Long = 10_000_000_000
        val TIMEOUT: Duration = Duration.ofMillis(250)
        val log = LoggerFactory.getLogger(KafkaLag::class.java)
    }
}
