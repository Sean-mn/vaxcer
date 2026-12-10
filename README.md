# ![vaxcer](docs/public/brand/vaxcer-logo.svg)

[![vaxcer 1.3.0](https://img.shields.io/badge/vaxcer-1.3.0-blue)](docs/en/guide/getting-started.md)
[![Java 25 or later](https://img.shields.io/badge/Java-25%2B-blue)](docs/en/guide/getting-started.md#compatibility)
[![Kotlin 2.4 or later](https://img.shields.io/badge/Kotlin-2.4%2B-7F52FF)](docs/en/guide/getting-started.md#compatibility)
[![MIT License](https://img.shields.io/badge/License-MIT-green)](LICENSE)

vaxcer is a non-blocking Kotlin web framework built on Netty. Use annotations to map requests to controller functions. A controller receives its services through its constructor. By default, handlers run on the event loop. When a `suspend` handler suspends, the event loop can serve another request.

## Install

vaxcer 1.3.0 requires Java 25 or later. Use JDK 25 to build the framework from source. [Maven Central](https://central.sonatype.com/artifact/io.github.vaxcer/vaxcer)

```kotlin
// build.gradle.kts
repositories {
    mavenCentral()
}

dependencies {
    implementation("io.github.vaxcer:vaxcer:1.3.0")
}
```

To see server logs, include an SLF4J provider such as Logback in your application.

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

The [sample application](samples/hello) also shows constructor injection and a lambda route. Apps started with `runVaxcer` serve `/health` by default. Read the guides and configuration reference in [English](https://vaxcer.github.io/vaxcer/en/) or [한국어](https://vaxcer.github.io/vaxcer/).

## Build from source

Use JDK 25. `./gradlew build` runs the tests and checks the public ABI of each library module against its `api/*.api` dump.

After an intended public API change, update the dumps and commit them with the change:

```console
$ ./gradlew updateKotlinAbi
```

## Security and license

See the [security policy](SECURITY.md) for supported releases and private reporting. vaxcer is distributed under the [MIT License](LICENSE).
