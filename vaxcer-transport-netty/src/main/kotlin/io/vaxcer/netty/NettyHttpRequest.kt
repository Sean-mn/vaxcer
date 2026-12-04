package io.vaxcer.netty

import io.vaxcer.web.http.HttpHeaders
import io.vaxcer.web.http.HttpMethod
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.RequestBodyStream

/** Netty 버퍼에서 복사해 온 값만 들고 있다. 원본 ByteBuf 수명과 무관하다. */
internal class NettyHttpRequest(
    override val method: HttpMethod,
    override val path: String,
    override val headers: HttpHeaders,
    override val queryParameters: Map<String, List<String>>,
    override val pathVariables: Map<String, String>,
    override val body: ByteArray,
    override val bodyStream: RequestBodyStream? = null,
) : HttpRequest {
    override fun toString(): String = "$method $path"
}
