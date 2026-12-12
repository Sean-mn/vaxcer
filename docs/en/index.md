---
layout: home
title: Documentation
description: Build and run an HTTP server with vaxcer and Kotlin coroutines
---

<div class="manual-intro">
<div>

# Handle HTTP requests<br> with Kotlin coroutines {#vaxcer}

vaxcer is a Kotlin web framework built on Netty. Annotate controller functions to map requests to handlers, and receive services through the controller's constructor. When a handler suspends, the event loop can serve other requests.

<a class="start-guide" href="./guide/getting-started">Run your first application →</a>

</div>
<div class="route-example">

<header>HelloController.kt</header>

```kotlin
@RestController
class HelloController {
    @GetMapping("/hello/{name}")
    suspend fun hello(
        @PathVariable name: String
    ) = mapOf(
        "message" to "Hello, $name!"
    )
}
```

<samp>GET /hello/Ada → {"message":"Hello, Ada!"}</samp>

</div>
</div>

<div class="manual-topics">
<div>

## Handle requests

Declare HTTP methods, paths, and request parameters in a [controller](/en/guide/controllers). At startup, the server checks for conflicting routes and missing dependencies.

[Dependency injection](/en/guide/di) · [Event loops and blocking calls](/en/guide/execution-model) · [Authentication and authorization](/en/guide/security)

</div>
<div>

## Data and messaging

Add the modules your application needs for [SQL](/en/guide/data/), [Redis](/en/guide/redis), or [Kafka publishing and subscriptions](/en/guide/messaging).

[Build a SQL read model from Kafka events](/en/guide/kafka-projection)

</div>
<div>

## Build and operate

Generate handler invocation code at compile time with [KSP](/en/guide/ksp). To deploy a native executable, see [Build a GraalVM native image](/en/guide/native-image).

[Java and Kotlin compatibility](/en/guide/getting-started#compatibility) · [Configuration reference](/en/reference/configuration) · [Prometheus metrics](/en/guide/metrics)

</div>
</div>

This documentation always follows the `main` branch. Applications require Java 25 or later. Before upgrading, check the [changelog](/en/reference/changelog).

The [documentation index](/llms.txt) and [full text](/llms-full.txt) include both English and Korean pages.
