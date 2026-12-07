---
description: vaxcer 소개와 문서 목차
---

# vaxcer

vaxcer는 Kotlin 코루틴과 Netty를 사용하는 웹 프레임워크입니다. 컨트롤러에서 어노테이션으로 요청 경로를 지정하고 생성자로 의존성을 주입합니다. 일반 함수와 `suspend fun` 핸들러는 기본적으로 이벤트 루프에서 실행됩니다. `@Blocking`을 붙인 핸들러는 워커 풀에서 실행됩니다.

```kotlin
@RestController
@RequestMapping("/users")
class UserController(private val users: UserService) {
    @GetMapping("/{id}")
    suspend fun get(@PathVariable id: Long): User = users.find(id)
}

class App

fun main() {
    runVaxcer<App>().awaitTermination()
}
```

- 웹 애플리케이션을 실행하려면 `io.github.tmp-it-play:vaxcer`를 추가합니다. 데이터베이스, Redis, 테스트, KSP 모듈은 필요에 따라 추가할 수 있습니다.
- 애플리케이션은 시작할 때 경로 충돌, 누락된 의존성, 잘못 선언한 핸들러 파라미터를 검사합니다.
- KSP는 컴파일할 때 Vaxel 생성과 핸들러 호출에 필요한 코드를 만듭니다. 이 코드를 쓸 수 있는 곳에서는 리플렉션 호출을 생략합니다. GraalVM 네이티브 이미지 빌드에 필요한 메타데이터도 생성합니다.

현재 소스는 Java 25 이상과 Kotlin 2.4 이상을 지원합니다. KSP와 GraalVM을 쓴다면 [버전별 요구 사항과 테스트 환경](/guide/getting-started#지원-범위)을 확인하세요.

[첫 애플리케이션 실행하기](/guide/getting-started)

선택 모듈로 [Redis 연산](/guide/redis), [Kafka 발행·구독](/guide/messaging), [SQL 조회 모델](/guide/kafka-projection), [Prometheus 메트릭](/guide/metrics), [JWT 인증과 인가](/guide/security)를 추가할 수 있습니다.

AI 도구용 문서는 [문서 목록](/llms.txt)과 [전체 본문](/llms-full.txt) 두 가지 형식으로 제공합니다.
