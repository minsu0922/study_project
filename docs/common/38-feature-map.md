# 38. 기능 지도

이 프로젝트의 기능을 두 갈래로 나눈다. 다른 사이트에도 쓸 기능은 dev-notes의 공통 모듈로 뺐고 퀴즈·학습 사이트에서만 뜻이 있는 기능은 여기서만 쓴다.
나누는 기준은 하나다. 문제·문서·퀴즈 같은 이 사이트의 말을 빼고도 기능이 설명되면 공통 모듈이다.

dev-notes에 올릴 때(`/notes-upload`, 규칙은 `UPLOAD_RULES.md`) 이 문서를 본다. 코드를 고친 패키지가 1절에 있으면, 같은 수정이 그 모듈에도 필요한지 판단한다.
기능을 더하거나 패키지를 옮기면 이 문서도 같은 SR에서 고친다.

## 1. 공통 모듈로 뺀 기능

모듈은 dev-notes `modules/<묶음>/<모듈>/`에 있다. 모듈은 원본을 일반화한 것이라 원본과 똑같지 않다. 무엇이 다른지는 각 `MODULE.md` 「원본과 다른 곳」에 있다.

| 묶음 | 모듈 | 원본 (`project.study.study_project` 아래) | 하는 일 |
|---|---|---|---|
| common | `build-base` | 저장소 뼈대, `build.gradle` | Boot 4.2 빌드, CI, Docker |
| common | `response-format` | `global.response`, `global.exception` | 같은 모양의 성공·실패 응답, 오류 코드 |
| db | `flyway` | `db/migration` | 스키마 변경 이력 |
| db | `redis` | `global.config.CacheConfig`의 연결 설정 | Redis 연결. 캐시 매니저는 넣지 않았다 |
| db | `querydsl` | `global.config.QuerydslConfig`, `document.repository.DocumentRepositoryImpl` | 동적 검색, 정렬 허용 목록 |
| login-security | `jwt-auth` | `auth.jwt`, `auth.config`, `user.domain` | 가입·로그인·JWT, 관리자 API 잠금 |
| login-security | `refresh-token` | `auth.cookie`, `auth.service` | 로그인 유지 쿠키 |
| login-security | `rate-limit` | `global.ratelimit` | 토큰 버킷 요청 제한 |
| login-security | `social-login` | `auth.social`, `user.service.SocialAccountService` | 구글·카카오 로그인 |
| login-security | `user-suspension` | `user`의 정지, `@RequiresActiveUser` | 글쓰기 정지 |
| login-security | `my-account` | `user.service.AccountService` | 비밀번호 바꾸기, 탈퇴, 복구 코드 |
| login-security | `admin-users` | `admin.service.AdminUserService` | 관리 콘솔 사용자 목록·권한·강제 탈퇴 |
| login-security | `admin-gate` | `auth.gate` | 관리 화면 파일을 관리자 쿠키로 감추기 |
| features | `admin-audit` | `admin.audit` | 관리자 처리 기록 |
| features | `notice-board` | `notice` | 공지사항 |
| features | `spaced-review` | `review` | 간격 사다리 복습 |
| features | `category-registry` | `domainsetting` | 분류 등록부(분야 설정) |
| features | `bookmark` | `bookmark` | 북마크 |
| features | `tag` | `tag` | 태그 |
| features | `notification` | `notification` | 사이트 안 알림 |
| features | `content-revision` | `revision` | 수정 이력 |
| features | `content-report` | `report` | 신고·오류 제보함 |
| features | `community-board` | `discussion` | 게시판 글·댓글·좋아요 |
| features | `llm-client` | `llm.client` | Claude 호출, Batch API |
| features | `legal-pages` | `static/terms.html`, `static/privacy.html` | 이용약관·개인정보 처리방침 |
| work-rules | `sr-process` | `.github/ISSUE_TEMPLATE`, `scripts/sr-report.ps1` | SR Issue·PR 양식, 처리 대장 |
| work-rules | `claude-rules` | `CLAUDE.md`, `docs/WRITING_STYLE.md` | 작업 지침과 문서 틀 |

`inquiry`(문의하기)는 `inquiry-inbox` 모듈과 갈래가 다르다. 모듈은 다른 프로젝트의 로그인 없는 접수함에서 왔고 이 프로젝트는 로그인한 사람의 문의다.

## 2. 이 프로젝트에만 쓰는 기능

| 묶음 | 기능 | 원본 | 설계 문서 |
|---|---|---|---|
| 학습 | 문제 풀이와 채점(객관식·OX·단답·짝짓기·순서, 서술형은 스스로 채점) | `quiz` | [01](../db/01-data-model.md), [03](03-api-spec.md) |
| 학습 | 문제 목록·풀이 기록·오답 | `quiz` | [18](../screens/18-problem-list-ui.md) |
| 학습 | 오늘의 퀴즈 | `dailyquiz` | [12](../learning/12-daily-quiz.md) |
| 학습 | 학습 로드맵(코스·진도) | `learningpath` | [26](../learning/26-learning-paths.md) |
| 학습 | 문제별 토론방 | `discussion` | [30](../learning/30-problem-discussion.md) |
| 학습 | 면접 질문 카드 | 화면(`cards.html`)과 문서 API | [36](../learning/36-interview-cards.md) |
| 학습 | 실전 모의고사 | 화면과 `quiz` | [37](../learning/37-timed-exam.md) |
| 콘텐츠 | 개념 문서(개념편·입문편·심화편) | `document` | [15](../ai-content/15-llm-concept-documents.md) |
| 콘텐츠 | 기술 노선도와 지하철 콘셉트 | `map` | [33](../screens/33-subway-map.md) |
| AI 생성 | 문제·문서 일일 배치(GitHub Actions) | `llm.cli`, `llm.service` | [14](../ai-content/14-problem-generation-and-batch.md), [16](../ai-content/16-llm-pipeline-operations.md) |
| AI 생성 | 주제 대기열과 「글의 주제」 | `llm.service.TopicQueueService` | [27](../ai-content/27-topic-order-and-brief.md) |
| AI 생성 | 자바 코드 문제 | `llm.cli.CodeProblemCli` | [24](../ai-content/24-java-code-problems.md) |
| AI 생성 | 문제 유형 섞기 | `llm.service` | [32](../ai-content/32-problem-type-mix.md) |
| AI 생성 | AI 검수(사실 검수·문제 풀이 검수·교정 교열·독자 점검) | `llm.review` | [22](../ai-content/22-ai-quality-check.md) |
| AI 생성 | 프롬프트 평가 하네스 | `llm.cli`의 `*EvalCli` | [17](../ai-content/17-prompt-quality-and-eval.md) |
| 관리 | 검수함·배치 현황·품질·분포 통계 | `admin.service` | [25](../screens/25-admin-menu-reorg.md) |
| 관리 | 앱이 고친 파일을 배치로 보내기 | `admin.service.AdminBatchService` | [29](../ai-content/29-push-generated-files.md) |
| 화면 | 사이드바 셸, 화면 토큰, 다크 모드 | `static/` | [20](../screens/20-ui-redesign.md) |

전체 흐름은 [28-content-flow](../ai-content/28-content-flow.md)에 있다. 문서·문제가 배치에서 검수를 거쳐 학습자에게 닿는 길이다.

## 3. 아직 정하지 않은 것

| 기능 | 공통으로 볼 근거 | 이 프로젝트에만 볼 근거 |
|---|---|---|
| 배치 → 파일 → 검수함 → 승인 흐름 | AI로 콘텐츠를 만드는 사이트면 흐름이 같다 | 프롬프트와 검증기가 모두 이 사이트의 말로 짜여 있다 |
| 첫 방문 안내 말풍선 | 화면 안내는 어느 사이트에나 있다 | 문구와 순서가 이 사이트 전용이다 |

둘 다 다른 프로젝트에서 같은 일을 다시 만들게 되면 그때 모듈로 뺀다.
