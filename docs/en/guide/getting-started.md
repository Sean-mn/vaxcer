---
description: Install vaxcer with Gradle and send your first HTTP request
---

# Getting started

Start a vaxcer 1.3.0 server on Java 25 or later and send a request to `/greet/kim`. See [Compatibility](#compatibility) for supported tool versions.

## Dependencies

Install JDK 25 and use a Kotlin application with a Gradle Wrapper. In its `build.gradle.kts`, add vaxcer 1.3.0 from Maven Central.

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
    runtimeOnly("ch.qos.logback:logback-classic:1.6.8") // SLF4J implementation. Other providers also work.
}
```

## Your first application

Save this code in `src/main/kotlin/com/example/App.kt`.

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

`runVaxcer<App>()` looks for Vaxels in the package containing `App` (`com.example`) and its subpackages. It registers `@RestController` controllers and starts the server. Call `awaitTermination()` on the returned `VaxcerApplication` to wait for the app to shut down.

Start the server from the project root.

```bash
./gradlew run
```

In another terminal, send a request to `/greet/kim`.

```bash
curl localhost:8080/greet/kim
```

```json
{"message":"hello, kim"}
```

[Database access](./data/rdb/), [Redis](./redis), and [KSP code generation](./ksp) each require a separate module.

## Development snapshot

To try the latest changes on `main`, [build from a local checkout](#build-from-source). If the snapshot repository contains `1.4.0-SNAPSHOT`, you can use that build by setting the same version for every vaxcer module.

Add the snapshot repository alongside Maven Central in your application's `build.gradle.kts`. The filter limits it to snapshots in the `io.github.vaxcer` group.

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

## Build from source

To test local changes, check out the vaxcer repository beside your application. Add the checkout to your application's `settings.gradle.kts`. Adjust the path if it is elsewhere.

```kotlin
includeBuild("../vaxcer")
```

Keep `mavenCentral()` for third-party dependencies. Use the checkout's `releaseVersion` from `gradle.properties` for each vaxcer dependency. Gradle builds those modules from the checkout.

## Configuration file

Set the port in `src/main/resources/application.toml`.

```toml
[vaxcer.server]
port = 8080
```

[Server configuration keys and defaults](/en/reference/configuration#server)

If you set a port in both the file and your code, the code takes precedence. This example starts the server on port `9090`.

```kotlin
runVaxcer<App> {
    port = 9090
}
```

## Lambda routes

Register routes as functions inside a `routes` block. You can use lambda routes and controllers in the same app.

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

To serve only lambda routes without a dependency injection container, build the server with `vaxcer { }`.

```kotlin
fun main() {
    vaxcer {
        port = 8080
        routes { get("/hello") { HttpResponse.ok("hello") } }
    }.start().awaitTermination()
}
```

## Shutdown

On `SIGTERM`, the server stops accepting connections and waits for active requests before closing the container. The default grace period is 10 seconds. Set `vaxcer.server.shutdown-grace-period` to change it.

To stop the app from code, call `application.stop()`.

## Compatibility

Build vaxcer with JDK 25. Applications run on Java 25 or later.

| Component | Supported range | Verified versions |
|---|---|---|
| Java runtime | 25 or later | 25 (CI), 27 (sample app) |
| Kotlin compiler in the consuming project | 2.4 or later | 2.4.21, 2.5.0. Earlier compilers (2.3 and below) cannot read the Kotlin metadata. |
| KSP (when using `vaxcer-ksp`) | 2.3.x | 2.3.15 |
| GraalVM (native image) | GraalVM for JDK 25 | Oracle GraalVM 25.0.4 |
| Operating system | Any OS that can run the JDK | Linux, macOS |

The table lists dependency versions on `main`. If your app sets these versions directly, check for compatibility.

| Library | Version |
|---|---|
| kotlinx-coroutines | 1.11.0 |
| Netty | 4.2.22.Final |
| Jackson | 3.3.0 (`tools.jackson`, a different package from Jackson 2) |
| SLF4J | 2.x API. Choose a logging provider in the application. |

The native epoll (Linux) and kqueue (macOS) libraries ship for x86_64 and aarch64. Other environments use NIO.
