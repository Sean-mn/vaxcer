package io.vaxcer.runtime

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.slf4j.MDCContext
import kotlinx.coroutines.withContext
import org.slf4j.MDC

/** 요청마다 MDC 에 넣는 요청 ID 키. 로그 패턴에서 `%X{requestId}` 로 쓴다. */
public const val REQUEST_ID_MDC_KEY: String = "requestId"

/**
 * [entries] 를 MDC 에 더한 채로 [block] 을 실행한다. 코루틴이 스레드를 옮겨도 유지된다.
 *
 * 코루틴 안에서 `MDC.put` 을 직접 부르면 다음 suspend 지점 이후에 사라질 수 있으므로 이 함수를 쓴다.
 * ```
 * withLoggingContext("userId" to user.id) {
 *     log.info("주문 생성") // ... userId=42
 * }
 * ```
 */
public suspend fun <T> withLoggingContext(vararg entries: Pair<String, String>, block: suspend CoroutineScope.() -> T): T {
    val current = MDC.getCopyOfContextMap().orEmpty()
    return withContext(MDCContext(current + entries), block)
}
