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

- 서버가 시작되기 전에 스키마 변경을 적용하려면 [Flyway 마이그레이션](./flyway){#flyway}을 설정하세요.
- Kotlin 인터페이스에 쿼리를 선언하고 구현을 생성하려면 [SQL 저장소](./sql-repositories)를 사용하세요.

## Redis와 Kafka

- [Redis](../redis)에서 캐시와 키를 다루려면 `vaxcer-data-redis`를 사용하세요.
- [Kafka 메시지](../messaging)를 발행하거나 구독하려면 `vaxcer-data-kafka`를 사용하세요.
- [Kafka로 SQL 조회 모델을 갱신](../kafka-projection)하려면 `vaxcer-data-kafka-projection`을 사용하세요. 데이터 변경과 다음 오프셋을 함께 커밋합니다.

## vaxcer-data API

- [CRUD](../../reference/data-access#table-mapping){#데이터-클래스로-crud} · [열 이름](../../reference/data-access#columns){#테이블과-열-매핑} · [쓰기 결과](../../reference/data-access#writes){#쓰기와-반환값} · [필터와 정렬](../../reference/data-access#filtering){#조회와-정렬}
- [집계](../../reference/data-access#aggregates){#복합-조건과-집계} · [조인](../../reference/data-access#joins){#두-테이블-조인} · [JSON 열](../../reference/data-access#json){#json-열}
- [SQL 조회](../../reference/data-access#sql){#sql로-조회} · [파라미터 바인딩](../../reference/data-access#bindings){#파라미터-바인딩} · [결과 매핑](../../reference/data-access#results){#결과-매핑} · [변경과 생성 키](../../reference/data-access#modify-rows){#변경}
- [트랜잭션](../../reference/data-access#transactions){#트랜잭션} · [빌린 연결](../../reference/data-access#connections){#r2dbc-연결-직접-사용} · [ORM 트랜잭션](../../reference/data-access#orm-transactions){#orm과-vaxcer의-트랜잭션-공유}
