package io.vaxcer.data.kafka

import org.apache.kafka.clients.CommonClientConfigs
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.producer.ProducerConfig
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

public class KafkaProperties(
    public val bootstrapServers: List<String>,
    public val clientProperties: Map<String, String> = emptyMap(),
    public val shutdownTimeout: Duration = 10.seconds,
    public val producerProperties: Map<String, String> = emptyMap(),
    public val consumerProperties: Map<String, String> = emptyMap(),
    public val retryBackoff: Duration = 1.seconds,
) {
    init {
        require(bootstrapServers.isNotEmpty() && bootstrapServers.none { it.isBlank() }) { "vaxcer.data.kafka.bootstrap-servers에 주소가 필요합니다" }
        require(shutdownTimeout.isPositive() && shutdownTimeout.isFinite()) { "vaxcer.data.kafka.shutdown-timeout은 유한한 양수여야 합니다" }
        require(retryBackoff >= Duration.ZERO && retryBackoff.isFinite()) { "vaxcer.data.kafka.retry-backoff는 0 이상의 유한한 시간이어야 합니다" }
    }

    private fun settings(overrides: Map<String, String>): MutableMap<String, Any> =
        clientProperties.toMutableMap<String, Any>().apply {
            putAll(overrides)
            putIfAbsent(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers)
        }

    internal fun producerSettings(): Map<String, Any> = settings(producerProperties).apply {
        require(ProducerConfig.TRANSACTIONAL_ID_CONFIG !in this) {
            "기본 Kafka 발행기는 트랜잭션을 관리하지 않습니다. transactional.id를 지정하려면 별도 트랜잭션 발행기를 구성하세요"
        }
        val acks = getOrDefault(ProducerConfig.ACKS_CONFIG, "all").toString().trim()
        require(acks in setOf("1", "all", "-1")) {
            "기본 Kafka 발행기는 브로커의 확인 응답이 필요합니다. acks는 1, all 또는 -1로 설정하세요"
        }
    }

    internal fun consumerSettings(subscription: KafkaSubscription): Map<String, Any> = settings(consumerProperties).apply {
        put(ConsumerConfig.GROUP_ID_CONFIG, subscription.group)
        put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false)
        put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 1)
        if (subscription is KafkaCheckpointSubscription) {
            put(ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_committed")
            put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "none")
        } else {
            putIfAbsent(ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_committed")
            putIfAbsent(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest")
        }
    }
}
