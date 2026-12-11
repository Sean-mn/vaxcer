---
description: How event loops handle requests and where to run blocking calls
---

# Execution model

## Event loop

Netty receives requests on event loop threads. By default, both regular and `suspend` handlers run on the receiving event loop. When a coroutine suspends, the thread can serve other requests. The coroutine resumes on the same event loop.

One event loop thread serves multiple connections. If a handler calls JDBC, `Thread.sleep`, blocking file I/O, or a blocking HTTP client on that thread, other requests on the same event loop wait for the call to finish.

## Blocking calls

If the whole handler blocks, annotate the function with `@Blocking`. Applying the annotation to a controller class runs all its handlers on the worker pool.

```kotlin
@GetMapping("/report")
@Blocking
fun report(): Report = legacyJdbcDao.loadReport()
```

If only part of the handler blocks, wrap that call in `blocking { }`.

```kotlin
@GetMapping("/files/{name}")
suspend fun file(@PathVariable name: String): ByteArray =
    blocking { Files.readAllBytes(Path.of("data", name)) }
```

`vaxcer.blocking.threads` sets the number of worker threads for blocking code. The default is 64.

## Blocking detection

Detection is enabled by default and can be used in production. When a coroutine runs on an event loop without yielding for at least `vaxcer.blocking.warn-threshold` (200 ms by default), vaxcer logs the thread's stack trace at warning level. Time spent in the queue does not count. Set `vaxcer.blocking.detection = false` to turn detection off.

## Request context

vaxcer stores a `RequestContext` in the coroutine context for each request. Request data does not depend on `ThreadLocal`, so a coroutine can read the same values after it resumes on another thread.

```kotlin
suspend fun audit() {
    val ctx = currentRequestContext()     // Throws outside a request. Use currentRequestContextOrNull() to get null.
    log.info("request {}", ctx.requestId)
    ctx["userId"] = 42                    // Request-scoped attribute
}
```

Handlers can also accept `RequestContext` as a parameter.

## Request IDs and logging

An incoming `X-Request-Id` must contain 1 to 128 characters. Letters, digits, and `-_.:` are allowed. If the header is absent or invalid, the server generates an ID. Read it from `requestId` in the SLF4J MDC. The server puts the same value in the response unless the handler sets `X-Request-Id` explicitly.

```xml
<pattern>%d %-5level [%X{requestId}] %logger - %msg%n</pattern>
```

Use `withLoggingContext("orderId" to id) { ... }` to add an MDC entry for a block. The value follows the coroutine across thread changes within that block.

## Fixed-delay background jobs

Register an `ApplicationWorker` with `fixedDelayWorker`. This example calls the application's `Cache.removeExpired()` method.

```kotlin
import io.vaxcer.core.ApplicationWorker
import io.vaxcer.core.Configuration
import io.vaxcer.core.Vaxel
import io.vaxcer.fixedDelayWorker
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Configuration
class CacheJobs {
    @Vaxel
    fun cleanup(cache: Cache): ApplicationWorker =
        fixedDelayWorker("cache-cleanup", interval = 1.minutes, initialDelay = 5.seconds) {
            cache.removeExpired()
        }
}
```

The worker starts after the server binds. The first run starts immediately by default. Each subsequent run starts one interval after the previous run finishes. Runs of the same worker cannot overlap. Each application instance runs its own copy.

If a run throws an exception, the worker logs the name and exception, waits the interval, and runs again. Other workers continue. During shutdown, Vaxcer cancels the pending delay or active task and waits for its cleanup. Use cancellable suspending calls in the task. A blocking call that ignores cancellation delays shutdown.

## Connections

- HTTP/1.1 processes one request at a time per connection to preserve response order. With HTTP/2 enabled, requests on different streams can run concurrently on the same connection.
- Disconnecting the client cancels the active handler coroutine.
- If no HEAD handler is defined, the server runs the GET handler and omits the response body.

## Transport

The `vaxcer` module contains the Netty server. Create a server with `runVaxcer` or `vaxcer { }`. `io.vaxcer.netty.NettyHttpServer` is internal. An app that instantiated it directly should replace its `vaxcer-transport-netty` dependency with `vaxcer` and use the `vaxcer { }` builder.

On the JVM, `vaxcer.server.transport` defaults to `auto`. It selects epoll on Linux or kqueue on macOS when available and otherwise uses NIO. `vaxcer` includes native libraries for x86_64 and aarch64 on both platforms.

To use io_uring, set `vaxcer.server.transport = "io_uring"` and add `io.netty:netty-transport-native-io_uring`. If the selected transport is unavailable, the startup error explains why and lists the required dependency.

On JDK 25, loading Netty's native libraries can produce a `System::load` warning. For a classpath application, add `--enable-native-access=ALL-UNNAMED` to the JVM options to permit native access for the entire classpath. [JDK native access settings](https://docs.oracle.com/en/java/javase/25/core/restricted-methods.html)

For an NIO-only app, set the transport in `application.toml`.

```toml
[vaxcer.server]
transport = "nio"
```

To omit the epoll and kqueue binaries from the distribution, exclude their modules from the Gradle dependency.

```kotlin
dependencies {
    implementation("io.github.vaxcer:vaxcer:1.4.0-SNAPSHOT") {
        exclude(group = "io.netty", module = "netty-transport-native-epoll")
        exclude(group = "io.netty", module = "netty-transport-native-kqueue")
    }
}
```
