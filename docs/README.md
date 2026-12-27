# CS 지식베이스 & 문제풀이 플랫폼 — 설계 문서

CS(컴퓨터 과학) 개념을 정리해 두고 문제로 풀어 보는 학습 사이트를 만든다.
그런데 진짜 목적은 사이트 자체가 아니라, **이걸 만들면서 백엔드 CS 개념을 하나씩 직접 겪어 보는 것**이다.
그래서 기술적으로 뭔가를 정할 때마다 "왜 그렇게 정했는지"를 ADR(결정 기록)로 남긴다.
이 기록들은 나중에 **공부 노트이자 면접에서 말할 대본**이 된다.

## 문서 구분과 SR

2026-12-07 상태를 기준선(`v1.0.0` 태그)으로 삼고, 그 뒤의 변경은 SR(서비스 요청) 단위로 처리한다.

| 구분 | 문서 | 언제 고치나 |
|---|---|---|
| 명세 | 01~07, 11, 16, 28, 35, 38~41, GLOSSARY, WRITING_STYLE, PROJECT_SUMMARY | 코드와 늘 맞아야 한다. SR PR 안에서 함께 고친다 |
| 기능 설계 | 08~10, 12, 14, 15, 17, 18, 20~27, 29, 30, 32~34 | 그 기능을 만들 때의 결정과 버린 안. 큰 변경 때만 고친다 |
| 이력 | IMPROVEMENTS(~2026-12-07), INTERVIEW_SCRIPT, DEPLOY_LOG, adr/ | 지난 일을 남긴다. 12-07 이후 이력은 SR Issue와 PR에 있다 |

SR 한 건은 이렇게 처리한다.

1. GitHub Issue로 접수한다(양식 「SR (서비스 요청)」, `SR`·`유형:` 라벨).
2. 원인·영향 범위·바꿀 파일을 Issue 댓글로 남긴다.
3. `sr/<번호>-<요약>` 브랜치에서 작업하고 커밋 메시지 끝에 `(#번호)`를 붙인다.
4. PR 양식의 처리 내용·테스트 결과·바뀐 문서를 채워 병합한다. `Closes #번호`로 Issue가 닫힌다.

SR 처리 대장은 `scripts/sr-report.ps1`이 Issue와 PR을 읽어 md·csv로 만든다(기본 `build/sr-report/`).

## 폴더와 번호

번호 문서는 기능별 폴더에 둔다. 새 문서를 쓸 때 아래 표에서 폴더를 고른다.

| 폴더 | 두는 문서 |
|---|---|
| `common/` | API 명세, 응답 형식, 패키지, 빌드처럼 전체에 걸친 약속 |
| `db/` | 테이블, 스키마 변경, 쿼리 성능 |
| `login-security/` | 로그인, 권한, 요청 제한 |
| `learning/` | 학습자가 쓰는 기능: 복습, 오늘의 퀴즈, 코스, 토론 |
| `screens/` | 화면 구성, 메뉴, 디자인 |
| `ai-content/` | 문서와 문제를 만들고 검수하고 공개하는 흐름 |

- 번호는 폴더와 상관없이 하나로 이어 쓴다. 다음 번호는 42이다.
- 한 번 쓴 번호는 바꾸지 않는다. 코드 주석이 `docs/14`처럼 번호로 문서를 가리킨다.
- 두 폴더에 걸치면 그 문서를 고칠 일이 더 자주 생기는 쪽에 둔다.

## 이 폴더의 문서들

| 문서 | 한 줄 요약 |
|---|---|
| [01-data-model](db/01-data-model.md) | DB에 어떤 표(테이블)를 두고, 어떻게 연결하고, 채점은 어떤 규칙으로 하나 |
| [02-domain-enums](db/02-domain-enums.md) | 난이도(3)·문제유형(4) 같은 "정해진 보기" 값들, 그리고 이제는 enum이 아니라 등록부인 분야 |
| [03-api-spec](common/03-api-spec.md) | 전체 API 48개(사용자 15·관리자 33)의 요청/응답을 예시까지 상세히 |
| [04-response-format](common/04-response-format.md) | 성공/실패 응답을 항상 같은 모양으로 — 공통 응답 봉투 + 에러 코드 |
| [05-package-structure](common/05-package-structure.md) | 코드를 어떤 폴더 구조로 나눌지 |
| [06-security-jwt](login-security/06-security-jwt.md) | 로그인/인증을 실제로 어떻게 구현하나 (JWT·비밀번호·보호 경로) |
| [07-build-config](common/07-build-config.md) | 어떤 버전으로 깔고 어떤 설정값으로 돌리나 (재현용) |
| [08-performance-experiments](db/08-performance-experiments.md) | 인덱스·QueryDSL 실측 — 50만 건에서 1.8초 → 16ms (로드맵 1) |
| [09-rate-limiting](login-security/09-rate-limiting.md) | 요청 제한 — 토큰 버킷·429/Retry-After·fail-open (로드맵 3) |
| [10-spaced-repetition](learning/10-spaced-repetition.md) | 복습 추천 — 망각곡선·간격 사다리·ReviewItem (로드맵 4) |
| [11-flyway-migrations](db/11-flyway-migrations.md) | Flyway로 DB 스키마 형상 관리 — V__/R__ 구분·멱등성 학습 노트 |
| [12-daily-quiz](learning/12-daily-quiz.md) | 오늘의 퀴즈 — 데일리 세트 배합·지연 생성·스트릭 (로드맵 6) |
| [13-llm-problem-generation](ai-content/13-llm-problem-generation.md) | 안내만 남음. 내용은 14로 옮겼다 |
| [14-problem-generation-and-batch](ai-content/14-problem-generation-and-batch.md) | LLM 문제 생성과 일일 배치 — 생성 규격·초안 격리, GitHub Actions로 옮긴 이유, Batch API |
| [15-llm-concept-documents](ai-content/15-llm-concept-documents.md) | 개념 문서 생성·검수 — 개념편·입문편·심화편 절 구조, 교정 교열, 독자 점검, 그 문서로 출제 |
| [16-llm-pipeline-operations](ai-content/16-llm-pipeline-operations.md) | **LLM 파이프라인 운영 매뉴얼** — 설정·실행·정지·점검·복구 |
| [17-prompt-quality-and-eval](ai-content/17-prompt-quality-and-eval.md) | **프롬프트 품질 개선과 평가 하네스** — 난이도 재정의, 검증기, `evalPrompt` |
| [18-problem-list-ui](screens/18-problem-list-ui.md) | 문제 목록 화면 — 제목 컬럼, 개인화 목록 API, 스펙과 갈린 결정 넷 |
| [20-ui-redesign](screens/20-ui-redesign.md) | 화면 전면 개편 — 토큰 통합, 사이드바 셸, 다크 모드, 대비 규칙 |
| [21-domain-settings](ai-content/21-domain-settings.md) | 분야 설정 관리창 — 순환·이름·힌트를 코드에서 DB로, 클라우드 배치까지 파일로 나르기 |
| [22-ai-quality-check](ai-content/22-ai-quality-check.md) | AI 검수 — 문서 사실 검수, 문제 풀이·편집 두 호출, 해설 기준표 |
| [24-java-code-problems](ai-content/24-java-code-problems.md) | 자바 코드 문제 — 다섯 유형, 실행으로 정답 확인, 키 없는 실행 단계, 규칙·AI 검수 |
| [25-admin-menu-reorg](screens/25-admin-menu-reorg.md) | 관리 메뉴 개편 — 한 메뉴에 한 기능, 여섯 묶음 열다섯 화면, 배지 요청을 하나로 |
| [26-learning-paths](learning/26-learning-paths.md) | 학습 로드맵 — 추천·분야별·자바 코드 코스, 문서 한 편이 한 단계, 진도는 제출 기록에서 |
| [27-topic-order-and-brief](ai-content/27-topic-order-and-brief.md) | 주제 로드맵과 작성 지시 — 분야별 주제 순서, 「글의 주제」 쓰는 법 |
| [28-content-flow](ai-content/28-content-flow.md) | **콘텐츠 흐름도 (인수인계용)** — 문서·문제가 배치에서 검수를 거쳐 학습자에게 닿는 길, 판단 없이 사실만 |
| [29-push-generated-files](ai-content/29-push-generated-files.md) | 앱이 고친 파일을 배치로 보내기 — 관리 콘솔 버튼으로 현황 파일·원문 문서만 커밋·push, 사용자 작업을 건드리지 않는 점검 넷 |
| [30-problem-discussion](learning/30-problem-discussion.md) | 문제별 토론 — 푼 사람만 쓰고 누구나 읽는 토론방, 관리자 가림, 처음 설계와 바뀐 구조 |
| [32-problem-type-mix](ai-content/32-problem-type-mix.md) | 문제 세트에 유형 섞기 — 초급 4·1·1·1, 중급 4·1, 재료 없는 유형은 객관식으로 |
| [33-subway-map](screens/33-subway-map.md) | 기술 노선도와 지하철 콘셉트 — 문서와 주제 잇기, 이어지는 주제, 불 켜기·레벨, 새 역, 자바 코드 노선 |
| [34-social-login](login-security/34-social-login.md) | 소셜 로그인 — 구글·카카오는 본인 확인만, 소셜 계정 표, 마이페이지에서 연결 (구글·카카오 구현) |
| [35-deployment](common/35-deployment.md) | 서버 한 대에 띄우기 — HTTPS 프록시, 메모리 배분, 처음 띄우는 순서 |
| [36-interview-cards](learning/36-interview-cards.md) | 면접 질문 카드 — 심화편 「### Q.」 절을 카드로 넘기며 스스로 채점, 몰랐던 카드는 복습으로 |
| [37-timed-exam](learning/37-timed-exam.md) | 실전 모의고사 — 20문제 15분, 푸는 동안 채점 안 함, 제출하면 한꺼번에 채점과 분야별 맞힌 수 |
| [38-feature-map](common/38-feature-map.md) | 기능 지도 — dev-notes 공통 모듈로 뺀 기능과 원본 패키지, 이 프로젝트에만 쓰는 기능 |
| [39-overview](common/39-overview.md) | **프로젝트 한눈에 보기** — 시스템 구성도와 기능 지도 그림 두 장, 기술 스택 |
| [40-core-flows](common/40-core-flows.md) | 핵심 흐름 넷 — 학습·로그인·콘텐츠 생성·배포를 그림과 규칙 표로 |
| [41-operations](common/41-operations.md) | **운영 정보** — 환경·계정·DB·비밀값 자리·설정 스위치·예약 작업·자주 하는 작업 (값은 적지 않는다) |
| [GLOSSARY](GLOSSARY.md) | **용어집** — 이 저장소에서 쓰는 말과 쓰지 않는 말 (빠진 값 채우기·들여오기·현황 파일…) |
| [adr/](adr/README.md) | 기술 결정 기록 (Architecture Decision Records) |

기록용 문서는 따로 둔다 — 설계가 아니라 **그때 무슨 일이 있었나**를 남기는 자리다.

| 문서 | 무엇을 적나 |
|---|---|
| [PROJECT_SUMMARY](PROJECT_SUMMARY.md) | 프로젝트 전체를 한 번에 훑는 요약 |
| [IMPROVEMENTS](IMPROVEMENTS.md) | SR 이전(~2026-12-07) 개선 이력 — 발견/원인/조치/확인 네 칸, 시점 점검 결과도 여기에 |
| [INTERVIEW_SCRIPT](INTERVIEW_SCRIPT.md) | 면접에서 말할 대본 — 주제별 문답 카드 |
| [DEPLOY_LOG](DEPLOY_LOG.md) | 배포 준비 기록 — 단계마다 한 일, 버린 방법, 확인한 것 |

> 💡 이 문서들만 보고도 프로젝트를 처음부터 다시 만들 수 있게 하는 걸 목표로 한다.
> "무엇을(01~03)", "어떤 규칙으로(04)", "어떻게 나눠서(05)", "어떻게 잠그고(06)", "어떤 버전·설정으로(07)".

## 기술 스택

Java 21 · Spring Boot 4.2 · MySQL 8(InnoDB) · Spring Data JPA + QueryDSL ·
Spring Security + JWT · Redis 7 · Flyway · springdoc-openapi · Docker Compose ·
JUnit5 + AssertJ + Mockito · GitHub Actions(CI/CD + 일일 생성 배치) · Anthropic Java SDK

> 정확한 버전과 설정값은 [07-build-config](common/07-build-config.md)에 정리돼 있다.

## MVP에서 만들 것 (여기까지만)

MVP = "일단 돌아가는 최소한". 욕심을 덜어내고 다음만 만든다.

- **로그인**: access 토큰만 쓴다. (자동 재로그인용 refresh 토큰은 로드맵2로 미룸 — [ADR-0001](adr/0001-access-token-only-for-mvp.md))
- **채점**: 객관식·OX·단답형 3종만 자동 채점. 서술형은 제외.
- **오답노트**: 따로 표를 만들지 않고, 제출 기록(Submission)을 조회해서 보여준다. ([ADR-0002](adr/0002-wrong-answers-query-based.md))
- **공통 응답 봉투 + 전역 예외처리**: 첫 API를 만들기 전에 먼저 고정.
- **Flyway로 DB 스키마 관리** (`ddl-auto=validate`).
- **목록 API는 페이징** (기본 20개씩).

## 로드맵 — **전부 완료** ✅

MVP가 돌아간 다음, 아래를 하나씩 붙이면서 그때마다 "왜 지금 필요한지"를 실감하며 배웠다.

| | 항목 | 배운 것 / 실측 | 문서 |
|---|---|---|---|
| 1 | 인덱스 + QueryDSL | **1.8초 → 16ms**, N+1 10방 → 2방 | [08](db/08-performance-experiments.md) |
| 2 | Redis 캐싱 + refresh 토큰 | 회전(GETDEL), fail-open | [06](login-security/06-security-jwt.md) |
| 3 | 요청 제한 | 토큰 버킷을 Lua로 직접 구현 | [09](login-security/09-rate-limiting.md) · [ADR-0003](adr/0003-token-bucket-rate-limiting.md) |
| 4 | 복습 추천(망각곡선) | 간격 사다리, 파생값은 저장 안 함 | [10](learning/10-spaced-repetition.md) · [ADR-0004](adr/0004-review-item-interval-ladder.md) |
| 5 | CI/CD | GitHub Actions → 빌드·테스트·GHCR push | [PROJECT_SUMMARY](PROJECT_SUMMARY.md) |
| 6 | 오늘의 퀴즈 | 세트 배합, 지연 생성 (스트릭은 2026-08-29에 제거) | [12](learning/12-daily-quiz.md) · [ADR-0005](adr/0005-daily-quiz-set.md) |
| 7 | LLM 문제 생성 | 초안 격리, 구조화 출력, 이중 검증 | [14](ai-content/14-problem-generation-and-batch.md) · [ADR-0006](adr/0006-llm-problem-generation.md) |
| 7+ | **일일 배치 → GitHub Actions** | `@Scheduled`가 한 번도 안 돈 것을 실측으로 발견 | [14](ai-content/14-problem-generation-and-batch.md) |
| 7++ | **개념 문서 생성 + 문서 기반 출제** | 4일 주기, 자동 검증, 단일 경로 원칙 | [15](ai-content/15-llm-concept-documents.md) · [16](ai-content/16-llm-pipeline-operations.md) |
| 7+++ | **프롬프트 품질 · 평가 하네스** | 규칙 충돌 해소, 검증기 10종, 회귀 측정 | [17](ai-content/17-prompt-quality-and-eval.md) |
| 8 | **문제 목록 화면** | 1인 서비스에서 성립하지 않는 지표를 걷어냈다 | [18](screens/18-problem-list-ui.md) |
| 8+ | **화면 개편** | 토큰 통합, 사이드바 셸, 다크 모드 | [20](screens/20-ui-redesign.md) |

### 지금 돌아가는 것

01:17(KST)에 GitHub Actions가 개념 문서 또는 문제를 만들어 저장소에 커밋하고,
로컬 앱을 켜면 검수 대기함으로 들여온다. 승인해야만 사용자에게 나간다.
운영 방법은 [16-llm-pipeline-operations](ai-content/16-llm-pipeline-operations.md).

**단, 지금 예약 배치는 꺼 두었다**(`llm.batch-enabled: false`). 켜고 끈 경위는 [14](ai-content/14-problem-generation-and-batch.md)에 있다.
꺼 둔 채 한 편씩 뽑는 것은 워크플로 수동 실행의 `force=true`로 한다.

## 어디를 먼저 읽나

- **처음 보는 사람**: [39-overview](common/39-overview.md) → [40-core-flows](common/40-core-flows.md) → [PROJECT_SUMMARY](PROJECT_SUMMARY.md)
- **운영하러 온 사람**: [41-operations](common/41-operations.md) → [35-deployment](common/35-deployment.md)
- **코드를 고치러 온 사람**: [05-package-structure](common/05-package-structure.md) →
  [04-response-format](common/04-response-format.md) → [03-api-spec](common/03-api-spec.md)
- **AI 파이프라인을 돌리러 온 사람**: [16-llm-pipeline-operations](ai-content/16-llm-pipeline-operations.md) 한 편이면 된다
- **"왜 이렇게 만들었나"가 궁금한 사람**: [adr/](adr/README.md)와 각 문서의 "결정" 절
