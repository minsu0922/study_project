# 03. API 명세

> 모든 응답은 [04-response-format](04-response-format.md)의 envelope를 따른다(아래 예시는 `data` 내부만 표기하거나 축약).
> 인증: `Authorization: Bearer <accessToken>`. 재발급은 [`POST /api/auth/refresh`](#post-apiauthrefresh).
> Base URL: `/api` · 🔒 = 로그인 필요 · 🛡️ = **ADMIN 전용**

## 전체 엔드포인트 (66개 — 사용자 21 · 관리자 45)

| 묶음 | 엔드포인트 | |
|---|---|---|
| **인증** | `POST /api/auth/signup` · `login` · `refresh` · `logout` · `GET /api/auth/availability` | [↓](#post-apiauthsignup) |
| **소셜 로그인** | `GET /api/auth/social` · `POST /api/auth/social/signup`<br>`GET /api/me/social` · `POST /api/me/social/{provider}/link` · `/confirm` · `DELETE /api/me/social/{provider}` 🔒 | [34](../login-security/34-social-login.md#api) |
| **문서** | `GET /api/documents` · `/{slug}` | [↓](#get-apidocuments) |
| **퀴즈** | `GET /api/quiz` · `/{problemId}` · `POST /api/quiz/submit` 🔒 | [↓](#get-apiquiz) |
| **문제 목록** | `GET /api/problems` 🔒 · `GET /api/me/study-summary` 🔒 | [↓](#get-apiproblems-) |
| **내 학습** | `GET /api/me/wrong-answers` 🔒<br>`GET /api/me/reviews` · `/reviews/today` 🔒<br>`GET /api/me/daily-quiz` 🔒 | [↓](#get-apimewrong-answers-) |
| **오류 제보** | `POST /api/me/problem-reports` 🔒 | [↓](#post-apimeproblem-reports-) |
| **문의** | `GET`·`POST /api/me/inquiries` 🔒 · `GET /api/admin/inquiries` · `POST /{id}/answer` 🛡️ | [↓](#문의-api) |
| **학습 로드맵** | `GET /api/learning-paths` · `/{key}` · `/{key}/steps/{seq}/problems`<br>`GET /api/me/learning-paths/current` · `/recommended` 🔒 · `POST`·`DELETE /api/me/learning-paths/{key}` 🔒<br>`/api/admin/learning-paths`(8) 🛡️ | [↓](#학습-로드맵-api) |
| **토론방** | `GET /api/quiz/posts` · `/{problemId}/posts` · `/posts/{postId}` · `/posts/{postId}/comments` · `/post-counts`<br>`POST`·`PUT`·`DELETE /api/me/posts` 🔒 · `/api/me/comments` 🔒 · `POST /api/me/comment-reports` 🔒 | [↓](#토론방-api) |
| **관리자·문제** | `GET`·`POST /api/admin/problems` · `GET`·`PUT`·`DELETE /{id}` · 제목/근거 백필 🛡️ | [↓](#관리자-api-️) |
| **관리자·문서** | `POST /api/admin/documents` · `PUT`·`DELETE /{id}` 🛡️ | [↓](#관리자-api-️) |
| **관리자·통계** | `GET /api/admin/dashboard` 🛡️ | [↓](#관리자-api-️) |
| **관리자·주제 대기열** | `GET`·`POST /api/admin/topic-queue` · `DELETE /{id}` · `/{id}/move` 🛡️ | [↓](#ai-검수-api-️) |
| **AI 검수** | `/api/admin/llm-problems`(9) · `/llm-documents`(5) 🛡️ | [↓](#ai-검수-api-️) |
| **관리자·제보함** | `GET /api/admin/reports` · `/pending-count` · `POST /{id}/accept` · `/{id}/dismiss` 🛡️ | [↓](#post-apimeproblem-reports-) |

> 관리자·AI 검수 API는 **경로 접두사 `/api/admin/**` 전체에 `hasRole(ADMIN)`이 한 줄로 걸린다.**
> 컨트롤러마다 권한을 적지 않는 이유는 하나만 빠뜨려도 뚫리기 때문이다 — 경로가 곧 경계다.

## 쉽게 말하면

API는 **앱과 서버가 주고받는 창구 목록**이다. 🪟
"어떤 주소로, 어떤 방식(GET/POST)으로 요청하면, 무엇을 돌려주는지"를 미리 약속해 둔 것.
아래 표의 🔒(자물쇠)가 붙은 창구는 **로그인(토큰)이 있어야** 이용할 수 있고, 나머지는 누구나 쓸 수 있다.
로그인이 실제로 어떻게 동작하는지는 [06-security-jwt](../login-security/06-security-jwt.md)에 있다.

사용자가 쓰는 창구는 이 15개다. 나머지 33개는 **관리자 전용**이라 평소엔 안 보인다.

| 메서드 | 경로 | 인증 | 설명 |
|---|---|---|---|
| POST | `/api/auth/signup` | ✕ | 회원가입 |
| POST | `/api/auth/login` | ✕ | 로그인 → 토큰 발급 |
| POST | `/api/auth/refresh` | ✕ | 토큰 재발급(1회용 회전) |
| POST | `/api/auth/logout` | ✕ | refresh 폐기 |
| GET | `/api/documents` | ✕ | 문서 목록(도메인/태그 필터, 페이징) |
| GET | `/api/documents/{slug}` | ✕ | 문서 단건 |
| GET | `/api/documents/{slug}/next-reads` | ✕ | 다음에 읽을 글 두 편 |
| GET | `/api/quiz` | ✕ | 필터로 문제 N개 |
| GET | `/api/quiz/{problemId}` | ✕ | 문제 단건(목록에서 고른 한 문제를 푼다) |
| POST | `/api/quiz/submit` | ✓ | 답안 제출 → 채점 + 해설 |
| GET | `/api/problems` | ✓ | 문제 목록 화면 — 개인화·필터·페이징 ([18](../screens/18-problem-list-ui.md)) |
| GET | `/api/me/study-summary` | ✓ | 통계 카드 4칸 + 분야별 진척 ([18](../screens/18-problem-list-ui.md)) |
| GET | `/api/me/wrong-answers` | ✓ | 오답노트 |
| GET | `/api/me/reviews/today` | ✓ | 오늘의 복습 (로드맵 4 — [10](../learning/10-spaced-repetition.md)) |
| GET | `/api/me/reviews` | ✓ | 내 복습 현황 전체 (로드맵 4) |
| GET | `/api/me/daily-quiz` | ✓ | 오늘의 퀴즈 세트 (로드맵 6 — [12](../learning/12-daily-quiz.md)) |

---

## POST /api/auth/signup
회원가입.

**Request**
```json
{ "username": "minsu_01", "password": "abcd1234", "nickname": "민수", "agreed": true }
```
- `username`: 영문·숫자·밑줄 4~20자, 필수, 중복 불가(소문자로 낮춰 저장)
- `password`: 8자 이상, 영문+숫자 포함, 72바이트까지(영문 72자, 한글 24자)
- `nickname`: 한글·영문·숫자·밑줄 2~12자, 필수, 중복 불가. 운영진으로 보이는 말(관리자·운영자·admin 등)은 받지 않는다
- `agreed`: 만 14세 이상이고 이용약관에 동의했는지. `true`가 아니거나 빠지면 400

**Response 201**
```json
{
  "success": true,
  "data": {
    "id": 1, "username": "minsu_01", "role": "USER",
    "tokens": { "accessToken": "...", "tokenType": "Bearer", "expiresIn": 3600 }
  },
  "error": null
}
```
- `tokens`: 로그인 응답과 같은 묶음. 화면은 이 토큰으로 바로 로그인 상태가 되고 로그인 API를 다시 부르지 않는다
- refresh 토큰은 로그인과 같이 `Set-Cookie`로 나간다

**에러**: `VALIDATION_ERROR`(400), `AUTH_001` 아이디 중복(409), `DISCUSSION_004` 닉네임 중복(409), `DISCUSSION_010` 쓸 수 없는 닉네임(400)

---

## GET /api/auth/availability
가입 전에 아이디나 닉네임을 쓸 수 있는지 묻는다. 가입 화면이 입력 도중에 부른다. 로그인 없이 쓴다.

- `?username=minsu_01` 또는 `?nickname=민수` — 둘 중 하나만 보낸다. 둘 다 없거나 둘 다 있으면 400.

**Response 200**
```json
{ "success": true, "data": { "available": false, "reason": "이미 사용 중인 아이디입니다." }, "error": null }
```
- 쓸 수 있으면 `available: true`이고 `reason`은 비어 있다.
- 형식이 틀렸거나, 이미 있거나, 운영진으로 보이는 닉네임이면 `available: false`와 이유가 온다.
  가입이 같은 값을 거절할 때와 같은 규칙, 같은 문구다.
- GET이라 인증 경로의 요청 제한(분당 5회)이 아니라 일반 한도(분당 60회)를 쓴다.

---

## POST /api/auth/login
로그인 → access 토큰은 응답 본문으로, refresh 토큰은 쿠키로 발급.

**Request**
```json
{ "email": "user@example.com", "password": "abcd1234" }
```
**Response 200**
```json
{
  "success": true,
  "data": {
    "accessToken": "eyJhbGciOi...",
    "tokenType": "Bearer",
    "expiresIn": 3600
  },
  "error": null
}
```
- `expiresIn`: 초 단위(예 3600 = 1시간).
- **refresh 토큰은 본문에 없다**(2026-10-09). `Set-Cookie: refresh_token=...; Path=/api/auth; HttpOnly; SameSite=Strict`로
  나간다. 화면 코드가 읽을 수 없어 스크립트가 주입돼도 14일짜리 토큰은 빼 가지 못한다.
- **Redis가 죽어 있으면 그 쿠키가 나가지 않는다**(fail-open). 로그인 자체는 성공시킨다 —
  자동 재로그인이 안 되는 불편과 아예 못 쓰는 장애는 무게가 다르다. 자세히는 [06](../login-security/06-security-jwt.md).

**에러**: `AUTH_002` 인증 실패(401)

---

## POST /api/auth/refresh
access 토큰 재발급. **refresh 토큰은 1회용**이라 쓰는 순간 새것으로 교체된다(회전).

**Request** — 본문 없음. 브라우저가 `refresh_token` 쿠키를 실어 보낸다.

**Response 200** — `login`과 같은 모양(새 access). **새 refresh는 쿠키로 다시 내려간다.**

- 쿠키가 없을 때만 본문 `{ "refreshToken": "..." }`을 본다. 쿠키로 옮기기 전에 로그인한 브라우저를
  한 번 받아 주는 자리다.

- 옛 refresh를 다시 쓰면 `AUTH_005`(401). Redis에서 `GETDEL`로 **읽으면서 지우기** 때문이다.
  탈취된 토큰이 재사용되면 그 시점에 막힌다.

**에러**: `AUTH_005` refresh 무효/만료(401) → 다시 로그인

---

## POST /api/auth/logout
쿠키의 refresh 토큰을 폐기하고 쿠키를 지운다. 본문은 없다.

- access 토큰은 **서버가 취소할 수 없다**(JWT는 서명만 보고 검증하므로). 만료까지는 유효하다.
  그래서 로그아웃은 "다음 재발급을 막는 것"까지가 최선이고, 그 대신 access 수명을 짧게 둔다.
- 이미 없는 토큰으로 호출해도 **200**이다. 로그아웃은 멱등해야 한다 — 두 번 눌렀다고 에러를 보여 줄 이유가 없다.

---

## GET /api/documents
문서 목록. 도메인/태그 필터 + 페이징.

**Query params**
| 이름 | 필수 | 예 | 설명 |
|---|---|---|---|
| `domain` | ✕ | `NETWORK` | 분야 코드(domain_setting 등록부의 코드) |
| `tag` | ✕ | `tcp` | 태그명(복수: `?tag=tcp&tag=osi`) |
| `page` | ✕ | `0` | 0-base, 기본 0 |
| `size` | ✕ | `20` | 기본 20, 최대 100 |
| `sort` | ✕ | `createdAt,desc` | 기본 `createdAt,desc` |

**Response 200** (`data`는 페이지 구조)
```json
{
  "content": [
    { "id": 10, "domain": "NETWORK", "domainLabel": "네트워크",
      "title": "OSI 7계층", "slug": "osi-7-layer",
      "tags": ["osi", "network"], "updatedAt": "2026-07-01T12:00:00",
      "edition": null }
  ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1, "hasNext": false
}
```
- 목록은 `content_md`(본문) 제외 — 단건에서만 반환.
- `edition`(2026-09-03): `"입문편"` / `"심화편"` / `null`. **짝이 되는 편이 실제로 있을 때만** 채운다.
  두 편은 제목이 똑같으므로 목록에서 이 값이 유일한 구별 수단이다(docs/15).
  한 편짜리 문서는 `null`이고 화면은 배지를 그리지 않는다 — 없는 심화편을 있다고 말하지 않기 위해서다.
- 태그 조인 N+1은 로드맵 1(QueryDSL+fetch join)에서 최적화 → 지금은 기능 우선.

---

## GET /api/documents/{slug}
문서 단건(본문 포함).

**Response 200**
```json
{
  "id": 10, "domain": "NETWORK", "domainLabel": "네트워크",
  "title": "OSI 7계층", "slug": "osi-7-layer",
  "contentMd": "# OSI 7계층\n...", "source": "https://...",
  "tags": ["osi", "network"],
  "createdAt": "2026-06-01T09:00:00", "updatedAt": "2026-07-01T12:00:00",
  "edition": "입문편", "counterpartSlug": "osi-7-layer-advanced"
}
```
- `edition`·`counterpartSlug`(2026-09-03): 짝이 되는 편이 **실제로 있을 때만** 채운다. 없으면 둘 다 `null`.
  둘을 함께 켜고 끄는 이유는 화면이 배지와 링크를 한 조건으로 그리기 때문이다 —
  따로 놀면 "다른 편이 있다"고 말해 놓고 갈 길은 안 알려 주는 화면이 나온다.
- 짝은 저장하지 않고 slug 규칙(`X` ↔ `X-advanced`)으로 파생한다(`DocumentEditions`).
  파생 가능한 값을 저장하면 그 칸과 slug가 어긋난 채 엉뚱한 문서로 가는 링크가 생긴다.

**에러**: `DOC_001` slug 없음(404)

---

## GET /api/documents/{slug}/next-reads
문서 아래 「다음에 읽을 글」 두 편(2026-11-08). 인증 없이 열린다.

**Response 200**
```json
[
  { "slug": "public-private-ip-network-address-translation", "title": "공인 IP와 사설 IP 사이의 네트워크 주소 변환",
    "edition": "입문편", "reason": "네트워크 입문 코스 · 다음 단계", "summary": "인터넷 주소는 개수가 정해져 있다" }
]
```
- 쿼리 `course`(선택, 예 `custom:5`): 글을 연 코스의 키. 그 코스를 맨 먼저 보고, 다음 주제는 그 코스가 정한 첫 편으로 잇는다. 없는 키는 무시한다.
- 고르는 순서: 이 문서가 든 코스(관리자 코스 → 분야 코스)에서 뒤에 오는 주제, 모자라면 태그가 겹치는 주제.
  태그는 드문 것일수록 무겁게 센다. `reason`은 고른 근거를 그대로 적는다(`#tcp 태그가 같은 글`).
- 같은 주제의 다른 편은 고르지 않는다. `course` 없이 심화편을 읽는 중이면 다음 주제도 심화편으로 잇는다.
- `summary`는 그 글 「정리」·「심화편 정리」(옛 구조는 「핵심 요약」) 첫 항목의 굵은 제목이다. 없으면 `null`.
- 단건 응답에 넣지 않고 따로 둔 이유: 단건은 Redis에 캐시돼 코스 순서를 바꿔도 옛 추천이 남는다.

**에러**: `DOC_001` slug 없음·숨긴 문서(404)

---

## GET /api/quiz
필터로 문제 N개 조회(풀이용, 정답/해설 미포함).

**Query params**
| 이름 | 필수 | 예 | 설명 |
|---|---|---|---|
| `domain` | ✕ | `NETWORK` | 분야 코드(domain_setting 등록부의 코드) |
| `level` | ✕ | `BEGINNER` | Difficulty enum |
| `type` | ✕ | `MULTIPLE_CHOICE` | ProblemType (ESSAY 제외) |
| `size` | ✕ | `10` | 반환 문제 수, 기본 10, 최대 50 |

**Response 200**
```json
{
  "problems": [
    {
      "id": 100, "domain": "NETWORK", "difficulty": "BEGINNER", "type": "MULTIPLE_CHOICE",
      "question": "TCP는 몇 계층 프로토콜인가?",
      "choices": [
        { "id": 1, "seq": 1, "text": "물리 계층" },
        { "id": 2, "seq": 2, "text": "전송 계층" }
      ]
    },
    {
      "id": 101, "type": "OX", "difficulty": "BEGINNER", "domain": "NETWORK",
      "question": "UDP는 연결지향적이다.", "choices": [], "matchOptions": []
    },
    {
      "id": 102, "type": "MATCHING", "difficulty": "BEGINNER", "domain": "DATABASE",
      "question": "다음 격리 수준과 그 성질을 알맞게 연결하시오.",
      "choices": [
        { "id": 7, "seq": 1, "text": "READ COMMITTED" },
        { "id": 8, "seq": 2, "text": "SERIALIZABLE" }
      ],
      "matchOptions": [
        { "token": "a3f19c024b71", "text": "순차 실행과 같은 결과를 보장한다" },
        { "token": "77bc0e5d1a3f", "text": "커밋된 값만 읽지만 두 번 읽으면 달라질 수 있다" }
      ]
    }
  ]
}
```
- **정답(`is_correct`)·`answer`·`explanation`은 절대 미노출** (채점 시에만 반환).
- `choices`는 `choice` 행을 쓰는 유형만 채운다 — 객관식은 보기, **짝짓기는 왼쪽 열**,
  순서 배열은 배열할 항목. OX/단답형은 빈 배열.
- `matchOptions`는 **짝짓기만** 채운다(오른쪽 열). 그 밖의 유형은 빈 배열.
- **오른쪽 열은 행 id가 아니라 `token`으로 나간다.** 짝짓기는 한 `choice` 행이 한 쌍이라
  (V16), 오른쪽을 그 행의 id와 함께 내보내면 왼쪽 id와 맞춰 보는 것만으로 답이 드러난다.
  토큰은 `SHA-256(problemId + match_text)` 앞 12자라 되돌릴 수 없고, 텍스트에서 다시 계산되므로
  서버가 섞은 순서를 기억할 필요도 없다(무상태 유지).
- **오른쪽 열은 요청마다 다시 섞인다.** 보기 섞기가 정답 위치 편향을 지우려는 *개선*인 것과 달리,
  이쪽은 안 섞으면 왼쪽 n번째와 오른쪽 n번째가 그대로 짝이 되어 문제가 성립하지 않는다.

---

## GET /api/problems  🔒
문제 목록 화면(`problems.html`)의 한 판. 설계 배경은 [18-problem-list-ui](../screens/18-problem-list-ui.md).

**왜 로그인을 요구하나**: 이 목록의 모든 줄이 "나와의 관계"(맞혔나·언제 풀었나·복습할 때인가)를
달고 있다. 그걸 뺀 목록은 그냥 카탈로그이고, 그건 이미 `GET /api/quiz`가 한다.

**Query params**
| 이름 | 필수 | 예 | 설명 |
|---|---|---|---|
| `domain` | ✕ | `NETWORK` | 분야 코드(domain_setting 등록부의 코드) |
| `difficulty` | ✕ | `BEGINNER` | Difficulty enum (`/api/quiz`는 `level`, 여기는 `difficulty`) |
| `state` | ✕ | `UNSOLVED` | `UNSOLVED`/`CORRECT`/`WRONG`. 없으면 전체 |
| `reviewDue` | ✕ | `true` | 지금 복습 차례인 문제만 |
| `page`·`size` | ✕ | `0`·`20` | 기본 20개 |

**Response 200**
```json
{
  "content": [
    {
      "id": 100, "title": "TCP 3-way 핸드셰이크의 목적",
      "domain": "NETWORK", "domainLabel": "네트워크",
      "difficulty": "BEGINNER", "type": "MULTIPLE_CHOICE",
      "lastAttemptedAt": "2026-08-28T21:14:00", "state": "CORRECT", "reviewDue": false
    }
  ],
  "page": 0, "size": 20, "totalElements": 128, "totalPages": 7, "hasNext": true
}
```
- **정렬은 고정**(분야 → 난이도 → id)이고 파라미터로 받지 않는다. 첫 스펙의 "미풀이 우선"은
  한 문제를 풀고 돌아올 때마다 그 줄이 뒤로 밀려 목록 전체가 한 칸 당겨진다 — 무한 스크롤을
  뺀 이유와 같은 문제다. 그 정렬이 하려던 일은 `state=UNSOLVED` 필터가 이미 한다.
- `state`는 **"한 번이라도 맞혔나"**로 판정한다(`CORRECT`는 마지막 시도가 오답이어도 유지).
  "지금도 아는지"는 `reviewDue`가 따로 답한다.
- `lastAttemptedAt`은 한 번도 안 풀었으면 `null`. "안 풀었다"와 "오래전에 풀었다"는 다른 말이라
  0이나 빈 문자열로 뭉개지 않는다.
- `title`이 비어 있으면 **서버가** 지문 앞부분으로 채워 내린다(화면마다 대체하면 규칙이 갈라진다).
  단 관리 화면은 예외로 `null`을 그대로 받는다 — 거기서는 "제목 없음"이 고쳐야 할 정보다.

---

## GET /api/me/study-summary  🔒
문제 목록 화면의 통계 카드 4칸 + 분야별 진척. 화면을 열 때 한 번만 부른다.

**Response 200**
```json
{
  "stats": { "solvedTotal": 128, "correctRate": 64, "solvedThisWeek": 14, "reviewDue": 9 },
  "domains": [ { "domain": "NETWORK", "label": "네트워크", "solved": 18 } ]
}
```
- **목록과 API를 가른 이유**: 목록은 필터·쪽을 바꿀 때마다 다시 부르는데 통계는 그때마다
  바뀌지 않는다. 한 응답에 담으면 필터를 만질 때마다 집계 쿼리 넷이 같이 돈다.
- `correctRate`는 제출이 하나도 없으면 `null` — 0%(다 틀렸다)와 "아직 안 풀었다"는 정반대 신호다.
- `domains`는 **맞힌 개수만** 주고 분모(전체 문제 수)를 주지 않는다. 배치가 매일 문제를 더해
  분모가 커지므로, 비율로 보이면 어제 40%가 오늘 37%가 된다 — 아무것도 잘못하지 않았는데
  뒷걸음질친 것처럼 보인다.
- 스트릭(연속 일수)은 없다. `solvedThisWeek`가 그 자리를 대신한다(2026-08-29 제거).

---

## GET /api/interview-cards
면접 질문 카드 뽑기(docs/learning/36). 비로그인도 쓴다. `domain`(선택), `size`(기본 10, 1~50으로 자름).
```json
[ { "slug": "x-advanced", "documentTitle": "…", "domain": "OS", "question": "…?", "answerMd": "…" } ]
```
- 카드는 저장하지 않는다. 공개 문서 본문의 「### Q.」 절을 요청 때마다 잘라 섞는다.
- 답을 처음부터 함께 준다. 스스로 채점하는 카드라 숨길 정답이 없다.

## GET /api/interview-cards/domains
카드가 있는 분야와 장수. `[ { "domain": "NETWORK", "count": 93 } ]`

## POST /api/me/interview-cards/grade  🔒
카드 한 장의 알았다·몰랐다 기록. `{ "slug": "x-advanced", "question": "…?", "knew": false }`
- 몰랐다면 복습 사다리 첫 칸에 오른다. 규칙은 docs/learning/36 「2단계」.
- 실제 카드가 아니면 `DOC_003`(404).

## GET /api/me/interview-cards/due  🔒
오늘 복습할 카드, 오래 밀린 것부터 50장까지. 응답 모양은 `GET /api/interview-cards`와 같다.

---

## POST /api/quiz/submit  🔒
답안 제출 → 즉시 채점 + 해설 반환. `Submission` 저장.

**Request**
```json
{ "problemId": 100, "userAnswer": "2" }
```
- `userAnswer` 규칙(type별):
  - MULTIPLE_CHOICE → 선택한 `choiceId`의 문자열(예 `"2"`)
  - OX → `"O"` / `"X"`
  - SHORT_ANSWER → 자유 텍스트(예 `"전송 계층"`)
  - MATCHING → `"왼쪽choiceId-오른쪽token"`을 `|`로 이은 것(예 `"7-77bc0e5d1a3f|8-a3f19c024b71"`).
    **이은 순서는 상관없다** — 각 쌍을 독립적으로 판정한다
  - ORDERING → 배열한 `choiceId`를 순서대로 `|`로 이은 것(예 `"12|9|11|10"`)
- **MATCHING·ORDERING은 항목을 전부 보내야 한다.** 개수가 다르거나 같은 항목이 두 번 오면
  오답이 아니라 `400 COMMON_001`이다(사유는 `01-data-model.md`의 채점 로직 요약 참고).

**Response 200**
```json
{
  "problemId": 100,
  "correct": true,
  "correctAnswer": "전송 계층",
  "explanation": "TCP/UDP는 전송(Transport) 계층 프로토콜이다.",
  "submissionId": 5001,
  "documentSlug": "osi-7-layer",
  "arrival": {
    "light": "FULL",
    "stationId": 1107, "stationName": "HTTP 메서드",
    "lineCode": "NETWORK", "lineLabel": "네트워크", "colorNo": 1,
    "clearedEdition": "ADVANCED",
    "lineLit": 7, "lineTotal": 15,
    "litCount": 10, "level": "DRIVER", "levelUp": false, "nextLevelAt": 15,
    "lineCleared": false, "scarf": [],
    "next": { "id": 1108, "name": "쿠키", "slug": "http-cookie" }
  }
}
```
- `arrival`: 이 정답으로 노선도의 역에 불이 켜졌을 때만 온다. 아니면 `null`이다. 편 하나의 문제를 다 맞히면 `HALF`,
  공개된 편을 다 마치면 `FULL`. 설계는 [33-subway-map](../screens/33-subway-map.md) 4절
- `correctAnswer`: 객관식=정답 Choice text, OX=`O`/`X`, 단답형=대표 정답(첫 `|` 토큰),
  짝짓기=`"왼쪽 → 오른쪽"` 쌍을 **줄바꿈**으로 이은 것, 순서 배열=항목 글을 `" → "`로 이은 것.
  저장값(`"3|2|1|4"`, 토큰)을 그대로 내보내면 학습자가 읽을 수 없어 서버가 글자로 되돌린다.
- `documentSlug`: 이 문제의 **근거 개념 문서**. 프론트가 "이 개념 문서 읽기" 링크를 띄운다.
  근거 문서가 없거나 **그 문서가 아직 승인되지 않았으면 `null`** — 서버가 존재를 확인하고
  없으면 아예 안 내려보낸다. 링크를 눌렀는데 404가 나는 것이 링크가 없는 것보다 나쁘기 때문이다.
- **채점 규칙**은 `01-data-model.md`의 "채점 로직 요약" 참조.

**에러**:
- `QUIZ_001` 문제 없음(404)
- `QUIZ_002` ESSAY 등 미지원 타입(400)
- `AUTH_003` 미인증(401)

---

## GET /api/me/wrong-answers  🔒
로그인 사용자의 오답노트. `Submission where is_correct=false` 기반(ADR-0002).

**Query params**: `domain`(선택), `page`(기본0), `size`(기본20)

**Response 200** (페이지 구조)
```json
{
  "content": [
    {
      "problemId": 100, "domain": "NETWORK", "difficulty": "BEGINNER", "type": "MULTIPLE_CHOICE",
      "question": "TCP는 몇 계층 프로토콜인가?",
      "myAnswer": "물리 계층", "correctAnswer": "전송 계층",
      "explanation": "...", "lastSubmittedAt": "2026-07-01T12:30:00",
      "documentSlug": "osi-7-layer"
    }
  ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1, "hasNext": false
}
```
- 같은 문제를 여러 번 틀렸어도 **문제당 1행(최신 오답 기준)** 으로 집계 → 이 집계 로직이 무거워지면 `ReviewItem` 분리(ADR-0002).
- 자료가 딸린 문제는 `code`·`codeFocusLine`·`codeLanguage`도 싣는다. `codeLanguage`가 `text`면 화면이 코드 상자 대신 글 자료나 터미널 창으로 그린다.
- `documentSlug`도 **존재하는 문서만** 내려간다. 목록이라 문서를 한 건씩 확인하면 N+1이 되므로,
  slug를 모아 `IN` 한 번으로 확인한다.

## GET /api/me/wrong-answers/of  🔒
지정한 문제들의 오답 카드만 준다(2026-10-20). 복습 화면이 목록 한 쪽에 보이는 문제의 내 답·해설을 한 번에 받는다.

**Query params**: `problemIds`(필수, 콤마로 잇는다. 50개까지)

**Response 200**: 위 `content`의 항목과 같은 모양의 **배열**(페이지가 아니다). 내 오답이 없는 id는 빠진다.

---

## GET /api/me/reviews/today  🔒
오늘 복습할 문제 목록 — 간격 사다리에서 복습 예정 시각이 지난 문제만, 오래 밀린 순.
설계·상태 전이 규칙은 [10-spaced-repetition](../learning/10-spaced-repetition.md)(로드맵 4, ADR-0004).

**Query params**: `page`(기본 0), `size`(기본 20, 최대 50)

**Response 200** (페이지 구조)
```json
{
  "content": [
    {
      "problemId": 42, "domain": "NETWORK", "domainLabel": "네트워크",
      "difficulty": "INTERMEDIATE", "type": "MULTIPLE_CHOICE",
      "question": "TCP 3-way handshake의 순서로 옳은 것은?",
      "choices": [ { "id": 170, "seq": 1, "text": "SYN → SYN+ACK → ACK" } ],
      "stage": 1, "nextReviewAt": "2026-07-07T09:00:00", "reviewCount": 2
    }
  ],
  "page": 0, "size": 20, "totalElements": 3, "totalPages": 1, "hasNext": false
}
```
- 문제 부분은 `GET /api/quiz`의 풀이용 형태와 동일(**정답·해설 없음** — 복습도 "풀어 보는" 것).
- 답 제출은 별도 API 없이 `POST /api/quiz/submit` 그대로 — 채점 결과가 사다리 승급/리셋에 자동 반영된다.
- 빈 목록은 에러가 아니라 정상(오늘 복습할 게 없음).

---

## GET /api/me/reviews  🔒
내 복습 현황 전체(졸업 포함) — 대시보드/진척 확인용.

**Query params**: `status`(선택 — `LEARNING`/`GRADUATED`), `page`(기본 0), `size`(기본 20, 최대 50)

**Response 200** (페이지 구조)
```json
{
  "content": [
    { "problemId": 42, "question": "TCP 3-way ...", "domain": "NETWORK", "domainLabel": "네트워크",
      "stage": 1, "status": "LEARNING", "reviewCount": 2,
      "nextReviewAt": "2026-07-10T09:00:00", "due": false }
  ],
  "page": 0, "size": 20, "totalElements": 8, "totalPages": 1, "hasNext": false
}
```
- `due`(지금 풀 때가 됐는지)는 저장값이 아니라 **응답 조립 시 계산**(시간으로 파생되는 값은 저장하지 않는다 — docs/10).
- 정렬은 `nextReviewAt asc` 고정(급한 복습부터).

---

## GET /api/me/daily-quiz  🔒
오늘의 퀴즈 세트. 배합 규칙과 지연 생성은 [12-daily-quiz](../learning/12-daily-quiz.md).

**Response 200**
```json
{
  "quizDate": "2026-08-13",
  "completed": false,
  "progress": { "total": 10, "solved": 3 },
  "items": [
    { "seq": 1, "source": "REVIEW", "solved": true,
      "problem": { "problemId": 42, "question": "...", "choices": [ ... ] } }
  ]
}
```
- **호출하는 순간 세트가 만들어진다**(지연 생성). 배치로 미리 만들지 않는 이유:
  안 들어오는 사용자 몫까지 매일 만들면 대부분이 버려진다.
- 같은 날 여러 번 불러도 **같은 세트**가 온다. DB의 `uk_dailyquiz_user_date`가 보장한다.
- `source`는 그 문항이 어느 배합 칸에서 왔는지(`REVIEW`/`WEAK`/`NEW`/`GENERAL`).
- 답 제출은 `POST /api/quiz/submit` 그대로 — 한 트랜잭션에서 채점·사다리·세트 진행이 함께 반영된다.

---

## POST /api/me/problem-reports  🔒

문제 오류 제보(V17). 검수를 통과해 출제된 뒤에야 드러나는 결함을 학습자가 알리는 통로다.

**Request**
```json
{ "problemId": 42, "reason": "WRONG_ANSWER", "detail": "2번도 정답으로 보입니다" }
```

**Response 201**
```json
{ "id": 7, "problemId": 42, "problemTitle": "…", "question": "…",
  "reason": "WRONG_ANSWER", "reasonLabel": "정답으로 표시된 보기가 실제로는 틀렸다",
  "detail": "2번도 정답으로 보입니다", "status": "PENDING",
  "adminNote": null, "createdAt": "2026-09-02T17:23:40", "resolvedAt": null }
```

- `reason`은 **필수이고 코드**다(`WRONG_ANSWER` `AMBIGUOUS` `EXPLANATION_MISMATCH`
  `CONTRADICTS_DOCUMENT` `TYPO` `OTHER`). 자유 입력이 아닌 이유: 이 값이 다음 생성
  프롬프트로 가는데, 같은 지적이 매번 다른 문장이면 되먹임이 흩어진다(거절 사유 칩과 같은 판단).
- `detail`은 선택(500자). 제보의 문턱을 낮추는 것이 목적이라 강제하지 않는다.
- **한 사람당 한 문제에 한 번**(`REPORT_001`). DB의 `uk_report_problem_user`가 최종 방어이고,
  서비스의 사전 검사는 사람이 읽을 메시지를 주기 위한 것이다.
- 제보자는 토큰에서 꺼낸다 — 경로에도 본문에도 사용자를 받지 않는 `/api/me/**` 규칙.
- 목록 조회 API는 **없다**. "내 제보 어떻게 됐지"에 답하려면 알림 통로가 있어야 하는데
  그것부터 없어서, 화면이 생기는 날 더한다.

### 제보함  🛡️

| 메서드 | 경로 | 비고 |
|---|---|---|
| GET | `/api/admin/reports?status=&page=&size=` | 정렬은 상태가 정한다 — 대기는 오래된 순, 나머지는 최신순 |
| GET | `/api/admin/reports/pending-count` | 메뉴 배지 |
| POST | `/api/admin/reports/{id}/accept` | 바디 `{"note":"…"}`(선택). **인정된 사유만 프롬프트로 되먹여진다** |
| POST | `/api/admin/reports/{id}/dismiss` | 지적이 틀렸다는 판정 — 되먹임에 쓰이지 않는다 |

- 인정·기각은 **문제를 고치지 않는다.** 어떻게 고칠지는 문제마다 달라(정답 교체·보기 수정·삭제)
  API가 대신 정할 수 없다. 화면은 판정 버튼 옆에 문제 수정 화면 링크를 둔다.
- 되먹임은 거절 사유와 **같은 파일**(`generated/_rejection-notes.json`)로 합류하고,
  사유 앞에 `[출제 후 제보] `가 붙는다. 파일을 새로 파지 않은 이유는
  `LlmProblemService.REPORT_NOTE_PREFIX` 주석에 있다.
- 되먹임에 싣는 질문은 **제보 당시의 질문**이다(V66, SR #231). 문제를 먼저 고치고 인정해도 된다.

---

## 문의 API

이용자가 운영자에게 묻고 답을 받는다(V64, SR #150). 로그인한 사람만 보낸다.

| 메서드 | 경로 | 비고 |
|---|---|---|
| POST | `/api/me/inquiries` | 바디 `{category, body}`. `category`는 `SCREEN`·`ACCOUNT`·`SUGGESTION`·`ETC`, `body`는 1,000자까지. 201 🔒 |
| GET | `/api/me/inquiries?page=` | 내가 보낸 문의, 최신순 20건씩. `{id, categoryLabel, body, answer, createdAt, answeredAt}`. 답이 없으면 `answer`·`answeredAt`이 null 🔒 |
| GET | `/api/admin/inquiries?answered=false&page=` | 답할 것은 오래된 순, 답한 것은 최근에 답한 순. 보낸 사람의 `userId`·`username`·`nickname`이 붙는다 🛡️ |
| POST | `/api/admin/inquiries/{id}/answer` | 바디 `{answer}`(1,000자까지). 이용자에게 `INQUIRY_ANSWERED` 알림이 간다 🛡️ |

- 답은 한 번만 보낸다. 다시 보내면 `INQUIRY_002`(409)다. 이용자가 되물으려면 새로 문의한다.
- 글쓰기가 정지된 사람도 문의는 보낸다. 정지된 까닭을 물을 곳이 여기뿐이다.
- 글·댓글 쓰기와 요청 제한을 나눠 쓴다(`RateLimitFilter` `WRITE_PATHS`).

---

## 학습 로드맵 API

설계는 [26-learning-paths](../learning/26-learning-paths.md). 코스는 세 종류이고 키 하나로 가리킨다.

| 키 | 코스 | 저장 |
|---|---|---|
| `custom:{id}` | 관리자가 고른 추천 코스 | `learning_path` 테이블 |
| `domain:{분야 코드}` | 분야별 코스 | 저장하지 않는다. 공개 문서로 요청 때 만든다 |
| `code:java` | 코드 연습 코스 | 저장하지 않는다. 코드 주제마다 한 단계로 만든다. 문서에서 낸 코드 문제는 뺀다 |

| 메서드 | 경로 | 비고 |
|---|---|---|
| GET | `/api/learning-paths` | 공개. 시작한 코스가 앞(최근 순). 토큰이 있으면 내 진도가 실린다. 분야별 코스는 노선 색 번호 `lineColor`가 있다 |
| GET | `/api/learning-paths/{key}` | 공개. `summary` + `steps[]`(단계마다 `total`·`attempted`·`solved`·`done`) |
| GET | `/api/learning-paths/{key}/steps/{seq}/problems` | 공개. `GET /api/quiz`와 같은 모양. 못 맞힌 문제 먼저, 그 안에서 쉬운 문제 먼저. 로그인했으면 코스를 시작한 것으로 적는다 |
| GET | `/api/me/learning-paths/current` | 홈의 "이어서 하기". 시작한 코스가 없으면 `data: null` |
| GET | `/api/me/learning-paths/recommended?size=3` | 홈의 추천 코스(1~6개). `[{path: 목록 한 줄, reason, afterTitle}]`. reason은 `NEXT_COURSE`·`STARTED`·`HALF_DONE`·`CURATED`·`NEW`이고 이 순서로 온다. `afterTitle`은 `NEXT_COURSE`일 때 끝낸 앞 코스 이름이다. 이어서 하기 코스·다 푼 코스는 빠진다 |
| POST | `/api/me/learning-paths/{key}` | 시작(이미 시작했으면 마지막 학습 시각만 당긴다) |
| DELETE | `/api/me/learning-paths/{key}` | "진행 중"에서 뺀다. 풀이 기록은 그대로다 |
| GET | `/api/admin/learning-paths` · `/{id}` · `/documents` | 추천 코스 목록·상세·단계로 고를 문서 🛡️ |
| POST·PUT | `/api/admin/learning-paths` · `/{id}` | 바디 `{title, description, sortOrder, documentIds[], published}`. 단계는 `documentIds` 순서 그대로 🛡️ |
| DELETE | `/api/admin/learning-paths/{id}` | 🛡️ |
| GET | `/api/admin/learning-paths/domain-order/{domain}` | 분야 코스의 지금 순서. 줄마다 `seq`(사람이 정한 자리, 없으면 null) 🛡️ |
| PUT | `/api/admin/learning-paths/domain-order/{domain}` | 바디 `{documentIds[]}`. 그 분야 순번을 통째로 다시 쓴다. 빈 목록이면 기본 순서로 되돌린다 🛡️ |

- 진도는 저장하지 않는다. 제출 기록에서 센다. `solved`는 맞힌 적 있는 문제 수, `attempted`는 제출한 문제 수다.
- `seq`·`nextSeq`는 편마다 하나인 순번이고 주소에만 쓴다. 화면에는 `stepNo`·`nextStepNo`를 적는다. 같은 주제의 개념편·입문편·심화편은 번호가 같고, `stepCount`도 주제 수다.
- `nextSeq`(다음 추천 단계)는 **안 푼 문제가 남은 첫 단계**다. 단계는 잠그지 않으므로 권유일 뿐이다.
- 형식이 틀린 키·없는 코스·없는 단계는 모두 `PATH_001`(404)이다.

---

## 공지사항 API

dev-notes `notice-board` 모듈을 REST로 옮겼다(#83). 본문은 글자 그대로 보여 준다.

| 메서드 | 경로 | 비고 |
|---|---|---|
| GET | `/api/notices?q=&page=` | 공개. 공개한 공지만, 고정한 공지 먼저, 그 안에서 최신순 10건씩. `PageResponse<{id, title, viewCount, createdAt, popupStart, popupEnd, pinned, published}>` |
| GET | `/api/notices/recent` | 공개. 고정 먼저 3건(커뮤니티 띠) |
| GET | `/api/notices/popups` | 공개. 공개했고 지금이 팝업 기간 안인 공지(첫 화면 팝업) |
| GET | `/api/notices/{id}` | 공개. 조회수를 1 올린다. 비공개 공지는 404다. `previous`·`next`(`{id, title}`, 공개 공지만, 없으면 null)가 붙는다 |
| GET | `/api/admin/notices?q=&page=` · `/{id}` | 관리 목록·수정용 조회. 비공개 공지도 주고 조회수를 올리지 않는다 🛡️ |
| POST·PUT | `/api/admin/notices` · `/{id}` | 바디 `{title, content, popupStart, popupEnd, pinned, published}`. 팝업 기간은 둘 다 채우거나 둘 다 비운다. `published`를 빼면 공개다 🛡️ |
| DELETE | `/api/admin/notices/{id}` | 🛡️ |

- 없는 공지는 `NOTICE_001`(404), 팝업 기간이 반쪽이거나 끝이 시작보다 앞이면 `NOTICE_002`(400)다.
- 본문은 화면이 글자 그대로 그리고 http(s) 주소만 링크로 바꾼다(`api.js` `linkifyText`).
- 조회수는 같은 사람이 다시 열어도 오른다. 중복을 거르지 않는다.

---

## 토론방 API

문제마다 토론방이 하나다. 방은 미리 만들어 두지 않고 첫 글이 쓰일 때 생긴다.
방 안에 제목과 본문이 있는 글을 올리고, 글마다 댓글과 한 단계 답글이 달린다.

| 메서드 | 경로 | 인증 | 설명 |
|---|---|---|---|
| GET | `/api/quiz/posts?q=&sort=&domain=&page=` | ✕ | 모든 토론방의 글(한 쪽 20건, 문제 id·제목·분야 포함). 커뮤니티 화면. `q`는 제목·본문 검색(50자까지, `%`·`_`는 글자 그대로), `sort`는 `latest`(기본)·`comments`, `domain`은 분야 코드, `category`는 말머리 |
| GET | `/api/quiz/rooms?domain=&page=` | ✕ | 토론방 목록 — 보이는 글이 있는 문제를 최근 글이 달린 방부터. 한 줄에 `problemId`·`problemTitle`·`domain`·`postCount`·`lastPostAt` |
| GET | `/api/me/posts?kind=&page=` | ✓ | 내 활동 — `kind=written`(내가 쓴 글, 기본)·`commented`(내가 댓글 단 글). 응답 모양은 `/api/quiz/posts`와 같다 |
| GET | `/api/quiz/{problemId}/posts?page=` | ✕ | 그 문제 토론방의 글 목록(새 글부터 20건). 방이 없으면 빈 목록 |
| GET | `/api/quiz/posts/{postId}` | ✕ | 글 한 건 |
| GET | `/api/quiz/posts/{postId}/comments?page=` | ✕ | 그 글의 댓글(오래된 것부터 20건, 답글 포함) |
| GET | `/api/quiz/post-counts?problemIds=1,2,3` | ✕ | 문제별 보이는 글 수. 글이 없는 문제는 응답에 없다 |
| POST | `/api/me/posts` | ✓ | 글쓰기 `{problemId, category, title, body}` → 201 |
| PUT · DELETE | `/api/me/posts/{id}` | ✓ | 내 글 수정 `{category, title, body}` · 삭제 |
| POST | `/api/me/comments` | ✓ | 댓글·답글 쓰기 `{postId, parentId, body}` → 201 |
| PUT · DELETE | `/api/me/comments/{id}` | ✓ | 내 댓글 수정 `{body}` · 삭제 |
| POST | `/api/me/comment-reports` | ✓ | 댓글 신고 `{commentId, reason, detail}` → 201, 접수증 `{id, status}`만 돌려준다 |
| POST | `/api/me/post-reports` | ✓ | 글 신고 `{postId, reason, detail}` → 201, 접수증 `{id, status}`. 글쓴이 정보는 신고함(관리자)에만 실린다 |
| GET | `/api/admin/comment-reports?status=` | 🛡️ | 신고함(글·댓글 한 목록). 한 줄의 `targetType`이 `POST`·`COMMENT`를 가르고, `targetUsername`·`targetSuspended`로 글쓴이와 정지 여부를 싣는다 |
| POST | `/api/admin/posts/{id}/hide` · `/restore` | 🛡️ | 글 가림·복구. 가리면 그 글의 대기 신고가 모두 닫히고, 쓴 사람에게 `CONTENT_HIDDEN` 알림이 간다 |
| POST | `/api/admin/comments/{id}/hide` · `/restore` | 🛡️ | 댓글 가림·복구. 가리면 쓴 사람에게 `CONTENT_HIDDEN` 알림이 간다 |
| POST | `/api/admin/comment-reports/{id}/dismiss` | 🛡️ | 신고 기각 `{note}` — 대상은 그대로 두고 그 신고만 닫는다 |
| GET | `/api/admin/errata-posts?unanswered=&page=` | 🛡️ | 말머리가 "오류 지적"인 글(본문 전문, 문제 id·제목 포함). `unanswered=true`(기본)면 운영진 댓글이 없는 글만 온다. 한 줄의 `staffReplied`가 운영진이 답했는지를 싣는다 |
| GET | `/api/admin/errata-posts/pending-count` | 🛡️ | 운영진 댓글이 없는 "오류 지적" 글 수 `{count}`. 제보 메뉴의 배지에 합친다 |

- 글에는 말머리가 붙는다: `QUESTION`(질문) · `SUMMARY`(정리) · `ERRATA`(오류 지적). 쓸 때 반드시 고르고,
  응답에는 `category`와 화면에 보일 이름 `categoryLabel`이 함께 실린다.
- 읽기는 비로그인까지 열려 있다. 쓰기는 그 문제에 제출 기록이 있는 사람과 관리자만 한다(`DISCUSSION_002`).
- 제목은 2~100자, 글 본문은 5,000자, 댓글은 1,000자까지다. 서식은 없고 줄바꿈만 살린다.
- 삭제는 행을 지우지 않고 상태만 바꾼다. 지운 글은 목록에서 빠지고 상세는 `DISCUSSION_011`(404)이다.
- 관리자가 가린 글은 목록에 자리만 남고 제목·본문·글쓴이·댓글을 내보내지 않는다.
- 신고가 들어온 순간의 제목·본문을 신고에 함께 남긴다. 글쓴이가 그 뒤에 고치면 신고함 한 줄의
  `editedAfterReport`가 true가 되고, `reportedTitle`·`reportedBody`(신고 당시)와 `postTitle`·`targetBody`(지금)가 갈린다.
- 신고는 문제를 풀지 않은 사람도 한다. 한 사람이 같은 글·댓글을 한 번만 신고한다(`DISCUSSION_007`).
  신고가 쌓여도 저절로 가려지지 않고 관리자만 가린다.
- 글쓰기와 댓글 쓰기는 한 사용자당 합쳐서 분당 5건이다([09](../login-security/09-rate-limiting.md)).

---

## 사용자 정지 API  🛡️

관리자가 사용자의 쓰기를 정지한다. 정지된 사용자는 글·댓글을 쓰거나 고치지 못하고 신고도 못 한다
(`DISCUSSION_013`). 문제 풀이, 복습, 읽기, 자기 글 삭제는 그대로 된다.

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/admin/users?q=&suspendedOnly=&page=` | 사용자 찾기. `q`는 아이디나 닉네임의 일부, `suspendedOnly=true`면 정지 중인 사람만 |
| GET | `/api/admin/users/{id}` | 사용자 한 명(목록의 한 줄과 같은 모양). 상세 화면이 읽는다. 없으면 404 `USER_001` |
| GET | `/api/admin/users/{id}/activity` | 그 사람의 활동. 글·댓글 수(지운 것 제외), 가려진 수, 받은 신고 수, 풀어 본·맞힌 문제 수와 최근 글 5건(`recentPosts`), 최근에 받은 신고 5건(`recentReports`) |
| POST | `/api/admin/users/{id}/suspend` | 정지 `{days, reason}`. `days`는 1·7·30, 비우면 무기한. 이미 정지 중이면 덮어쓴다 |
| POST | `/api/admin/users/{id}/unsuspend` | 정지 해제 |
| DELETE | `/api/admin/users/{id}` | 강제 탈퇴. 계정과 학습 기록을 지운다(본인 탈퇴와 같은 절차). 쓴 글과 댓글은 "탈퇴한 사용자"의 것으로 남고, 같은 아이디로 다시 가입할 수 있다. 관리자 계정은 받지 않는다(400 `USER_005`) |
| POST | `/api/admin/users/{id}/role` | 권한 변경 `{role}`(`USER`·`ADMIN`). 내 권한은 못 바꾼다(400 `USER_003`). 정지 중인 사람은 관리자로 못 올린다(409 `USER_004`). 내린 사람은 예전 토큰으로도 바로 관리 API를 못 쓴다 |
| POST | `/api/admin/users/{id}/reset-nickname` | 닉네임 초기화. `사용자` + 번호로 바꾼다(비우면 그 사람의 글이 "탈퇴한 사용자"로 보인다). 닉네임이 없는 계정은 그대로 둔다 |

- 응답 한 줄: `{id, username, nickname, role, createdAt, suspended, indefinite, suspendedUntil, suspendedReason}`.
  무기한이면 `suspendedUntil`은 비고 `indefinite`가 true다.
- 기간이 지나면 아무도 풀지 않아도 풀린다. 관리자 계정은 정지할 수 없다(`USER_002`).
- 정지 중인 사용자가 읽는 글·댓글 목록의 `canWrite`는 false로 나가고, `suspensionNotice`에
  풀리는 날짜와 사유가 든 안내가 실린다. 거절 응답(`DISCUSSION_013`)의 문구와 같은 문장이다.
- `GET /api/me/suspension` 🔒 — 내 정지 상태 `{suspended, notice}`. 마이페이지가 읽는다.

---

## 관리자 API  🛡️

문제·문서를 손으로 등록/수정/삭제한다. **AI 승인도 결국 이 서비스를 재사용한다**(단일 경로 원칙).

| 메서드 | 경로 | 비고 |
|---|---|---|
| GET | `/api/admin/problems` | 목록(페이지) |
| GET | `/api/admin/problems/{id}` | 상세(정답·해설 포함) |
| POST | `/api/admin/problems` | 등록 → 201 |
| PUT | `/api/admin/problems/{id}` | 수정. 남길 보기는 `choices[].id`를 함께 보낸다(아래) |
| DELETE | `/api/admin/problems/{id}` | 삭제 — 제출 이력이 있으면 `QUIZ_003`(409) |
| POST | `/api/admin/documents` | 등록 → 201. slug 중복 시 `DOC_002`(409) |
| PUT | `/api/admin/documents/{id}` | 수정 |
| DELETE | `/api/admin/documents/{id}` | 삭제 |
| GET | `/api/admin/dashboard` | 통계 한 방(아래) |

- **문제를 고쳐도 남는 보기는 번호가 그대로다**(SR #233). `choices[].id`로 고칠 보기를 가리킨다.
  번호가 없으면 글이 똑같은 보기를 찾고, 그것도 없으면 새 보기로 넣는다. 풀이 기록이 보기 번호로
  남기 때문에, 번호가 바뀌면 예전에 무엇을 골랐는지 알 수 없다.
- **수정할 때 `documentSlug`를 안 보내면 근거 문서 연결을 그대로 둔다.** 빈 문자열(`""`)을 보내면 연결을 끊는다.
- **삭제를 막는 쪽을 택했다.** 제출 이력이 있는 문제를 지우면 남의 오답노트·복습 항목이
  같이 사라진다. "지울 수 있는데 데이터가 날아가는" 것보다 "못 지운다"가 낫다.
- 문제 등록/수정은 유형별 입력 규칙을 검증한다(객관식 정답 정확히 1개 등) → 위반 시 `QUIZ_004`.
  같은 검증을 AI 초안 승인도 통과한다.

**`GET /api/admin/dashboard`** — 화면 한 번에 필요한 것을 한 API로 묶었다(요청 3번을 조립하는 것보다 단순).

```json
{
  "totals":        { "users": 3, "documents": 2, "problems": 10, "submissions": 41 },
  "problemMatrix": [ { "domain": "NETWORK", "difficulty": "BEGINNER", "count": 0 } ],
  "domainStats":   [ { "domain": "NETWORK", "accuracyPct": 62.5, "...": "..." } ],
  "problemStats":  [ { "problemId": 100, "attempts": 12, "correctRate": 58 } ],
  "llmReview":     { "problems": [ { "model": "claude-opus-5", "pending": 5,
                                     "approved": 10, "rejected": 0, "approvalRate": 100 } ],
                     "documents": [ ... ] }
}
```

- `correctRate`·`approvalRate`는 **모수가 0이면 `null`** — "0%"(전부 틀림/전부 거절)와
  "데이터 없음"은 정반대 신호라 뭉개면 안 된다.
- `domainStats`는 DB 뷰(`domain_stats`)를 그대로 읽는다. 집계를 뷰가 갖고 있어야
  앱·DB 콘솔 어디서 봐도 같은 값이 나온다.
- `llmReview`는 모델별 승인율 — 모델·프롬프트를 바꾸기 전에 기준값을 남기는 용도([14](../ai-content/14-problem-generation-and-batch.md)).

---

## AI 검수 API  🛡️

생성된 초안을 사람이 승인/거절한다. 문제와 문서가 **같은 모양**이다.

| 메서드 | 경로 | 비고 |
|---|---|---|
| GET | `/api/admin/llm-problems?status=PENDING` | 목록. 오래된 순 |
| GET | `/api/admin/llm-problems/pending-count` | 탭 배지용 |
| POST | `/api/admin/llm-problems/generate` | **즉시 생성**(관리자 버튼) |
| POST | `/api/admin/llm-problems/{id}/approve` | 승인 → 201 + 만들어진 문제 |
| POST | `/api/admin/llm-problems/{id}/reject` | 거절. 바디 `{"reason": "..."}` 선택 |
| POST | `/api/admin/llm-problems/{id}/restore` | 거절한 것을 검수 대기로 되돌림 |
| — | `/api/admin/llm-documents/...` | 위와 동일한 6개. 단 **`generate` 없음** |

- **문서에 `generate`가 없는 이유**: 한 편에 1~2분·$0.2가 든다. 화면에 버튼이 있으면
  실수로 누르기 쉽고, 누른 뒤엔 응답이 올 때까지 화면이 멈춰야 한다. 문서 생성은
  GitHub Actions 워크플로를 수동 실행하는 쪽이 주제·날짜까지 지정할 수 있어 더 낫다.
- 목록 기본 `size`가 문제는 20, **문서는 5**다 — 문서는 응답에 본문이 통째로 실린다.
- `restore`는 `REJECTED`만 되돌린다. 승인된 것을 되돌리면 정식 문제는 이미 만들어진 뒤라
  "초안은 대기인데 문제는 공개된" 어긋난 상태가 된다.

**에러**: `LLM_001` 초안 없음(404) · `LLM_002` 이미 처리됨(409) · `LLM_003` API 실패(502) ·
`LLM_004` 키 미설정(503) · `LLM_005` 자동 검증에 걸린 문서(409)
