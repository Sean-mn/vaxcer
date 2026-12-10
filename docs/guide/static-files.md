---
description: 클래스패스나 디렉터리의 정적 파일 제공, 캐시 헤더, 경로 규칙
---

# 정적 파일

`src/main/resources/static`에 파일을 두면 별도 설정 없이 제공됩니다. `static/index.html`은 `/`에서, `static/css/site.css`는 `/css/site.css`에서 응답합니다.

```toml
[vaxcer.static]
enabled = true
locations = ["classpath:static", "file:/var/www/uploads"]
path = "/"
cache-control = "max-age=3600"
```

| 키 | 기본값 | 동작 |
|---|---|---|
| `enabled` | `true` | 정적 파일 제공 여부 |
| `locations` | `["classpath:static"]` | 파일을 찾을 위치. `classpath:`는 클래스패스 디렉터리, `file:`은 파일 시스템 디렉터리입니다. 앞에 쓴 위치부터 찾습니다. |
| `path` | `/` | 정적 파일을 제공할 URL 경로. `/assets`로 지정하면 `/assets/app.js`가 `app.js`를 찾습니다. |
| `cache-control` | 없음 | 정적 응답에 붙일 `Cache-Control` 값 |

## 동작 규칙

- 등록된 라우트가 우선합니다. 어떤 라우트와도 맞지 않는 GET, HEAD 요청만 정적 파일을 찾습니다. 파일도 없으면 404로 응답합니다.
- `/`나 `/docs/`처럼 디렉터리 경로를 요청하면 그 디렉터리의 `index.html`을 제공합니다.
- `Content-Type`은 파일 확장자로 정합니다. 모르는 확장자는 `application/octet-stream`입니다.
- 파일의 수정 시각을 알 수 있으면 `Last-Modified` 헤더를 보냅니다. 이 시각이 요청의 `If-Modified-Since`와 같거나 이전이면 304로 응답합니다.
- 크기가 1MiB(1,048,576바이트)를 넘거나 크기를 알 수 없는 파일은 나눠 보냅니다.

## 보안

- 경로에 `.`, `..` 세그먼트, 백슬래시, NUL 문자가 있으면 404로 응답합니다. `file:` 위치에서는 심볼릭 링크를 따라 위치 밖으로 나가는 파일도 제공하지 않습니다.
- 정적 파일 응답은 [라우트 접근 정책](./security)을 거치지 않습니다. 보안 모듈을 켜도 정적 위치의 파일은 누구나 읽을 수 있습니다. 인증이 필요한 파일은 컨트롤러로 제공하세요.
- `file:` 위치에는 공개할 파일만 두세요. 업로드 디렉터리를 지정하면 사용자가 올린 HTML도 같은 출처에서 열립니다.
