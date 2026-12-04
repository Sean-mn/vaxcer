# vaxcer

Kotlin 코루틴과 Netty 위에서 Spring MVC 방식으로 쓰는 논블로킹 웹 프레임워크.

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

JDK 21 이상. MIT 라이선스.
