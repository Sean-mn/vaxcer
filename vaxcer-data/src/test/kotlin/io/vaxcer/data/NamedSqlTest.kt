package io.vaxcer.data

import io.vaxcer.data.NamedSql.Binding
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NamedSqlTest {
    private fun render(sql: String, dialect: Dialect, vararg values: Pair<String, Any>) =
        NamedSql(sql, dialect).render(values.associate { (k, v) -> k to Binding.Value(v) })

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
    fun `an array bound to one table column stays a single driver value`() {
        val tags = arrayOf("first", "second")
        val binding = Binding.Value(tags, expandCollections = false)
        val result = NamedSql("INSERT INTO books (tags) VALUES (:tags)", Dialect.POSTGRESQL).render(mapOf("tags" to binding))
        assertEquals("INSERT INTO books (tags) VALUES (\$1)", result.sql)
        assertEquals(listOf(binding), result.arguments)
    }

    @Test
    fun `PostgreSQL keeps literals casts and nested comments intact`() {
        val sql = """
            select ':no', 'it''s :no', "col:no", ':path\', e'\':no', x::int,
                   /* outer /* inner */ :no */ :yes --:no
        """.trimIndent()
        assertEquals(sql.replace(":yes", "\$1"), render(sql, Dialect.POSTGRESQL, "yes" to 1).sql)
    }

    @Test
    fun `PostgreSQL matches dollar quote tags and allows dollar signs inside identifiers`() {
        val sql = "select \$\$:no\$\$, \$body\$\$x\$:no\$x\$\$body\$, col\$tag\$, :yes"
        assertEquals(sql.replace(":yes", "\$1"), render(sql, Dialect.POSTGRESQL, "yes" to 1).sql)
    }

    @Test
    fun `MySQL and MariaDB distinguish line comments from subtraction`() {
        val sql = """
            select 'it\'s :no', `col:no`, 3--:amount # :no
            from t -- :no
            where id = :id
        """.trimIndent()
        for (dialect in listOf(Dialect.MYSQL, Dialect.MARIADB)) {
            val query = render(sql, dialect, "amount" to 2, "id" to 5)
            assertEquals(sql.replace(":amount", "?").replace(":id", "?"), query.sql)
            assertEquals(listOf(2, 5), query.arguments.map { (it as Binding.Value).value })
        }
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
