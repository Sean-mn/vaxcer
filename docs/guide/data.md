---
description: R2DBC로 PostgreSQL, MySQL, MariaDB에 연결하고 SQL과 데이터 클래스로 조회하기
---

# 데이터베이스

PostgreSQL, MySQL, MariaDB에 연결하려면 `vaxcer-data`와 해당 DB의 R2DBC 드라이버를 추가하세요. 이 모듈의 커넥션 풀에서 연결을 빌려 SQL을 실행하거나, 데이터 클래스를 테이블에 매핑해 행을 읽고 쓸 수 있습니다. 조인과 집계도 지원합니다.

Redis만 쓰는 앱에는 `vaxcer-data-redis`만 추가하세요. SQL 모듈과 DB 드라이버는 필요하지 않습니다. [Redis 연결과 연산](./redis)

Kafka 메시지를 주고받으려면 `vaxcer-data-kafka`를 사용하세요. 이벤트로 SQL 조회 테이블을 갱신하려면 `vaxcer-data-kafka-projection`을 추가하세요. 이 모듈이 Kafka와 SQL 모듈을 함께 가져옵니다. [Kafka 발행·구독](./messaging) · [SQL 조회 모델 갱신](./kafka-projection)

## 데이터베이스 연결

예제는 `main` 소스 기준입니다. 각 데이터 모듈은 `application.toml`의 `vaxcer.data` 아래에서 설정을 읽습니다.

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

`vaxcer.data.datasource.url`을 설정하면 `Database`(커넥션 풀)와 `DatabaseClient`가 Vaxel로 등록됩니다. 기본 설정에서는 애플리케이션이 시작할 때 DB 연결을 확인합니다. 시작 시 연결 확인을 끄려면 `vaxcer.data.datasource.fail-fast`를 `false`로 설정하세요. 풀의 크기와 대기 시간도 설정할 수 있습니다. [데이터베이스 설정 목록](/reference/configuration#data-datasource)

## 데이터 클래스로 CRUD

`db.table()`에 테이블 이름과 기본 키 프로퍼티를 전달하고 반환값을 저장소의 프로퍼티에 보관하세요. 저장소의 메서드가 같은 매핑을 사용합니다. 예제의 `books.id`는 DB가 생성하는 기본 키입니다.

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

### 테이블과 열 매핑

주 생성자의 프로퍼티 하나가 열 하나에 대응합니다. 예를 들어 `displayName`의 기본 열 이름은 `display_name`입니다. 기존 스키마의 열 이름이 다르면 `db.table("catalog.books", Book::id, columns = mapOf(Book::displayName to "title"))`처럼 지정하세요. 테이블 이름의 점은 스키마와 테이블 등 이름의 각 부분을 구분합니다.

### 쓰기와 반환값

- `insert`에 ID를 넘기면 그 값을 저장합니다. ID가 `null`이면 해당 열을 생략하고 DB에서 생성한 키를 드라이버로 받습니다. 두 경우 모두 ID를 반환합니다. 원래 객체에도 ID가 필요하면 `book.copy(id = id)`로 복사하세요.
- `update`는 ID로 행을 찾아 키를 제외한 매핑 열을 모두 수정합니다. `null`도 저장합니다. `update`와 `deleteById`의 반환값은 드라이버가 보고한 변경 행 수입니다.
- `updateById`는 지정한 열 하나만 수정합니다. `books.updateById(id, Book::subtitle, null)`처럼 값을 지울 수 있습니다.

### 조회와 정렬

- `find`에서 여러 `where` 조건은 `AND`로 묶습니다. `null` 조건은 `IS NULL`로 변환합니다.
- `orderBy`는 호출 순서대로 적용합니다. 내림차순은 `SortOrder.DESC`로 지정하세요. `limit`을 쓸 때 정렬 조건에 기본 키가 없으면 마지막에 기본 키를 추가합니다. 다른 정렬값이 같은 행도 순서가 정해집니다.
- `findAll`과 `find`는 `Flow`를 반환합니다. 트랜잭션 안에서 읽으려면 블록 안에서 수집하세요. 복합 키 작업에는 직접 SQL이나 외부 ORM을 쓸 수 있습니다.

테이블과 제약 조건은 앱이 사용하는 마이그레이션으로 만드세요. 네이티브 이미지를 빌드할 때 리플렉션으로만 접근하는 모델은 주 생성자와 프로퍼티의 리플렉션 메타데이터도 등록해야 합니다. [네이티브 이미지](./native-image)

### 복합 조건과 집계

이 예제는 부제가 있는 책만 조회합니다. 그중 이름이 `Kotlin`으로 시작하거나 수량이 10 이상인 주문 행이 하나라도 있는 책을 찾습니다. `count`와 `find`에서 같은 조건을 사용합니다.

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

`allOf`, `anyOf`, `not`으로 조건을 중첩할 수 있습니다. 값 목록은 `whereIn(Book::id, ids)`로 전달하세요. 빈 목록은 어떤 행과도 일치하지 않습니다. 목록에 `null`이 있으면 SQL `NULL`인 행도 포함합니다. 서브쿼리는 같은 데이터베이스에서 실행합니다.

열 값별 건수는 `countBy`로 조회합니다. 아래 예제는 수량이 10 이상인 주문 행을 책별로 집계하고, 해당 행이 3개 이상인 책을 반환합니다.

```kotlin
import io.vaxcer.data.countBy

val frequent = lines.countBy(OrderLine::bookId, minimumCount = 3) {
    where(OrderLine::quantity, Comparison.GE, 10)
}.toList()
```

결과의 `value`에는 그룹을 나눈 열의 값이, `count`에는 그 그룹의 행 수(`Long`)가 들어갑니다. 열이 `null`을 허용하면 SQL `NULL`도 하나의 그룹입니다. `minimumCount`의 기본값은 1이며 결과 순서는 DB에 따릅니다.

### 두 테이블 조인

`innerJoin`과 `leftJoin`에 상대 테이블과 양쪽의 프로퍼티를 전달하세요. 같은 풀에서 타입이 같은 두 열의 값을 비교합니다. 같은 테이블을 양쪽에 전달하면 자기 조인도 할 수 있습니다.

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

각 테이블에 필터를 적용한 뒤 조인합니다. 위 `leftJoin`에서 제목이 `Kotlin`으로 시작하는 책에 수량 10 이상인 주문이 없으면 `book to null`이 남습니다. 조건을 만족하는 주문이 두 건이면 같은 책이 두 행에 나옵니다.

양쪽 모델은 각각의 열 별칭과 JSON 코덱을 사용합니다. `limit`과 `offset`은 조인 결과의 행 수에 적용됩니다. 정렬값이 같으면 양쪽 기본 키로 순서를 정합니다.

세 테이블 이상의 조인이나 CTE를 직접 작성할 때도 테이블의 열 변환을 재사용할 수 있습니다. 반환 열에는 데이터 클래스의 프로퍼티 이름이나 기본 snake_case 이름을 사용하세요. 이름을 별도로 매핑한 열은 SQL에서 별칭을 지정하세요.

```kotlin
val orderedBooks = db.sql("""
    SELECT DISTINCT b.id, b.display_name, b.subtitle
    FROM books b JOIN order_lines l ON l.book_id = b.id
    WHERE l.quantity >= :minimum
""").bind("minimum", 10).map(books.rowMapper).list()
```

### JSON 열

`vaxcer-data`의 `SqlJson`은 직렬화된 JSON 문서 하나를 나타냅니다. 프로퍼티, SQL 파라미터, 결과 타입으로 사용할 수 있습니다. Kotlin `null`은 SQL `NULL`이고 `SqlJson("null")`은 JSON 리터럴입니다. 원문의 유효성은 DB의 JSON 열이 검사합니다.

```kotlin
data class Event(val id: Long?, val payload: SqlJson?)

val events = db.table("events", Event::id)
val id = events.insert(Event(null, SqlJson("""{"user":{"name":"Ada"}}""")))
val matches = events.find { whereJsonText(Event::payload, listOf("user", "name"), "Ada") }.toList()
val document = db.sql("select payload from events where id = :id")
    .bind("id", id).mapTo<SqlJson>().one()
```

`whereJsonText`는 객체 키 경로에서 JSON 문자열을 비교합니다. 키와 검색값은 각각 바인딩됩니다. `listOf("a.b")`는 점을 포함하는 키 하나입니다. 숫자, JSON 리터럴 `null`, 누락된 키는 문자열과 일치하지 않습니다. 배열 인덱스나 DB 전용 JSON 연산자는 직접 SQL로 작성할 수 있습니다.

프로퍼티에 Kotlin 데이터 클래스나 `List<Tag>`처럼 제네릭 타입을 쓰려면 Jackson 선택 모듈을 추가하세요.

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

앱의 `JsonMapper`를 쓰려면 `json(Article::tags, mapper)`로 전달하세요. 다른 직렬화기를 쓰려면 기본 데이터 모듈의 `json(property, encode, decode)`에 변환 함수를 전달하세요. 이 코덱은 해당 테이블의 삽입, 전체·부분 수정, 조회, `rowMapper`에 적용됩니다.

객체 프로퍼티가 `null`을 허용하면 SQL `NULL`과 Jackson이 `null`로 읽은 JSON 문서 모두 Kotlin `null`이 됩니다. 두 값을 구분해야 하는 필드는 `SqlJson?`으로 선언하세요.

## 외부 ORM

Exposed와 Komapper 어댑터는 각각 `vaxcer-data`를 가져옵니다. 사용할 어댑터와 DB 드라이버를 추가하세요. 두 어댑터는 독립적으로 등록되며 기존 `vaxcer.data.datasource` 설정을 사용합니다.

### Exposed

테이블과 쿼리를 Kotlin DSL로 작성할 때 사용합니다. [Exposed의 R2DBC 연결](https://www.jetbrains.com/help/exposed/working-with-connectionfactory.html)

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

설정을 바꾸려면 `ExposedAdapter(client) { defaultR2dbcIsolationLevel = IsolationLevel.READ_COMMITTED }`를 앱의 Vaxel로 등록하세요. 기본 설정에서는 트랜잭션을 한 번만 시도합니다.

### Komapper

KSP로 데이터 클래스 매핑을 생성하고 Kotlin 타입으로 쿼리를 작성하려면 Komapper를 사용하세요. 사용하는 DB에 맞는 R2DBC 방언을 하나 추가하세요. 예제는 PostgreSQL을 사용합니다. [Komapper 엔티티 매핑](https://www.komapper.org/docs/reference/entity-class/)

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

PostgreSQL과 MariaDB 방언은 각 DB의 드라이버를 함께 가져옵니다. MariaDB의 아티팩트 이름은 `komapper-dialect-mariadb-r2dbc`입니다. MySQL에서 기존 `io.asyncer` 드라이버를 쓸 때는 다음과 같이 선언해 드라이버가 하나만 등록되도록 하세요.

```kotlin
runtimeOnly("io.asyncer:r2dbc-mysql:1.4.3")
runtimeOnly("org.komapper:komapper-dialect-mysql-r2dbc:7.0.0") {
    exclude(group = "com.github.jasync-sql", module = "jasync-r2dbc-mysql")
}
```

Komapper 세션이나 타입 매핑을 바꾸려면 같은 풀로 만든 `R2dbcDatabaseConfig`를 `KomapperAdapter(client, config)`에 전달하세요. 공유 트랜잭션은 세션의 연결 팩터리가 Vaxcer 풀이거나 R2DBC의 `Wrapped`로 그 풀을 제공할 때 실행됩니다.

### ORM과 Vaxcer의 트랜잭션 공유

`adapter.transaction`을 바깥에서 시작하세요. 그 안에서 같은 풀의 `db.sql`, `db.table`, `db.transactional`은 ORM의 활성 연결을 사용합니다. 예외가 블록 밖으로 나오면 ORM이 양쪽 변경을 함께 롤백합니다. 한 연결에서는 쿼리를 순서대로 실행하세요.

```kotlin
exposed.transaction {
    val count = Books.selectAll().count()
    db.sql("insert into book_counts (total) values (:total)").bind("total", count).execute()
}
```

기존 `db.transactional` 안에서 다른 소유자의 어댑터 트랜잭션을 시작하면 예외가 발생합니다. 각 어댑터의 `database`로 원래 ORM API에 직접 접근할 수도 있습니다. 원래 API에서 별도의 트랜잭션을 열면 Vaxcer 쿼리가 자동으로 그 연결에 참여하지 않습니다.

## SQL로 조회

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

### 파라미터 바인딩

- SQL에 `:name`으로 파라미터를 쓰면 PostgreSQL에서는 `$1`, MySQL과 MariaDB에서는 `?`로 변환합니다. 문자열 안의 역슬래시는 각 DB의 기본 설정에 따라 해석합니다.
  - PostgreSQL에서는 달러 인용 문자열(`$$...$$`, `$tag$...$tag$`), 중첩 주석, `::` 캐스트를 인식합니다.
  - MySQL과 MariaDB에서는 `#` 뒤의 줄 주석을 건너뜁니다. MySQL 드라이버는 연속된 `--`를 주석으로 읽으므로 음수를 뺄 때는 `3 - -:value`처럼 쓰세요.
- 컬렉션을 바인딩하면 `(:ids)` 자리에 원소 수만큼 파라미터를 넣습니다. enum 원소는 단일 값과 같이 이름으로 바인딩합니다. 빈 컬렉션을 전달하면 예외가 발생합니다.
- `null`을 바인딩하려면 `bindNull("email", String::class)`나 `bindNullable("email", value)`를 사용합니다.

### 결과 매핑

- `mapTo<T>()`에 데이터 클래스를 지정하면 주 생성자 파라미터와 이름이 같은 결과 열을 먼저 찾습니다. 대소문자와 `_`를 무시했을 때 후보가 하나면 `user_name`을 `userName`에 연결합니다. 후보가 여러 개면 SQL 별칭으로 구분하세요.
- `Long`, `String` 등 단순 타입을 지정하면 첫 번째 열의 값을 읽습니다. 정수로 변환할 때 소수부가 남거나 범위를 벗어나면 예외가 발생합니다.
- 직접 매핑하려면 `map { row -> User(row.get("id"), row.get("user_name"), row.getOrNull("email")) }`처럼 각 열을 읽으세요.
- `one()`은 결과가 없으면 `NoSuchElementException`을 일으킵니다. `oneOrNull()`은 이때 `null`을 반환합니다. 두 메서드 모두 결과가 두 행 이상이면 예외를 일으킵니다.

## 변경

변경한 행 수는 `execute()`로 받고, 삽입한 행의 생성 키는 `executeReturningKey`로 받으세요.

```kotlin
val updated: Long = db.sql("update users set email = :email where id = :id")
    .bind("id", id).bindNullable("email", email)
    .execute()                                       // Number of affected rows

val id: Long = db.sql("insert into users(user_name) values (:name)")
    .bind("name", name)
    .executeReturningKey("id", Long::class)          // Generated key
```

## 트랜잭션

함께 커밋해야 하는 작업을 `db.transactional` 블록에 넣으세요. Vaxcer는 `@Transactional` 어노테이션을 제공하지 않습니다.

```kotlin
suspend fun transfer(from: Long, to: Long, amount: Long) = db.transactional {
    db.sql("update accounts set balance = balance - :a where id = :id").bind("a", amount).bind("id", from).execute()
    db.sql("update accounts set balance = balance + :a where id = :id").bind("a", amount).bind("id", to).execute()
}
```

- 같은 `Database` 풀을 쓰는 클라이언트는 블록 안에서 같은 커넥션을 씁니다. 블록에서 호출한 함수에도 트랜잭션이 이어집니다.
- 블록에서 예외가 발생하면 트랜잭션을 롤백하고 예외를 호출한 쪽에 전달합니다.
- 다른 풀에서 연 트랜잭션은 독립적으로 커밋하거나 롤백합니다.
- 격리 수준과 읽기 전용 여부는 `transactional(isolation = IsolationLevel.SERIALIZABLE, readOnly = true) { }`처럼 지정합니다.
- 한 트랜잭션의 쿼리는 같은 연결에서 순서대로 실행하세요. 여러 코루틴에서 동시에 실행하지 마세요.

### R2DBC 연결 직접 사용

드라이버의 statement API나 세션 잠금이 필요하면 `db.withConnection { connection -> … }`으로 R2DBC 연결을 빌리세요. 트랜잭션 안에서는 그 트랜잭션의 연결을 받습니다. 커밋과 롤백은 바깥 `transactional` 블록에 맡기세요.

트랜잭션 밖에서 여러 작업에 같은 세션이 필요하면 콜백이 받은 `connection`으로 모든 작업을 실행하세요. 별도로 호출한 `db.sql`과 `db.transactional`은 풀에서 다른 연결을 빌릴 수 있습니다. 세션 잠금은 콜백 안에서 해제하세요. 콜백이 끝나면 프레임워크가 연결을 풀에 반환합니다.

외부 데이터 접근 라이브러리가 기존 R2DBC 연결을 받아 사용할 수 있다면, `db.transactional` 안에서 `withConnection`으로 받은 연결을 전달하세요. 외부 라이브러리도 그 연결에서 작업을 끝내고 커밋과 연결 반환을 Vaxcer에 맡겨야 합니다. 외부 라이브러리가 풀에서 새 연결을 열면 별도 트랜잭션으로 실행됩니다.

직접 어댑터를 만들 때는 외부 라이브러리가 이미 트랜잭션을 시작한 연결을 `db.withTransactionConnection(connection) { … }`에 전달할 수 있습니다. 이 블록의 Vaxcer 쿼리가 해당 연결을 사용합니다. 커밋, 롤백, 연결 반환은 외부 라이브러리가 담당합니다.
