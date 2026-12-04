---
description: GraalVM native image 빌드
---

# 네이티브 이미지

[KSP](./ksp) 를 적용한 앱은 GraalVM native image 로 빌드할 수 있습니다. 프레임워크 jar 에 들어 있는 메타데이터와 KSP 가 만든 앱 메타데이터로 충분하므로 tracing agent 를 돌리지 않아도 됩니다.

```kotlin
plugins {
    kotlin("jvm") version "2.5.0"
    id("com.google.devtools.ksp") version "2.3.15"
    id("org.graalvm.buildtools.native") version "1.1.20"
}

dependencies {
    implementation("io.github.tmp-it-play:vaxcer:1.0.0")
    ksp("io.github.tmp-it-play:vaxcer-ksp:1.0.0")
    runtimeOnly("ch.qos.logback:logback-classic:1.6.8")
}

graalvmNative {
    toolchainDetection.set(false)
    binaries.named("main") {
        imageName.set("app")
        mainClass.set("com.example.AppKt")
    }
}
```

```bash
export GRAALVM_HOME=/path/to/graalvm-jdk-25
./gradlew nativeCompile
./build/native/nativeCompile/app
```

`samples/hello` 기준으로 시작까지 약 30ms 입니다.

## 메타데이터 범위

KSP 가 앱 메타데이터에 넣는 타입:

- 컴포넌트, 컨트롤러, `@ConfigurationProperties` 클래스와 `@Bean` 반환 타입
- 핸들러와 `@HttpClient` 함수의 파라미터와 반환 타입, 그 프로퍼티 타입(재귀), 봉인 클래스 하위 타입
- `@HttpClient` 인터페이스 프록시

시그니처에서 닿지 않는 타입을 리플렉션으로 다루는 코드(`Map<String, Any>` 에 담아 보내는 객체, 직접 쓰는 `Class.forName`)나 자체 리플렉션을 쓰는 라이브러리는 메타데이터를 따로 넣어야 합니다. `src/main/resources/META-INF/native-image/` 에 `reachability-metadata.json` 을 두거나 Native Build Tools 의 `metadataRepository` 를 켭니다.

## 제약

- 클래스패스 스캔을 할 수 없습니다. 생성 정의가 없으면 시작할 때 실패합니다.
- `server.transport: auto` 는 NIO 를 씁니다. epoll, kqueue 는 실행할 때마다 네이티브 라이브러리를 임시 파일로 꺼내야 해서 시작이 수백 ms 늦어집니다. 지정하면 그대로 씁니다.
- logback 은 기본 appender(Console, File, RollingFile, Async)를 지원합니다. 다른 appender 는 메타데이터가 필요합니다.
- `vaxcer-data`, `vaxcer-redis` 는 네이티브 이미지에서 검증하지 않았습니다.
