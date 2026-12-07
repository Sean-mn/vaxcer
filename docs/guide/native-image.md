---
description: GraalVM native image 빌드
---

# 네이티브 이미지

[KSP](./ksp)를 적용한 애플리케이션은 GraalVM 네이티브 이미지로 빌드할 수 있습니다. 아래 예제는 프레임워크 JAR에 포함된 메타데이터와 KSP가 생성한 애플리케이션 메타데이터를 사용하므로 tracing agent를 실행할 필요가 없습니다.

```kotlin
plugins {
    kotlin("jvm") version "2.5.0"
    id("com.google.devtools.ksp") version "2.3.15"
    id("org.graalvm.buildtools.native") version "1.1.20"
}

kotlin { jvmToolchain(25) }

dependencies {
    implementation("io.github.tmp-it-play:vaxcer:1.2.0")
    ksp("io.github.tmp-it-play:vaxcer-ksp:1.2.0")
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
export JAVA_HOME="$GRAALVM_HOME"
./gradlew nativeCompile
./build/native/nativeCompile/app
```

`samples/hello` 네이티브 실행 파일의 시작 시간은 약 30ms입니다.

`vaxcer-matric`의 Prometheus 경로와 `vaxcer-security`의 HTTPS 공개 키 조회는 GraalVM 25에서 사용할 수 있습니다. 보안 모듈은 JWKS 요청에 필요한 HTTPS URL 프로토콜을 네이티브 빌드에 등록합니다. `vaxcer-data-kafka`도 KSP로 등록한 구독에서 메시지를 받고 커밋할 수 있습니다. 네이티브 검증에는 기본 바이트 배열 직렬화와 PLAINTEXT 브로커를 사용했습니다.

## 메타데이터 범위

KSP는 다음 타입을 애플리케이션 메타데이터에 포함합니다.

- 컴포넌트, 컨트롤러, `@ConfigurationProperties` 클래스와 `@Vaxel` 반환 타입
- 핸들러와 `@HttpClient` 메서드의 파라미터 및 반환 타입, 이 타입들의 프로퍼티를 재귀적으로 따라가며 찾은 타입, 봉인 클래스의 하위 타입
- `@HttpClient` 인터페이스 프록시

KSP가 함수 선언에서 찾을 수 없는 타입을 리플렉션으로 사용한다면 메타데이터를 따로 등록해야 합니다. `Map<String, Any>`에 담아 보내는 객체나 `Class.forName`으로 직접 불러오는 클래스가 여기에 해당합니다. 자체적으로 리플렉션을 사용하는 라이브러리에도 추가 메타데이터가 필요합니다. `src/main/resources/META-INF/native-image/`에 `reachability-metadata.json`을 두거나 Native Build Tools의 `metadataRepository`를 활성화하세요.

## 제약

- 클래스패스 스캔을 할 수 없습니다. 생성 정의가 없으면 시작할 때 실패합니다.
- 네이티브 이미지에서 `vaxcer.server.transport = "auto"`는 NIO를 선택합니다. epoll이나 kqueue를 직접 지정할 수도 있습니다. 이 경우 실행할 때마다 네이티브 라이브러리를 임시 파일로 풀기 때문에 시작 시간이 수백 ms 늘어납니다.
- logback은 기본 appender(Console, File, RollingFile, Async)를 지원합니다. 다른 appender는 메타데이터가 필요합니다.
- `vaxcer-data`, `vaxcer-data-redis`는 네이티브 이미지에서 검증하지 않았습니다.
