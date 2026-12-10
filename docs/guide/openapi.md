---
description: 등록한 라우트에서 OpenAPI 3.1 문서를 만들고 Swagger UI로 보기
---

# OpenAPI 문서

`vaxcer-openapi` 모듈은 문서를 처음 요청할 때 등록된 라우트를 읽어 OpenAPI 3.1 문서를 만듭니다. 어노테이션을 추가로 붙이지 않아도 됩니다.

```kotlin
implementation("io.github.vaxcer:vaxcer-openapi:1.3.0")
```

```toml
[vaxcer.openapi]
enabled = true
title = "Orders API"
version = "1.4.0"
servers = ["https://api.example.com"]
ui = true
```

`GET /openapi.json`에서 문서를, `ui = true`이면 `GET /swagger-ui`에서 Swagger UI를 볼 수 있습니다.

## 문서에 들어가는 내용

| 출처 | 문서 내용 |
|---|---|
| `@PathVariable`, `@RequestParam`, `@RequestHeader`, `@CookieValue`, 어노테이션 없는 단순 타입 | 경로 변수는 항상 필수입니다. 그 밖의 파라미터는 기본값이 없고 `null`을 허용하지 않을 때 필수입니다. |
| `@RequestBody` | 객체는 JSON, 문자열은 텍스트, 바이트 배열은 바이너리로 표시합니다. 객체를 담은 `Flow<T>`는 NDJSON으로 표시합니다. |
| `@FormField` | 파일이 있으면 `multipart/form-data`, 없으면 `application/x-www-form-urlencoded` 스키마 |
| 반환 타입 | 응답 스키마. `ResponseEntity<T>`, `Flow<T>` 등은 `T`를 씁니다. `@ResponseStatus`가 있으면 그 상태 코드를 씁니다. |
| 데이터 클래스 | `components.schemas`. Jackson의 `@JsonProperty`, `@JsonIgnore`, nullable, enum, 제네릭 타입 인자를 반영합니다. |

컨트롤러 함수는 `operationId`가 `컨트롤러.함수`, 태그가 컨트롤러 이름입니다. 람다 라우트는 경로 변수만 문서에 들어갑니다.

## 제한 사항

- 문서는 첫 요청 때 리플렉션으로 한 번 만듭니다. 네이티브 이미지에서는 리플렉션 설정이 필요합니다.
- 파라미터가 있는 컨트롤러 함수에는 기본 응답과 함께 400 응답을 표시합니다. 오류 응답의 본문 스키마와 예시는 생성하지 않습니다.
- Swagger UI 페이지는 jsDelivr CDN에서 스크립트를 받습니다. 외부 네트워크가 막힌 환경에서는 UI가 열리지 않습니다. `/openapi.json`은 영향을 받지 않습니다.
- 보안 모듈을 켜면 두 경로에도 접근 정책을 지정하세요. 운영 환경에서는 문서를 공개할지 먼저 정하세요.
