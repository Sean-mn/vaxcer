---
description: Connect to PostgreSQL, MySQL, or MariaDB over R2DBC and query with SQL or Kotlin data classes
---

# Databases

Add `vaxcer-data` and the R2DBC driver for your database to connect to PostgreSQL, MySQL, or MariaDB. Use the connection pool to run SQL or map a data class to a table to read and write rows. Table mappings also support joins and aggregates.

For a Redis-only application, add `vaxcer-data-redis`. You can omit the SQL module and database driver. [Redis connections and operations](./redis)

Use `vaxcer-data-kafka` to send and receive Kafka messages. To update a SQL read model from events, add `vaxcer-data-kafka-projection`. It brings in both the Kafka and SQL modules. [Publish and consume Kafka messages](./messaging) · [Update a SQL read model](./kafka-projection)

## Connect to a database

These examples apply to `main`. Each data module reads its settings from `vaxcer.data` in `application.toml`.

```kotlin
dependencies {
    implementation(project(":vaxcer-data"))
    runtimeOnly("org.postgresql:r2dbc-postgresql:1.1.3.RELEASE")   // Or use one of the following drivers.
    // runtimeOnly("io.asyncer:r2dbc-mysql:1.4.3")
    // runtimeOnly("org.mariadb:r2dbc-mariadb:1.4.2")
}
```

```toml
[vaxcer.data.datasource]
url = "r2dbc:postgresql://localhost:5432/app"    # A jdbc:postgresql://... URL also works.
username = "app"
password = "${DB_PASSWORD}"

[vaxcer.data.datasource.pool]
max-size = 20
```

Setting `vaxcer.data.datasource.url` registers `Database` (the connection pool) and `DatabaseClient` as Vaxels. By default, the application checks the database connection at startup. To skip the check, set `vaxcer.data.datasource.fail-fast` to `false`. You can also configure the pool size and timeouts. [Database configuration](/en/reference/configuration#data-datasource)

## CRUD with data classes

Pass the table name and primary key property to `db.table()`. Store the result in a repository property so all repository methods share the mapping. In the example, the database generates the primary key for `books.id`.

```kotlin
data class Book(val id: Long?, val displayName: String, val subtitle: String?)

@Repository
class BookRepository(db: DatabaseClient) {
    private val books = db.table("books", Book::id)

    suspend fun find(id: Long): Book? = books.findById(id)
    suspend fun create(name: String): Long = books.insert(Book(null, name, null))
    suspend fun update(book: Book): Long = books.update(book)
    suspend fun delete(id: Long): Long = books.deleteById(id)
    fun all(): Flow<Book> = books.findAll()
    fun named(name: String): Flow<Book> = books.findBy(Book::displayName, name)

    fun withoutSubtitle(size: Int, offset: Long): Flow<Book> = books.find {
        where(Book::subtitle, null)
        orderBy(Book::displayName)
        limit(size, offset)
    }

    suspend fun rename(id: Long, name: String): Long =
        books.updateById(id, Book::displayName, name)
}
```

### Map tables and columns

Each primary constructor property maps to one column. For example, `displayName` maps to `display_name` by default. If your schema uses another name, specify it explicitly, as in `db.table("catalog.books", Book::id, columns = mapOf(Book::displayName to "title"))`. Dots separate parts of a qualified table name, such as the schema and table.

### Writes and return values

- If you supply an ID to `insert`, it stores that ID. If the ID is `null`, it omits the column and obtains the generated key from the driver. Both paths return the ID. Use `book.copy(id = id)` if you need a copy of the original object with the ID set.
- `update` locates a row by ID and writes all mapped columns except the key, including `null` values. `update` and `deleteById` return the number of changed rows reported by the driver.
- `updateById` changes one column. To clear a value, pass null as in `books.updateById(id, Book::subtitle, null)`.

### Filter and sort rows

- In `find`, multiple `where` conditions are combined with `AND`. A `null` condition becomes `IS NULL`.
- `orderBy` clauses apply in call order. Use `SortOrder.DESC` for descending order. With `limit`, vaxcer appends the primary key to the sort order if it is missing. This breaks ties between rows with equal sort values.
- `findAll` and `find` return a `Flow`. Collect it inside the transaction block if the read must use that transaction. For composite keys, use SQL or an external ORM.

Create tables and constraints through your application's migrations. For native images, register reflection metadata for the primary constructor and properties of models accessed only through reflection. [Native images](./native-image)

### Combine conditions and aggregate rows

This example selects books with a subtitle and either a name starting with `Kotlin` or at least one order line with a quantity of 10 or more. Both `count` and `find` use the same condition.

```kotlin
data class OrderLine(val id: Long, val bookId: Long, val quantity: Int)

val books = db.table("books", Book::id)
val lines = db.table("order_lines", OrderLine::id)

val eligible: TableWhere<Book>.() -> Unit = {
    where(Book::subtitle, Comparison.NE, null)
    anyOf {
        like(Book::displayName, "Kotlin%")
        whereIn(Book::id, lines, OrderLine::bookId) {
            where(OrderLine::quantity, Comparison.GE, 10)
        }
    }
}

val total = books.count(eligible)
val page = books.find {
    eligible()
    orderBy(Book::displayName)
    limit(20)
}.toList()
```

Nest conditions with `allOf`, `anyOf`, and `not`. Pass a list to `whereIn(Book::id, ids)`. An empty list matches no rows. If the list contains `null`, rows with SQL `NULL` also match. Subqueries run against the same database.

Use `countBy` to count rows by column value. This example groups order lines with a quantity of at least 10 by book and returns books with at least three matching lines.

```kotlin
import io.vaxcer.data.countBy

val frequent = lines.countBy(OrderLine::bookId, minimumCount = 3) {
    where(OrderLine::quantity, Comparison.GE, 10)
}.toList()
```

Each result contains the grouping column's `value` and the row `count` as a `Long`. If the column is nullable, SQL `NULL` forms its own group. `minimumCount` defaults to 1. Result order depends on the database.

### Join two tables

Pass the other table and a property from each side to `innerJoin` or `leftJoin`. The join compares two columns of the same type on the same pool. Pass the same table on both sides for a self-join.

```kotlin
import io.vaxcer.data.innerJoin
import io.vaxcer.data.leftJoin

val purchased: Flow<Pair<Book, OrderLine>> =
    books.innerJoin(lines, Book::id, OrderLine::bookId)

val page: List<Pair<Book, OrderLine?>> = books.leftJoin(lines, Book::id, OrderLine::bookId) {
    filterLeft { like(Book::displayName, "Kotlin%") }
    filterRight { where(OrderLine::quantity, Comparison.GE, 10) }
    orderByLeft(Book::displayName)
    limit(20)
}.toList()
```

Filters apply to each table before the join. In the `leftJoin` above, a book whose title starts with `Kotlin` but has no order with a quantity of at least 10 produces `book to null`. Two matching orders produce two rows for the same book.

Each model uses its own column aliases and JSON codecs. `limit` and `offset` apply to joined rows. The primary keys of both tables break ties in the sort order.

Reuse a table's column conversions in handwritten SQL for joins across three or more tables or for common table expressions. Return columns under their data class property names or default snake_case names. Use SQL aliases for columns with custom mappings.

```kotlin
val orderedBooks = db.sql("""
    SELECT DISTINCT b.id, b.display_name, b.subtitle
    FROM books b JOIN order_lines l ON l.book_id = b.id
    WHERE l.quantity >= :minimum
""").bind("minimum", 10).map(books.rowMapper).list()
```

### JSON columns

`SqlJson` from `vaxcer-data` represents a serialized JSON document. Use it as a property, SQL parameter, or result type. Kotlin `null` maps to SQL `NULL`. `SqlJson("null")` represents a JSON literal. The database JSON column validates the document.

```kotlin
data class Event(val id: Long?, val payload: SqlJson?)

val events = db.table("events", Event::id)
val id = events.insert(Event(null, SqlJson("""{"user":{"name":"Ada"}}""")))
val matches = events.find { whereJsonText(Event::payload, listOf("user", "name"), "Ada") }.toList()
val document = db.sql("select payload from events where id = :id")
    .bind("id", id).mapTo<SqlJson>().one()
```

`whereJsonText` compares JSON strings at an object key path. The keys and the search value are bound separately. `listOf("a.b")` refers to one key containing a dot. Numbers, JSON `null`, and missing keys do not match a string. For array indexes or database-specific JSON operators, write SQL directly.

Add the optional Jackson module to use a Kotlin data class or a generic type such as `List<Tag>` for a property.

```kotlin
implementation(project(":vaxcer-data:vaxcer-data-json"))
```

```kotlin
import io.vaxcer.data.json.json

data class Tag(val name: String)
data class Article(val id: Long?, val tags: List<Tag>?)

val articles = db.table("articles", Article::id) { json(Article::tags) }
val id = articles.insert(Article(null, listOf(Tag("release"))))
val tags: List<Tag>? = articles.findById(id)?.tags
```

Pass the application's `JsonMapper` to `json(Article::tags, mapper)`. For another serializer, supply conversion functions to `json(property, encode, decode)` in the core data module. The table uses this codec for inserts, full and partial updates, queries, and `rowMapper`.

For a nullable object property, both SQL `NULL` and a JSON document that Jackson reads as `null` become Kotlin `null`. Declare the field as `SqlJson?` if you need to distinguish them.

## External ORMs

The Exposed and Komapper adapters each depend on `vaxcer-data`. Add the adapter you want and your database driver. Each adapter registers independently and uses the existing `vaxcer.data.datasource` settings.

### Exposed

Use Exposed to define tables and queries with its Kotlin DSL. [R2DBC connections in Exposed](https://www.jetbrains.com/help/exposed/working-with-connectionfactory.html)

```kotlin
dependencies {
    implementation(project(":vaxcer-data:vaxcer-data-exposed"))
    runtimeOnly("org.postgresql:r2dbc-postgresql:1.1.3.RELEASE")
}
```

```kotlin
import io.vaxcer.data.exposed.ExposedAdapter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.r2dbc.selectAll

object Books : Table("books") {
    val title = varchar("display_name", 200)
}

suspend fun titles(exposed: ExposedAdapter): List<String> = exposed.transaction {
    Books.selectAll().map { it[Books.title] }.toList()
}
```

To customize the configuration, register `ExposedAdapter(client) { defaultR2dbcIsolationLevel = IsolationLevel.READ_COMMITTED }` as an application Vaxel. The default configuration makes one transaction attempt.

### Komapper

Use Komapper to generate data class mappings with KSP and write typed queries in Kotlin. Add one R2DBC dialect for your database. This example uses PostgreSQL. [Komapper entity mapping](https://www.komapper.org/docs/reference/entity-class/)

```kotlin
plugins {
    id("com.google.devtools.ksp") version "2.3.15"
}

dependencies {
    implementation(project(":vaxcer-data:vaxcer-data-komapper"))
    runtimeOnly("org.komapper:komapper-dialect-postgresql-r2dbc:7.0.0")
    ksp("org.komapper:komapper-processor:7.0.0")
}
```

```kotlin
import io.vaxcer.data.komapper.KomapperAdapter
import org.komapper.annotation.KomapperEntity
import org.komapper.annotation.KomapperId
import org.komapper.annotation.KomapperTable
import org.komapper.core.dsl.Meta
import org.komapper.core.dsl.QueryDsl

@KomapperEntity
@KomapperTable("books")
data class CatalogBook(@KomapperId val id: Long, val displayName: String)

suspend fun byId(komapper: KomapperAdapter, id: Long): CatalogBook? = komapper.transaction {
    val books = Meta.catalogBook
    runQuery(QueryDsl.from(books).where { books.id eq id }).singleOrNull()
}
```

The PostgreSQL and MariaDB dialects include their respective drivers. The MariaDB artifact is `komapper-dialect-mariadb-r2dbc`. For MySQL with an existing `io.asyncer` driver, use the following dependency declaration so that only one driver registers.

```kotlin
runtimeOnly("io.asyncer:r2dbc-mysql:1.4.3")
runtimeOnly("org.komapper:komapper-dialect-mysql-r2dbc:7.0.0") {
    exclude(group = "com.github.jasync-sql", module = "jasync-r2dbc-mysql")
}
```

To change Komapper session settings or type mappings, pass an instance of `R2dbcDatabaseConfig` built with the same pool to `KomapperAdapter(client, config)`. Transaction sharing requires that the session's connection factory be the vaxcer pool or expose it through R2DBC's `Wrapped`.

### Share a transaction between an ORM and vaxcer

Start the outer transaction with `adapter.transaction`. Inside it, `db.sql`, `db.table`, and `db.transactional` on the same pool use the ORM's active connection. If an exception escapes the block, the ORM rolls back both sets of changes. Run queries sequentially on each connection.

```kotlin
exposed.transaction {
    val count = Books.selectAll().count()
    db.sql("insert into book_counts (total) values (:total)").bind("total", count).execute()
}
```

Starting an adapter transaction with a different owner inside `db.transactional` throws an exception. Each adapter also exposes the original ORM API through `database`. If you open a separate transaction through that API, vaxcer queries do not automatically join it.

## Query with SQL

```kotlin
data class User(val id: Long, val userName: String, val email: String?)

@Repository
class UserRepository(private val db: DatabaseClient) {
    suspend fun find(id: Long): User? =
        db.sql("select id, user_name, email from users where id = :id")
            .bind("id", id)
            .mapTo<User>()
            .oneOrNull()

    suspend fun byIds(ids: List<Long>): List<User> =
        db.sql("select * from users where id in (:ids)").bind("ids", ids).mapTo<User>().list()

    fun streamAll(): Flow<User> = db.sql("select * from users").mapTo<User>().flow()

    suspend fun count(): Long = db.sql("select count(*) from users").mapTo<Long>().one()
}
```

### Bind parameters

- Named parameters such as `:name` become `$1` on PostgreSQL and `?` on MySQL and MariaDB. Backslashes in string literals follow the database's default rules.
  - On PostgreSQL, the parser recognizes dollar-quoted strings (`$$...$$` and `$tag$...$tag$`), nested comments, and `::` casts.
  - On MySQL and MariaDB, the parser skips `#` line comments. The MySQL driver treats consecutive `--` characters as a comment. Leave a space when subtracting a negative number, as in `3 - -:value`.
- Binding a collection expands `(:ids)` to one parameter per element. Enum elements bind by name, just like scalar enums. An empty collection throws an exception.
- To bind `null`, use `bindNull("email", String::class)` or `bindNullable("email", value)`.

### Map results

- Given a data class, `mapTo<T>()` first looks for a result column with the same name as each primary constructor parameter. It can also map `user_name` to `userName` if there is one match after ignoring case and `_`. Use SQL aliases to resolve ambiguous matches.
- For scalar types such as `Long` and `String`, the mapper reads the first column. Conversion to an integer throws an exception if the value has a fractional part or is out of range.
- For an explicit mapping, read the columns yourself, as in `map { row -> User(row.get("id"), row.get("user_name"), row.getOrNull("email")) }`.
- `one()` throws `NoSuchElementException` for an empty result. `oneOrNull()` returns `null` instead. Both methods throw if the result has more than one row.

## Modify rows

Use `execute()` for the number of affected rows and `executeReturningKey` for the key generated by an insert.

```kotlin
val updated: Long = db.sql("update users set email = :email where id = :id")
    .bind("id", id).bindNullable("email", email)
    .execute()                                       // Number of affected rows

val id: Long = db.sql("insert into users(user_name) values (:name)")
    .bind("name", name)
    .executeReturningKey("id", Long::class)          // Generated key
```

## Transactions

Put operations that must commit together in a `db.transactional` block. vaxcer does not provide an `@Transactional` annotation.

```kotlin
suspend fun transfer(from: Long, to: Long, amount: Long) = db.transactional {
    db.sql("update accounts set balance = balance - :a where id = :id").bind("a", amount).bind("id", from).execute()
    db.sql("update accounts set balance = balance + :a where id = :id").bind("a", amount).bind("id", to).execute()
}
```

- Clients that use the same `Database` pool share one connection inside the block. Functions called from the block participate in the transaction.
- If an exception escapes the block, vaxcer rolls back the transaction and propagates the exception to the caller.
- Transactions opened on other pools commit or roll back independently.
- Set the isolation level and read-only flag as in `transactional(isolation = IsolationLevel.SERIALIZABLE, readOnly = true) { }`.
- Run queries sequentially on the transaction's connection. Avoid running them concurrently from multiple coroutines.

### Use an R2DBC connection directly

Borrow an R2DBC connection with `db.withConnection { connection -> … }` for driver statements or session locks. Inside a transaction, you receive that transaction's connection. Let the outer `transactional` block handle commits and rollbacks.

Outside a transaction, use the callback's `connection` for all operations that require one session. Separate calls to `db.sql` and `db.transactional` can borrow other connections. Release session locks inside the callback. vaxcer returns the connection to the pool when the callback ends.

If an external data library accepts an existing R2DBC connection, pass it the connection obtained from `withConnection` inside `db.transactional`. It must finish its work on that connection and leave the commit and connection release to vaxcer. If the library opens its own connection from the pool, its work runs in a separate transaction.

When writing an adapter, pass a connection with an active external transaction to `db.withTransactionConnection(connection) { … }`. vaxcer queries in the block use that connection. The external library handles commits, rollbacks, and connection release.
