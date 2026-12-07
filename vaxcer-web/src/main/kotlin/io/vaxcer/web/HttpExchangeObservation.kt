package io.vaxcer.web

import io.vaxcer.web.http.HttpMethod
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** 전송이 끝나거나 연결이 끊겼을 때 호출된다. route는 등록된 패턴이며 매칭 전에는 null이다. */
public fun interface HttpExchangeObserver {
    public fun finished(method: HttpMethod, route: String?, status: Int?, completed: Boolean, elapsedNanos: Long)
}

/** 전송 계층과 라우터가 하나의 요청에서 공유하는 관측 정보. */
public class HttpExchangeObservation(public val method: HttpMethod) : AbstractCoroutineContextElement(Key) {
    public val startedAt: Long = System.nanoTime()
    @Volatile public var route: String? = null
        internal set
    public var status: Int? = null

    public companion object Key : CoroutineContext.Key<HttpExchangeObservation>
}
