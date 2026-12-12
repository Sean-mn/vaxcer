---
description: Kafka 메시지 발행·구독과 SQL 조회 모델 갱신
---

# Kafka

- [메시지 발행과 구독](../../messaging)에는 `vaxcer-data-kafka`를 사용하세요. 일반 구독에서는 핸들러가 레코드 처리에 성공하면 다음 오프셋을 Kafka에 커밋합니다.
- [Kafka 이벤트로 SQL 조회 모델을 갱신](../../kafka-projection)할 때는 `vaxcer-data-kafka-projection`을 쓰세요. 조회 모델의 변경 내용과 다음 오프셋이 같은 DB 트랜잭션에 저장됩니다. 앱을 다시 시작하면 저장한 오프셋부터 읽습니다.
