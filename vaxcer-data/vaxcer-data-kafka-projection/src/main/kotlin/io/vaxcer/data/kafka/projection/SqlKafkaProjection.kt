package io.vaxcer.data.kafka.projection

import io.vaxcer.data.DatabaseClient
import io.vaxcer.data.Dialect
import io.vaxcer.data.Query
import io.vaxcer.data.kafka.KafkaCheckpointSubscription
import io.vaxcer.data.kafka.KafkaPartitionOwnershipException
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.common.TopicPartition
import java.util.UUID

/**
 * Updates a SQL read model from Kafka records. Register this projection as a Vaxel to subscribe.
 * Run [project] in the current coroutine with the supplied database so the read model and next offset commit together.
 * When replaying records with a new [version], write to a new table or to separately versioned rows.
 */
public class SqlKafkaProjection(
    public val name: String,
    override val topic: String,
    private val database: DatabaseClient,
    public val version: Int = 1,
    override val group: String = "vaxcer.projection.$name.v$version",
    override val commitOffsetsToKafka: Boolean = false,
    override val rebalanceListener: ConsumerRebalanceListener? = null,
    private val project: suspend (DatabaseClient, ConsumerRecord<ByteArray, ByteArray>) -> Unit,
) : KafkaCheckpointSubscription {
    // Keep the original JVM constructor and Kotlin default-argument signature.
    public constructor(
        name: String,
        topic: String,
        database: DatabaseClient,
        version: Int = 1,
        project: suspend (DatabaseClient, ConsumerRecord<ByteArray, ByteArray>) -> Unit,
    ) : this(name, topic, database, version, commitOffsetsToKafka = false, project = project)

    init {
        require(name.matches(Regex("[a-zA-Z0-9._-]{1,128}"))) { "Projection names must contain 1 to 128 ASCII letters, digits, periods, underscores, or hyphens" }
        require(version > 0) { "Projection version must be positive" }
        require(group.isNotBlank()) { "A projection requires a nonblank consumer group" }
    }

    private val owner = UUID.randomUUID().toString()
    private val claim = """
        INSERT INTO vaxcer_projection_checkpoint
            (projection_name, projection_version, topic, partition_id, owner_id, next_offset)
        VALUES (:name, :version, :topic, :partition, :owner, NULL)
    """.trimIndent() + when (database.dialect) {
        Dialect.POSTGRESQL -> " ON CONFLICT (projection_name, projection_version, topic, partition_id) DO UPDATE SET owner_id = EXCLUDED.owner_id"
        Dialect.MYSQL, Dialect.MARIADB -> " ON DUPLICATE KEY UPDATE owner_id = :owner"
    }

    /** Claims the assigned partition for this consumer and reads its next offset from the database. */
    override suspend fun nextOffset(partition: TopicPartition): Long? {
        require(partition.topic() == topic) { "The assigned partition belongs to a different topic than the projection" }
        return database.transactional {
            checkpointQuery(claim, partition.partition()).bind("owner", owner).execute()
            lockedCheckpoint(partition.partition()).nextOffset
        }
    }

    override suspend fun handle(record: ConsumerRecord<ByteArray, ByteArray>) {
        require(record.topic() == topic) { "The record belongs to a different topic than the projection" }
        val partition = record.partition()
        database.transactional {
            val next = lockedCheckpoint(partition).after(owner, record.offset()) ?: return@transactional
            project(database, record)
            val updated = checkpointQuery(
                "UPDATE vaxcer_projection_checkpoint SET next_offset = :next WHERE $KEY",
                partition,
            ).bind("next", next).execute()
            check(updated == 1L) { "Could not save the checkpoint for projection '$name' ($topic-$partition)" }
        }
    }

    private suspend fun lockedCheckpoint(partition: Int): ProjectionCheckpoint =
        checkpointQuery("SELECT owner_id, next_offset FROM vaxcer_projection_checkpoint WHERE $KEY FOR UPDATE", partition)
            .map { row -> ProjectionCheckpoint(row.get("owner_id"), row.getOrNull("next_offset")) }.one()

    private fun checkpointQuery(sql: String, partition: Int): Query = database.sql(sql)
        .bind("name", name).bind("version", version).bind("topic", topic).bind("partition", partition)

    private companion object {
        const val KEY = "projection_name = :name AND projection_version = :version AND topic = :topic AND partition_id = :partition"
    }
}

internal class ProjectionCheckpoint(private val owner: String, val nextOffset: Long?) {
    fun after(currentOwner: String, recordOffset: Long): Long? {
        if (currentOwner != owner) throw KafkaPartitionOwnershipException("Another consumer owns this projection partition")
        require(recordOffset >= 0) { "Kafka offsets must be nonnegative" }
        if (nextOffset != null && recordOffset < nextOffset) return null
        // Offsets can have gaps in compacted or transactional topics.
        return Math.incrementExact(recordOffset)
    }
}
