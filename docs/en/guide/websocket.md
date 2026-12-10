---
description: Register WebSocket routes, send and receive messages, close connections, and set size limits
---

# WebSocket

Register a route with `webSocket` in a `routes` block. This example sends each text message back to the client.

```kotlin
runVaxcer<App> {
    routes {
        webSocket("/echo") { session ->
            for (message in session.incoming) {
                if (message is WebSocketMessage.Text) session.send(message.text)
            }
        }
    }
}
```

`webSocket` registers a GET route. A GET request that is not an upgrade gets 426 with an `Upgrade: websocket` header. In a controller, return `HttpResponse.webSocket { session -> ... }`.

An upgrade request goes through filters and [route access rules](./security) like any other request. The handshake is complete when the handler starts. Check authentication and origin before the handshake, in a filter or an access rule. Browsers do not apply CORS to cross-origin WebSocket requests, so if you authenticate with cookies, check `request.headers["Origin"]` against your allowed origins in a filter before the upgrade.

## Send and receive messages

| API | Behavior |
|---|---|
| `session.incoming` | Channel of received messages, each a `WebSocketMessage.Text` or `WebSocketMessage.Binary`. The channel closes when the client closes the connection. |
| `session.send(text)`, `session.send(bytes)` | Sends a text or binary message. Throws `IOException` if the connection is closed. |
| `session.close(code, reason)` | Sends a close frame and closes the connection. |
| `session.request` | The upgrade request, with its path variables, headers, and cookies. |

The server joins fragmented frames into one message. It answers pings with pongs. If the handler stops reading messages, the server stops reading from the socket, so messages do not pile up in memory.

## Closing

| Situation | Close code |
|---|---|
| The handler returns normally | `1000` |
| The handler is cancelled, for example at shutdown | `1001` |
| The handler throws | `1011` |
| A message exceeds a size limit | `1009` |
| A frame is malformed | `1002` |

If a connection receives nothing for `vaxcer.server.idle-timeout`, the server sends a ping. If nothing arrives during the next period either, the server closes the connection.

## Size limits

```toml
[vaxcer.server.websocket]
max-frame-size = "64KB"
max-message-size = "1MB"
```

`max-frame-size` limits one frame, and `max-message-size` limits one message after its fragments are joined. A message over a limit closes the connection with `1009`.

## Limitations

- WebSocket works only on HTTP/1.1 connections. Requests on an HTTP/2 connection are not upgraded (RFC 8441 is not supported). On a server with HTTP/2 enabled, clients that connect with HTTP/1.1 can still use WebSocket.
- The compression extension (permessage-deflate) is not supported.
