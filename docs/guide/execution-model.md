---
description: 이벤트루프 실행, @Blocking, 블로킹 감지, 요청 컨텍스트
---

# 실행 모델

## 이벤트루프

요청은 Netty 이벤트루프 스레드에서 받고, 핸들러도 같은 스레드의 코루틴으로 실행됩니다. `suspend` 지점에서 스레드를 놓고, 재개되면 같은 이벤트루프로 돌아옵니다. suspend 가 아닌 핸들러도 이벤트루프에서 실행됩니다.

이벤트루프 스레드 하나가 여러 연결을 맡으므로, 그 위에서 블로킹 호출(JDBC, `Thread.sleep`, 파일 I/O, 블로킹 HTTP 클라이언트)을 하면 같은 루프의 다른 요청이 모두 멈춥니다.

## 블로킹 코드

핸들러 전체가 블로킹이면 `@Blocking` 을 붙입니다. 클래스에 붙이면 그 컨트롤러의 모든 핸들러에 적용됩니다.

```kotlin
@GetMapping("/report")
@Blocking
fun report(): Report = legacyJdbcDao.loadReport()
```

일부만 블로킹이면 `blocking { }` 으로 감쌉니다.

```kotlin
@GetMapping("/files/{name}")
suspend fun file(@PathVariable name: String): ByteArray =
    blocking { Files.readAllBytes(Path.of("data", name)) }
```

둘 다 블로킹 워커 풀(`vaxcer.blocking.threads`, 기본 64)에서 실행됩니다.

## 블로킹 감지

이벤트루프에서 코루틴 한 조각이 `vaxcer.blocking.warn-threshold`(기본 200ms)보다 오래 실행되면 그 스레드의 스택트레이스를 경고 로그로 남깁니다. 실행 시간만 재므로 부하가 높아 큐에서 기다린 시간은 포함되지 않습니다. 운영에서 켜 두는 것을 전제로 만들었습니다. 끄려면 `vaxcer.blocking.detection: false`.

## 요청 컨텍스트

요청마다 `RequestContext` 가 코루틴 컨텍스트에 실립니다. ThreadLocal 을 쓰지 않으므로 스레드가 바뀌어도 따라갑니다.

```kotlin
suspend fun audit() {
    val ctx = currentRequestContext()     // 요청 밖이면 예외. currentRequestContextOrNull() 은 null
    log.info("request {}", ctx.requestId)
    ctx["userId"] = 42                    // 요청 범위 속성
}
```

핸들러 파라미터로 `RequestContext` 를 받아도 됩니다.

## 요청 ID 와 로그

들어온 `X-Request-Id` 가 영숫자와 `-_.:` 로 된 128자 이하 문자열이면 그대로 쓰고, 아니면 새로 만듭니다. 같은 값이 응답 헤더 `X-Request-Id` 와 SLF4J MDC 의 `requestId` 에 들어갑니다.

```xml
<pattern>%d %-5level [%X{requestId}] %logger - %msg%n</pattern>
```

MDC 값을 더하려면 `withLoggingContext("orderId" to id) { ... }`. 블록 안에서 코루틴이 스레드를 옮겨도 유지됩니다.

## 연결 처리

- 한 연결의 요청은 순서대로 하나씩 처리합니다. HTTP/1.1 파이프라이닝 응답 순서가 보장됩니다.
- 클라이언트가 연결을 끊으면 처리 중인 핸들러 코루틴이 취소됩니다.
- HEAD 요청은 HEAD 핸들러가 없으면 GET 핸들러를 실행하고 본문을 뺍니다.

## 전송 계층

`server.transport` 기본값 `auto` 는 Linux 에서 epoll, macOS 에서 kqueue, 그 밖에는 NIO 를 씁니다. `vaxcer` 의존성에 epoll(linux x86_64, aarch64), kqueue(osx x86_64, aarch64) 네이티브 라이브러리가 들어 있습니다. io_uring 은 `server.transport: io_uring` 으로 지정하고 `io.netty:netty-transport-native-io_uring` 을 추가해야 씁니다. 지정한 방식을 쓸 수 없으면 이유와 추가할 의존성을 알려주고 시작하지 않습니다.
