package io.vaxcer.data.redis

import io.lettuce.core.ExperimentalLettuceCoroutinesApi
import io.lettuce.core.ScanArgs
import io.lettuce.core.ScanCursor
import io.lettuce.core.SetArgs
import io.lettuce.core.ZRange
import io.lettuce.core.api.coroutines.RedisCoroutinesCommands
import kotlinx.coroutines.flow.toList
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Redis가 한 번의 SCAN에서 돌려준 값. [nextCursor]가 null이면 마지막 페이지다. */
public class RedisScanPage<T>(public val values: T, public val nextCursor: String?)

internal fun <T> ScanCursor.toScanPage(values: T): RedisScanPage<T> =
    RedisScanPage(values, cursor.takeUnless { isFinished })

/**
 * 자주 쓰는 Redis 명령을 suspend 함수로 감싼 것. 값은 문자열이다. 객체는 JSON 등으로 직렬화해서 넣는다.
 *
 * ```
 * redis.set("session:$id", token, ttl = 30.minutes)
 * val token = redis.get("session:$id")
 * val views = redis.increment("views:$postId")
 * ```
 */
@OptIn(ExperimentalLettuceCoroutinesApi::class)
public class RedisOperations(redis: Redis) {
    private val commands: RedisCoroutinesCommands<String, String> = redis.commands

    // ---------- 문자열 ----------

    public suspend fun get(key: String): String? = commands.get(key)

    /** [ttl] 이 있으면 만료 시간을 함께 설정한다. */
    public suspend fun set(key: String, value: String, ttl: Duration? = null) {
        if (ttl == null) commands.set(key, value) else commands.set(key, value, SetArgs().px(ttl.inWholeMilliseconds))
    }

    /** 키가 없을 때만 넣는다 (SET NX). 넣었으면 true. 분산 락이나 중복 방지에 쓴다. */
    public suspend fun setIfAbsent(key: String, value: String, ttl: Duration? = null): Boolean {
        val args = SetArgs().nx().apply { ttl?.let { px(it.inWholeMilliseconds) } }
        return commands.set(key, value, args) == "OK"
    }

    public suspend fun getMany(vararg keys: String): Map<String, String?> {
        if (keys.isEmpty()) return emptyMap()
        return commands.mget(*keys).toList().associate { it.key to it.getValueOrElse(null) }
    }

    // ---------- 키 ----------

    /** 지운 키 개수. */
    public suspend fun delete(vararg keys: String): Long = if (keys.isEmpty()) 0 else commands.del(*keys) ?: 0

    public suspend fun exists(key: String): Boolean = (commands.exists(key) ?: 0) > 0

    public suspend fun scanKeys(cursor: String = "0", match: String? = null, count: Int = 100): RedisScanPage<List<String>> {
        val page = checkNotNull(commands.scan(ScanCursor.of(cursor), scanArgs(match, count)))
        return page.toScanPage(page.keys)
    }

    /** 키가 있어서 만료 시간을 설정했으면 true. */
    public suspend fun expire(key: String, ttl: Duration): Boolean = commands.pexpire(key, ttl.inWholeMilliseconds) == true

    /** 남은 만료 시간. 키가 없거나 만료 시간이 없으면 null. */
    public suspend fun ttl(key: String): Duration? {
        val millis = commands.pttl(key) ?: return null
        return if (millis < 0) null else millis.milliseconds
    }

    // ---------- 카운터 ----------

    public suspend fun increment(key: String, by: Long = 1): Long = commands.incrby(key, by)!!

    public suspend fun decrement(key: String, by: Long = 1): Long = commands.decrby(key, by)!!

    // ---------- 해시 ----------

    public suspend fun hashGet(key: String, field: String): String? = commands.hget(key, field)

    public suspend fun hashGetMany(key: String, vararg fields: String): Map<String, String?> =
        if (fields.isEmpty()) emptyMap() else commands.hmget(key, *fields).toList().associate { it.key to it.getValueOrElse(null) }

    public suspend fun hashIncrement(key: String, field: String, by: Long = 1): Long = checkNotNull(commands.hincrby(key, field, by))

    public suspend fun scanHash(key: String, cursor: String = "0", match: String? = null, count: Int = 100): RedisScanPage<Map<String, String>> {
        val page = checkNotNull(commands.hscan(key, ScanCursor.of(cursor), scanArgs(match, count)))
        return page.toScanPage(page.map)
    }

    public suspend fun hashSet(key: String, values: Map<String, String>) {
        if (values.isNotEmpty()) commands.hset(key, values)
    }

    public suspend fun hashGetAll(key: String): Map<String, String> =
        commands.hgetall(key).toList().associate { it.key to it.value }

    public suspend fun hashDelete(key: String, vararg fields: String): Long = if (fields.isEmpty()) 0 else commands.hdel(key, *fields) ?: 0

    // ---------- 리스트 ----------

    public suspend fun pushLeft(key: String, vararg values: String): Long = commands.lpush(key, *values) ?: 0

    public suspend fun pushRight(key: String, vararg values: String): Long = commands.rpush(key, *values) ?: 0

    public suspend fun popLeft(key: String): String? = commands.lpop(key)

    public suspend fun popRight(key: String): String? = commands.rpop(key)

    public suspend fun listLength(key: String): Long = checkNotNull(commands.llen(key))

    /** [end] 는 포함. -1 은 끝까지. */
    public suspend fun range(key: String, start: Long = 0, end: Long = -1): List<String> = commands.lrange(key, start, end)

    // ---------- 셋 ----------

    public suspend fun addToSet(key: String, vararg members: String): Long = commands.sadd(key, *members) ?: 0

    public suspend fun removeFromSet(key: String, vararg members: String): Long = commands.srem(key, *members) ?: 0

    public suspend fun members(key: String): Set<String> = commands.smembers(key).toList().toSet()

    public suspend fun setSize(key: String): Long = checkNotNull(commands.scard(key))

    public suspend fun scanSet(key: String, cursor: String = "0", match: String? = null, count: Int = 100): RedisScanPage<List<String>> {
        val page = checkNotNull(commands.sscan(key, ScanCursor.of(cursor), scanArgs(match, count)))
        return page.toScanPage(page.values)
    }

    public suspend fun isMember(key: String, member: String): Boolean = commands.sismember(key, member) == true

    // ---------- 정렬 셋 ----------

    public suspend fun addScored(key: String, member: String, score: Double): Long = commands.zadd(key, score, member) ?: 0

    public suspend fun score(key: String, member: String): Double? = commands.zscore(key, member)

    public suspend fun removeScored(key: String, vararg members: String): Long =
        if (members.isEmpty()) 0 else checkNotNull(commands.zrem(key, *members))

    public suspend fun scanScored(key: String, cursor: String = "0", match: String? = null, count: Int = 100): RedisScanPage<List<Pair<String, Double>>> {
        val page = checkNotNull(commands.zscan(key, ScanCursor.of(cursor), scanArgs(match, count)))
        return page.toScanPage(page.values.map { it.value to it.score })
    }

    /** 점수 오름차순. [end] 는 포함. */
    public suspend fun rangeByRank(key: String, start: Long = 0, end: Long = -1): List<String> = commands.zrange(key, start, end).toList()

    /** 점수 내림차순 상위 [count] 개와 점수. [count] 가 0 이하면 빈 목록을 돌려준다. */
    public suspend fun top(key: String, count: Long): List<Pair<String, Double>> {
        if (count <= 0) return emptyList()
        return commands.zrangeWithScores(key, ZRange.byIndex(0, count - 1).rev()).toList().map { it.value to it.score }
    }

    public suspend fun rangeByScore(key: String, min: Double, max: Double): List<String> =
        commands.zrange(key, ZRange.byScore(min, max)).toList()

    private fun scanArgs(pattern: String?, count: Int): ScanArgs {
        require(count > 0) { "SCAN count는 양수여야 합니다" }
        return ScanArgs().limit(count.toLong()).apply { pattern?.let { match(it) } }
    }
}
