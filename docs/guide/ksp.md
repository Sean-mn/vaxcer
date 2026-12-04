---
description: vaxcer-ksp 로 빈 정의, 핸들러 호출 코드, 네이티브 메타데이터 생성
---

# KSP 코드 생성

`vaxcer-ksp` 는 컴파일할 때 세 가지를 만듭니다.

| 생성물 | 효과 |
|---|---|
| 빈 정의 | 시작할 때 클래스패스 스캔과 리플렉션 생성자 호출을 하지 않습니다 |
| 핸들러 호출 코드 | 요청마다 `Method.invoke` 대신 핸들러 함수를 직접 부릅니다 |
| 네이티브 이미지 메타데이터 | [네이티브 이미지](./native-image) 빌드에 필요한 리플렉션 정보 |

```kotlin
plugins {
    kotlin("jvm") version "2.5.0"
    id("com.google.devtools.ksp") version "2.3.15"
}

dependencies {
    implementation("io.github.tmp-it-play:vaxcer:1.0.0")
    ksp("io.github.tmp-it-play:vaxcer-ksp:1.0.0")
}
```

코드는 바꾸지 않습니다. 시작 로그로 적용 여부를 확인합니다.

```
컴파일 시점에 생성된 빈 정의 12개를 씁니다 (클래스패스 스캔 생략)
핸들러 8개 중 8개를 생성된 호출 코드로 부릅니다
```

## 규칙

- 생성 코드는 리플렉션 경로와 같은 규칙(조건, `@Value`, 설정 바인딩, 주입 후보 선택)을 씁니다.
- 스캔 패키지에 생성 정의가 있으면 클래스패스 스캔을 하지 않습니다. 컴포넌트는 KSP 를 적용한 모듈에 있어야 합니다. 여러 모듈에 컴포넌트가 있으면 모듈마다 KSP 를 적용합니다.
- 표현하기 어려운 경우는 그 대상만 리플렉션으로 처리하고 빌드 로그에 이유를 남깁니다.
  - 빈: private 생성자, 기본값이 있는 생성자 파라미터, vararg, 생성자가 여럿인 클래스
  - 핸들러: private 함수, 타입 변수, vararg, 기본값 파라미터 4개 이상

## vaxcer.di.mode

| 값 | 동작 |
|---|---|
| `auto` (기본) | 생성 정의가 있으면 쓰고, 없으면 스캔 |
| `generated` | 생성 정의만. 없으면 시작 실패 |
| `reflection` | 생성 코드를 쓰지 않음. 문제를 비교할 때 씁니다 |

## 옵션

생성 클래스 이름은 패키지와 해시로 정합니다. 고정하려면:

```kotlin
ksp { arg("vaxcer.module", "orders") }
```
