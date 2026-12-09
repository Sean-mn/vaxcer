---
description: HTTP throughput, latency, and server CPU usage for vaxcer, Ktor, and Spring WebFlux
---

# Benchmarks

On December 4, 2026, vaxcer, Ktor, and Spring WebFlux were benchmarked on the same machine. The throughput figures include responses received before all connections were open.

The current `./gradlew :benchmarks:runner:bench` starts measuring after all connections are open. It counts only requests sent and completed within the measurement window. The figures below use the earlier counting method.

## Environment and method

- Apple M4 Pro (14 cores), Mac OS X 27.2.1, JDK 27.0.1.0.2.
- Each server used `-Xms1g -Xmx1g` and its framework defaults. The server and load generator shared the same machine and CPU.
- The Netty load generator used six threads. Each keep-alive connection waited for its response before sending the next request (closed loop). Each run had a five-second warm-up and a ten-second measurement window.
- vaxcer and WebFlux used annotated controllers. Ktor used its routing DSL. All three applications used Jackson for JSON.
- Ktor used `ContentNegotiation` with Jackson. Results may differ with kotlinx.serialization. The benchmark did not investigate the causes of differences between frameworks.

Server CPU per request is the sum of the server process's user and system CPU time divided by completed requests. It includes garbage collection. Because the load generator shares the CPU, it can limit requests per second. Use the CPU-per-request column to compare the server CPU time spent handling one request in this environment.

## Plaintext (`GET /plaintext`, 128 connections)

| Framework | req/s | p50 | p99 | p99.9 | Server CPU per request | Errors |
|---|---:|---:|---:|---:|---:|---:|
| vaxcer | 146,613 | 0.86 ms | 1.24 ms | 1.79 ms | 16.7 µs | 0 |
| Ktor (Netty) | 137,672 | 0.92 ms | 1.46 ms | 2.56 ms | 64.4 µs | 0 |
| Spring WebFlux | 143,499 | 0.88 ms | 1.18 ms | 1.66 ms | 22.0 µs | 0 |

## JSON (`GET /json`, 128 connections)

| Framework | req/s | p50 | p99 | p99.9 | Server CPU per request | Errors |
|---|---:|---:|---:|---:|---:|---:|
| vaxcer | 146,127 | 0.86 ms | 1.24 ms | 1.61 ms | 17.0 µs | 0 |
| Ktor (Netty) | 39,657 | 0.42 ms | 55.61 ms | 112.00 ms | 286.4 µs | 0 |
| Spring WebFlux | 141,997 | 0.89 ms | 1.16 ms | 1.63 ms | 22.6 µs | 0 |

## Path, query, and JSON (`GET /users/42?q=hello`, 128 connections)

| Framework | req/s | p50 | p99 | p99.9 | Server CPU per request | Errors |
|---|---:|---:|---:|---:|---:|---:|
| vaxcer | 145,447 | 0.87 ms | 1.23 ms | 1.63 ms | 17.4 µs | 0 |
| Ktor (Netty) | 35,483 | 1.03 ms | 47.35 ms | 104.00 ms | 323.7 µs | 0 |
| Spring WebFlux | 140,201 | 0.90 ms | 1.13 ms | 1.70 ms | 25.6 µs | 0 |

## 10 ms suspending delay (`GET /delay`, 1,000 connections)

| Framework | req/s | p50 | p99 | p99.9 | Server CPU per request | Errors |
|---|---:|---:|---:|---:|---:|---:|
| vaxcer | 91,856 | 10.94 ms | 11.53 ms | 12.00 ms | 32.7 µs | 0 |
| Ktor (Netty) | 83,149 | 11.93 ms | 14.67 ms | 15.67 ms | 31.7 µs | 0 |
| Spring WebFlux | 93,030 | 10.81 ms | 11.67 ms | 13.44 ms | 39.0 µs | 0 |

## Startup time and memory

| Framework | Time to first response | RSS after measurement |
|---|---:|---:|
| vaxcer | 1175 ms | 876 MB |
| Ktor (Netty) | 477 ms | 871 MB |
| Spring WebFlux | 1000 ms | 911 MB |

Startup time runs from process launch until the first HTTP 200 response, including JVM startup.
