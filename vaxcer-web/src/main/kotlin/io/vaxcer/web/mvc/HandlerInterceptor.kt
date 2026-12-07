package io.vaxcer.web.mvc

import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.full.findAnnotation

/**
 * 컨트롤러 핸들러 호출을 감싼다. [WebFilter][io.vaxcer.web.filter.WebFilter] 와 달리 라우팅 뒤에 실행되어
 * 어떤 핸들러가 불리는지([HandlerInfo]) 안다. 핸들러의 어노테이션을 보고 인증 같은 처리를 할 때 쓴다.
 * Vaxel로 등록하면 자동으로 적용되고, 순서는 `@Order` 나 `Ordered` 로 정한다.
 *
 * 람다 DSL 라우트에는 적용되지 않는다.
 */
public fun interface HandlerInterceptor {
    public suspend fun intercept(request: HttpRequest, handler: HandlerInfo, chain: HandlerChain): HttpResponse

    /** 시작 시점에 핸들러마다 한 번 호출된다. false 면 그 핸들러에는 이 인터셉터를 아예 넣지 않는다. */
    public fun appliesTo(handler: HandlerInfo): Boolean = true
}

public fun interface HandlerChain {
    public suspend fun proceed(request: HttpRequest): HttpResponse
}

public class HandlerInfo internal constructor(
    public val controller: Any,
    public val function: KFunction<*>,
    public val path: String,
) {
    public val controllerType: KClass<*> get() = controller::class

    /** 메서드에 없으면 클래스에서 찾는다. */
    public inline fun <reified A : Annotation> findAnnotation(): A? =
        function.findAnnotation<A>() ?: controllerType.findAnnotation<A>()

    override fun toString(): String = "${controllerType.simpleName}.${function.name}()"
}
