package io.vaxcer.data

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TableJoinTest {
    private data class Book(val id: Long, val title: String?, val data: SqlJson?)
    private data class Review(val id: Long, val bookId: Long?, val title: String?)

    private fun books(dialect: Dialect) =
        TableMapping(dialect, "books", Book::class, Book::id, mapOf(Book::title to "display name"))

    private fun reviews(dialect: Dialect) =
        TableMapping(dialect, "reviews", Review::class, Review::id, mapOf(Review::bookId to "owner"))

    @Test
    fun `a left join filters each input before matching and pages by both keys`() {
        for (dialect in Dialect.entries) {
            val join = TableJoin(books(dialect), reviews(dialect), Book::id, Review::bookId, null).apply {
                filterLeft { like(Book::title, "A%") }
                filterRight { where(Review::title, "ok") }
                orderByRight(Review::id, SortOrder.DESC)
                limit(3, 2)
            }
            val q = if (dialect == Dialect.POSTGRESQL) "\"" else "`"
            val expected = "SELECT l.|id| AS l_0, l.|display name| AS l_1, l.|data| AS l_2, " +
                "CASE WHEN r.|owner| IS NULL THEN 0 ELSE 1 END AS right_present, " +
                "r.|id| AS r_0, r.|owner| AS r_1, r.|title| AS r_2 " +
                "FROM (SELECT |id|, |display name|, |data| FROM |books| WHERE |display name| LIKE :lf0) l " +
                "LEFT JOIN (SELECT |id|, |owner|, |title| FROM |reviews| WHERE |title| = :rf0) r " +
                "ON l.|id| = r.|owner| ORDER BY r.|id| DESC, l.|id| ASC LIMIT :limit OFFSET :offset"
            assertEquals(expected.replace("|", q), join.sql(outer = true))
            assertEquals(mapOf("id" to "l_0", "title" to "l_1", "data" to "l_2"), join.left.labels)
            assertEquals(mapOf("id" to "r_0", "bookid" to "r_1", "title" to "r_2"), join.right.labels)
        }
    }

    @Test
    fun `an unfiltered self join uses two aliases of the same mapped table`() {
        val table = reviews(Dialect.MYSQL)
        val join = TableJoin(table, table, Review::bookId, Review::id, null)
        assertEquals(
            "SELECT ${join.left.sql}, ${join.right.sql} FROM `reviews` l INNER JOIN `reviews` r ON l.`owner` = r.`id`",
            join.sql(outer = false),
        )
    }

    @Test
    fun `join keys must have the same scalar type`() {
        val table = books(Dialect.POSTGRESQL)
        assertFailsWith<IllegalArgumentException> { TableJoin(table, table, Book::id, Book::title, null) }
        assertFailsWith<IllegalArgumentException> { TableJoin(table, table, Book::data, Book::data, null) }
    }

    @Test
    fun `group counts apply row filters before grouping and the count threshold after it`() {
        val table = books(Dialect.POSTGRESQL)
        val where = TableWhere(table, null).apply { where(Book::id, Comparison.GT, 5L) }
        val sql = "SELECT \"display name\" AS group_value, COUNT(*) AS group_count FROM \"books\" " +
            "WHERE \"id\" > :f0 GROUP BY \"display name\""
        assertEquals(sql, where.groupCountSql(table.column(Book::title), 1))
        assertEquals("$sql HAVING COUNT(*) >= :minimumCount", where.groupCountSql(table.column(Book::title), 2))
        assertFailsWith<IllegalArgumentException> { where.groupCountSql(table.column(Book::title), 0) }
        assertFailsWith<IllegalArgumentException> { where.groupCountSql(table.column(Book::data), 1) }
    }
}
