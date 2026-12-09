---
description: Install vaxcer with Gradle and send your first HTTP request
---

# Getting started

Start a server using release `1.2.1` from Maven Central, then send a request to `/greet/kim`. The release runs on Java 21 or later. If you build from source, see [Compatibility](#compatibility).

## Dependencies

Install JDK 25 for this example. In a project with the Gradle Wrapper, add the following to `build.gradle.kts`.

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
    implementation("io.github.vaxcer:vaxcer:1.2.1")
    runtimeOnly("ch.qos.logback:logback-classic:1.6.8") // SLF4J implementation. Other providers also work.
    testImplementation("io.github.vaxcer:vaxcer-test:1.2.1")
}
```

When upgrading from `1.2.0`, change the Maven group to `io.github.vaxcer`. The module names and APIs are the same in both releases. [Database access](./data), [Redis](./redis), and [KSP code generation](./ksp) each require a separate module.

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

## Configuration file

For release `1.2.1`, set the port in the `[server]` table in `src/main/resources/application.toml`. [Configuration reference for 1.2.1 (Korean)](https://github.com/vaxcer/vaxcer/blob/v1.2.1/docs/reference/configuration.md)

```toml
[server]
port = 8080
```

When building from `main`, set `port` in the `[vaxcer.server]` table in the same file. [Configuration keys and defaults](/en/reference/configuration)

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
        get("/health") { HttpResponse.ok("UP") }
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

On `SIGTERM`, the server stops accepting connections and waits for active requests before closing the container. The default grace period is 10 seconds. To change it, set `server.shutdown-grace-period` in `1.2.1` or `vaxcer.server.shutdown-grace-period` on `main`.

To stop the app from code, call `application.stop()`.

## Compatibility

The table covers the `main` branch. Building it requires JDK 25. Applications built from this source run on Java 25 or later.

| Component | Supported range | Verified versions |
|---|---|---|
| Java runtime | 25 or later | 25 (CI), 27 (sample app) |
| Kotlin compiler in the consuming project | 2.4 or later | 2.4.21, 2.5.0. Earlier compilers (2.3 and below) cannot read the Kotlin metadata. |
| KSP (when using `vaxcer-ksp`) | 2.3.x | 2.3.15 |
| GraalVM (native image) | GraalVM for JDK 25 | Oracle GraalVM 25.0.4 |
| Operating system | Any OS that can run the JDK | Linux, macOS |

`vaxcer` brings in the following libraries. If your app sets their versions directly, check for compatibility.

| Library | Version |
|---|---|
| kotlinx-coroutines | 1.11.0 |
| Netty | 4.2.21.Final |
| Jackson | 3.3.0 (`tools.jackson`, a different package from Jackson 2) |
| SLF4J | 2.x API. Choose a logging provider in the application. |

The native epoll (Linux) and kqueue (macOS) libraries ship for x86_64 and aarch64. Other environments use NIO.
