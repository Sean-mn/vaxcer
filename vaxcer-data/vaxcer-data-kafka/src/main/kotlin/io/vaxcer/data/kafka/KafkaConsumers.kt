package io.vaxcer.data.kafka

import io.vaxcer.core.ApplicationWorker
import io.vaxcer.messaging.MessageObserver
import io.vaxcer.messaging.SubscriptionLagObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.apache.kafka.clients.consumer.CloseOptions
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.consumer.InvalidOffsetException
import org.apache.kafka.common.config.ConfigException
import org.apache.kafka.common.errors.AuthenticationException
import org.apache.kafka.common.errors.AuthorizationException
import org.apache.kafka.common.errors.FencedInstanceIdException
import org.apache.kafka.common.errors.UnsupportedVersionException
import org.apache.kafka.common.serialization.ByteArrayDeserializer
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.toJavaDuration

internal class KafkaConsumers(
    private val properties: KafkaProperties,
    private val subscriptions: List<KafkaSubscription>,
    private val observers: List<MessageObserver>,
    private val lagObservers: List<SubscriptionLagObserver>,
) : ApplicationWorker {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableListOf<Job>()
    private val clients = ConcurrentHashMap.newKeySet<KafkaConsumer<ByteArray, ByteArray>>()
    @Volatile private var stopping = false

    init {
        val groups = mutableSetOf<Pair<String, String>>()
        for (sub in subscriptions) {
            require(sub.topic.isNotBlank() && sub.group.isNotBlank()) { "A Kafka subscription requires a topic and a consumer group" }
            require(groups.add(sub.topic to sub.group)) { "Duplicate Kafka subscription: ${sub.topic} (${sub.group})" }
        }
    }

    override fun start() {
        for (sub in subscriptions) {
            // Report invalid client settings during application startup.
            val first = consumer(sub)
            jobs += scope.launch {
                var next: KafkaConsumer<ByteArray, ByteArray>? = first
                do {
                    try {
                        val client = next ?: consumer(sub)
                        next = null
                        try {
                            val lag = if (lagObservers.isEmpty()) null else KafkaLag(client, sub, lagObservers)
                            KafkaPollLoop(client, sub, observers, lag, properties.retryBackoff).run { stopping }
                        } finally {
                            close(client)
                        }
                    } catch (e: Exception) {
                        currentCoroutineContext().ensureActive()
                        if (stopping) break
                        if (fatalConsumerError(e)) {
                            log.error("Stopping Kafka subscription for topic {} and group {}", sub.topic, sub.group, e)
                            break
                        }
                        log.error("Reconnecting Kafka subscription for topic {} and group {}", sub.topic, sub.group, e)
                        delay(1000)
                    }
                } while (!stopping)
            }
        }
    }

    private fun consumer(sub: KafkaSubscription): KafkaConsumer<ByteArray, ByteArray> =
        KafkaConsumer(properties.consumerSettings(sub), ByteArrayDeserializer(), ByteArrayDeserializer()).also(clients::add)

    private fun close(client: KafkaConsumer<ByteArray, ByteArray>) {
        try {
            client.close(CloseOptions.timeout(properties.shutdownTimeout.toJavaDuration()))
        } finally {
            clients.remove(client)
        }
    }

    override fun beginShutdown() {
        stopping = true
    }

    override fun stop() {
        beginShutdown()
        runBlocking {
            if (withTimeoutOrNull(properties.shutdownTimeout) { jobs.joinAll(); true } == null) {
                scope.cancel(CancellationException("Timed out waiting for Kafka shutdown"))
                clients.forEach { it.wakeup() }
                jobs.joinAll()
            }
        }
        scope.cancel()
        clients.forEach(::close)
    }

    private fun fatalConsumerError(failure: Exception): Boolean =
        generateSequence<Throwable>(failure) { it.cause }.any {
            it is InvalidKafkaCheckpoint || it is InvalidOffsetException || it is ConfigException ||
                it is AuthenticationException || it is AuthorizationException ||
                it is FencedInstanceIdException || it is UnsupportedVersionException
        }

    private companion object {
        val log = LoggerFactory.getLogger(KafkaConsumers::class.java)
    }
}
