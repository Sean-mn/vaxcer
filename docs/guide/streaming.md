---
description: Flow 응답 (JSON 배열, NDJSON, SSE), 요청 본문 스트리밍, 백프레셔
---

# 스트리밍

## 응답

핸들러가 `Flow<T>` 를 반환하면 요소가 나오는 대로 chunked 로 보냅니다. 형식은 요소 타입과 `Accept` 헤더로 정합니다.

| 조건 | 형식 |
|---|---|
| 요소가 `ServerSentEvent`, 또는 `Accept: text/event-stream` | SSE |
| `Accept: application/x-ndjson` | 줄마다 JSON 하나 |
| 요소가 `String` | `text/plain`, 받은 문자열 그대로 |
| 요소가 `ByteArray` | `application/octet-stream`, 바이트 그대로 |
| 그 밖 | JSON 배열 |

```kotlin
@GetMapping("/orders/export")
fun export(): Flow<Order> = orderRepository.streamAll()      // 클라이언트가 Accept 로 JSON 배열 / NDJSON 선택

@GetMapping("/prices")
fun prices(): Flow<ServerSentEvent<Price>> =
    priceFeed.map { ServerSentEvent(it, event = "price", id = it.seq.toString()) }
```

`ServerSentEvent(data, event, id, retry, comment)`. `data` 는 문자열이면 그대로, 아니면 JSON 으로 씁니다. `comment` 만 있는 이벤트는 연결 유지용으로 씁니다.

- 클라이언트가 느려 쓰기 버퍼가 차면 `Flow` 수집을 멈춥니다.
- 클라이언트가 연결을 끊으면 수집을 취소합니다.
- 상태 줄과 헤더를 먼저 보내므로, `Flow` 수집 중 예외가 나면 상태 코드를 바꿀 수 없어 연결을 닫습니다. 실패할 수 있는 조회나 검증은 `Flow` 를 반환하기 전에 하면 일반 에러 응답이 나갑니다.
- 상태와 헤더를 바꾸려면 `ResponseEntity<Flow<T>>` 를 반환합니다.

바이트 청크를 직접 만들 때는 `HttpResponse.stream(chunks, contentType)`.

## 요청 본문

`@RequestBody` 의 타입이 아래 중 하나면 본문을 모으지 않고 받는 대로 읽습니다. 일반 본문 한도(`server.max-content-length`)는 적용되지 않고 `server.max-streaming-content-length`(기본 제한 없음)가 적용됩니다. 넘으면 413.

| 타입 | 값 |
|---|---|
| `Flow<ByteArray>` | 받은 청크 |
| `Flow<String>` | UTF-8 줄. 빈 줄은 건너뜁니다 |
| `Flow<T>` | NDJSON. 줄마다 `T` 로 역직렬화 |
| `RequestBodyStream` | 청크와 `contentLength` |

```kotlin
@PostMapping("/files/{name}")
suspend fun upload(@PathVariable name: String, @RequestBody body: Flow<ByteArray>): Stored =
    storage.save(name, body)

@PostMapping("/events")   // Content-Type: application/x-ndjson
suspend fun ingest(@RequestBody @Valid events: Flow<Event>): Int {
    var count = 0
    events.collect { repository.insert(it); count++ }
    return count
}
```

- `Flow<T>` 의 Content-Type 은 `application/x-ndjson`, `application/jsonl`, `application/json-lines` 이거나 없어야 합니다. 다르면 415.
- 잘못된 줄은 400 이고 메시지에 줄 번호가 들어갑니다. `@Valid` 실패 필드는 `[3].name` 처럼 줄 번호가 붙습니다.
- 한 줄 최대 10MB.
- 본문은 한 번만 수집할 수 있습니다.
- 작은 본문을 한 번에 받으려면 `stream.readAll(maxBytes)`. 넘으면 413.

람다 라우트는 `post(path, streamingBody = true) { request -> request.bodyStream!! ... }`.

### 백프레셔

읽지 않은 본문이 1MB 를 넘으면 소켓 읽기를 멈추고, 256KB 아래로 내려가면 다시 읽습니다. 핸들러가 천천히 처리해도 메모리에 쌓이는 양은 이 범위를 넘지 않습니다.

### 본문을 다 읽지 않고 응답할 때

남은 본문을 최대 2MB 까지 받아서 버리고 연결을 유지합니다. Content-Length 로 남은 양이 2MB 를 넘는다고 알면 바로 연결을 닫습니다. chunked 는 버리다가 2MB 를 넘거나 5초 안에 끝나지 않으면 닫습니다.

업로드 중에 클라이언트가 끊으면 수집하던 코드에서 `IOException` 이 납니다. `Expect: 100-continue` 를 지원합니다.
