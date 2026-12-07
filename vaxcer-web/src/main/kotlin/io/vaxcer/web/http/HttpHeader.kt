package io.vaxcer.web.http

/** 표준 HTTP 헤더 이름. 사용자 정의 헤더는 문자열로 지정한다. */
public enum class HttpHeader(private val wireName: String?) {
    ACCEPT(HttpHeaders.ACCEPT),
    ACCEPT_ENCODING("Accept-Encoding"),
    ACCEPT_LANGUAGE("Accept-Language"),
    ALLOW(HttpHeaders.ALLOW),
    AUTHORIZATION("Authorization"),
    CACHE_CONTROL("Cache-Control"),
    CONTENT_DISPOSITION("Content-Disposition"),
    CONTENT_ENCODING("Content-Encoding"),
    CONTENT_LENGTH(HttpHeaders.CONTENT_LENGTH),
    CONTENT_TYPE(HttpHeaders.CONTENT_TYPE),
    COOKIE("Cookie"),
    ETAG("ETag"),
    HOST("Host"),
    IF_NONE_MATCH("If-None-Match"),
    LOCATION(HttpHeaders.LOCATION),
    ORIGIN("Origin"),
    RETRY_AFTER("Retry-After"),
    SET_COOKIE("Set-Cookie"),
    USER_AGENT("User-Agent"),
    VARY("Vary"),
    WWW_AUTHENTICATE("WWW-Authenticate"),

    /** `@RequestHeader`에서 지정한 문자열이나 파라미터 이름을 사용한다. */
    PARAMETER_NAME(null);

    public val fieldName: String
        get() = requireNotNull(wireName) { "PARAMETER_NAME은 @RequestHeader에서만 사용할 수 있습니다" }
}
