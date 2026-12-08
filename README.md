# ![vaxcer](docs/public/brand/vaxcer-logo.svg)

[![Maven Central](https://img.shields.io/maven-central/v/io.github.vaxcer/vaxcer?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.vaxcer/vaxcer)
[![Release runtime: Java 21 or later](https://img.shields.io/badge/Java%20runtime-21%2B-blue)](https://github.com/vaxcer/vaxcer/blob/v1.2.1/docs/guide/getting-started.md)
[![Kotlin 2.4 or later](https://img.shields.io/badge/Kotlin-2.4%2B-7F52FF)](https://github.com/vaxcer/vaxcer/blob/v1.2.1/docs/guide/getting-started.md)
[![MIT License](https://img.shields.io/badge/License-MIT-green)](LICENSE)

vaxcer is a non-blocking web framework for Kotlin on Netty. Map a request to a `suspend` function with annotations, and inject services through the controller's constructor. When a handler suspends, the event loop can serve another request.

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

If you use the previous Maven group, change `io.github.tmp-it-play` to `io.github.vaxcer` for each vaxcer dependency. The artifact names and Kotlin imports are the same in releases `1.2.0` and `1.2.1`.

## Handle a request

Place the controller in the same package as the application class. vaxcer scans that package and its subpackages at startup.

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

Run `main`, then send a request to the default port.

```console
$ curl -s http://localhost:8080/hello/Ada
{"message":"Hello, Ada!"}
```

The [sample application](samples/hello) also shows constructor injection and a health check. The [documentation](https://vaxcer.github.io/vaxcer/) covers routing, data access, testing, and configuration in Korean.

## Security and license

See the [security policy](SECURITY.md) for supported releases and private reporting. vaxcer is distributed under the [MIT License](LICENSE).
