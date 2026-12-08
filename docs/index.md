---
layout: home
title: 기술 문서
description: vaxcer로 Kotlin 코루틴 기반 HTTP 서버를 만들고 실행하는 방법
---

<div class="manual-intro">
<div>

# Kotlin 코루틴으로<br> HTTP 요청 처리하기 {#vaxcer}

vaxcer는 Netty 기반 웹 프레임워크입니다. 어노테이션으로 경로를 지정하고 생성자로 서비스를 주입합니다. 핸들러가 일시 중단되면 이벤트 루프는 다른 요청을 처리합니다.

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

[컨트롤러](/guide/controllers)에서 경로와 파라미터를 선언합니다. 애플리케이션은 시작할 때 경로 충돌과 누락된 의존성을 검사합니다.

[의존성 주입](/guide/di) · [이벤트 루프와 블로킹 코드](/guide/execution-model) · [인증과 인가](/guide/security)

</div>
<div>

## 데이터와 메시징

[SQL 데이터 접근](/guide/data), [Redis 연산](/guide/redis), [Kafka 발행·구독](/guide/messaging)에 필요한 모듈을 선택하세요.

[Kafka에서 SQL 조회 모델 만들기](/guide/kafka-projection)

</div>
<div>

## 빌드와 운영

[KSP](/guide/ksp)로 핸들러 호출 코드를 생성하고, [GraalVM 네이티브 이미지](/guide/native-image)로 빌드할 수 있습니다.

[버전별 실행 요건](/guide/getting-started) · [설정 레퍼런스](/reference/configuration) · [Prometheus 메트릭](/guide/metrics)

</div>
</div>

AI 도구용 문서의 [목록](/llms.txt)과 [전체 본문](/llms-full.txt)을 제공합니다.
