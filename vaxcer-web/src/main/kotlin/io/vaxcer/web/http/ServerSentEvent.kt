package io.vaxcer.web.http

import kotlin.time.Duration

/**
 * Server-Sent Events 이벤트 하나. 컨트롤러가 `Flow<ServerSentEvent<T>>` 를 반환하면 `text/event-stream` 으로 보낸다.
 * [data] 가 문자열이면 그대로, 아니면 JSON 으로 쓴다.
 *
 * ```
 * @GetMapping("/prices")
 * fun prices(): Flow<ServerSentEvent<Price>> = priceFeed.map { ServerSentEvent(it, event = "price", id = it.seq.toString()) }
 * ```
 */
public data class ServerSentEvent<out T>(
    val data: T? = null,
    val event: String? = null,
    val id: String? = null,
    /** 끊겼을 때 브라우저가 다시 연결하기까지 기다릴 시간. */
    val retry: Duration? = null,
    /** `:` 로 시작하는 주석 줄. 연결 유지(heartbeat)에 쓴다. */
    val comment: String? = null,
)
