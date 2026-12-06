---
description: vaxcer, Ktor, Spring WebFlux 처리량과 서버 CPU 비교
---

# 벤치마크

측정일은 2026-12-04입니다. 아래 처리량에는 모든 연결이 열리기 전에 받은 응답도 포함돼 있습니다. 현재 `./gradlew :benchmarks:runner:bench` 는 연결 준비를 마친 뒤 측정 시간 안에 시작하고 끝난 요청만 집계합니다.

- 환경: Apple M4 Pro (14 코어), Mac OS X 27.2.1, JDK 27.0.1.0.2
- 서버 JVM: `-Xms1g -Xmx1g`, 나머지는 각 프레임워크 기본값. 부하 생성기와 서버가 같은 머신에서 돕니다 (CPU 를 나눠 씁니다)
- 부하: 자체 Netty 클라이언트 (6 스레드), keep-alive 연결마다 응답을 받으면 다음 요청 (closed-loop), 워밍업 5s 후 10s 측정
- 각 앱은 그 프레임워크의 관용적인 방식으로 작성: vaxcer 와 WebFlux 는 어노테이션 컨트롤러, Ktor 는 라우팅 DSL. JSON 은 모두 Jackson
- Ktor 의 JSON 시나리오는 `ContentNegotiation` + Jackson 조합으로 측정했습니다. Ktor 에서 관용적인 kotlinx.serialization 을 쓰면 결과가 다를 수 있고, 차이의 원인은 조사하지 않았습니다
- 서버 CPU / 요청: 측정 구간 동안 서버 프로세스가 쓴 CPU 시간(user+sys, GC 포함)을 처리한 요청 수로 나눈 값. 같은 머신에서는 req/s 가 부하 생성기에 막히기 쉬우므로 이 값이 서버 효율을 더 잘 보여줍니다

## plaintext (`GET /plaintext`, 연결 128)

| 프레임워크 | req/s | p50 | p99 | p99.9 | 서버 CPU / 요청 | 오류 |
|---|---:|---:|---:|---:|---:|---:|
| vaxcer | 146,613 | 0.86 ms | 1.24 ms | 1.79 ms | 16.7 µs | 0 |
| Ktor (Netty) | 137,672 | 0.92 ms | 1.46 ms | 2.56 ms | 64.4 µs | 0 |
| Spring WebFlux | 143,499 | 0.88 ms | 1.18 ms | 1.66 ms | 22.0 µs | 0 |

## json (`GET /json`, 연결 128)

| 프레임워크 | req/s | p50 | p99 | p99.9 | 서버 CPU / 요청 | 오류 |
|---|---:|---:|---:|---:|---:|---:|
| vaxcer | 146,127 | 0.86 ms | 1.24 ms | 1.61 ms | 17.0 µs | 0 |
| Ktor (Netty) | 39,657 | 0.42 ms | 55.61 ms | 112.00 ms | 286.4 µs | 0 |
| Spring WebFlux | 141,997 | 0.89 ms | 1.16 ms | 1.63 ms | 22.6 µs | 0 |

## path+query+json (`GET /users/42?q=hello`, 연결 128)

| 프레임워크 | req/s | p50 | p99 | p99.9 | 서버 CPU / 요청 | 오류 |
|---|---:|---:|---:|---:|---:|---:|
| vaxcer | 145,447 | 0.87 ms | 1.23 ms | 1.63 ms | 17.4 µs | 0 |
| Ktor (Netty) | 35,483 | 1.03 ms | 47.35 ms | 104.00 ms | 323.7 µs | 0 |
| Spring WebFlux | 140,201 | 0.90 ms | 1.13 ms | 1.70 ms | 25.6 µs | 0 |

## delay 10ms (suspend) (`GET /delay`, 연결 1000)

| 프레임워크 | req/s | p50 | p99 | p99.9 | 서버 CPU / 요청 | 오류 |
|---|---:|---:|---:|---:|---:|---:|
| vaxcer | 91,856 | 10.94 ms | 11.53 ms | 12.00 ms | 32.7 µs | 0 |
| Ktor (Netty) | 83,149 | 11.93 ms | 14.67 ms | 15.67 ms | 31.7 µs | 0 |
| Spring WebFlux | 93,030 | 10.81 ms | 11.67 ms | 13.44 ms | 39.0 µs | 0 |

## 기동 시간과 메모리

| 프레임워크 | 첫 응답까지 | 측정 후 RSS |
|---|---:|---:|
| vaxcer | 1175 ms | 876 MB |
| Ktor (Netty) | 477 ms | 871 MB |
| Spring WebFlux | 1000 ms | 911 MB |

기동 시간은 프로세스 시작부터 첫 200 응답까지(JVM 기동 포함)입니다.
