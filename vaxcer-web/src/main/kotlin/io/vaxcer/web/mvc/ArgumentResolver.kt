package io.vaxcer.web.mvc

import io.vaxcer.web.http.HttpRequest

/**
 * 핸들러 파라미터에 값을 넣는 방법을 정한다. Vaxel로 등록하면 기본 리졸버보다 먼저 검사된다.
 *
 * [binderFor] 는 시작 시점에 파라미터마다 한 번 호출된다. 요청마다 호출되는 것은 반환된 [ArgumentBinder] 뿐이다.
 */
public fun interface ArgumentResolver {
    /** 이 파라미터를 처리하지 않으면 null. */
    public fun binderFor(parameter: MethodParameter): ArgumentBinder?
}

public fun interface ArgumentBinder {
    /** 값을 만들 수 없으면 [io.vaxcer.web.error.BindingException] 을 던진다. */
    public suspend fun bind(request: HttpRequest): Any?

    public companion object {
        /** 기본값이 있는 파라미터에서, 기본값을 쓰라는 표시. */
        public val Missing: Any = object {
            override fun toString() = "Missing"
        }
    }
}
