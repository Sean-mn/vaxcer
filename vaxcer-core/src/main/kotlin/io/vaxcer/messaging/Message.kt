package io.vaxcer.messaging

/** 값이 null인 메시지도 전송할 수 있다. Kafka의 압축 토픽에서는 이 값이 삭제를 나타낸다. */
public class Message(
    public val payload: ByteArray?,
    public val key: ByteArray? = null,
    public val headers: List<MessageHeader> = emptyList(),
)

/** 같은 이름의 헤더를 여러 번 쓸 수 있다. */
public class MessageHeader(public val name: String, public val value: ByteArray?)

public fun interface MessagePublisher {
    /** 브로커가 받았다고 응답하면 반환한다. */
    public suspend fun publish(destination: String, message: Message)
}

/** 같은 그룹의 인스턴스들이 작업을 나눈다. 실패나 재할당으로 메시지를 다시 받을 수 있다. */
public interface MessageSubscription {
    public val destination: String
    public val group: String
    public suspend fun handle(message: Message)
}

/** 등록된 구독별 처리 결과. 시간은 메시지 생성부터 처리 성공까지의 밀리초다. */
public interface MessageObserver {
    public fun processed(group: String, destination: String, recordAgeMillis: Long?)
    public fun failed(group: String, destination: String)
}

/** 파티션의 읽을 수 있는 끝과 처리 위치의 차이. 할당이 끝나면 [offsetDistance]는 null이다. */
public fun interface SubscriptionLagObserver {
    public fun lag(group: String, destination: String, partition: Int, offsetDistance: Long?)
}
