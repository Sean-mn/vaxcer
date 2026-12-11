package io.vaxcer.data

import kotlin.reflect.KClass
import kotlin.reflect.KProperty1

public enum class SortOrder { ASC, DESC }

/** Builds a SELECT with mapped conditions, ordering, and pagination. */
public class TableSelect<T : Any> internal constructor(mapping: TableMapping<T>, database: Database? = null) :
    TableWhere<T>(mapping, database) {
    private val page = SelectPage(*mapping.keys.map { it.sql }.toTypedArray())

    /** Adds a sort column. Earlier columns have higher precedence. */
    public fun orderBy(property: KProperty1<T, *>, order: SortOrder = SortOrder.ASC) {
        page.orderBy(mapping.column(property).sql, order)
    }

    /** Uses the key as the last sort column when needed to break ties. */
    public fun limit(size: Int, offset: Long = 0) {
        page.limit(size, offset)
    }

    internal fun sql(): String = mapping.selectAll + whereSql() + page.sql()

    internal fun bind(bind: (String, Any?, KClass<*>) -> Unit) {
        bindConditions(bind)
        page.bind(bind)
    }
}

internal class SelectPage(private vararg val tieBreakers: String) {
    private val ordering = linkedMapOf<String, SortOrder>()
    private var limit: Int? = null
    private var offset: Long = 0

    fun orderBy(column: String, order: SortOrder) {
        ordering[column] = order
    }

    fun limit(size: Int, offset: Long) {
        require(size >= 0 && offset >= 0) { "Limit and offset must be nonnegative" }
        this.limit = size
        this.offset = offset
    }

    fun sql(): String = buildString {
        val order = if (limit == null) ordering else LinkedHashMap(ordering).apply {
            tieBreakers.forEach { putIfAbsent(it, SortOrder.ASC) }
        }
        if (order.isNotEmpty()) {
            append(order.entries.joinToString(prefix = " ORDER BY ") { (column, direction) -> "$column $direction" })
        }
        if (limit != null) append(" LIMIT :limit OFFSET :offset")
    }

    fun bind(bind: (String, Any?, KClass<*>) -> Unit) {
        limit?.let {
            bind("limit", it, Int::class)
            bind("offset", offset, Long::class)
        }
    }
}
