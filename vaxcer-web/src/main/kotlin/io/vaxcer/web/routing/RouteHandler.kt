package io.vaxcer.web.routing

import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse

/** 라우터에 등록되는 가장 낮은 수준의 핸들러. 어노테이션 컨트롤러도 결국 이것으로 변환된다. */
public fun interface RouteHandler {
    public suspend fun handle(request: HttpRequest): HttpResponse

    /** true 면 전송 계층이 본문을 모으지 않고 [HttpRequest.bodyStream] 으로 흘려준다. */
    public val streamingBody: Boolean get() = false

    public companion object {
        /** 본문을 스트리밍으로 받는 핸들러. */
        public fun streaming(handler: suspend (HttpRequest) -> HttpResponse): RouteHandler = object : RouteHandler {
            override val streamingBody: Boolean get() = true
            override suspend fun handle(request: HttpRequest): HttpResponse = handler(request)
        }
    }
}
