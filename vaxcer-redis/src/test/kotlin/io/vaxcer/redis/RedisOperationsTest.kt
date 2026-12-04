package io.vaxcer.redis

import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.BeanContainer
import io.vaxcer.core.container.BeanCreationException
import io.vaxcer.core.env.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import java.util.UUID
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RedisOperationsTest {
    private lateinit var container: GenericContainer<*>
    private lateinit var redis: Redis
    private lateinit var ops: RedisOperations
    private val url get() = "redis://${container.host}:${container.getMappedPort(6379)}/0"

    @BeforeAll
    fun start() {
        container = GenericContainer(DockerImageName.parse("redis:8-alpine"))
            .withExposedPorts(6379)
            .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*", 1))
            .also { it.start() }
        redis = Redis(RedisProperties(url))
        ops = RedisOperations(redis)
    }

    @AfterAll
    fun stop() {
        redis.close()
        container.stop()
    }

    private fun key() = "test:${UUID.randomUUID()}"

    @Test
    fun `문자열, TTL, 삭제`(): Unit = runBlocking {
        val k = key()
        assertNull(ops.get(k))
        ops.set(k, "v1")
        assertEquals("v1", ops.get(k))
        assertNull(ops.ttl(k))

        ops.set(k, "v2", ttl = 1.minutes)
        val ttl = ops.ttl(k)!!
        assertTrue(ttl > 50_000.milliseconds && ttl <= 1.minutes, "ttl=$ttl")

        assertTrue(ops.exists(k))
        assertEquals(1L, ops.delete(k))
        assertFalse(ops.exists(k))
    }

    @Test
    fun `만료되면 사라진다`(): Unit = runBlocking {
        val k = key()
        ops.set(k, "v", ttl = 100.milliseconds)
        delay(300)
        assertNull(ops.get(k))
    }

    @Test
    fun `SET NX 는 한 번만 성공한다 (동시 요청)`(): Unit = runBlocking {
        val k = key()
        val results = withContext(Dispatchers.Default) {
            (1..20).map { async { ops.setIfAbsent(k, "owner-$it", ttl = 1.minutes) } }.awaitAll()
        }
        assertEquals(1, results.count { it })
    }

    @Test
    fun `카운터는 동시 증가해도 정확하다`(): Unit = runBlocking {
        val k = key()
        withContext(Dispatchers.Default) { (1..100).map { async { ops.increment(k) } }.awaitAll() }
        assertEquals("100", ops.get(k))
        assertEquals(90L, ops.decrement(k, by = 10))
    }

    @Test
    fun `여러 키 조회`(): Unit = runBlocking {
        val a = key()
        val b = key()
        ops.set(a, "1")
        assertEquals(mapOf(a to "1", b to null), ops.getMany(a, b))
    }

    @Test
    fun `해시`(): Unit = runBlocking {
        val k = key()
        ops.hashSet(k, mapOf("name" to "kim", "age" to "20"))
        assertEquals("kim", ops.hashGet(k, "name"))
        assertEquals(mapOf("name" to "kim", "age" to "20"), ops.hashGetAll(k))
        assertEquals(1L, ops.hashDelete(k, "age"))
        assertEquals(mapOf("name" to "kim"), ops.hashGetAll(k))
    }

    @Test
    fun `리스트`(): Unit = runBlocking {
        val k = key()
        ops.pushRight(k, "b", "c")
        ops.pushLeft(k, "a")
        assertEquals(listOf("a", "b", "c"), ops.range(k))
        assertEquals("a", ops.popLeft(k))
        assertEquals("c", ops.popRight(k))
    }

    @Test
    fun `셋`(): Unit = runBlocking {
        val k = key()
        assertEquals(2L, ops.addToSet(k, "x", "y", "x"))
        assertTrue(ops.isMember(k, "x"))
        assertEquals(setOf("x", "y"), ops.members(k))
        assertEquals(1L, ops.removeFromSet(k, "x"))
    }

    @Test
    fun `정렬 셋 랭킹`(): Unit = runBlocking {
        val k = key()
        ops.addScored(k, "kim", 30.0)
        ops.addScored(k, "lee", 50.0)
        ops.addScored(k, "park", 10.0)
        assertEquals(listOf("lee" to 50.0, "kim" to 30.0), ops.top(k, 2))
        assertEquals(listOf("park", "kim", "lee"), ops.rangeByRank(k))
        assertEquals(listOf("park", "kim"), ops.rangeByScore(k, 0.0, 30.0))
        assertEquals(30.0, ops.score(k, "kim"))
    }

    @Test
    fun `RedisModule 은 redis url 로 빈을 등록하고 닫는다`() {
        assertTrue(VaxcerModule.discover().any { it is RedisModule })
        val c = BeanContainer(Environment.of("redis.url" to url))
        RedisModule().configure(c)
        c.refresh()
        try {
            runBlocking {
                val ops = c.get<RedisOperations>()
                ops.set("module:check", "ok")
                assertEquals("ok", ops.get("module:check"))
            }
        } finally {
            c.close()
        }
    }

    @Test
    fun `연결할 수 없으면 시작 시점에 실패한다`() {
        val c = BeanContainer(Environment.of("redis.url" to "redis://127.0.0.1:1", "redis.timeout" to "2s"))
        RedisModule().configure(c)
        val e = assertFailsWith<BeanCreationException> { c.refresh() }
        assertContains(e.message!!, "연결할 수 없습니다")
    }
}
