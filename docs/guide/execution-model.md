---
description: 이벤트 루프에서 요청을 처리하는 방식과 블로킹 코드를 분리하는 방법
---

# 실행 모델

## 이벤트 루프 {#이벤트루프}

Netty는 이벤트 루프 스레드에서 요청을 받습니다. 일반 핸들러와 `suspend` 핸들러 모두 기본적으로 그 이벤트 루프에서 실행됩니다. 코루틴이 일시 중단되면 스레드는 다른 요청을 처리할 수 있습니다. 코루틴은 같은 이벤트 루프에서 재개됩니다.

이벤트 루프 스레드 하나가 여러 연결을 담당합니다. 핸들러가 이 스레드에서 JDBC, `Thread.sleep`, 파일 I/O, 블로킹 HTTP 클라이언트를 호출하면 호출이 끝날 때까지 같은 이벤트 루프의 다른 요청도 기다립니다.

## 블로킹 코드

핸들러 전체가 블로킹 작업이면 함수에 `@Blocking`을 붙이세요. 컨트롤러 클래스에 붙이면 모든 핸들러를 워커 풀에서 실행합니다.

```kotlin
@GetMapping("/report")
@Blocking
fun report(): Report = legacyJdbcDao.loadReport()
```

핸들러에서 일부 호출만 블로킹이면 해당 호출을 `blocking { }`으로 감싸세요.

```kotlin
@GetMapping("/files/{name}")
suspend fun file(@PathVariable name: String): ByteArray =
    blocking { Files.readAllBytes(Path.of("data", name)) }
```

`vaxcer.blocking.threads`는 블로킹 코드가 실행되는 워커 풀의 스레드 수입니다. 기본값은 64입니다.

## 블로킹 감지

블로킹 감지는 기본으로 켜져 있으며 운영 환경에서도 사용할 수 있습니다. 코루틴이 이벤트 루프 스레드를 양보하지 않고 `vaxcer.blocking.warn-threshold`(기본 200ms) 이상 실행되면 경고 로그에 해당 스레드의 스택 트레이스가 남습니다. 큐에서 기다린 시간은 제외합니다. 감지를 끄려면 `vaxcer.blocking.detection = false`로 설정하세요.

## 요청 컨텍스트

요청마다 `RequestContext`를 코루틴 컨텍스트에 저장합니다. 요청 정보는 `ThreadLocal`에 의존하지 않으므로 코루틴이 다른 스레드에서 재개돼도 같은 값을 읽을 수 있습니다.

```kotlin
suspend fun audit() {
    val ctx = currentRequestContext()     // Throws outside a request. Use currentRequestContextOrNull() to get null.
    log.info("request {}", ctx.requestId)
    ctx["userId"] = 42                    // Request-scoped attribute
}
```

핸들러 파라미터로 `RequestContext`를 받아도 됩니다.

## 요청 ID와 로그 {#요청-id-와-로그}

요청의 `X-Request-Id`는 1~128자여야 하며 문자, 숫자, `-_.:`를 쓸 수 있습니다. 헤더가 없거나 값이 조건에 맞지 않으면 서버가 새 ID를 만듭니다. SLF4J MDC의 `requestId`에서 이 값을 읽을 수 있습니다. 응답에 `X-Request-Id`를 따로 지정하지 않으면 서버가 같은 값을 헤더에 넣습니다.

```xml
<pattern>%d %-5level [%X{requestId}] %logger - %msg%n</pattern>
```

`withLoggingContext("orderId" to id) { ... }`로 블록 안에서 사용할 MDC 값을 추가합니다. 블록 안에서 코루틴이 다른 스레드로 이동해도 값은 유지됩니다.

## 완료 후 대기하는 주기 작업 {#fixed-delay-jobs}

`fixedDelayWorker`로 만든 `ApplicationWorker`를 Vaxel로 등록하세요. 다음 예시는 앱의 `Cache.removeExpired()`를 호출합니다.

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

서버가 포트를 열면 워커가 시작합니다. `initialDelay`를 생략하면 첫 작업을 바로 실행합니다. 이후에는 작업이 끝난 시점부터 `interval`만큼 기다립니다. 같은 워커의 두 실행은 겹치지 않습니다. 앱 인스턴스가 여러 개면 인스턴스마다 실행합니다.

작업에서 예외가 발생하면 워커가 이름과 예외를 로그에 남기고 다음 주기에 다시 실행합니다. 다른 워커는 계속 실행합니다. 앱을 종료하면 대기 중인 타이머나 실행 중인 작업을 취소하고 정리가 끝날 때까지 기다립니다. 작업에는 취소 가능한 일시 중단 함수를 사용하세요. 취소에 응답하지 않는 블로킹 호출은 종료를 지연시킵니다.

## 연결 처리

- HTTP/1.1에서는 한 연결의 요청을 하나씩 처리해 응답 순서를 유지합니다. HTTP/2를 켜면 같은 연결에서도 여러 스트림의 요청을 동시에 처리할 수 있습니다.
- 클라이언트가 연결을 끊으면 처리 중인 핸들러 코루틴이 취소됩니다.
- HEAD 요청을 처리할 핸들러가 없으면 GET 핸들러를 실행하고 응답 본문을 생략합니다.

## 전송 계층

`vaxcer` 모듈에 Netty 서버 구현이 들어 있습니다. 서버는 `runVaxcer`나 `vaxcer { }`로 만드세요. `io.vaxcer.netty.NettyHttpServer`는 내부 클래스입니다. 이 클래스를 직접 생성하던 앱은 `vaxcer-transport-netty` 의존성을 `vaxcer`로 바꾸고 `vaxcer { }` 빌더를 사용하세요.

JVM에서 `vaxcer.server.transport`의 기본값은 `auto`입니다. Linux에서는 epoll, macOS에서는 kqueue를 사용할 수 있으면 선택하고, 그 밖에는 NIO를 사용합니다. `vaxcer`는 두 운영체제의 x86_64·aarch64용 네이티브 라이브러리를 함께 가져옵니다.

io_uring을 쓰려면 `vaxcer.server.transport = "io_uring"`을 지정하고 `io.netty:netty-transport-native-io_uring`을 추가하세요. 지정한 전송 방식을 쓸 수 없으면 시작할 때 오류 메시지에 이유와 필요한 의존성이 표시됩니다.

JDK 25에서 Netty가 네이티브 라이브러리를 로드할 때 `System::load` 경고가 표시될 수 있습니다. 클래스패스로 실행하는 앱에서 네이티브 접근을 허용하려면 JVM 옵션에 `--enable-native-access=ALL-UNNAMED`를 추가하세요. 이 권한은 클래스패스 전체에 적용됩니다. [JDK 네이티브 접근 설정](https://docs.oracle.com/en/java/javase/25/core/restricted-methods.html)

NIO만 쓰는 앱은 `application.toml`에 전송 방식을 지정하세요.

```toml
[vaxcer.server]
transport = "nio"
```

배포 파일에서 epoll과 kqueue용 바이너리도 빼려면 Gradle 의존성에서 두 모듈을 제외하세요.

```kotlin
dependencies {
    implementation("io.github.vaxcer:vaxcer:1.4.0-SNAPSHOT") {
        exclude(group = "io.netty", module = "netty-transport-native-epoll")
        exclude(group = "io.netty", module = "netty-transport-native-kqueue")
    }
}
```
