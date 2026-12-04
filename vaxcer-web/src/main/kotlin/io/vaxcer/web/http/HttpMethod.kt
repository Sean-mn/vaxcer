package io.vaxcer.web.http

public enum class HttpMethod {
    GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS, TRACE, CONNECT;

    public companion object {
        private val byName = entries.associateBy { it.name }

        /** 지원하지 않는 메서드면 null. */
        public fun resolve(name: String): HttpMethod? = byName[name.uppercase()]
    }
}
