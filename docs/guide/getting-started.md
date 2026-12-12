---
description: Gradle로 vaxcer를 설치하고 첫 HTTP 요청 보내기
---

# 시작하기

Java 25 이상에서 vaxcer 1.3.0 서버를 시작하고 `/greet/kim`에 요청을 보냅니다. 도구별 버전은 [지원 범위](#지원-범위)에서 확인하세요.

## 의존성

JDK 25를 설치하고 Gradle 래퍼가 있는 Kotlin 앱을 준비하세요. 앱의 `build.gradle.kts`에 Maven Central 저장소와 vaxcer 1.3.0 의존성을 추가하세요.

```kotlin
// build.gradle.kts
plugins {
    kotlin("jvm") version "2.5.0"
    application
}

repositories { mavenCentral() }

kotlin { jvmToolchain(25) }
application { mainClass.set("com.example.AppKt") }

dependencies {
    implementation("io.github.vaxcer:vaxcer:1.3.0")
    runtimeOnly("ch.qos.logback:logback-classic:1.6.8") // Add a provider for vaxcer 1.3.0.
}
```

## 첫 애플리케이션

`src/main/kotlin/com/example/App.kt`에 다음 코드를 저장하세요.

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

`runVaxcer<App>()`은 `App`의 패키지(`com.example`)와 하위 패키지에서 Vaxel을 찾습니다. `@RestController`를 등록한 뒤 서버를 시작합니다. 반환된 `VaxcerApplication`의 `awaitTermination()`은 앱이 종료될 때까지 기다립니다.

프로젝트 루트에서 서버를 시작하세요.

```bash
./gradlew run
```

다른 터미널에서 `/greet/kim`에 요청을 보내세요.

```bash
curl localhost:8080/greet/kim
```

```json
{"message":"hello, kim"}
```

[데이터베이스 연결](./data/rdb/), [Redis 연결](./redis), [KSP 코드 생성](./ksp)에는 각각 별도 모듈이 필요합니다.

## 개발 스냅샷 {#development-snapshot}

`main`의 최신 변경 사항을 시험하려면 [로컬 소스에서 빌드](#build-from-source)하세요. 스냅샷 저장소에 `1.4.0-SNAPSHOT`이 배포되어 있으면 모든 vaxcer 모듈에 해당 버전을 지정해 사용할 수도 있습니다.

앱의 `build.gradle.kts`에 Maven Central과 스냅샷 저장소를 함께 등록하세요. 아래 설정은 스냅샷 저장소에서 `io.github.vaxcer` 그룹의 스냅샷만 조회합니다.

```kotlin
repositories {
    mavenCentral()
    maven("https://central.sonatype.com/repository/maven-snapshots/") {
        mavenContent {
            includeGroup("io.github.vaxcer")
            snapshotsOnly()
        }
    }
}

dependencies {
    implementation("io.github.vaxcer:vaxcer:1.4.0-SNAPSHOT")
}
```

`main`의 `vaxcer` 의존성은 런타임에 Logback을 가져옵니다. 앞의 1.3.0 예제에서 `main`으로 전환했다면 직접 추가한 Logback 의존성을 지워도 서버 로그를 볼 수 있습니다. 로그 레벨과 출력 형식은 앱의 `src/main/resources/logback.xml`에서 설정하세요.

### 로깅 구현체 교체 {#replace-the-logging-provider}

다른 SLF4J 2.x 구현체를 쓰려면 앱의 `build.gradle.kts`에서 기본 Logback을 제외하세요. 예를 들어 아래 설정은 앱 실행과 테스트에 `slf4j-simple`을 사용합니다. 앱에 원하는 구현체가 이미 있으면 제외 설정만 추가하세요.

```kotlin
configurations.configureEach {
    exclude(group = "ch.qos.logback", module = "logback-classic")
}

dependencies {
    runtimeOnly("org.slf4j:slf4j-simple:2.0.20")
}
```

`./gradlew dependencies --configuration runtimeClasspath`로 실행 시 사용할 구현체를 확인하세요. 런타임에는 SLF4J 구현체를 하나만 두세요. [SLF4J의 복수 구현체 안내](https://www.slf4j.org/codes.html#multiple_bindings)

## 소스에서 빌드 {#build-from-source}

로컬 변경을 시험하려면 앱과 vaxcer 저장소를 같은 상위 디렉터리에 두세요. 앱의 `settings.gradle.kts`에 vaxcer 저장소 경로를 추가하세요. 위치가 다르면 경로를 바꾸세요.

```kotlin
includeBuild("../vaxcer")
```

외부 의존성을 받을 수 있도록 `mavenCentral()`을 유지하세요. vaxcer 모듈의 버전은 체크아웃한 저장소의 `gradle.properties`에 있는 `releaseVersion` 값을 쓰세요. Gradle이 해당 모듈을 로컬 소스에서 빌드합니다.

## 설정 파일

`src/main/resources/application.toml`에 서버 포트를 지정하세요.

```toml
[vaxcer.server]
port = 8080
```

[서버 설정 키와 기본값](/reference/configuration#server)

파일과 코드 양쪽에 포트를 지정하면 코드의 값이 우선합니다. 다음 예제는 서버를 `9090`에서 시작합니다.

```kotlin
runVaxcer<App> {
    port = 9090
}
```

## 람다 라우트

`routes` 블록에서 함수로 경로를 등록하세요. 같은 앱에서 컨트롤러와 람다 라우트를 함께 쓸 수 있습니다.

```kotlin
runVaxcer<App> {
    routes {
        get("/ping") { HttpResponse.ok("pong") }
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

`SIGTERM`을 받으면 서버는 새 연결 수락을 중단하고 처리 중인 요청을 기다린 뒤 컨테이너를 닫습니다. 기본 대기 시간은 10초입니다. `vaxcer.server.shutdown-grace-period`로 이 시간을 바꿀 수 있습니다.

코드에서 앱을 종료하려면 `application.stop()`을 호출하세요.

## 지원 범위

vaxcer를 빌드하려면 JDK 25가 필요합니다. 애플리케이션은 Java 25 이상에서 실행됩니다.

| 항목 | 범위 | 확인한 버전 |
|---|---|---|
| Java 런타임 | 25 이상 | 25 (CI), 27 (샘플 앱) |
| Kotlin (사용하는 프로젝트의 컴파일러) | 2.4 이상 | 2.4.21, 2.5.0. 2.3 이하는 메타데이터 버전이 맞지 않아 컴파일되지 않습니다 |
| KSP (`vaxcer-ksp`를 쓸 때) | 2.3.x | 2.3.15 |
| GraalVM (네이티브 이미지) | GraalVM for JDK 25 | Oracle GraalVM 25.0.4 |
| 운영체제 | JDK를 실행할 수 있는 운영체제 | Linux, macOS |

아래 표는 `main`의 의존성 버전입니다. 앱에서 버전을 직접 지정한다면 호환성을 확인하세요.

| 라이브러리 | 버전 |
|---|---|
| kotlinx-coroutines | 1.11.0 |
| Netty | 4.2.22.Final |
| Jackson | 3.3.0 (`tools.jackson`, Jackson 2와 패키지가 다릅니다) |
| SLF4J | 2.x API. `vaxcer`의 기본 런타임 구현은 Logback입니다. [구현체 교체](#replace-the-logging-provider) |

Linux용 epoll과 macOS용 kqueue 네이티브 라이브러리는 각각 x86_64와 aarch64용으로 제공됩니다. 그 밖의 환경에서는 NIO를 사용합니다.
