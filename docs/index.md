---
description: vaxcer 소개와 문서 목차
---

# vaxcer

어노테이션 컨트롤러와 생성자 주입으로 쓰는 Kotlin 웹 프레임워크입니다. Netty 이벤트루프와 코루틴 위에서 동작합니다. 핸들러는 `suspend fun` 이고 이벤트루프에서 실행됩니다. 블로킹 코드는 `@Blocking` 으로 표시한 것만 워커 풀로 갑니다.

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

- 의존성은 `io.github.tmp-it-play:vaxcer` 하나. 데이터베이스, Redis, 테스트, KSP 는 필요할 때 모듈을 더합니다.
- 경로 충돌, 주입 실패, 잘못된 파라미터 선언은 시작할 때 실패합니다.
- KSP 를 적용하면 빈 생성과 핸들러 호출에 리플렉션을 쓰지 않고, GraalVM 네이티브 이미지로 바로 빌드됩니다.

JDK 21 이상, Kotlin 2.4 이상에서 씁니다. 자세한 범위는 [지원 범위](/guide/getting-started#지원-범위)를 봅니다.

[시작하기](/guide/getting-started)부터 읽습니다. AI 도구에는 [llms.txt](/llms.txt) 나 [llms-full.txt](/llms-full.txt) 를 씁니다.
