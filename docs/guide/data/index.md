---
description: SQL 데이터베이스, Redis 캐시, Kafka 메시징 모듈 선택
---

# 데이터 {#데이터베이스}

## SQL 데이터베이스 {#데이터베이스-연결}

연결 설정을 보려면 표에서 데이터베이스 이름을 선택하세요. 의존성과 쿼리 예제는 같은 행의 API 링크에서 확인할 수 있습니다.

| <span id="외부-orm">데이터베이스</span> | vaxcer | <span id="exposed">Exposed</span> | <span id="komapper">Komapper</span> |
| --- | --- | --- | --- |
| [PostgreSQL](./postgresql/) | [SQL과 테이블 매핑](./postgresql/vaxcer) | [테이블 DSL](./postgresql/exposed) | [KSP 엔티티 매핑](./postgresql/komapper) |
| [MySQL / MariaDB](./mysql-mariadb/) | [SQL과 테이블 매핑](./mysql-mariadb/vaxcer) | [테이블 DSL](./mysql-mariadb/exposed) | [KSP 엔티티 매핑](./mysql-mariadb/komapper) |

## 서버 시작 전에 Flyway 마이그레이션 실행 {#flyway}

[PostgreSQL 연결을 설정](./postgresql/)한 앱에서 Flyway를 사용하려면 다음 의존성을 추가하세요. 앱은 기존 R2DBC 드라이버로 쿼리를 실행하고, Flyway는 JDBC 드라이버로 마이그레이션을 실행합니다.

```kotlin
dependencies {
    implementation("io.github.vaxcer:vaxcer-data-flyway:1.4.0-SNAPSHOT")
    runtimeOnly("org.flywaydb:flyway-database-postgresql:13.14.0")
    runtimeOnly("org.postgresql:postgresql:42.7.15")
}
```

MySQL이나 MariaDB에서는 `org.flywaydb:flyway-mysql:13.14.0`과 해당 JDBC 드라이버(`com.mysql:mysql-connector-j:26.10.0` 또는 `org.mariadb.jdbc:mariadb-java-client:4.0.0`)를 사용하세요.

첫 마이그레이션을 `src/main/resources/db/migration/V1__create_project_roles.sql`에 저장하세요. 다음 SQL은 [복합 키로 행을 추가하고 삭제하는 예제](../../reference/data-access#writes)에서 쓸 테이블을 만듭니다.

```sql
CREATE TABLE project_roles (
    project_id BIGINT NOT NULL,
    name VARCHAR(64) NOT NULL,
    description VARCHAR(255),
    PRIMARY KEY (project_id, name)
);
```

데이터소스를 설정한 `application.toml`에 다음을 추가하세요.

```toml
[vaxcer.data.flyway]
enabled = true
```

`runVaxcer`는 HTTP 포트를 열거나 Kafka 소비자 등 워커를 시작하기 전에 새 마이그레이션을 적용합니다. 마이그레이션이 실패하면 기동을 중단합니다. Flyway는 데이터소스 설정에서 해석한 인증 정보를 사용합니다. URL에 TLS 설정이나 드라이버 옵션이 있으면 `vaxcer.data.flyway.jdbc-url`에 대응하는 JDBC 옵션을 지정하세요. 마이그레이션을 적용할 스키마는 `vaxcer.data.flyway.default-schema`로 지정합니다. [Flyway 설정](../../reference/configuration#data-flyway)

## Redis와 Kafka

- [Redis](../redis)에서 캐시와 키를 다루려면 `vaxcer-data-redis`를 사용하세요.
- [Kafka 메시지](../messaging)를 발행하거나 구독하려면 `vaxcer-data-kafka`를 사용하세요.
- [Kafka로 SQL 조회 모델을 갱신](../kafka-projection)하려면 `vaxcer-data-kafka-projection`을 사용하세요. 데이터 변경과 다음 오프셋을 함께 커밋합니다.

## vaxcer-data API

- [CRUD](../../reference/data-access#table-mapping){#데이터-클래스로-crud} · [열 이름](../../reference/data-access#columns){#테이블과-열-매핑} · [쓰기 결과](../../reference/data-access#writes){#쓰기와-반환값} · [필터와 정렬](../../reference/data-access#filtering){#조회와-정렬}
- [집계](../../reference/data-access#aggregates){#복합-조건과-집계} · [조인](../../reference/data-access#joins){#두-테이블-조인} · [JSON 열](../../reference/data-access#json){#json-열}
- [SQL 조회](../../reference/data-access#sql){#sql로-조회} · [파라미터 바인딩](../../reference/data-access#bindings){#파라미터-바인딩} · [결과 매핑](../../reference/data-access#results){#결과-매핑} · [변경과 생성 키](../../reference/data-access#modify-rows){#변경}
- [트랜잭션](../../reference/data-access#transactions){#트랜잭션} · [빌린 연결](../../reference/data-access#connections){#r2dbc-연결-직접-사용} · [ORM 트랜잭션](../../reference/data-access#orm-transactions){#orm과-vaxcer의-트랜잭션-공유}
