---
description: vaxcer, Ktor, Spring WebFlux 처리량과 서버 CPU 비교
---

# 벤치마크

2026년 12월 4일에 같은 장비에서 vaxcer, Ktor, Spring WebFlux의 HTTP 처리량과 지연 시간을 측정했습니다. 표의 처리량에는 모든 연결을 열기 전에 받은 응답도 포함됩니다.

현재 `./gradlew :benchmarks:runner:bench`는 모든 연결을 연 뒤 측정을 시작합니다. 측정 구간 안에 요청을 보내고 응답까지 받은 경우만 집계하므로 표와 집계 기준이 다릅니다.

## 측정 환경과 방법

- Apple M4 Pro(14코어), Mac OS X 27.2.1, JDK 27.0.1.0.2를 사용했습니다.
- 서버 JVM 옵션은 `-Xms1g -Xmx1g`이며, 나머지는 각 프레임워크의 기본 설정을 사용했습니다. 서버와 부하 생성기는 같은 장비에서 CPU를 공유했습니다.
- Netty로 작성한 부하 생성기는 스레드 6개를 사용했습니다. 각 keep-alive 연결에서는 응답을 받은 뒤 다음 요청을 보냈습니다(closed-loop). 5초간 워밍업한 뒤 10초간 측정했습니다.
- vaxcer와 WebFlux에서는 어노테이션 컨트롤러를, Ktor에서는 라우팅 DSL을 사용했습니다. 세 애플리케이션 모두 Jackson으로 JSON을 처리했습니다.
- Ktor는 `ContentNegotiation`과 Jackson으로 JSON을 처리했습니다. kotlinx.serialization을 사용하면 결과가 달라질 수 있습니다. 프레임워크 간 측정값 차이의 원인은 조사하지 않았습니다.

‘서버 CPU / 요청’은 서버 프로세스의 사용자 시간과 시스템 시간을 더해 처리한 요청 수로 나눈 값입니다. GC에 쓴 CPU 시간도 포함합니다. 서버와 부하 생성기가 CPU를 공유하므로 부하 생성기가 초당 요청 수를 제한할 수 있습니다. 이 환경에서 요청 하나를 처리하는 데 쓴 CPU 시간은 ‘서버 CPU / 요청’ 열을 보세요.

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

기동 시간은 프로세스를 시작한 시점부터 첫 HTTP 200 응답을 받을 때까지 측정했습니다. JVM 시작 시간도 포함합니다.
