---
description: vaxcer-data 로 PostgreSQL, MySQL, MariaDB 에 R2DBC 로 접근
---

# 데이터베이스

`vaxcer-data` 는 R2DBC 커넥션 풀과 SQL 클라이언트를 제공합니다. ORM 은 없고 SQL 을 직접 씁니다.

```kotlin
dependencies {
    implementation("io.github.tmp-it-play:vaxcer-data:1.0.0")
    runtimeOnly("org.postgresql:r2dbc-postgresql:1.1.3.RELEASE")   // 또는 아래 중 하나
    // runtimeOnly("io.asyncer:r2dbc-mysql:1.4.3")
    // runtimeOnly("org.mariadb:r2dbc-mariadb:1.4.2")
}
```

```yaml
datasource:
  url: r2dbc:postgresql://localhost:5432/app    # jdbc:postgresql://... 도 된다
  username: app
  password: ${DB_PASSWORD}
  pool:
    max-size: 20
```

테스트는 PostgreSQL 17, MySQL 8.4, MariaDB 11.8 에서 같은 계약 테스트로 돌립니다.

`datasource.url` 이 있으면 `Database`(풀)와 `DatabaseClient` 빈이 생깁니다. 기본으로 시작할 때 연결을 확인합니다(`datasource.fail-fast`). 나머지 키는 [설정 레퍼런스](/reference/configuration#datasource-vaxcer-data).

## 조회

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

- 파라미터는 `:name`. 방언에 맞게 `$1` 이나 `?` 로 바꿉니다. 문자열 리터럴, 주석, `::` 캐스트 안의 `:` 는 건드리지 않습니다.
- 컬렉션을 바인딩하면 `(:ids)` 를 원소 수만큼 펼칩니다. 빈 컬렉션은 예외.
- `null` 은 `bindNull("email", String::class)` 나 `bindNullable("email", value)`.
- `mapTo<T>()`: data class 면 주 생성자 파라미터를 컬럼에 맞춥니다. 이름은 대소문자와 `_` 를 무시하고 비교합니다(`user_name` 과 `userName`). 단순 타입(`Long`, `String` 등)이면 첫 컬럼.
- 직접 매핑하려면 `map { row -> User(row.get("id"), row.get("user_name"), row.getOrNull("email")) }`.
- `one()` 은 결과가 없으면 `NoSuchElementException`, 둘 이상이면 예외. `oneOrNull()` 은 없으면 `null`.

## 변경

```kotlin
val updated: Long = db.sql("update users set email = :email where id = :id")
    .bind("id", id).bindNullable("email", email)
    .execute()                                       // 영향받은 행 수

val id: Long = db.sql("insert into users(user_name) values (:name)")
    .bind("name", name)
    .executeReturningKey("id", Long::class)          // 생성된 키
```

## 트랜잭션

```kotlin
suspend fun transfer(from: Long, to: Long, amount: Long) = db.transactional {
    db.sql("update accounts set balance = balance - :a where id = :id").bind("a", amount).bind("id", from).execute()
    db.sql("update accounts set balance = balance + :a where id = :id").bind("a", amount).bind("id", to).execute()
}
```

- 같은 `Database` 풀을 쓰는 클라이언트는 블록 안에서 같은 커넥션을 씁니다. 블록에서 호출한 함수에도 트랜잭션이 이어집니다.
- 예외가 나면 롤백하고 다시 던집니다.
- 다른 풀에서 연 트랜잭션은 독립적으로 커밋하거나 롤백합니다.
- `transactional(isolation = IsolationLevel.SERIALIZABLE, readOnly = true) { }`.
- 한 트랜잭션 안에서 쿼리를 여러 코루틴으로 동시에 실행하지 않습니다.

`@Transactional` 어노테이션은 없습니다.
