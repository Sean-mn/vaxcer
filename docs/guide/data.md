---
description: vaxcer-data 로 PostgreSQL, MySQL, MariaDB 에 R2DBC 로 접근
---

# 데이터베이스

`vaxcer-data`는 R2DBC 커넥션 풀과 SQL 클라이언트를 제공합니다. ORM 없이 SQL을 직접 작성합니다. SQL만 사용하는 앱에는 이 모듈과 DB 드라이버만 추가하면 됩니다.

Redis만 사용하는 앱은 `vaxcer-data-redis`를 추가하면 됩니다. SQL 모듈이나 DB 드라이버를 추가할 필요가 없습니다. [Redis 연결과 연산](./redis)

Kafka 발행·구독에는 `vaxcer-data-kafka`를 사용합니다. Kafka 이벤트를 SQL 조회 테이블에 반영할 때는 `vaxcer-data-kafka-projection`을 추가하세요. 이 모듈은 Kafka와 SQL 모듈을 함께 가져옵니다. [Kafka 발행·구독](./messaging) · [Kafka SQL projection](./kafka-projection)

아래 예제는 `v1.2.0` 이후의 소스 트리를 기준으로 합니다. 데이터 모듈은 `application.toml`의 `vaxcer.data` 아래에서 각자의 설정을 읽습니다.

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

- SQL에 `:name`으로 파라미터를 쓰면 PostgreSQL에서는 `$1`, MySQL과 MariaDB에서는 `?`로 변환합니다. 문자열의 역슬래시는 각 DB의 기본 설정에 따라 해석합니다.
  - PostgreSQL에서는 달러 인용 문자열(`$$...$$`, `$tag$...$tag$`), 중첩 주석, `::` 캐스트를 인식합니다.
  - MySQL과 MariaDB에서는 `#` 뒤의 줄 주석을 건너뜁니다. MySQL 드라이버는 연속된 `--`를 주석으로 읽으므로 음수를 뺄 때는 `3 - -:value`처럼 쓰세요.
- 컬렉션을 바인딩하면 `(:ids)` 자리에 원소 수만큼 파라미터를 넣습니다. enum 원소는 단일 값과 같이 이름으로 바인딩합니다. 빈 컬렉션을 전달하면 예외가 발생합니다.
- `null`을 바인딩하려면 `bindNull("email", String::class)`나 `bindNullable("email", value)`를 사용합니다.
- `mapTo<T>()`는 데이터 클래스의 주 생성자 파라미터와 이름이 정확히 같은 결과 컬럼을 우선합니다. 대소문자와 `_`를 무시했을 때 후보가 하나면 `user_name`을 `userName`에 연결할 수 있습니다. 후보가 여러 개면 SQL 별칭으로 구분하세요. 단순 타입(`Long`, `String` 등)을 지정하면 첫 번째 컬럼 값을 읽습니다. 정수 타입으로 변환할 때 소수부가 남거나 범위를 벗어나면 예외가 발생합니다.
- 직접 매핑하려면 `map { row -> User(row.get("id"), row.get("user_name"), row.getOrNull("email")) }`처럼 각 컬럼을 읽습니다.
- `one()`은 결과가 없으면 `NoSuchElementException`을 일으킵니다. `oneOrNull()`은 이때 `null`을 반환합니다. 두 메서드 모두 결과가 두 행 이상이면 예외를 일으킵니다.

## 변경

```kotlin
val updated: Long = db.sql("update users set email = :email where id = :id")
    .bind("id", id).bindNullable("email", email)
    .execute()                                       // Number of affected rows

val id: Long = db.sql("insert into users(user_name) values (:name)")
    .bind("name", name)
    .executeReturningKey("id", Long::class)          // Generated key
```

## 트랜잭션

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
- 한 트랜잭션 안에서 쿼리를 여러 코루틴으로 동시에 실행하지 않습니다.

`@Transactional` 어노테이션은 없습니다.
