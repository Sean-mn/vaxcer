package io.vaxcer.data

/** SQL dialects and their placeholder syntax for named parameters. */
public enum class Dialect(internal val driver: String) {
    POSTGRESQL("postgresql"),
    MYSQL("mysql"),
    MARIADB("mariadb");

    /** [index] starts at zero. PostgreSQL uses `$1` for the first parameter. MySQL and MariaDB use `?`. */
    internal fun placeholder(index: Int): String = if (this == POSTGRESQL) "\$${index + 1}" else "?"

    /** Whether repeated occurrences of a parameter name can share one placeholder. */
    internal val reusesPlaceholders: Boolean get() = this == POSTGRESQL

    public companion object {
        public fun fromDriver(driver: String): Dialect =
            entries.firstOrNull { it.driver.equals(driver, ignoreCase = true) }
                ?: throw IllegalArgumentException("Unsupported database driver '$driver'. Supported drivers: ${entries.joinToString { it.driver }}")
    }
}
