package io.vaxcer.web.routing

/** 선택 모듈이 일반 라우터에 엔드포인트를 추가한다. 같은 경로에는 일반 중복 검사가 적용된다. */
public fun interface RouteContributor {
    public fun register(routes: RoutesBuilder)
}
