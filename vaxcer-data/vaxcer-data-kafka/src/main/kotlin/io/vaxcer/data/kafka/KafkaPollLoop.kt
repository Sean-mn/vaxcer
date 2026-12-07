package io.vaxcer.data.kafka

import io.vaxcer.messaging.MessageObserver
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.OffsetAndMetadata
import org.apache.kafka.common.TopicPartition
import org.slf4j.LoggerFactory
import java.time.Duration as PollDuration
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.toJavaDuration

/** Consumer 호출은 이 루프가 전담한다. 느린 핸들러가 실행되는 동안에도 poll을 계속한다. */
internal class KafkaPollLoop(
    private val consumer: Consumer<ByteArray, ByteArray>,
    private val subscription: KafkaSubscription,
    private val observers: List<MessageObserver>,
    private val lag: KafkaLag? = null,
    private val retryBackoff: Duration = 1.seconds,
    private val clock: TimeSource = TimeSource.Monotonic,
) : ConsumerRebalanceListener {
    private val retryAt = mutableMapOf<TopicPartition, TimeMark>()
    private var lifetime: CoroutineContext = EmptyCoroutineContext
    private var processing: TopicPartition? = null
    private var revoked = false
    private var task: Deferred<Exception?>? = null

    suspend fun run(stopping: () -> Boolean) {
        lifetime = currentCoroutineContext()[Job] ?: EmptyCoroutineContext
        consumer.subscribe(listOf(subscription.topic), this)
        try {
            while (!stopping()) {
                currentCoroutineContext().ensureActive()
                val records = consumer.poll(nextPollTimeout())
                if (stopping()) break
                // max.poll.records=1이므로 실패하거나 파티션을 잃어도 뒷 레코드를 건너뛰지 않는다.
                val record = if (records.count() == 0) null else records.single()
                lag?.sample(record)
                if (record != null) process(record)
            }
        } finally {
            lag?.clear()
        }
    }

    private fun nextPollTimeout(): PollDuration {
        var timeout = POLL
        val retries = retryAt.iterator()
        while (retries.hasNext()) {
            val (partition, deadline) = retries.next()
            val remaining = -deadline.elapsedNow()
            if (remaining.isPositive()) {
                timeout = minOf(timeout, remaining.toJavaDuration())
            } else {
                consumer.resume(listOf(partition))
                retries.remove()
            }
        }
        return timeout
    }

    override fun onPartitionsRevoked(partitions: Collection<TopicPartition>) {
        partitions.forEach(retryAt::remove)
        lag?.revoked(partitions)
        val activePartition = processing
        if (activePartition != null && activePartition in partitions) {
            revoked = true
            task?.cancel()
        }
    }

    override fun onPartitionsAssigned(partitions: Collection<TopicPartition>) {
        // 재할당 뒤 pause 상태를 복구한다. 이전 할당의 재시도는 승계하지 않는다.
        partitions.forEach(retryAt::remove)
        if (processing != null) {
            consumer.pause(consumer.assignment())
        } else {
            consumer.resume(partitions)
            consumer.pause(retryAt.keys)
        }
        if (partitions.isEmpty()) return
        lag?.assigned(partitions)
        val external = subscription as? KafkaCheckpointSubscription ?: return
        // 이전 소유자의 마지막 DB 커밋이 끝난 뒤 브로커 범위를 확인한다.
        val checkpoints = runBlocking(lifetime) {
            partitions.associateWith { external.nextOffset(it) }
        }
        val beginnings = consumer.beginningOffsets(partitions)
        val ends = consumer.endOffsets(partitions)
        for ((partition, checkpoint) in checkpoints) {
            val first = beginnings.getValue(partition)
            val offset = checkpoint ?: first
            if (offset !in first..ends.getValue(partition)) {
                throw InvalidKafkaCheckpoint("Kafka 체크포인트가 보관 범위를 벗어났습니다: ${subscription.group} $partition ($offset)")
            }
            consumer.seek(partition, offset)
            lag?.advanced(partition, offset)
        }
    }

    private suspend fun process(record: ConsumerRecord<ByteArray, ByteArray>) = coroutineScope {
        val partition = TopicPartition(record.topic(), record.partition())
        processing = partition
        revoked = false
        consumer.pause(consumer.assignment())
        val handler = async(Dispatchers.IO) {
            try {
                subscription.handle(record)
                null
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                e
            }
        }
        task = handler
        try {
            while (withTimeoutOrNull(100) { handler.join(); true } == null) {
                // 재할당 콜백에서 새 파티션도 정지한다. 이미 도착한 레코드는 다시 읽게 한다.
                val fetched = consumer.poll(PollDuration.ZERO)
                for (p in fetched.partitions()) {
                    val first = fetched.records(p).firstOrNull() ?: continue
                    consumer.seek(p, first.offset())
                }
                lag?.sample(if (revoked) null else record)
            }
            if (revoked) return@coroutineScope
            val error = handler.await()
            if (error == null) {
                if (subscription !is KafkaCheckpointSubscription) {
                    consumer.commitSync(mapOf(partition to OffsetAndMetadata(record.offset() + 1, record.leaderEpoch(), "")))
                }
                lag?.advanced(partition, record.offset() + 1)
                val age = record.timestamp().takeIf { it >= 0 }?.let { (System.currentTimeMillis() - it).coerceAtLeast(0) }
                observe { it.processed(subscription.group, subscription.topic, age) }
            } else {
                observe { it.failed(subscription.group, subscription.topic) }
                if (error is KafkaPartitionOwnershipException) throw error
                log.warn("Kafka 처리 실패, 같은 레코드를 다시 읽습니다: {} {}@{}", subscription.group, partition, record.offset(), error)
                consumer.seek(partition, record.offset())
                if (retryBackoff.isPositive()) retryAt[partition] = clock.markNow() + retryBackoff
            }
        } finally {
            task = null
            processing = null
            consumer.resume(consumer.assignment() - retryAt.keys)
        }
    }

    private inline fun observe(update: (MessageObserver) -> Unit) {
        for (observer in observers) {
            try {
                update(observer)
            } catch (e: Exception) {
                log.warn("Kafka 구독 메트릭 기록에 실패했습니다", e)
            }
        }
    }

    private companion object {
        val POLL: PollDuration = PollDuration.ofMillis(200)
        val log = LoggerFactory.getLogger(KafkaPollLoop::class.java)
    }
}

internal class InvalidKafkaCheckpoint(message: String) : IllegalStateException(message)
