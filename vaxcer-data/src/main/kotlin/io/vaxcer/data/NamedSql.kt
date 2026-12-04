package io.vaxcer.data

/**
 * `:name` 파라미터가 들어간 SQL. 문자열 리터럴, 따옴표/백틱 식별자, 주석, PostgreSQL 의 `::` 캐스트는 건드리지 않는다.
 */
internal class NamedSql(val sql: String) {
    sealed interface Part {
        data class Text(val text: String) : Part
        data class Param(val name: String) : Part
    }

    val parts: List<Part> = parse(sql)
    val names: Set<String> = parts.filterIsInstance<Part.Param>().mapTo(LinkedHashSet()) { it.name }

    sealed interface Binding {
        data class Value(val value: Any) : Binding
        data class Null(val type: Class<*>) : Binding
    }

    class Rendered(val sql: String, val arguments: List<Binding>)

    /** 컬렉션 값은 `?, ?, ?` 로 펼친다. */
    fun render(dialect: Dialect, bindings: Map<String, Binding>): Rendered {
        val missing = names - bindings.keys
        require(missing.isEmpty()) { "바인딩되지 않은 파라미터: ${missing.joinToString { ":$it" }} ($sql)" }
        val unknown = bindings.keys - names
        require(unknown.isEmpty()) { "SQL 에 없는 파라미터를 바인딩했습니다: ${unknown.joinToString { ":$it" }} ($sql)" }

        val out = StringBuilder(sql.length + 16)
        val arguments = ArrayList<Binding>()
        val assigned = HashMap<String, String>()
        for (part in parts) {
            when (part) {
                is Part.Text -> out.append(part.text)
                is Part.Param -> {
                    if (dialect.reusesPlaceholders) assigned[part.name]?.let { out.append(it); continue }
                    val placeholders = expand(bindings.getValue(part.name)).joinToString(", ") { binding ->
                        arguments += binding
                        dialect.placeholder(arguments.size - 1)
                    }
                    assigned[part.name] = placeholders
                    out.append(placeholders)
                }
            }
        }
        return Rendered(out.toString(), arguments)
    }

    private fun expand(binding: Binding): List<Binding> {
        if (binding !is Binding.Value) return listOf(binding)
        val value = binding.value
        val items: Collection<*> = when (value) {
            is Collection<*> -> value
            is Array<*> -> value.asList()
            else -> return listOf(binding)
        }
        require(items.isNotEmpty()) { "빈 컬렉션은 바인딩할 수 없습니다 (IN () 은 SQL 오류다)" }
        return items.map { Binding.Value(requireNotNull(it) { "컬렉션에 null 이 들어 있습니다" }) }
    }

    private companion object {
        fun parse(sql: String): List<Part> {
            val parts = ArrayList<Part>()
            val text = StringBuilder()
            var i = 0
            fun skipQuoted(quote: Char) {
                text.append(sql[i++])
                while (i < sql.length) {
                    val c = sql[i]
                    text.append(c)
                    i++
                    if (c == quote) {
                        if (i < sql.length && sql[i] == quote) { text.append(sql[i++]); continue } // '' 이스케이프
                        return
                    }
                    if (c == '\\' && quote != '`' && i < sql.length) text.append(sql[i++]) // MySQL 의 \' 이스케이프
                }
            }
            while (i < sql.length) {
                val c = sql[i]
                when {
                    c == '\'' || c == '"' || c == '`' -> skipQuoted(c)
                    c == '-' && sql.startsWith("--", i) -> {
                        val end = sql.indexOf('\n', i).let { if (it < 0) sql.length else it }
                        text.append(sql, i, end); i = end
                    }
                    c == '/' && sql.startsWith("/*", i) -> {
                        val end = sql.indexOf("*/", i + 2).let { if (it < 0) sql.length else it + 2 }
                        text.append(sql, i, end); i = end
                    }
                    c == ':' && sql.startsWith("::", i) -> { text.append("::"); i += 2 }
                    c == ':' && i + 1 < sql.length && (sql[i + 1].isLetter() || sql[i + 1] == '_') -> {
                        var end = i + 1
                        while (end < sql.length && (sql[end].isLetterOrDigit() || sql[end] == '_')) end++
                        if (text.isNotEmpty()) { parts += Part.Text(text.toString()); text.clear() }
                        parts += Part.Param(sql.substring(i + 1, end))
                        i = end
                    }
                    else -> { text.append(c); i++ }
                }
            }
            if (text.isNotEmpty()) parts += Part.Text(text.toString())
            return parts
        }
    }
}
