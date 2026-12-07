package io.vaxcer.data.kafka

import io.vaxcer.core.env.Environment
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.ByteArraySerializer
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class KafkaPropertiesTest {
    private val subscription = object : KafkaSubscription {
        override val topic = "orders"
        override val group = "fulfillment"
        override suspend fun handle(record: ConsumerRecord<ByteArray, ByteArray>) = Unit
    }

    @Test
    fun `client properties override their corresponding shared properties`() {
        val properties = Environment.of(
            "vaxcer.data.kafka.bootstrap-servers[0]" to "broker:9092",
            "vaxcer.data.kafka.client-properties.[security.protocol]" to "SSL",
            "vaxcer.data.kafka.client-properties.[client.id]" to "shared",
            "vaxcer.data.kafka.producer-properties.[bootstrap.servers]" to "outbound:9092",
            "vaxcer.data.kafka.producer-properties.[client.id]" to "sender",
            "vaxcer.data.kafka.producer-properties.[linger.ms]" to "15",
            "vaxcer.data.kafka.consumer-properties.[fetch.min.bytes]" to "64",
            "vaxcer.data.kafka.retry-backoff" to "250ms",
        ).bind<KafkaProperties>("vaxcer.data.kafka")

        val producer = properties.producerSettings()
        val consumer = properties.consumerSettings(subscription)
        assertEquals("outbound:9092", producer["bootstrap.servers"])
        assertEquals(listOf("broker:9092"), consumer["bootstrap.servers"])
        assertEquals("SSL", producer["security.protocol"])
        assertEquals("SSL", consumer["security.protocol"])
        assertEquals("sender", producer["client.id"])
        assertEquals("shared", consumer["client.id"])
        assertEquals("15", producer["linger.ms"])
        assertEquals("64", consumer["fetch.min.bytes"])
        assertFalse("fetch.min.bytes" in producer)
        assertFalse("linger.ms" in consumer)
        assertEquals(250.milliseconds, properties.retryBackoff)
    }

    @Test
    fun `the publisher waits for broker acknowledgments and follows the Kafka idempotence setting`() {
        val brokers = listOf("broker:9092")
        val serializers = mapOf(
            "key.serializer" to ByteArraySerializer::class.java,
            "value.serializer" to ByteArraySerializer::class.java,
        )
        fun config(vararg overrides: Pair<String, String>): ProducerConfig {
            val settings = KafkaProperties(brokers, producerProperties = mapOf(*overrides)).producerSettings()
            return ProducerConfig(settings + serializers)
        }

        val defaults = config()
        assertEquals("-1", defaults.getString("acks"))
        assertTrue(defaults.getBoolean("enable.idempotence"))
        val leaderOnly = config("acks" to "1")
        assertEquals("1", leaderOnly.getString("acks"))
        assertFalse(leaderOnly.getBoolean("enable.idempotence"))
        assertFalse(config("enable.idempotence" to "false").getBoolean("enable.idempotence"))
        val failure = assertFailsWith<IllegalArgumentException> { config("acks" to "0") }
        assertContains(failure.message.orEmpty(), "acks")
    }

    @Test
    fun `regular subscriptions can set isolation and checkpoint subscriptions read only committed records`() {
        val properties = KafkaProperties(
            bootstrapServers = listOf("broker:9092"),
            consumerProperties = mapOf(
                "group.id" to "other",
                "enable.auto.commit" to "true",
                "max.poll.records" to "10",
                "isolation.level" to "read_uncommitted",
                "auto.offset.reset" to "latest",
            ),
        )
        val consumer = properties.consumerSettings(subscription)
        assertEquals("fulfillment", consumer["group.id"])
        assertEquals(false, consumer["enable.auto.commit"])
        assertEquals(1, consumer["max.poll.records"])
        assertEquals("read_uncommitted", consumer["isolation.level"])
        assertEquals("latest", consumer["auto.offset.reset"])

        val checkpoint = object : KafkaCheckpointSubscription {
            override val topic = subscription.topic
            override val group = subscription.group
            override suspend fun nextOffset(partition: TopicPartition): Long? = null
            override suspend fun handle(record: ConsumerRecord<ByteArray, ByteArray>) = Unit
        }
        val external = properties.consumerSettings(checkpoint)
        assertEquals("read_committed", external["isolation.level"])
        assertEquals("none", external["auto.offset.reset"])
    }

    @Test
    fun `the default publisher rejects transactional ids in shared and producer properties`() {
        val transactional = mapOf("transactional.id" to "transaction-1")
        val brokers = listOf("broker:9092")
        val configs = listOf(
            KafkaProperties(brokers, clientProperties = transactional),
            KafkaProperties(brokers, producerProperties = transactional),
        )
        for (config in configs) {
            val failure = assertFailsWith<IllegalArgumentException> { config.producerSettings() }
            assertContains(failure.message.orEmpty(), "transactional.id")
        }
    }

    @Test
    fun `retry backoff must be finite and nonnegative`() {
        val brokers = listOf("broker:9092")
        assertEquals(Duration.ZERO, KafkaProperties(brokers, retryBackoff = Duration.ZERO).retryBackoff)
        assertFailsWith<IllegalArgumentException> { KafkaProperties(brokers, retryBackoff = (-1).milliseconds) }
        assertFailsWith<IllegalArgumentException> { KafkaProperties(brokers, retryBackoff = Duration.INFINITE) }
    }
}
