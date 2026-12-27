# 39. 프로젝트 한눈에 보기

csquiz는 백엔드 개발자가 CS 면접 지식을 익히는 사이트다. 개념 문서를 읽고, 그 문서로 만든 문제를 풀고, 틀린 문제는 날짜를 두고 다시 푼다.
문서와 문제는 Claude가 매일 밤 만들고 관리자가 검수해 공개한다. 이 프로젝트는 백엔드 CS 개념을 하나씩 실제로 만들어 보며 배우는 학습용 포트폴리오이기도 하다.

이 문서는 그림 두 장으로 전체를 보여 준다. 기능이 어떻게 흐르는지는 [40-core-flows](40-core-flows.md)에, 운영에 필요한 정보는 [41-operations](41-operations.md)에 있다.

## 그림 1. 시스템 구성

```mermaid
flowchart LR
    subgraph 이용자
        L[학습자 브라우저]
        A[관리자 브라우저]
    end

    subgraph 서버["서버 한 대 (Docker)"]
        C[Caddy<br/>HTTPS 프록시]
        APP[Spring Boot 앱<br/>API + 정적 화면]
        DB[(MySQL 8<br/>csquiz)]
        R[(Redis 7<br/>캐시·로그인 유지·요청 제한)]
    end

    subgraph GitHub
        GA[GitHub Actions<br/>매일 생성 배치]
        REPO[저장소<br/>generated/ 초안 파일]
        GHCR[GHCR<br/>앱 이미지]
    end

    CL[Claude API]
    SO[구글·카카오<br/>소셜 로그인]

    L -- 443 --> C
    A -- 443 --> C
    C --> APP
    APP --> DB
    APP --> R
    APP -. 본인 확인 .-> SO
    GA -- 문서·문제 생성 --> CL
    GA -- 초안 커밋 --> REPO
    REPO -. 앱이 뜰 때 들여오기 .-> APP
    APP -. 현황 파일 보내기 .-> REPO
    REPO -- main에 push하면 빌드 --> GHCR
    GHCR -. "deploy.sh로 교체" .-> APP
```

| 칸 | 하는 일 |
|---|---|
| 앱 | 화면 파일(`static/`)과 API를 한 서버에서 낸다. 화면은 HTML·JS로 짰고 프레임워크를 쓰지 않는다 |
| MySQL | 회원, 문서, 문제, 풀이 기록, 코스를 담는다. 표는 Flyway가 만든다 |
| Redis | 문서 캐시, 로그인 유지 토큰, 요청 제한 버킷을 둔다. 꺼져도 앱은 뜬다 |
| GitHub Actions | 생성 배치·코드 문제 배치·CI/CD·사이트 감시를 돌린다. 배치는 PC가 꺼져 있어도 돈다 |
| 저장소 `generated/` | 배치가 만든 초안과 앱이 보낸 현황 파일을 주고받는 통로다 |

운영 서버는 2026-12-27 기준으로 아직 띄우지 않았다. 지금은 개발 PC에서 앱을 띄워 검수하고 있다.

## 그림 2. 기능 지도

```mermaid
flowchart TB
    subgraph 학습자["학습자가 쓰는 기능"]
        direction TB
        Q[문제 풀이<br/>객관식·OX·단답·짝짓기·순서·서술형·자바 코드]
        D[개념 문서<br/>개념편·입문편·심화편]
        RV[복습<br/>틀린 문제를 1·3·7·14·30일 뒤에]
        DQ[오늘의 퀴즈]
        CO[학습 로드맵<br/>코스와 진도]
        MAP[기술 노선도]
        EX[실전 모의고사<br/>20문제 15분]
        IC[면접 질문 카드]
        CM[커뮤니티·문제별 토론]
    end

    subgraph 관리자["관리자가 쓰는 기능"]
        direction TB
        RB[검수함<br/>초안 승인·반려]
        ST[배치 현황·품질·분포 통계]
        MG[문제·문서·코스·분야 관리]
        US[사용자 관리·정지·신고 처리]
    end

    subgraph AI["AI 콘텐츠 생성 (매일 밤)"]
        direction TB
        G1[주제 대기열에서 주제 고르기]
        G2[Claude로 문서·문제 생성]
        G3[AI 검수<br/>사실·풀이·교정 교열·독자 점검]
    end

    subgraph 기반["공통 기반"]
        direction TB
        AU[가입·로그인<br/>JWT + 로그인 유지 + 구글·카카오]
        RL[요청 제한]
        RS[공통 응답·오류 코드]
        FW[Flyway·Redis 캐시]
    end

    G1 --> G2 --> G3 --> RB
    RB -- 승인 --> Q
    RB -- 승인 --> D
    D --> Q
    Q -- 틀리면 --> RV
    CO --> D
    CO --> Q
```

| 묶음 | 핵심 | 자세한 문서 |
|---|---|---|
| 학습 | 문서로 개념을 읽고, 그 문서에서 낸 문제로 확인하고, 틀린 것은 간격을 두고 복습한다 | [10](../learning/10-spaced-repetition.md), [26](../learning/26-learning-paths.md) |
| AI 콘텐츠 | 4일 주기로 문서일·초급·중급·고급 문제일을 돌리고, 사람이 검수해야 공개된다 | [14](../ai-content/14-problem-generation-and-batch.md), [28](../ai-content/28-content-flow.md) |
| 관리 | 관리 콘솔(`/admin/`)은 관리자 쿠키가 없으면 404로 감춘다 | [25](../screens/25-admin-menu-reorg.md) |
| 기반 | 다른 프로젝트에도 쓸 기능은 dev-notes 공통 모듈로 뺐다 | [38](38-feature-map.md) |

## 기술 스택

| 영역 | 쓰는 것 |
|---|---|
| 서버 | Java 21, Spring Boot 4.2.1, Spring Security, Spring Data JPA, QueryDSL 7.9, Jackson 3 |
| 저장소 | MySQL 8.0, Redis 7, Flyway |
| AI | Anthropic Java SDK, Claude(`claude-opus-5-5`), Batch API |
| 화면 | 정적 HTML·CSS·JS, mermaid(문서 그림) |
| 배포·자동화 | Docker Compose, Caddy, GitHub Actions, GHCR |

## 더 읽을 곳

| 알고 싶은 것 | 문서 |
|---|---|
| 기능과 원본 패키지 | [38-feature-map](38-feature-map.md) |
| 표와 채점 규칙 | [01-data-model](../db/01-data-model.md) |
| API 전체 | [03-api-spec](03-api-spec.md) |
| 콘텐츠가 만들어져 공개되기까지 | [28-content-flow](../ai-content/28-content-flow.md) |
| 서버에 띄우는 법 | [35-deployment](35-deployment.md) |
| 이력서·면접용 요약 | [PROJECT_SUMMARY](../PROJECT_SUMMARY.md) |
