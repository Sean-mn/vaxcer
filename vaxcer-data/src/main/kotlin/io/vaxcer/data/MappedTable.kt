package io.vaxcer.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlin.reflect.KClass
import kotlin.reflect.KProperty1

/** Mapped reads and PostgreSQL upserts for single or composite primary keys. */
public open class MappedTable<T : Any> @PublishedApi internal constructor(
    internal val client: DatabaseClient,
    type: KClass<T>,
    name: String,
    primaryKey: List<KProperty1<T, *>>,
    columns: Map<out KProperty1<T, *>, String>,
    json: JsonColumns<T>,
) {
    internal val mapping = TableMapping(client.dialect, name, type, primaryKey, columns, json.codecs)

    /** Maps a SQL projection with constructor property names and this table's JSON codecs. */
    public val rowMapper: RowMapper<T> = if (json.codecs.isEmpty()) RowMappers.forType(type)
        else RowMappers.create(type, json.codecs.mapKeys { it.key.name })

    /** Streams all rows in database order. Use an explicit ORDER BY when order matters. */
    public fun findAll(): Flow<T> = client.sql(mapping.selectAll).map(rowMapper).flow()

    public fun <V> findBy(property: KProperty1<T, V>, value: V): Flow<T> = find { where(property, value) }

    /** Streams rows that match all conditions in [configure]. */
    public fun find(configure: TableSelect<T>.() -> Unit): Flow<T> {
        val selection = TableSelect(mapping, client.database).apply(configure)
        val query = client.sql(selection.sql())
        selection.bind(query::bindColumn)
        val rows = query.map(rowMapper).flow()
        if (!selection.locked) return rows
        return flow {
            check(client.currentTransactionConnection() != null) { "Collect a locking query inside a transaction" }
            emitAll(rows)
        }
    }

    /**
     * Inserts the supplied values or copies the selected [update] columns from the proposed row on conflict.
     * PostgreSQL returns all mapped columns, including defaults and changes made by BEFORE triggers.
     */
    public suspend fun upsertReturning(
        update: List<KProperty1<T, *>>,
        conflict: List<KProperty1<T, *>> = mapping.keys.map { it.property },
        values: InsertValues<T>.() -> Unit,
    ): T {
        val insert = InsertValues(mapping).apply(values)
        val query = client.sql(insert.upsertSql(update, conflict))
        insert.bind(query)
        return query.map(rowMapper).one()
    }
}

/** Column values supplied to an insert. Omitted columns use database defaults. */
@TableDsl
public class InsertValues<T : Any> internal constructor(private val mapping: TableMapping<T>) {
    private val entries = linkedMapOf<TableMapping.Column<T>, Any?>()

    public fun <V> set(property: KProperty1<T, V>, value: V) {
        val column = mapping.column(property)
        column.checkValue(value)
        require(column !in entries) { "Duplicate insert value for ${property.name}" }
        entries[column] = column.encode(value)
    }

    internal fun upsertSql(update: List<KProperty1<T, *>>, conflict: List<KProperty1<T, *>>): String {
        require(mapping.dialect == Dialect.POSTGRESQL) { "upsertReturning requires PostgreSQL" }
        val target = conflict.map(mapping::column)
        val assignments = update.map(mapping::column)
        require(target.isNotEmpty() && target.distinct().size == target.size && target.all { it in entries }) {
            "Specify distinct conflict columns with insert values"
        }
        require(assignments.isNotEmpty() && assignments.distinct().size == assignments.size &&
            assignments.all { it in entries && it !in target && it !in mapping.keys }) {
            "Specify distinct update columns with insert values outside the conflict and primary keys"
        }
        return buildString {
            // Qualify the target with an alias in case its actual name is excluded.
            append("INSERT INTO ").append(mapping.tableSql).append(" AS target")
            append(entries.keys.joinToString(prefix = " (", postfix = ")") { it.sql })
            append(entries.keys.joinToString(prefix = " VALUES (", postfix = ")") { ":${it.parameter}" })
            append(target.joinToString(prefix = " ON CONFLICT (", postfix = ")") { it.sql })
            append(assignments.joinToString(prefix = " DO UPDATE SET ") { "${it.sql} = EXCLUDED.${it.sql}" })
            append(" RETURNING ").append(mapping.projection)
        }
    }

    internal fun bind(query: Query) {
        entries.forEach { (column, value) -> query.bindColumn(column.parameter, value, column.storageType) }
    }
}
