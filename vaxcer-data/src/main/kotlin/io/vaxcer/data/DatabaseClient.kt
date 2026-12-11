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
import kotlinx.coroutines.ensureActive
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
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.reflect.KClass
import kotlin.reflect.KProperty1

/**
 * Executes SQL with suspending operations that leave the event loop free.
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
public class DatabaseClient(public val database: Database) {
    public val dialect: Dialect get() = database.dialect

    public fun sql(sql: String): Query = Query(this, NamedSql(sql, dialect))

    /** Maps a data class to a table for single-key CRUD. Column overrides use references to constructor properties. */
    public inline fun <reified T : Any, reified ID : Any> table(
        name: String,
        id: KProperty1<T, ID?>,
        columns: Map<out KProperty1<T, *>, String> = emptyMap(),
    ): EntityTable<T, ID> = EntityTable(this, T::class, ID::class, name, id, columns)

    /** Maps typed JSON properties with application-supplied codecs. */
    public inline fun <reified T : Any, reified ID : Any> table(
        name: String,
        id: KProperty1<T, ID?>,
        columns: Map<out KProperty1<T, *>, String> = emptyMap(),
        configure: JsonColumns<T>.() -> Unit,
    ): EntityTable<T, ID> = EntityTable(this, T::class, ID::class, name, id, columns, JsonColumns<T>().apply(configure))

    /** Returns the connection bound to this database in the current coroutine, if any. */
    public suspend fun currentTransactionConnection(): Connection? =
        currentCoroutineContext()[TransactionContext]?.connections?.get(database)

    /** Binds an already active transaction. Its owner must commit, roll back, and release [connection]. */
    public suspend fun <T> withTransactionConnection(connection: Connection, block: suspend CoroutineScope.() -> T): T {
        val connections = currentCoroutineContext()[TransactionContext]?.connections.orEmpty()
        val current = connections[database]
        if (current === connection) return coroutineScope(block)
        check(current == null) { "A different transaction is already active for this database" }
        return withContext(TransactionContext(connections + (database to connection)), block)
    }

    /**
     * Runs all queries in [block] in one transaction. On failure, rolls back and rethrows the exception.
     * Joins the current transaction if it belongs to the same database.
     *
     * Run queries sequentially inside the block. A transaction uses one connection.
     */
    public suspend fun <T> transactional(
        isolation: IsolationLevel? = null,
        readOnly: Boolean = false,
        block: suspend CoroutineScope.() -> T,
    ): T {
        if (currentTransactionConnection() != null) return coroutineScope(block)
        return withConnection { runTransaction(it, isolation, readOnly, callerOwnsConnection = false, block) }
    }

    /**
     * Runs a transaction on a caller-supplied [connection] from this database. The caller retains the connection.
     * Supply an idle connection in auto-commit mode and use it sequentially. After commit or rollback,
     * this method restores auto-commit mode. Nested calls join the transaction on the same connection.
     * Use [withTransactionConnection] when the caller already began a transaction.
     */
    public suspend fun <T> transactional(
        connection: Connection,
        isolation: IsolationLevel? = null,
        readOnly: Boolean = false,
        block: suspend CoroutineScope.() -> T,
    ): T {
        val current = currentTransactionConnection()
        if (current === connection) return coroutineScope(block)
        check(current == null) { "A different transaction is already active for this database" }
        check(connection.isAutoCommit) { "The supplied connection must be in auto-commit mode. Use withTransactionConnection for an active transaction" }
        return runTransaction(connection, isolation, readOnly, callerOwnsConnection = true, block)
    }

    private suspend fun <T> runTransaction(
        connection: Connection,
        isolation: IsolationLevel?,
        readOnly: Boolean,
        callerOwnsConnection: Boolean,
        block: suspend CoroutineScope.() -> T,
    ): T {
        currentCoroutineContext().ensureActive()
        // Finish an in-flight operation before handing a borrowed session back to its caller.
        val driverContext = if (callerOwnsConnection) NonCancellable else EmptyCoroutineContext
        val outcome = runCatching {
            withContext(driverContext) { connection.beginTransaction(definition(isolation, readOnly)).awaitFirstOrNull() }
            val result = withTransactionConnection(connection, block)
            currentCoroutineContext().ensureActive()
            withContext(driverContext) { connection.commitTransaction().awaitFirstOrNull() }
            result
        }
        val failure = outcome.exceptionOrNull()
        withContext(NonCancellable) {
            try {
                if (failure != null) connection.rollbackTransaction().awaitFirstOrNull()
                if (callerOwnsConnection && !connection.isAutoCommit) connection.setAutoCommit(true).awaitFirstOrNull()
            } catch (cleanup: Throwable) {
                if (failure == null) throw cleanup
                failure.addSuppressed(cleanup)
            }
        }
        return outcome.getOrThrow()
    }

    /**
     * Uses the active transaction's connection, or borrows a connection until [block] returns.
     * Use the supplied connection for all session-scoped work. Leave closing it to this client.
     * Inside [transactional], the surrounding transaction owns commit and rollback.
     */
    public suspend fun <T> withConnection(block: suspend (Connection) -> T): T {
        currentTransactionConnection()?.let { return block(it) }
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

/** SQL and parameter bindings for a single execution. */
public class Query internal constructor(
    private val client: DatabaseClient,
    private val named: NamedSql,
) {
    private val bindings = LinkedHashMap<String, NamedSql.Binding>()

    /** Binds a value. Collections expand into placeholders for `IN (:ids)`. Enums bind by name. */
    public fun bind(name: String, value: Any): Query = apply {
        bindings[name] = NamedSql.Binding.Value(value)
    }

    /** Binds one column value, including a driver-supported SQL array. */
    internal fun bindColumn(name: String, value: Any?, type: KClass<*>): Query = apply {
        if (value == null) bindNull(name, type)
        else bindings[name] = NamedSql.Binding.Value(value, expandCollections = false)
    }

    /** Binds SQL NULL with the [type] the driver needs. */
    public fun bindNull(name: String, type: KClass<*>): Query = apply {
        bindings[name] = NamedSql.Binding.Null(if (type.java.isEnum) String::class.java else type.javaObjectType)
    }

    /** Binds a value that can be null. */
    public inline fun <reified T : Any> bindNullable(name: String, value: T?): Query =
        if (value == null) bindNull(name, T::class) else bind(name, value)

    public fun <T : Any> map(mapper: RowMapper<T>): MappedQuery<T> = MappedQuery(this, mapper)

    /** Maps columns by constructor parameter name for data classes, or reads the first column for scalar types. */
    public fun <T : Any> mapTo(type: KClass<T>): MappedQuery<T> = MappedQuery(this, RowMappers.forType(type))

    public inline fun <reified T : Any> mapTo(): MappedQuery<T> = mapTo(T::class)

    /** Executes an INSERT, UPDATE, or DELETE and returns the number of affected rows. */
    public suspend fun execute(): Long = client.withConnection { connection ->
        // Drivers such as PostgreSQL can omit the row count for DDL. Treat a missing count as zero.
        statement(connection).execute().asFlow().fold(0L) { total, result -> total + (result.rowsUpdated.awaitFirstOrNull() ?: 0L) }
    }

    /** Executes an INSERT and returns the database-generated key. */
    public suspend fun <K : Any> executeReturningKey(column: String, type: KClass<K>): K = client.withConnection { connection ->
        val statement = statement(connection).returnGeneratedValues(column)
        var key: K? = null
        statement.execute().asFlow().collect { result ->
            result.map { row, metadata -> Row(row, metadata).getOrNull(0, type) ?: NO_KEY }.asFlow().collect { value ->
                @Suppress("UNCHECKED_CAST")
                if (key == null && value !== NO_KEY) key = value as K
            }
        }
        key ?: throw IllegalStateException("The database returned no generated key for '$column'")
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
        val rendered = named.render(bindings)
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
    /** Streams the rows and holds the connection until collection ends. */
    public fun flow(): Flow<T> = query.rows(mapper)

    public suspend fun list(): List<T> = flow().toList()

    public suspend fun oneOrNull(): T? {
        val rows = query.rows(mapper, batchSize = 2).take(2).toList()
        check(rows.size <= 1) { "Expected at most one row but found multiple rows: $query" }
        return rows.firstOrNull()
    }

    public suspend fun one(): T = oneOrNull() ?: throw NoSuchElementException("Query returned no rows: $query")
}
