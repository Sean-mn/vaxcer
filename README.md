# ![vaxcer](docs/public/brand/vaxcer-logo.svg)

[![Maven Central](https://img.shields.io/maven-central/v/io.github.vaxcer/vaxcer?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.vaxcer/vaxcer)
[![Release runtime: Java 21 or later](https://img.shields.io/badge/Java%20runtime-21%2B-blue)](https://github.com/vaxcer/vaxcer/blob/v1.2.1/docs/guide/getting-started.md)
[![Kotlin 2.4 or later](https://img.shields.io/badge/Kotlin-2.4%2B-7F52FF)](https://github.com/vaxcer/vaxcer/blob/v1.2.1/docs/guide/getting-started.md)
[![MIT License](https://img.shields.io/badge/License-MIT-green)](LICENSE)

vaxcer is a non-blocking Kotlin web framework built on Netty. Use annotations to map requests to controller functions. A controller receives its services through its constructor. By default, handlers run on the event loop. When a `suspend` handler suspends, the event loop can serve another request.

## Install

Release `1.2.1` runs on Java 21 or later. To build this repository from `main`, use JDK 25.

```kotlin
// build.gradle.kts
repositories {
    mavenCentral()
}

dependencies {
    implementation("io.github.vaxcer:vaxcer:1.2.1")
}
```

To see server logs, include an SLF4J provider such as Logback in your application.

If you are upgrading from `1.2.0` to `1.2.1`, change the Maven group from `io.github.tmp-it-play` to `io.github.vaxcer` for each vaxcer dependency. Both releases use the same artifact names and Kotlin imports.

## Handle a request

Place the controller in the application class's package or one of its subpackages. vaxcer scans these packages at startup.

```kotlin
package example

import io.vaxcer.runVaxcer
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.RestController

@RestController
class HelloController {
    @GetMapping("/hello/{name}")
    suspend fun hello(@PathVariable("name") name: String) =
        mapOf("message" to "Hello, $name!")
}

class App

fun main() {
    runVaxcer<App>().awaitTermination()
}
```

Run `main`. In another terminal, send a request to `/hello/Ada` on the default port.

```console
$ curl -s http://localhost:8080/hello/Ada
{"message":"Hello, Ada!"}
```

The [sample application](samples/hello) also shows constructor injection and a health check. Read the guides and configuration reference in [English](https://vaxcer.github.io/vaxcer/en/) or [한국어](https://vaxcer.github.io/vaxcer/).

## Security and license

See the [security policy](SECURITY.md) for supported releases and private reporting. vaxcer is distributed under the [MIT License](LICENSE).
