package io.vaxcer.data.kafka

import io.vaxcer.messaging.Message
import io.vaxcer.messaging.MessageHeader
import io.vaxcer.messaging.MessageSubscription
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.common.TopicPartition

/** 각 레코드의 파티션, 오프셋, 타임스탬프를 읽어야 하는 Kafka 구독. */
public interface KafkaSubscription {
    public val topic: String
    public val group: String
    public suspend fun handle(record: ConsumerRecord<ByteArray, ByteArray>)
}

/** [handle] 안에서 처리 결과와 다음 오프셋을 같은 저장소에 함께 기록한다. */
public interface KafkaCheckpointSubscription : KafkaSubscription {
    /** 새로 할당된 파티션의 다음 오프셋. null이면 브로커에 남아 있는 첫 레코드부터 읽는다. */
    public suspend fun nextOffset(partition: TopicPartition): Long?
}

/** 외부 저장소가 이전 소유자의 쓰기를 거절했다. 소비자를 재가입시켜 현재 체크포인트를 다시 읽는다. */
public class KafkaPartitionOwnershipException(message: String) : IllegalStateException(message)

internal class MessageListener(private val subscription: MessageSubscription) : KafkaSubscription {
    override val topic get() = subscription.destination
    override val group get() = subscription.group

    override suspend fun handle(record: ConsumerRecord<ByteArray, ByteArray>) {
        val headers = record.headers().map { MessageHeader(it.key(), it.value()) }
        subscription.handle(Message(record.value(), record.key(), headers))
    }
}
