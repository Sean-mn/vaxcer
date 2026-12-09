---
layout: home
title: 기술 문서
description: vaxcer로 Kotlin 코루틴 기반 HTTP 서버를 만들고 실행하는 방법
---

<div class="manual-intro">
<div>

# Kotlin 코루틴으로<br> HTTP 요청 처리하기 {#vaxcer}

vaxcer는 Kotlin과 Netty로 HTTP 서버를 만드는 웹 프레임워크입니다. 컨트롤러 함수에 어노테이션을 붙여 요청 경로를 지정하고, 필요한 서비스는 생성자로 받습니다. 핸들러가 일시 중단된 동안 이벤트 루프는 다른 요청을 처리합니다.

<a class="start-guide" href="./guide/getting-started">첫 애플리케이션 실행하기 →</a>

</div>
<div class="route-example">

<header>HelloController.kt</header>

```kotlin
@RestController
class HelloController {
    @GetMapping("/hello/{name}")
    suspend fun hello(
        @PathVariable name: String
    ) = mapOf(
        "message" to "Hello, $name!"
    )
}
```

<samp>GET /hello/Ada → {"message":"Hello, Ada!"}</samp>

</div>
</div>

<div class="manual-topics">
<div>

## 요청 처리

[컨트롤러](/guide/controllers)에서 HTTP 메서드와 경로를 지정하고 요청 값을 함수 파라미터로 받습니다. 서버는 시작할 때 경로 충돌과 누락된 의존성을 검사합니다.

[의존성 주입](/guide/di) · [이벤트 루프와 블로킹 코드](/guide/execution-model) · [인증과 인가](/guide/security)

</div>
<div>

## 데이터와 메시징

[SQL 데이터 접근](/guide/data), [Redis 연산](/guide/redis), [Kafka 발행·구독](/guide/messaging)에 필요한 모듈을 선택하세요.

[Kafka에서 SQL 조회 모델 만들기](/guide/kafka-projection)

</div>
<div>

## 빌드와 운영

[KSP](/guide/ksp)로 컴파일할 때 핸들러 호출 코드를 생성하세요. 실행 파일을 배포하려면 [GraalVM 네이티브 이미지 빌드 방법](/guide/native-image)을 참고하세요.

[버전별 실행 요건](/guide/getting-started) · [설정 레퍼런스](/reference/configuration) · [Prometheus 메트릭](/guide/metrics)

</div>
</div>

이 사이트의 설정과 모듈 구성은 `main` 소스 기준입니다. 배포판 `1.2.1`을 사용한다면 [해당 버전의 문서](https://github.com/vaxcer/vaxcer/tree/v1.2.1/docs)를 확인하세요.

AI 도구에서 읽을 수 있는 [문서 목록](/llms.txt)과 [전체 본문](/llms-full.txt)도 제공합니다.
