package io.vaxcer.data.kafka.projection

import io.vaxcer.data.DatabaseClient
import io.vaxcer.data.Dialect
import io.vaxcer.data.Query
import io.vaxcer.data.kafka.KafkaCheckpointSubscription
import io.vaxcer.data.kafka.KafkaPartitionOwnershipException
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.common.TopicPartition
import java.util.UUID

/**
 * Kafka 레코드로 SQL 조회 모델을 갱신한다. Vaxel로 등록하면 Kafka 모듈이 구독한다.
 * [project]는 전달받은 DB와 현재 코루틴에서 실행해야 조회 모델과 다음 오프셋이 함께 커밋된다.
 * [version]을 올려 다시 읽을 때에는 새 조회 테이블이나 별도 버전의 행에 기록한다.
 */
public class SqlKafkaProjection(
    public val name: String,
    override val topic: String,
    private val database: DatabaseClient,
    public val version: Int = 1,
    private val project: suspend (DatabaseClient, ConsumerRecord<ByteArray, ByteArray>) -> Unit,
) : KafkaCheckpointSubscription {
    init {
        require(name.matches(Regex("[a-zA-Z0-9._-]{1,128}"))) { "projection 이름은 ASCII 영숫자, 점, 밑줄, 하이픈으로 1~128자여야 합니다" }
        require(version > 0) { "projection 버전은 양수여야 합니다" }
    }

    override val group: String = "vaxcer.projection.$name.v$version"

    private val owner = UUID.randomUUID().toString()
    private val claim = """
        INSERT INTO vaxcer_projection_checkpoint
            (projection_name, projection_version, topic, partition_id, owner_id, next_offset)
        VALUES (:name, :version, :topic, :partition, :owner, NULL)
    """.trimIndent() + when (database.dialect) {
        Dialect.POSTGRESQL -> " ON CONFLICT (projection_name, projection_version, topic, partition_id) DO UPDATE SET owner_id = EXCLUDED.owner_id"
        Dialect.MYSQL, Dialect.MARIADB -> " ON DUPLICATE KEY UPDATE owner_id = :owner"
    }

    /** 할당 때 현재 소비자에게 파티션을 넘기고, DB에 기록된 재개 위치를 읽는다. */
    override suspend fun nextOffset(partition: TopicPartition): Long? {
        require(partition.topic() == topic) { "projection 토픽이 일치하지 않습니다" }
        return database.transactional {
            checkpointQuery(claim, partition.partition()).bind("owner", owner).execute()
            lockedCheckpoint(partition.partition()).nextOffset
        }
    }

    override suspend fun handle(record: ConsumerRecord<ByteArray, ByteArray>) {
        require(record.topic() == topic) { "projection 토픽이 일치하지 않습니다" }
        val partition = record.partition()
        database.transactional {
            val next = lockedCheckpoint(partition).after(owner, record.offset()) ?: return@transactional
            project(database, record)
            val updated = checkpointQuery(
                "UPDATE vaxcer_projection_checkpoint SET next_offset = :next WHERE $KEY",
                partition,
            ).bind("next", next).execute()
            check(updated == 1L) { "projection '$name'의 체크포인트를 저장하지 못했습니다 ($topic-$partition)" }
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
        if (currentOwner != owner) throw KafkaPartitionOwnershipException("다른 소비자가 이 projection 파티션을 할당받았습니다")
        require(recordOffset >= 0) { "Kafka 오프셋은 음수가 될 수 없습니다" }
        if (nextOffset != null && recordOffset < nextOffset) return null
        // 압축된 토픽이나 트랜잭션 토픽에서는 연속된 레코드의 오프셋 사이가 빌 수 있다.
        return Math.incrementExact(recordOffset)
    }
}
