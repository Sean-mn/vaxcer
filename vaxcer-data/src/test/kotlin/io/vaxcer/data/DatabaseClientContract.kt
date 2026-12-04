package io.vaxcer.data

import io.r2dbc.spi.R2dbcException
import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.BeanContainer
import io.vaxcer.core.container.BeanCreationException
import io.vaxcer.core.env.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

enum class Status { ACTIVE, BLOCKED }

data class Member(
    val id: Long,
    val name: String,
    val email: String?,
    val status: Status,
    val vip: Boolean,
    val balance: BigDecimal,
    val createdAt: LocalDateTime,
    val nickname: String = "none", // 결과에 없는 컬럼은 기본값을 쓴다
)

/** 세 DB 에서 똑같이 통과해야 하는 시나리오. 하위 클래스는 컨테이너, URL, DDL 만 정한다. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class DatabaseClientContract {
    protected abstract fun createContainer(): GenericContainer<*>
    protected abstract val containerPort: Int
    protected abstract fun url(host: String, port: Int): String
    protected abstract val createTable: String

    protected lateinit var container: GenericContainer<*>
    protected lateinit var database: Database
    protected lateinit var db: DatabaseClient
    protected val url: String get() = url(container.host, container.getMappedPort(containerPort))

    private val now = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS)

    @BeforeAll
    fun start() {
        container = createContainer().also { it.start() }
        database = Database(DatabaseProperties(url, "test", "test", PoolProperties(maxSize = 5)))
        db = DatabaseClient(database)
        runBlocking {
            db.sql("drop table if exists members").execute()
            db.sql(createTable).execute()
        }
    }

    @AfterAll
    fun stop() {
        database.close()
        container.stop()
    }

    @BeforeEach
    fun clean() = runBlocking { db.sql("delete from members").execute(); Unit }

    private suspend fun insert(name: String, email: String? = "$name@example.com", status: Status = Status.ACTIVE, vip: Boolean = false): Long =
        db.sql(
            "insert into members (name, email, status, vip, balance, created_at) values (:name, :email, :status, :vip, :balance, :createdAt)",
        )
            .bind("name", name)
            .bindNullable("email", email)
            .bind("status", status)
            .bind("vip", vip)
            .bind("balance", BigDecimal("10.50"))
            .bind("createdAt", now)
            .executeReturningKey<Long>()

    private suspend fun count(): Long = db.sql("select count(*) from members").mapTo<Long>().one()

    @Test
    fun `INSERT 후 생성된 키를 받고 data class 로 조회한다`(): Unit = runBlocking {
        val first = insert("kim", vip = true)
        val second = insert("lee")
        assertTrue(second > first)

        val member = db.sql("select * from members where id = :id").bind("id", first).mapTo<Member>().one()
        assertEquals(Member(first, "kim", "kim@example.com", Status.ACTIVE, true, BigDecimal("10.50"), now), member)
    }

    @Test
    fun `NULL 바인딩과 nullable 매핑`(): Unit = runBlocking {
        val id = insert("anon", email = null)
        assertNull(db.sql("select * from members where id = :id").bind("id", id).mapTo<Member>().one().email)
        assertEquals(1L, db.sql("select count(*) from members where email is null").mapTo<Long>().one())
    }

    @Test
    fun `IN 목록 확장과 반복 파라미터`(): Unit = runBlocking {
        val a = insert("a")
        val b = insert("b")
        insert("c")
        val names = db.sql("select name from members where id in (:ids) or name = :name or email = :name order by name")
            .bind("ids", listOf(a, b))
            .bind("name", "c")
            .mapTo<String>().list()
        assertEquals(listOf("a", "b", "c"), names)
    }

    @Test
    fun `UPDATE 는 영향받은 행 수를 돌려준다`(): Unit = runBlocking {
        insert("a", vip = true)
        insert("b", vip = true)
        insert("c")
        val updated = db.sql("update members set status = :status where vip = :vip").bind("status", Status.BLOCKED).bind("vip", true).execute()
        assertEquals(2L, updated)
        assertEquals(listOf(Status.BLOCKED, Status.BLOCKED), db.sql("select status from members where vip = :v").bind("v", true).mapTo<Status>().list())
    }

    @Test
    fun `직접 매핑`(): Unit = runBlocking {
        insert("kim")
        val pair = db.sql("select name, balance from members").map { row -> row.get<String>("name") to row.get<BigDecimal>("balance") }.one()
        assertEquals("kim" to BigDecimal("10.50"), pair)
    }

    @Test
    fun `트랜잭션은 커밋되고 예외가 나면 롤백된다`(): Unit = runBlocking {
        db.transactional {
            insert("a")
            insert("b")
        }
        assertEquals(2L, count())

        assertFailsWith<IllegalStateException> {
            db.transactional {
                insert("c")
                assertEquals(3L, count()) // 같은 트랜잭션 안에서는 보인다
                error("rollback")
            }
        }
        assertEquals(2L, count())
    }

    @Test
    fun `안쪽 transactional 은 바깥 트랜잭션에 참여한다`(): Unit = runBlocking {
        assertFailsWith<IllegalStateException> {
            db.transactional {
                insert("outer")
                db.transactional { insert("inner") }
                error("바깥에서 실패")
            }
        }
        assertEquals(0L, count())
    }

    @Test
    fun `flow 를 중간에 끊어도 커넥션이 반납된다`(): Unit = runBlocking {
        repeat(5) { insert("m$it") }
        repeat(20) { // 풀 크기(5)보다 많이 반복한다. 반납이 안 되면 대기 시간 초과로 실패한다
            assertEquals(1, db.sql("select * from members").mapTo<Member>().flow().take(1).toList().size)
        }
        assertEquals(5L, count())
    }

    @Test
    fun `풀 크기보다 많은 동시 쿼리`(): Unit = runBlocking {
        withContext(Dispatchers.Default) {
            (1..40).map { async { insert("c$it") } }.awaitAll()
        }
        assertEquals(40L, count())
    }

    @Test
    fun `결과 행 수가 맞지 않으면 실패한다`(): Unit = runBlocking {
        insert("a")
        insert("b")
        assertFailsWith<IllegalStateException> { db.sql("select * from members").mapTo<Member>().oneOrNull() }
        assertFailsWith<NoSuchElementException> { db.sql("select * from members where name = :n").bind("n", "x").mapTo<Member>().one() }
    }

    data class Wrong(val id: Long, val missingColumn: String)

    @Test
    fun `매핑할 컬럼이 없으면 있는 컬럼을 알려준다`(): Unit = runBlocking {
        insert("a")
        val e = assertFailsWith<IllegalStateException> { db.sql("select id, name from members").mapTo<Wrong>().one() }
        assertContains(e.message!!, "missingColumn")
        assertContains(e.message!!, "name")
    }

    @Test
    fun `SQL 오류는 R2dbcException 으로 전달되고 커넥션은 반납된다`(): Unit = runBlocking {
        repeat(8) {
            assertFailsWith<R2dbcException> { db.sql("select * from no_such_table").mapTo<Long>().list() }
        }
        assertEquals(0L, count())
    }

    @Test
    fun `DataModule 은 datasource 설정으로 빈을 등록하고 컨테이너가 닫힐 때 풀을 닫는다`() {
        assertTrue(VaxcerModule.discover().any { it is DataModule })
        val container = BeanContainer(Environment.of("datasource.url" to url, "datasource.username" to "test", "datasource.password" to "test"))
        DataModule().configure(container)
        container.refresh()
        try {
            val client = container.get<DatabaseClient>()
            runBlocking { assertEquals(0L, client.sql("select count(*) from members").mapTo<Long>().one()) }
        } finally {
            container.close()
        }
    }

    @Test
    fun `연결할 수 없으면 시작 시점에 실패한다`() {
        val badUrl = url.replace(":${container.getMappedPort(containerPort)}/", ":1/")
        val container = BeanContainer(Environment.of("datasource.url" to badUrl, "datasource.username" to "test", "datasource.password" to "test", "datasource.pool.max-acquire-time" to "3s"))
        DataModule().configure(container)
        val e = assertFailsWith<BeanCreationException> { container.refresh() }
        assertContains(e.message!!, "연결할 수 없습니다")
    }

    protected fun logWait(regex: String) = Wait.forLogMessage(regex, 1).withStartupTimeout(Duration.ofMinutes(2))
}

class PostgresqlTest : DatabaseClientContract() {
    override val containerPort = 5432
    override fun createContainer(): GenericContainer<*> = GenericContainer(DockerImageName.parse("postgres:17-alpine"))
        .withEnv(mapOf("POSTGRES_USER" to "test", "POSTGRES_PASSWORD" to "test", "POSTGRES_DB" to "test"))
        .withExposedPorts(containerPort)
        .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*", 2).withStartupTimeout(Duration.ofMinutes(2)))
    override fun url(host: String, port: Int) = "r2dbc:postgresql://$host:$port/test"
    override val createTable = """
        create table members (
            id bigserial primary key,
            name varchar(100) not null,
            email varchar(200),
            status varchar(20) not null,
            vip boolean not null default false,
            balance numeric(12, 2) not null default 0,
            created_at timestamp not null
        )
    """.trimIndent()

    @Test
    fun `PostgreSQL 캐스트 문법과 함께 쓴다`(): Unit = runBlocking {
        assertEquals(42, db.sql("select :v::int + 1").bind("v", "41").mapTo<Int>().one())
    }

    @Test
    fun `jdbc URL 도 받는다`() {
        val jdbc = Database(DatabaseProperties(url.replace("r2dbc:", "jdbc:"), "test", "test"))
        try {
            runBlocking { assertEquals(1, DatabaseClient(jdbc).sql("select 1").mapTo<Int>().one()) }
        } finally {
            jdbc.close()
        }
    }
}

private const val MYSQL_DDL = """
    create table members (
        id bigint auto_increment primary key,
        name varchar(100) not null,
        email varchar(200),
        status varchar(20) not null,
        vip boolean not null default false,
        balance decimal(12, 2) not null default 0,
        created_at datetime(6) not null
    )
"""

class MysqlTest : DatabaseClientContract() {
    override val containerPort = 3306
    override fun createContainer(): GenericContainer<*> = GenericContainer(DockerImageName.parse("mysql:8.4"))
        .withEnv(mapOf("MYSQL_ROOT_PASSWORD" to "root", "MYSQL_DATABASE" to "test", "MYSQL_USER" to "test", "MYSQL_PASSWORD" to "test"))
        .withExposedPorts(containerPort)
        .waitingFor(logWait(".*port: 3306\\s.*"))
    override fun url(host: String, port: Int) = "r2dbc:mysql://$host:$port/test"
    override val createTable = MYSQL_DDL.trimIndent()
}

class MariadbTest : DatabaseClientContract() {
    override val containerPort = 3306
    override fun createContainer(): GenericContainer<*> = GenericContainer(DockerImageName.parse("mariadb:11.8"))
        .withEnv(mapOf("MARIADB_ROOT_PASSWORD" to "root", "MARIADB_DATABASE" to "test", "MARIADB_USER" to "test", "MARIADB_PASSWORD" to "test"))
        .withExposedPorts(containerPort)
        .waitingFor(logWait(".*port: 3306\\s.*"))
    override fun url(host: String, port: Int) = "r2dbc:mariadb://$host:$port/test"
    override val createTable = MYSQL_DDL.trimIndent()
}
