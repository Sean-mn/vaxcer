package io.vaxcer.data.kafka

import io.vaxcer.messaging.MessageObserver
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.MockConsumer
import org.apache.kafka.common.TopicPartition
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class KafkaPollLoopTest {
    private val partition = TopicPartition("orders", 0)
    private val consumer = MockConsumer<ByteArray, ByteArray>("earliest").apply { setMaxPollRecords(1) }

    @Test
    fun `실패한 레코드를 재시도하고 성공한 다음 위치만 커밋한다`() = runBlocking {
        val done = AtomicBoolean()
        val offsets = mutableListOf<Long>()
        val sub = subscription { record ->
            offsets += record.offset()
            if (offsets.size == 1) error("실패")
            done.set(true)
        }
        val observer = object : MessageObserver {
            override fun failed(group: String, destination: String) {
                consumer.schedulePollTask {
                    assertNull(consumer.committed(setOf(partition))[partition])
                    assertEquals(8L, consumer.position(partition))
                    consumer.addRecord(record(8))
                }
            }

            override fun processed(group: String, destination: String, recordAgeMillis: Long?) = Unit
        }
        assignRecord(8)
        withTimeout(5000) { KafkaPollLoop(consumer, sub, listOf(observer), retryBackoff = Duration.ZERO).run(done::get) }
        assertEquals(listOf(8L, 8L), offsets)
        assertEquals(9L, consumer.committed(setOf(partition)).getValue(partition).offset())
    }

    @Test
    fun `실패한 파티션이 대기하는 동안 다른 파티션을 처리하고 커밋한다`() = runBlocking {
        val other = TopicPartition(partition.topic(), 1)
        val clock = TestTimeSource()
        val done = AtomicBoolean()
        val order = mutableListOf<Int>()
        val sub = subscription { record ->
            order += record.partition()
            if (order.size == 1) error("재시도")
            if (record.partition() == other.partition()) {
                clock += 5.seconds
            } else {
                done.set(true)
            }
        }
        val observer = afterFailure {
            consumer.schedulePollTask {
                assertEquals(setOf(partition), consumer.paused())
                assertNull(consumer.committed(setOf(partition))[partition])
                consumer.addRecord(record(8))
                consumer.addRecord(record(12, other))
            }
        }
        consumer.updateBeginningOffsets(mapOf(partition to 8L, other to 12L))
        consumer.schedulePollTask {
            consumer.rebalance(listOf(partition, other))
            consumer.addRecord(record(8))
        }
        val loop = KafkaPollLoop(consumer, sub, listOf(observer), retryBackoff = 5.seconds, clock = clock)
        withTimeout(5000) { loop.run(done::get) }
        assertEquals(listOf(0, 1, 0), order)
        val committed = consumer.committed(setOf(partition, other))
        assertEquals(9L, committed.getValue(partition).offset())
        assertEquals(13L, committed.getValue(other).offset())
    }

    @Test
    fun `대기 중 파티션을 잃으면 재할당에 이전 지연을 적용하지 않는다`() = runBlocking {
        val done = AtomicBoolean()
        val offsets = mutableListOf<Long>()
        val sub = subscription { record ->
            offsets += record.offset()
            if (offsets.size == 1) error("재시도")
            done.set(true)
        }
        val observer = afterFailure {
            consumer.schedulePollTask {
                assertEquals(setOf(partition), consumer.paused())
                consumer.losePartitions(listOf(partition))
                consumer.rebalance(listOf(partition))
                assertEquals(emptySet(), consumer.paused())
                consumer.addRecord(record(8))
            }
        }
        assignRecord(8)
        val loop = KafkaPollLoop(consumer, sub, listOf(observer), retryBackoff = 5.seconds, clock = TestTimeSource())
        withTimeout(5000) { loop.run(done::get) }
        assertEquals(listOf(8L, 8L), offsets)
        assertEquals(9L, consumer.committed(setOf(partition)).getValue(partition).offset())
    }

    @Test
    fun `처리 중 파티션을 잃으면 핸들러를 취소하고 커밋하지 않는다`() = runBlocking {
        val done = AtomicBoolean()
        val sub = subscription {
            consumer.schedulePollTask {
                consumer.rebalance(emptyList())
                done.set(true)
            }
            awaitCancellation()
        }
        assignRecord(8)
        withTimeout(5000) { KafkaPollLoop(consumer, sub, emptyList()).run(done::get) }
        assertNull(consumer.committed(setOf(partition))[partition])
    }

    @Test
    fun `저장소가 소유권 변경을 알리면 현재 소비 세션을 끝낸다`() = runBlocking {
        assignRecord(8)
        val sub = subscription { throw KafkaPartitionOwnershipException("다른 소비자 소유") }
        assertFailsWith<KafkaPartitionOwnershipException> {
            withTimeout(5000) { KafkaPollLoop(consumer, sub, emptyList()).run { false } }
        }
        assertNull(consumer.committed(setOf(partition))[partition])
    }

    @Test
    fun `외부 체크포인트 구독은 Kafka에 따로 커밋하지 않는다`() = runBlocking {
        val done = AtomicBoolean()
        val listener = subscription { done.set(true) }
        val sub = object : KafkaCheckpointSubscription, KafkaSubscription by listener {
            override suspend fun nextOffset(partition: TopicPartition): Long = 8
        }
        consumer.updateEndOffsets(mapOf(partition to 9L))
        assignRecord(8)
        withTimeout(5000) { KafkaPollLoop(consumer, sub, emptyList()).run(done::get) }
        assertNull(consumer.committed(setOf(partition))[partition])
    }

    @Test
    fun `외부 체크포인트에서 시작하고 보관 범위 밖의 위치를 거부한다`() {
        var checkpoint: Long? = null
        val listener = subscription {}
        val sub = object : KafkaCheckpointSubscription, KafkaSubscription by listener {
            override suspend fun nextOffset(partition: TopicPartition) = checkpoint
        }
        consumer.assign(listOf(partition))
        consumer.updateBeginningOffsets(mapOf(partition to 5L))
        consumer.updateEndOffsets(mapOf(partition to 10L))
        val loop = KafkaPollLoop(consumer, sub, emptyList())
        loop.onPartitionsAssigned(listOf(partition))
        assertEquals(5L, consumer.position(partition))
        checkpoint = 8L
        loop.onPartitionsAssigned(listOf(partition))
        assertEquals(8L, consumer.position(partition))
        checkpoint = 4L
        assertFailsWith<IllegalStateException> { loop.onPartitionsAssigned(listOf(partition)) }
    }

    private fun afterFailure(action: () -> Unit) = object : MessageObserver {
        override fun failed(group: String, destination: String) = action()
        override fun processed(group: String, destination: String, recordAgeMillis: Long?) = Unit
    }

    private fun subscription(handleRecord: suspend (ConsumerRecord<ByteArray, ByteArray>) -> Unit): KafkaSubscription =
        object : KafkaSubscription {
            override val topic = partition.topic()
            override val group = "orders-worker"
            override suspend fun handle(record: ConsumerRecord<ByteArray, ByteArray>) = handleRecord(record)
        }

    private fun assignRecord(offset: Long) {
        consumer.updateBeginningOffsets(mapOf(partition to offset))
        consumer.schedulePollTask {
            consumer.rebalance(listOf(partition))
            consumer.addRecord(record(offset))
        }
    }

    private fun record(offset: Long, target: TopicPartition = partition) = ConsumerRecord(target.topic(), target.partition(), offset, byteArrayOf(), byteArrayOf(1))
}
