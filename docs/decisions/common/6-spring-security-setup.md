---
issue: 6
module: common
summary: 공개로 적지 않은 요청은 모두 막고, 토큰 로그인에 맞춰 세션과 CSRF 보호를 끈다
status: 확정
date: 2026-12-31
paths: [src/main/java/com/livestream/common/security, src/main/java/com/livestream/common/error/GlobalExceptionHandler.java]
related: [5]
---

> 이 문서는 #6 작업의 결정과 이유를 남긴 기록이다. 무엇이 바뀌었는지는 PR이 정확하고, 코드가 바뀌었으면 코드가 우선이다.

## 배경

회원가입과 로그인을 만들기 전에, 로그인이 필요한 요청을 막고 401과 403을 공통 오류 모양(#5)으로 응답하는 바탕을 만든다.

토큰을 만들고 확인하는 일은 로그인 이슈에서 한다. CORS는 설정하지 않는다. 로컬은 Vite, 운영은 Caddy가 중계해 브라우저에는 같은 주소로 보인다.

## 결정과 이유

| 결정 | 선택 | 이유 |
|---|---|---|
| 공개 요청 | 모두 막아 두고, 공개 요청은 기능을 만들 때 하나씩 연다 (사용자 결정) | 적는 것을 잊어도 열리지 않고 막힌다 |
| CSRF 보호 | 끈다 (사용자 결정) | Access 토큰은 헤더로 보내 브라우저가 자동으로 붙이지 않는다. 쿠키를 쓰는 재발급·로그아웃은 `SameSite=Strict`로 막는다 |
| 비로그인으로 없는 주소를 부를 때 | 401 (사용자 결정) | Spring Security의 기본 동작이라 추가 코드가 없다. 로그인하면 404가 나온다 |
| 401과 403의 응답 | 필터의 오류를 `HandlerExceptionResolver`로 전역 예외 처리에 넘긴다 | 오류 모양을 만드는 곳을 한 곳으로 유지한다 |
| 비밀번호 | BCrypt | Spring Security가 기본으로 지원하고, 정한 최대 길이(64자, 영문+숫자)가 BCrypt의 한계(72바이트) 안에 든다 |

## 버린 대안

- **없는 주소:** 401을 보내기 전에 그 주소의 API가 있는지 확인해 404로 응답하는 방법은 직접 관리할 코드가 늘어서 버렸다. 주소 오타가 로그인 문제처럼 보이는 것을 감수한다.
- **공개 방식:** 모두 열어 두고 필요한 API만 잠그는 방법은 잠그는 것을 잊으면 그대로 열려서 버렸다.

## 건드릴 때 주의

- Refresh 쿠키를 만들 때 `SameSite=Strict`를 반드시 넣는다. 빼면 재발급·로그아웃이 CSRF 공격에 열린다. 로그인 정보를 다른 쿠키로도 받게 되면 CSRF 보호를 다시 정한다.
- `DispatcherType.ERROR`와 `ASYNC`를 열어 둔 줄을 지우지 않는다. 지우면 오류를 응답하는 도중이나 비동기 응답을 마무리할 때 401로 바뀔 수 있다.
- `/a//b`나 `/a;b=1` 같은 주소, `PROPFIND`처럼 잘 쓰지 않는 요청 방식은 Spring Security가 먼저 거절해, 400이지만 `code`가 없는 Spring Boot 기본 모양으로 나간다.
- 공개 API 안에서 `AccessDeniedException`을 던지면 로그인하지 않은 사람에게도 401이 아니라 403이 나간다.
- `@WebMvcTest`에서는 `SecurityConfig`를 `@Import`해야 실제 규칙으로 시험한다.
