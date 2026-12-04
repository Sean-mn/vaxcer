# vaxcer

어노테이션 컨트롤러와 생성자 주입으로 쓰는 Kotlin 코루틴, Netty 기반 논블로킹 웹 프레임워크.

```kotlin
implementation("io.github.tmp-it-play:vaxcer:1.0.0")
```

```kotlin
@RestController
class HelloController {
    @GetMapping("/hello/{name}")
    suspend fun hello(@PathVariable name: String) = mapOf("hello" to name)
}

class App

fun main() {
    runVaxcer<App>().awaitTermination()
}
```

문서: https://tmp-it-play.github.io/vaxcer/

JDK 21 이상, Kotlin 2.4 이상. MIT 라이선스.
