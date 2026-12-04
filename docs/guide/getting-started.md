---
description: 의존성 추가, 첫 애플리케이션, 실행
---

# 시작하기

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

선택 모듈은 [데이터베이스](./data), [Redis](./redis), [KSP](./ksp) 문서를 본다.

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

`runVaxcer<App>()` 은 `App` 의 패키지(`com.example`) 아래를 스캔해서 빈을 만들고, `@RestController` 를 등록한 뒤 서버를 띄운다. 돌려받은 `VaxcerApplication` 의 `awaitTermination()` 은 종료 신호를 받을 때까지 기다린다.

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

키 목록은 [설정 레퍼런스](/reference/configuration). 코드에서도 지정할 수 있고, 코드 값이 설정보다 우선한다.

```kotlin
runVaxcer<App> {
    port = 9090
    scanPackages += "com.example.shared"   // 스캔 패키지 추가
}
```

## 람다 라우트

컨트롤러 없이 함수로 라우트를 등록할 수 있다. 컨트롤러와 함께 써도 된다.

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

DI 컨테이너 없이 람다 라우트만 쓰려면 `vaxcer { }` 를 쓴다.

```kotlin
fun main() {
    vaxcer {
        port = 8080
        routes { get("/hello") { HttpResponse.ok("hello") } }
    }.start().awaitTermination()
}
```

## 종료

SIGTERM 을 받으면 새 연결을 받지 않고, 처리 중인 요청을 `server.shutdown-grace-period`(기본 10s) 동안 기다린 뒤 컨테이너를 닫는다. 직접 멈추려면 `application.stop()`.
