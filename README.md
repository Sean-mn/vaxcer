# vaxcer

[![Maven Central 배포 버전](https://img.shields.io/maven-central/v/io.github.tmp-it-play/vaxcer?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.tmp-it-play/vaxcer)
[![JDK 25 이상](https://img.shields.io/badge/JDK-25%2B-blue)](docs/guide/getting-started.md#지원-범위)
[![Kotlin 2.4 이상](https://img.shields.io/badge/Kotlin-2.4%2B-7F52FF)](docs/guide/getting-started.md#지원-범위)
[![MIT 라이선스](https://img.shields.io/badge/License-MIT-green)](LICENSE)

vaxcer는 Kotlin 코루틴과 Netty를 사용하는 논블로킹 웹 프레임워크입니다. 어노테이션으로 요청을 처리할 함수를 지정하고, 컨트롤러에 필요한 객체는 생성자로 주입합니다.

컨테이너가 관리하는 객체를 Vaxel(백셀)이라고 합니다. 클래스 스캔과 팩토리 메서드 등록은 [의존성 주입 가이드](docs/guide/di.md)에서 설명합니다.

현재 소스의 최소 실행 버전은 Java 25입니다. 아래 배포 버전 `1.2.0`은 Java 21 이상에서 실행할 수 있습니다.

```kotlin
implementation("io.github.tmp-it-play:vaxcer:1.2.0")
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

[사용 가이드](https://tmp-it-play.github.io/vaxcer/)
