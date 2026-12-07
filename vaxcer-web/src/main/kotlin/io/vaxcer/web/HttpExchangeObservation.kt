package io.vaxcer.web

import io.vaxcer.web.http.HttpMethod
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Called when the response finishes or the connection closes. The route is the registered pattern, or null before a match. */
public fun interface HttpExchangeObserver {
    public fun finished(method: HttpMethod, route: String?, status: Int?, completed: Boolean, elapsedNanos: Long)
}

/** Observation data shared by the transport and router for a single request. */
public class HttpExchangeObservation(public val method: HttpMethod) : AbstractCoroutineContextElement(Key) {
    public val startedAt: Long = System.nanoTime()
    @Volatile public var route: String? = null
        internal set
    public var status: Int? = null

    public companion object Key : CoroutineContext.Key<HttpExchangeObservation>
}
