package io.vaxcer.data

import io.vaxcer.data.NamedSql.Binding
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NamedSqlTest {
    private fun render(sql: String, dialect: Dialect, vararg values: Pair<String, Any>) =
        NamedSql(sql).render(dialect, values.associate { (k, v) -> k to Binding.Value(v) })

    @Test
    fun `placeholders follow the SQL dialect`() {
        val sql = "select * from t where a = :a and b = :b"
        assertEquals("select * from t where a = \$1 and b = \$2", render(sql, Dialect.POSTGRESQL, "a" to 1, "b" to 2).sql)
        assertEquals("select * from t where a = ? and b = ?", render(sql, Dialect.MYSQL, "a" to 1, "b" to 2).sql)
    }

    @Test
    fun `PostgreSQL reuses repeated parameters and MySQL repeats their values`() {
        val sql = "select :x, :x"
        val pg = render(sql, Dialect.POSTGRESQL, "x" to 7)
        assertEquals("select \$1, \$1", pg.sql)
        assertEquals(1, pg.arguments.size)
        val my = render(sql, Dialect.MARIADB, "x" to 7)
        assertEquals("select ?, ?", my.sql)
        assertEquals(2, my.arguments.size)
    }

    @Test
    fun `collections expand into IN lists`() {
        val r = render("select * from t where id in (:ids) and s = :s", Dialect.POSTGRESQL, "ids" to listOf(1, 2, 3), "s" to "x")
        assertEquals("select * from t where id in (\$1, \$2, \$3) and s = \$4", r.sql)
        assertEquals(listOf(1, 2, 3, "x"), r.arguments.map { (it as Binding.Value).value })
    }

    @Test
    fun `colons in literals identifiers comments and casts remain unchanged`() {
        val sql = """
            select ':no', 'it''s :no', "col:no", `b:no`, x::int, '\':no' -- :no
            /* :no */ from t where y = :yes
        """.trimIndent()
        val r = render(sql, Dialect.POSTGRESQL, "yes" to 1)
        assertEquals(setOf("yes"), NamedSql(sql).names)
        assertEquals(1, r.arguments.size)
        assertEquals(sql.replace(":yes", "\$1"), r.sql)
    }

    @Test
    fun `enums bind by name in scalar and collection parameters`() {
        val query = render(
            "select :db where :db in (:allowed)",
            Dialect.POSTGRESQL,
            "db" to Dialect.MYSQL,
            "allowed" to listOf(Dialect.POSTGRESQL, Dialect.MARIADB),
        )
        assertEquals(listOf("MYSQL", "POSTGRESQL", "MARIADB"), query.arguments.map { (it as Binding.Value).value })
    }

    @Test
    fun `missing bindings unknown bindings and empty collections fail`() {
        assertFailsWith<IllegalArgumentException> { render("select :a", Dialect.MYSQL) }
        assertFailsWith<IllegalArgumentException> { render("select :a", Dialect.MYSQL, "a" to 1, "typo" to 2) }
        assertFailsWith<IllegalArgumentException> { render("select :a", Dialect.MYSQL, "a" to emptyList<Int>()) }
    }
}
