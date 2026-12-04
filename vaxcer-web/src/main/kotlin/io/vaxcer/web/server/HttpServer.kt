package io.vaxcer.web.server

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** 전송 계층 추상화. 기본 구현은 Netty 다. */
public interface HttpServer {
    /** 실제로 바인딩된 포트. 시작 전에 읽으면 예외. 설정 포트가 0 이면 OS 가 고른 포트다. */
    public val port: Int

    public val isRunning: Boolean

    public fun start(): HttpServer

    /** 새 연결을 더 받지 않고, 진행 중인 요청을 [gracePeriod] 까지 기다린 뒤 종료한다. */
    public fun stop(gracePeriod: Duration = 10.seconds)

    /** 서버가 종료될 때까지 현재 스레드를 막는다. main 함수에서 쓴다. */
    public fun awaitTermination()
}

/** 소켓 I/O 방식. native 방식은 해당 OS 용 Netty native 의존성이 있어야 한다. */
public enum class Transport {
    /** epoll (Linux) > kqueue (macOS/BSD) > nio 순서로 쓸 수 있는 것을 고른다. io_uring 은 직접 지정해야 한다. */
    AUTO,
    NIO,
    EPOLL,
    KQUEUE,
    IO_URING,
}

public class ServerConfig(
    public val host: String = "0.0.0.0",
    public val port: Int = 8080,
    /** 0 이면 전송 계층 기본값(보통 CPU 코어 수의 2배). */
    public val ioThreads: Int = 0,
    public val maxContentLength: Int = 10 * 1024 * 1024,
    public val maxInitialLineLength: Int = 4096,
    public val maxHeaderSize: Int = 8192,
    public val installShutdownHook: Boolean = true,
    /**
     * 이벤트루프에서 코드 조각 하나가 이 시간보다 오래 실행되면 스택트레이스와 함께 경고한다. null 이면 끈다.
     * 실행 시간만 재므로 부하가 높을 뿐인 상황에서는 경고하지 않는다.
     */
    public val blockedThreadThreshold: Duration? = 200.milliseconds,
    public val transport: Transport = Transport.AUTO,
    /** 스트리밍 본문 라우트의 최대 본문 크기. 음수면 제한 없음. 일반 라우트는 [maxContentLength] 를 따른다. */
    public val maxStreamingContentLength: Long = -1,
) {
    init {
        require(port in 0..65535) { "잘못된 포트: $port" }
        require(ioThreads >= 0) { "ioThreads 는 0 이상이어야 합니다: $ioThreads" }
        require(maxContentLength > 0) { "maxContentLength 는 양수여야 합니다: $maxContentLength" }
    }
}
