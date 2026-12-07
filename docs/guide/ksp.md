---
description: vaxcer-ksp 로 Vaxel 정의, 핸들러 호출 코드, 네이티브 메타데이터 생성
---

# KSP 코드 생성

`vaxcer-ksp`는 컴파일할 때 다음 코드와 메타데이터를 생성합니다.

| 생성물 | 효과 |
|---|---|
| Vaxel 정의 | 생성된 정의로 Vaxel을 등록합니다. 생성자를 직접 호출할 수 있는 Vaxel은 리플렉션 없이 생성합니다 |
| 핸들러 호출 코드 | 요청마다 `Method.invoke` 대신 핸들러 함수를 직접 부릅니다 |
| 네이티브 이미지 메타데이터 | [네이티브 이미지](./native-image) 빌드에 필요한 리플렉션 정보 |

```kotlin
plugins {
    kotlin("jvm") version "2.5.0"
    id("com.google.devtools.ksp") version "2.3.15"
}

kotlin { jvmToolchain(25) }

dependencies {
    implementation("io.github.tmp-it-play:vaxcer:1.2.0")
    ksp("io.github.tmp-it-play:vaxcer-ksp:1.2.0")
}
```

Gradle 설정을 추가하면 기존 애플리케이션 코드를 그대로 사용할 수 있습니다. 시작 로그에서 생성된 Vaxel 정의 수와 생성 코드를 사용하는 핸들러 수를 확인할 수 있습니다.

```text
Using 12 generated Vaxel definitions; skipping classpath scanning
Registered 8 handlers, 8 with generated invokers
```

## 규칙

- 생성 코드를 사용할 때도 Vaxel의 등록 조건, `@Value`, 설정 바인딩, 주입 후보 선택에는 리플렉션 방식과 같은 규칙이 적용됩니다.
- 스캔 대상 패키지에 생성된 Vaxel 정의가 있으면 클래스패스 스캔을 생략합니다. 컴포넌트가 있는 모듈마다 KSP를 적용하세요.
- KSP가 생성자나 핸들러를 직접 호출하는 코드를 만들 수 없으면 빌드 로그에 이유를 남깁니다. 해당 Vaxel이나 핸들러에는 리플렉션을 사용합니다.
  - Vaxel 생성자가 `private`이거나 파라미터에 기본값이나 `vararg`가 있으면 리플렉션으로 Vaxel을 생성합니다. 주 생성자 없이 생성자가 여러 개인 클래스도 마찬가지입니다.
  - 핸들러가 `private`이거나 타입 변수 또는 `vararg`를 쓰면 리플렉션으로 호출합니다. 기본값이 있는 파라미터가 4개 이상일 때도 마찬가지입니다.

## vaxcer.di.mode

| 값 | 동작 |
|---|---|
| `auto` (기본) | 생성 정의가 있으면 쓰고, 없으면 스캔 |
| `generated` | 생성 정의만. 없으면 시작 실패 |
| `reflection` | 클래스패스를 스캔하고 리플렉션으로 Vaxel을 등록합니다. 생성 코드 사용 여부에 따른 동작 차이를 확인할 때 쓸 수 있습니다 |

## 옵션

기본 생성 클래스 이름은 패키지 이름과 해시로 정합니다. 이름에 사용할 모듈 식별자는 다음과 같이 직접 지정할 수 있습니다.

```kotlin
ksp { arg("vaxcer.module", "orders") }
```
