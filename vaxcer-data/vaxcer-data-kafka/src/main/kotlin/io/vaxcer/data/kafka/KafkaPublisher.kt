package io.vaxcer.data.kafka

import io.vaxcer.messaging.Message
import io.vaxcer.messaging.MessagePublisher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.clients.producer.RecordMetadata
import org.apache.kafka.common.header.internals.RecordHeader
import org.apache.kafka.common.serialization.ByteArraySerializer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.toJavaDuration

public class KafkaPublisher(properties: KafkaProperties) : MessagePublisher, AutoCloseable {
    private val closeTimeout = properties.shutdownTimeout.toJavaDuration()
    private val producer = KafkaProducer(properties.producerSettings(), ByteArraySerializer(), ByteArraySerializer())

    override suspend fun publish(destination: String, message: Message) {
        val headers = message.headers.map { RecordHeader(it.name, it.value) }
        send(ProducerRecord(destination, null, message.key, message.payload, headers))
    }

    /** Kafka 메타데이터나 특정 파티션이 필요할 때 쓴다. send 자체도 메타데이터나 버퍼를 기다릴 수 있다. */
    public suspend fun send(record: ProducerRecord<ByteArray, ByteArray>): RecordMetadata = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { continuation ->
            producer.send(record) { metadata, error ->
                if (error == null) continuation.resume(metadata) else continuation.resumeWithException(error)
            }
        }
    }

    override fun close(): Unit = producer.close(closeTimeout)
}
