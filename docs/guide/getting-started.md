---
description: 의존성 추가, 첫 애플리케이션, 실행
---

# 시작하기

## 지원 범위

현재 소스를 빌드하려면 JDK 25를 설치하세요. 이 소스로 빌드한 앱은 Java 25 이상에서 실행할 수 있습니다. Maven Central에 배포된 `1.2.1`은 Java 21 이상에서 실행할 수 있습니다. 이 버전은 `1.2.0`의 모듈과 API를 유지하고 Maven 그룹을 `io.github.vaxcer`로 변경했습니다.

| 항목 | 범위 | 확인한 버전 |
|---|---|---|
| Java 런타임 | 25 이상 | 25 (CI), 27 (샘플 앱) |
| Kotlin (사용하는 프로젝트의 컴파일러) | 2.4 이상 | 2.4.21, 2.5.0. 2.3 이하는 메타데이터 버전이 맞지 않아 컴파일되지 않습니다 |
| KSP (`vaxcer-ksp`를 쓸 때) | 2.3.x | 2.3.15 |
| GraalVM (네이티브 이미지) | GraalVM for JDK 25 | Oracle GraalVM 25.0.4 |
| 운영체제 | JDK를 실행할 수 있는 운영체제 | Linux, macOS |

`vaxcer`를 추가하면 다음 라이브러리도 함께 설치됩니다. 프로젝트에서 이 라이브러리들을 직접 사용한다면 표에 나온 버전과 호환되는지 확인하세요.

| 라이브러리 | 버전 |
|---|---|
| kotlinx-coroutines | 1.11.0 |
| Netty | 4.2.21.Final |
| Jackson | 3.3.0 (`tools.jackson`, Jackson 2와 패키지가 다릅니다) |
| SLF4J | 2.x API. 로깅 구현은 애플리케이션에서 선택합니다 |

Linux용 epoll과 macOS용 kqueue 네이티브 라이브러리는 각각 x86_64와 aarch64용으로 제공됩니다. 그 밖의 환경에서는 NIO를 사용합니다.

## 의존성

```kotlin
// build.gradle.kts
plugins {
    kotlin("jvm") version "2.5.0"
    application
}

kotlin { jvmToolchain(25) }

dependencies {
    implementation("io.github.vaxcer:vaxcer:1.2.1")
    runtimeOnly("ch.qos.logback:logback-classic:1.6.8") // SLF4J implementation. Other providers also work.
    testImplementation("io.github.vaxcer:vaxcer-test:1.2.1")
}
```

[데이터베이스 연결](./data), [Redis 연결](./redis), [KSP 코드 생성](./ksp)에는 각각 별도 모듈이 필요합니다.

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

`runVaxcer<App>()`을 호출하면 `App`이 속한 패키지(`com.example`)와 하위 패키지에서 Vaxel을 찾고 `@RestController`를 등록한 뒤 서버를 시작합니다. 반환된 `VaxcerApplication`의 `awaitTermination()`은 애플리케이션이 종료될 때까지 기다립니다.

서버를 시작합니다.

```bash
./gradlew run
```

다른 터미널에서 요청을 보냅니다.

```bash
curl localhost:8080/greet/kim
```

```json
{"message":"hello, kim"}
```

## 설정 파일

`src/main/resources/application.toml`에서 서버 포트를 지정할 수 있습니다. 다음 예제의 `vaxcer.server` 설정은 현재 `main`에 적용됩니다. 배포된 `v1.2.1`의 설정은 [해당 버전의 설정 레퍼런스](https://github.com/vaxcer/vaxcer/blob/v1.2.1/docs/reference/configuration.md)를 참고하세요.

```toml
[vaxcer.server]
port = 8080
```

코드에서도 포트를 지정할 수 있습니다. 같은 설정을 양쪽에 지정하면 코드의 값이 우선합니다. 포트 외에 설정할 수 있는 항목은 [설정 키와 기본값](/reference/configuration)에 정리했습니다.

```kotlin
runVaxcer<App> {
    port = 9090
    scanPackages += "com.example.shared"   // Include this package in the scan.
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

DI 컨테이너 없이 람다 라우트만 등록하려면 `vaxcer { }`로 서버를 만드세요.

```kotlin
fun main() {
    vaxcer {
        port = 8080
        routes { get("/hello") { HttpResponse.ok("hello") } }
    }.start().awaitTermination()
}
```

## 종료

서버는 `SIGTERM`을 받으면 새 연결 수락을 중단합니다. 처리 중인 요청이 끝날 때까지 기다린 뒤 컨테이너를 닫습니다. 최대 대기 시간은 `vaxcer.server.shutdown-grace-period`로 지정하며 기본값은 10초입니다. 코드에서 애플리케이션을 종료하려면 `application.stop()`을 호출하세요.
