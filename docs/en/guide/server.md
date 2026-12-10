---
description: Connection timeouts, HTTPS, HTTP/2, response compression, reverse proxies, and access logs
---

# Running the server

Server settings go under `[vaxcer.server]` in `application.toml`. The [configuration reference](../reference/configuration#server) lists every key and default.

## Timeouts

On HTTP/1.1, the server limits idle time and the time it takes to read a request. On HTTP/2, the idle timeout applies to connections with no open streams.

| Key | Default | Behavior |
|---|---|---|
| `idle-timeout` | `60s` | Closes a connection that has no request in progress and no traffic. A running handler or response stream keeps the connection open. |
| `request-read-timeout` | `30s` | On HTTP/1.1, the headers and any buffered body must arrive within this time after the first byte. This timer does not apply to HTTP/2 streams. |
| `request-timeout` | `0s` (off) | Cancels a handler that does not produce a response within this time and returns 503. |

```toml
[vaxcer.server]
idle-timeout = "60s"
request-read-timeout = "30s"
request-timeout = "10s"
```

Set a value to `0s` to turn that limit off. The timeouts do not cover these cases:

- A streaming route stops the `request-read-timeout` timer when its headers arrive. The handler controls how long it reads the body.
- `request-timeout` starts when the filter chain runs and ends when it returns an `HttpResponse`. It does not include the time to send a response stream.
- `request-timeout` cancels the coroutine. A blocking call in a `@Blocking` handler does not respond to cancellation, so the 503 goes out after the call returns.

## HTTPS

Specify the certificate and private key as PEM files. The private key must be in PKCS#8 format (`-----BEGIN PRIVATE KEY-----`).

```toml
[vaxcer.server.ssl]
enabled = true
certificate-chain = "/etc/tls/fullchain.pem"
private-key = "/etc/tls/privkey.pem"
```

To use a PKCS#12 or JKS key store, set `key-store` instead.

```toml
[vaxcer.server.ssl]
enabled = true
key-store = "/etc/tls/server.p12"
key-store-password = "${TLS_KEYSTORE_PASSWORD}"
```

Specify either the PEM files or a key store, not both. If the server cannot read them, startup fails before it opens the port. The default protocols are `TLSv1.3` and `TLSv1.2`. Change them with `protocols`. Check that the startup log shows `https`.

```text
Vaxcer started on 0.0.0.0:8080 (12 routes, kqueue, https)
```

## HTTP/2

```toml
[vaxcer.server.http2]
enabled = true
```

- With HTTPS, the server negotiates `h2` or `http/1.1` through TLS ALPN.
- Without HTTPS, the server accepts cleartext HTTP/2 (h2c). A client can start with HTTP/2 through prior knowledge or switch with `Upgrade: h2c`. HTTP/1.1 requests still work.

HTTP/2 requests go through the same filters, handlers, and error handling as HTTP/1.1 requests. [WebSocket](./websocket) works only on HTTP/1.1 connections. To check the protocol, run:

```console
$ curl -s -o /dev/null -w "%{http_version}\n" --http2-prior-knowledge http://localhost:8080/health/live
2
```

## Response compression

```toml
[vaxcer.server.compression]
enabled = true
min-response-size = "1KB"
```

When a client sends gzip or deflate in `Accept-Encoding`, the server compresses the response. By default it compresses HTML, CSS, JavaScript, JSON, NDJSON, XML, SVG, and plain text. To change the list, set `mime-types`. An entry can name an exact type, such as `text/plain`, or a whole type, such as `text/*`.

`text/event-stream` is not in the default list because compression can delay events. The server does not compress a response whose handler already set `Content-Encoding`.

## Behind a reverse proxy

Behind a load balancer or nginx, the server sees the proxy's address on the connection. To use the original client address and scheme, enable forwarded headers.

```toml
[vaxcer.server.forwarded-headers]
enabled = true
trusted-proxies = ["10.0.0.0/8"]
```

With this setting, `request.remoteAddress`, `request.scheme`, and `request.host` follow the `Forwarded` (RFC 7239) header or the `X-Forwarded-For`, `X-Forwarded-Proto`, `X-Forwarded-Host`, and `X-Forwarded-Port` headers.

- The server reads these headers only when the connection comes from an address in `trusted-proxies`. The default list covers loopback, link-local, and private network ranges.
- The server reads the address list from the proxy side and uses the first address that is not trusted as the client address. If a client puts its own values in `X-Forwarded-For`, the values that the proxies append still win.
- The scheme must be `http` or `https`. A host value with characters that a host name cannot contain is ignored.

Configure the proxy to set or append these headers. If clients can reach the server without the proxy, narrow `trusted-proxies` to the proxy addresses.

## Access log

```toml
[vaxcer.server.access-log]
enabled = true
```

The server writes one line per request to the `io.vaxcer.access` logger at INFO level.

```text
203.0.113.7 "GET /orders/42" 200 512 3ms
```

The fields are the client address, method, path, status code, body bytes, and duration. The line omits the query string because it can contain secrets such as tokens. For a streaming response, the line is written when the stream ends, with `incomplete` at the end if sending stopped early. With forwarded headers enabled, the address is the original client's.

To write the access log to its own file, attach the `io.vaxcer.access` logger to a separate appender in your logging configuration. Add `%X{requestId}` to the pattern to include the request ID.
