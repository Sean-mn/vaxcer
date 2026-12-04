---
description: 의존성 추가, 첫 애플리케이션, 실행
---

# 시작하기

## 지원 범위

| 항목 | 범위 | 확인한 버전 |
|---|---|---|
| JDK | 21 이상 | 21, 25 (CI), 27 |
| Kotlin (사용하는 프로젝트의 컴파일러) | 2.4 이상 | 2.4.21, 2.5.0. 2.3 이하는 메타데이터 버전이 맞지 않아 컴파일되지 않습니다 |
| KSP (`vaxcer-ksp` 를 쓸 때) | 2.3.x | 2.3.15 |
| GraalVM (네이티브 이미지) | GraalVM for JDK 25 | Oracle GraalVM 25.0.4 |
| 운영체제 | JDK 가 도는 곳 | Linux, macOS |

`vaxcer` 가 가져오는 주요 의존성은 아래 버전입니다. 같은 라이브러리를 직접 쓴다면 호환되는 버전을 맞춥니다.

| 라이브러리 | 버전 |
|---|---|
| kotlinx-coroutines | 1.11.0 |
| Netty | 4.2.21.Final |
| Jackson | 3.3.0 (`tools.jackson`, Jackson 2 와 패키지가 다릅니다) |
| SLF4J | 2.x API. 구현은 앱이 고릅니다 |

1.0.0 은 KSP 없이 실행하면 컴포넌트 스캔에 JDK 25 이상이 필요합니다(ClassGraph 6 이 Java 25 바이트코드로 배포됩니다). KSP 를 쓰면 JDK 21 에서 동작합니다.

전송 계층 네이티브 라이브러리는 Linux epoll(x86_64, aarch64)과 macOS kqueue(x86_64, aarch64)가 들어 있고, 그 밖의 환경은 NIO 를 씁니다. 데이터베이스와 Redis 의 확인한 버전은 [데이터베이스](./data), [Redis](./redis) 문서에 있습니다.

## 의존성

```kotlin
// build.gradle.kts
plugins {
    kotlin("jvm") version "2.5.0"
    application
}

dependencies {
    implementation("io.github.tmp-it-play:vaxcer:1.0.0")
    runtimeOnly("ch.qos.logback:logback-classic:1.6.8") // SLF4J 구현. 다른 구현을 써도 된다
    testImplementation("io.github.tmp-it-play:vaxcer-test:1.0.0")
}
```

선택 모듈은 [데이터베이스](./data), [Redis](./redis), [KSP](./ksp) 문서를 봅니다.

## 첫 애플리케이션

```kotlin
package com.example

import io.vaxcer.runVaxcer
import io.vaxcer.core.Service
import io.vaxcer.web.annotation.*

data class Greeting(val message: String)

@Service
class GreetingService {
    fun greet(name: String) = Greeting("hello, $name")
}

@RestController
class GreetingController(private val service: GreetingService) {
    @GetMapping("/greet/{name}")
    suspend fun greet(@PathVariable name: String): Greeting = service.greet(name)
}

class App

fun main() {
    runVaxcer<App>().awaitTermination()
}
```

`runVaxcer<App>()` 은 `App` 의 패키지(`com.example`) 아래를 스캔해서 빈을 만들고, `@RestController` 를 등록한 뒤 서버를 띄웁니다. 돌려받은 `VaxcerApplication` 의 `awaitTermination()` 은 종료 신호를 받을 때까지 기다립니다.

```bash
./gradlew run
curl localhost:8080/greet/kim     # {"message":"hello, kim"}
```

## 설정 파일

`src/main/resources/application.yml`:

```yaml
server:
  port: 8080
```

키 목록은 [설정 레퍼런스](/reference/configuration). 코드에서도 지정할 수 있고, 코드 값이 설정보다 우선합니다.

```kotlin
runVaxcer<App> {
    port = 9090
    scanPackages += "com.example.shared"   // 스캔 패키지 추가
}
```

## 람다 라우트

컨트롤러 없이 함수로 라우트를 등록할 수 있습니다. 컨트롤러와 함께 써도 됩니다.

```kotlin
runVaxcer<App> {
    routes {
        get("/health") { HttpResponse.ok("UP") }
        prefix("/api") {
            get("/items/{id}") { request -> HttpResponse.ok(request.pathVariable("id")) }
        }
    }
}
```

DI 컨테이너 없이 람다 라우트만 쓰려면 `vaxcer { }` 를 씁니다.

```kotlin
fun main() {
    vaxcer {
        port = 8080
        routes { get("/hello") { HttpResponse.ok("hello") } }
    }.start().awaitTermination()
}
```

## 종료

SIGTERM 을 받으면 새 연결을 받지 않고, 처리 중인 요청을 `server.shutdown-grace-period`(기본 10s) 동안 기다린 뒤 컨테이너를 닫습니다. 직접 멈추려면 `application.stop()`.
