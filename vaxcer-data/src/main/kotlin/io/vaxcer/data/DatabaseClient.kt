package io.vaxcer.data

import io.r2dbc.spi.Connection
import io.r2dbc.spi.IsolationLevel
import io.r2dbc.spi.Option
import io.r2dbc.spi.Statement
import io.r2dbc.spi.TransactionDefinition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.fold
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.reactive.awaitFirstOrNull
import kotlinx.coroutines.reactive.awaitSingle
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.reflect.KClass

/**
 * SQL 실행 진입점. 모든 메서드는 suspend 이며 이벤트루프를 막지 않는다.
 *
 * ```
 * val user = db.sql("select * from users where id = :id").bind("id", id).mapTo<User>().oneOrNull()
 * val ids = db.sql("select id from users where status in (:statuses)").bind("statuses", listOf("A", "B")).mapTo<Long>().list()
 * db.transactional {
 *     db.sql("update accounts set balance = balance - :amount where id = :from")...execute()
 *     db.sql("update accounts set balance = balance + :amount where id = :to")...execute()
 * }
 * ```
 */
public class DatabaseClient(private val database: Database) {
    public val dialect: Dialect get() = database.dialect

    public fun sql(sql: String): Query = Query(this, NamedSql(sql))

    /**
     * [block] 안의 모든 쿼리를 한 트랜잭션으로 실행한다. 예외가 나면 롤백하고 다시 던진다.
     * 이미 트랜잭션 안이면 그 트랜잭션에 참여한다.
     *
     * 블록 안에서 여러 코루틴으로 쿼리를 동시에 실행하지 않는다. 한 트랜잭션은 커넥션 하나를 쓴다.
     */
    public suspend fun <T> transactional(
        isolation: IsolationLevel? = null,
        readOnly: Boolean = false,
        block: suspend CoroutineScope.() -> T,
    ): T {
        val connections = currentCoroutineContext()[TransactionContext]?.connections.orEmpty()
        if (database in connections) return coroutineScope(block)

        val connection = database.connectionFactory.create().awaitSingle()
        try {
            connection.beginTransaction(definition(isolation, readOnly)).awaitFirstOrNull()
            val result = withContext(TransactionContext(connections + (database to connection)), block)
            connection.commitTransaction().awaitFirstOrNull()
            return result
        } catch (e: Throwable) {
            withContext(NonCancellable) {
                runCatching { connection.rollbackTransaction().awaitFirstOrNull() }.onFailure { e.addSuppressed(it) }
            }
            throw e
        } finally {
            withContext(NonCancellable) { runCatching { connection.close().awaitFirstOrNull() } }
        }
    }

    /** 현재 트랜잭션의 커넥션, 없으면 풀에서 하나 빌렸다가 돌려준다. */
    internal suspend fun <T> withConnection(block: suspend (Connection) -> T): T {
        currentCoroutineContext()[TransactionContext]?.connections?.get(database)?.let { return block(it) }
        val connection = database.connectionFactory.create().awaitSingle()
        try {
            return block(connection)
        } finally {
            withContext(NonCancellable) { runCatching { connection.close().awaitFirstOrNull() } }
        }
    }

    private fun definition(isolation: IsolationLevel?, readOnly: Boolean) = object : TransactionDefinition {
        @Suppress("UNCHECKED_CAST")
        override fun <T : Any?> getAttribute(option: Option<T>): T? = when (option) {
            TransactionDefinition.ISOLATION_LEVEL -> isolation as T?
            TransactionDefinition.READ_ONLY -> (if (readOnly) true else null) as T?
            else -> null
        }
    }

    private class TransactionContext(val connections: Map<Database, Connection>) :
        AbstractCoroutineContextElement(TransactionContext) {
        companion object Key : CoroutineContext.Key<TransactionContext>
    }
}

/** 실행 전의 SQL 과 바인딩. 한 번 만들어 한 번 실행한다. */
public class Query internal constructor(
    private val client: DatabaseClient,
    private val named: NamedSql,
) {
    private val bindings = LinkedHashMap<String, NamedSql.Binding>()

    /** 값을 바인딩한다. 컬렉션은 `IN (:ids)` 처럼 펼쳐진다. enum 은 이름으로 들어간다. */
    public fun bind(name: String, value: Any): Query = apply {
        bindings[name] = NamedSql.Binding.Value(if (value is Enum<*>) value.name else value)
    }

    /** NULL 을 바인딩한다. DB 가 타입을 알아야 해서 [type] 이 필요하다. */
    public fun bindNull(name: String, type: KClass<*>): Query = apply {
        bindings[name] = NamedSql.Binding.Null(if (type.java.isEnum) String::class.java else type.javaObjectType)
    }

    /** null 일 수 있는 값. */
    public inline fun <reified T : Any> bindNullable(name: String, value: T?): Query =
        if (value == null) bindNull(name, T::class) else bind(name, value)

    public fun <T : Any> map(mapper: RowMapper<T>): MappedQuery<T> = MappedQuery(this, mapper)

    /** data class(컬럼 이름으로 생성자 파라미터 매핑)나 단순 타입(첫 컬럼)으로 매핑한다. */
    public fun <T : Any> mapTo(type: KClass<T>): MappedQuery<T> = MappedQuery(this, RowMappers.forType(type))

    public inline fun <reified T : Any> mapTo(): MappedQuery<T> = mapTo(T::class)

    /** INSERT/UPDATE/DELETE 를 실행하고 영향받은 행 수를 돌려준다. */
    public suspend fun execute(): Long = client.withConnection { connection ->
        // DDL 등은 영향받은 행 수를 보내지 않는 드라이버가 있다 (PostgreSQL). 그때는 0 으로 친다.
        statement(connection).execute().asFlow().fold(0L) { total, result -> total + (result.rowsUpdated.awaitFirstOrNull() ?: 0L) }
    }

    /** INSERT 를 실행하고 DB 가 만든 키(auto increment, serial)를 돌려준다. */
    public suspend fun <K : Any> executeReturningKey(column: String, type: KClass<K>): K = client.withConnection { connection ->
        val statement = statement(connection).returnGeneratedValues(column)
        var key: K? = null
        statement.execute().asFlow().collect { result ->
            result.map { row, metadata -> Row(row, metadata).getOrNull(0, type) ?: NO_KEY }.asFlow().collect { value ->
                @Suppress("UNCHECKED_CAST")
                if (key == null && value !== NO_KEY) key = value as K
            }
        }
        key ?: throw IllegalStateException("생성된 키 '$column' 을 받지 못했습니다")
    }

    public suspend inline fun <reified K : Any> executeReturningKey(column: String = "id"): K = executeReturningKey(column, K::class)

    internal fun <T : Any> rows(mapper: RowMapper<T>, batchSize: Int = Channel.BUFFERED): Flow<T> = flow {
        client.withConnection { connection ->
            statement(connection).execute().asFlow().collect { result ->
                result.map { row, metadata -> mapper.map(Row(row, metadata)) }.asFlow().buffer(batchSize).collect { emit(it) }
            }
        }
    }

    private fun statement(connection: Connection): Statement {
        val rendered = named.render(client.dialect, bindings)
        val statement = connection.createStatement(rendered.sql)
        rendered.arguments.forEachIndexed { index, binding ->
            when (binding) {
                is NamedSql.Binding.Value -> statement.bind(index, binding.value)
                is NamedSql.Binding.Null -> statement.bindNull(index, binding.type)
            }
        }
        return statement
    }

    override fun toString(): String = named.sql

    private companion object {
        val NO_KEY = Any()
    }
}

public class MappedQuery<T : Any> internal constructor(
    private val query: Query,
    private val mapper: RowMapper<T>,
) {
    /** 결과를 스트리밍한다. 수집하는 동안 커넥션을 붙잡고 있다. */
    public fun flow(): Flow<T> = query.rows(mapper)

    public suspend fun list(): List<T> = flow().toList()

    public suspend fun oneOrNull(): T? {
        val rows = query.rows(mapper, batchSize = 2).take(2).toList()
        check(rows.size <= 1) { "결과가 2행 이상입니다. 0행이나 1행이어야 합니다: $query" }
        return rows.firstOrNull()
    }

    public suspend fun one(): T = oneOrNull() ?: throw NoSuchElementException("결과가 없습니다: $query")
}
