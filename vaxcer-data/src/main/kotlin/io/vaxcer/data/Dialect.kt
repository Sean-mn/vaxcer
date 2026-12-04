package io.vaxcer.data

/** 지원하는 DB. 이름 있는 파라미터를 드라이버의 placeholder 로 바꾸는 방법이 다르다. */
public enum class Dialect(internal val driver: String) {
    POSTGRESQL("postgresql"),
    MYSQL("mysql"),
    MARIADB("mariadb");

    /** [index] 는 0부터. PostgreSQL 은 `$1`, MySQL/MariaDB 는 `?`. */
    internal fun placeholder(index: Int): String = if (this == POSTGRESQL) "\$${index + 1}" else "?"

    /** 같은 이름의 파라미터가 여러 번 나올 때 placeholder 를 재사용할 수 있는지. */
    internal val reusesPlaceholders: Boolean get() = this == POSTGRESQL

    public companion object {
        public fun fromDriver(driver: String): Dialect =
            entries.firstOrNull { it.driver.equals(driver, ignoreCase = true) }
                ?: throw IllegalArgumentException("지원하지 않는 DB 드라이버 '$driver' 입니다. 지원: ${entries.joinToString { it.driver }}")
    }
}
