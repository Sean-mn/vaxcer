package io.vaxcer.web.http

/**
 * 프레임워크가 핸들러에 넘기는 요청. 전송 계층(Netty 등)과 무관한 추상화다.
 *
 * 보통 본문은 이미 전부 수신된 상태다([body]). 스트리밍 본문을 받는 라우트에서는 [body] 가 비어 있고
 * [bodyStream] 으로 받는 대로 읽는다.
 */
public interface HttpRequest {
    public val method: HttpMethod

    /** 디코딩되지 않은 원본 경로. 쿼리 문자열은 포함하지 않는다. */
    public val path: String

    public val headers: HttpHeaders

    public val queryParameters: Map<String, List<String>>

    /** 라우팅 결과로 채워지는 경로 변수. 디코딩된 값이다. */
    public val pathVariables: Map<String, String>

    public val body: ByteArray

    /** 스트리밍 본문을 받는 라우트에서만 있다. */
    public val bodyStream: RequestBodyStream? get() = null

    public fun pathVariable(name: String): String =
        pathVariables[name] ?: throw IllegalArgumentException("경로 변수가 없습니다: $name")

    public fun queryParameter(name: String): String? = queryParameters[name]?.firstOrNull()

    public fun bodyAsText(): String = body.toString(Charsets.UTF_8)
}
