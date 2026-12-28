# 40. 핵심 기능 흐름

csquiz의 핵심 흐름 네 가지를 그림과 함께 정리한다. 학습자가 문제를 푸는 흐름, 로그인 흐름, 매일 밤 콘텐츠를 만들어 공개하는 흐름, 새 버전을 배포하는 흐름이다.
흐름마다 끝에 자세한 문서를 달았다. 전체 그림은 [39-overview](39-overview.md)에 있다.

## 1. 학습: 문제를 풀면 복습 일정이 잡힌다

```mermaid
sequenceDiagram
    actor U as 학습자
    participant W as 화면
    participant Q as QuizService
    participant DB as MySQL
    participant RV as ReviewService

    U->>W: 문서를 읽고 문제를 고른다
    W->>Q: POST /api/quiz/submit (답)
    Q->>Q: 채점 (서술형은 학습자가 스스로 매긴 값)
    Q->>DB: 풀이 기록 저장 (맞든 틀리든)
    Q->>RV: 같은 트랜잭션에서 복습 사다리 갱신
    RV->>DB: 틀리면 1일 뒤, 맞히면 다음 칸으로
    Q-->>W: 정답·해설·보기별 결과·노선도 도착
    W-->>U: 결과와 근거 문서 링크
```

| 규칙 | 내용 |
|---|---|
| 문제 유형 | 객관식, OX, 단답형, 짝짓기, 순서 배열은 서버가 채점한다. 서술형은 학습자가 스스로 매긴다 |
| 기록 | 맞든 틀리든 풀이 기록을 남긴다. 몇 번 만에 맞혔는지 알아야 해서다 |
| 복습 사다리 | 틀린 문제는 1·3·7·14·30일 뒤에 다시 나온다. 다 맞히면 졸업하고 60일 뒤 한 번 더 확인한다. 하루는 새벽 4시에 넘어간다 |
| 로그인 전 | 견본 문제는 채점만 하고 기록·복습·오늘의 퀴즈에는 남기지 않는다 |
| 함께 갱신 | 오늘의 퀴즈 진행과 기술 노선도 「역 도착」도 같은 제출에서 바뀐다 |

코스(학습 로드맵)는 문서 한 편을 한 단계로 묶는다. 진도는 따로 저장하지 않고 풀이 기록에서 계산한다.

자세히: [10 복습](../learning/10-spaced-repetition.md), [12 오늘의 퀴즈](../learning/12-daily-quiz.md), [26 학습 로드맵](../learning/26-learning-paths.md), [01 데이터 모델](../db/01-data-model.md)

## 2. 로그인: 짧은 출입증과 긴 로그인 유지

```mermaid
sequenceDiagram
    actor U as 이용자
    participant W as 화면
    participant A as /api/auth
    participant R as Redis
    participant S as 구글·카카오

    alt 아이디로 로그인
        U->>W: 아이디·비밀번호
        W->>A: POST /api/auth/login
    else 소셜 로그인
        U->>S: 그 회사 로그인
        S-->>A: 본인 확인 결과
    end
    A->>R: 로그인 유지 토큰 저장 (14일)
    A-->>W: access 토큰 (1시간) + 로그인 유지 쿠키
    Note over A,W: 관리자면 관리 화면 출입 쿠키도 준다
    W->>A: API 요청마다 Authorization: Bearer access
    W->>A: 1시간이 지나면 POST /api/auth/refresh
    A->>R: 로그인 유지 토큰을 바꿔 다시 저장
    A-->>W: 새 access 토큰
```

| 규칙 | 내용 |
|---|---|
| access 토큰 | 1시간. 서버가 따로 저장하지 않고 서명으로 확인한다 |
| 로그인 유지 | 14일. `HttpOnly` 쿠키로 주고 Redis에 저장한다. 쓸 때마다 새 값으로 바꾼다 |
| 관리자 | 관리 API는 토큰뿐 아니라 지금 DB의 권한도 본다. 관리 화면 파일은 관리자 쿠키가 없으면 404다 |
| 소셜 로그인 | 구글·카카오는 본인 확인만 한다. 그 뒤로는 우리 토큰을 쓴다. 키를 비워 두면 버튼이 숨는다 |
| 요청 제한 | 로그인·가입·재발급은 IP당 분당 5회, 댓글은 사람당 분당 5회, 그 밖의 API는 사람당 분당 60회 |
| 정지 | 정지된 사람은 글·댓글 같은 쓰기가 막힌다. 문제 풀이와 읽기는 된다 |

자세히: [06 보안과 JWT](../login-security/06-security-jwt.md), [09 요청 제한](../login-security/09-rate-limiting.md), [34 소셜 로그인](../login-security/34-social-login.md)

## 3. 콘텐츠: 밤에 만들고, 사람이 검수해 공개한다

```mermaid
flowchart TB
    subgraph 클라우드["GitHub Actions (매일 01:17, 코드 문제는 일요일 02:47)"]
        T[주제 대기열<br/>_topics.json] --> G[Claude로 생성<br/>Batch API]
        G --> V[규칙 검사·AI 검수<br/>교정 교열·독자 점검]
        V --> F["generated/날짜.json<br/>커밋·push"]
    end

    subgraph PC["앱 (지금은 개발 PC)"]
        P[git pull 뒤 앱 기동] --> I[초안으로 들여오기<br/>DraftImportRunner]
        I --> RB[관리 콘솔 검수함]
        RB -->|승인| OK[정식 문서·문제<br/>학습자에게 보임]
        RB -->|거절·사유| NO[거절 사례]
        OK --> EX[현황 파일 다시 쓰기<br/>_existing-*.json]
        NO --> EX
        EX --> SEND[관리 콘솔 「배치로 보내기」<br/>커밋·push]
    end

    F --> P
    SEND -. 다음 배치가 읽는다 .-> T
```

| 규칙 | 내용 |
|---|---|
| 4일 주기 | 0일차 개념 문서(입문편·심화편), 1일차 초급, 2일차 중급, 3일차 고급 문제. 주기가 끝나면 다음 분야로 넘어간다 |
| 근거 | 문제는 그 주기의 문서를 근거로 낸다. 문서가 없으면 지난 문서로 대신한다 |
| 격리 | 배치는 DB를 보지 않는다. 앱과는 저장소의 파일로만 주고받는다 |
| 사람 검수 | 승인하기 전에는 학습자에게 보이지 않는다. 거절 사유는 다음 배치의 프롬프트에 실린다 |
| 현황 파일 | 앱이 쓰고 사람이 「배치로 보내기」를 눌러야 배치에 닿는다. 14일 넘게 안 바뀌면 배치가 경고한다 |
| 스위치 | 배치 켜고 끄기는 관리 콘솔 버튼(GitHub 워크플로). 설정은 `llm.generation.batch-enabled`, `polish-enabled`, `reader-check-enabled` (지금 셋 다 켜짐) |

운영 서버에 공개한 뒤 새 문서·문제를 운영 DB에 더하는 방법은 아직 정하지 않았다.

자세히: [28 콘텐츠 흐름도](../ai-content/28-content-flow.md), [16 운영 매뉴얼](../ai-content/16-llm-pipeline-operations.md), [14 생성과 배치](../ai-content/14-problem-generation-and-batch.md), [22 AI 검수](../ai-content/22-ai-quality-check.md)

## 4. 배포: main에 병합하면 이미지가 생기고, 서버에서 바꿔 끼운다

```mermaid
flowchart LR
    SR[SR Issue] --> BR[sr/ 브랜치] --> PR[PR 병합]
    PR --> CI[CI/CD<br/>빌드·테스트]
    CI --> IMG[GHCR 이미지<br/>:SHA, :latest]
    IMG --> DEP["서버에서 ./deploy.sh SHA"]
    DEP --> BK[DB 백업]
    BK --> SW[앱 컨테이너 교체]
    SW -->|3분 안에 안 뜨면| RB[전 이미지로 되돌림]
    SW -->|뜨면| LOG[deploys.log 기록]
```

| 규칙 | 내용 |
|---|---|
| 변경 절차 | 모든 변경은 SR Issue → `sr/<번호>` 브랜치 → PR → 병합이다. main에 바로 push하지 않는다 |
| 배포 | 자동으로 서버에 올라가지 않는다. 사람이 서버에서 `deploy.sh`에 커밋 SHA를 준다 |
| 되돌리기 | `./deploy.sh <전 SHA>`. 표가 바뀐 버전이면 배포 전 백업으로 DB부터 되돌린다 |
| 끊김 | 바꾸는 동안 15~20초쯤 사이트가 열리지 않는다 |

자세히: [35 서버 한 대에 띄우기](35-deployment.md), [DEPLOY_LOG](../DEPLOY_LOG.md), [README 「문서 구분과 SR」](../README.md)
