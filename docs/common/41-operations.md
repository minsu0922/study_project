# 41. 운영 정보

csquiz를 띄우고 돌리는 데 필요한 정보를 한곳에 모은다. 환경, 계정, DB, 비밀값을 넣는 자리, 설정 스위치, 예약 작업, 자주 하는 작업 순서다.

**비밀번호와 키 값은 이 문서에 적지 않는다.** 저장소가 공개라서 여기 적는 순간 누구나 본다. 이 문서에는 값이 어디 있는지와 누가 넣는지만 적는다.
값을 잃어버리면 새로 만들어 같은 자리에 넣는다. 서명 키와 비밀번호는 `openssl rand -hex 32`로 만든다.

## 1. 환경

| 환경 | 앱 | DB | Redis | 설정이 오는 곳 |
|---|---|---|---|---|
| 로컬 개발 | `.\gradlew.bat bootRun` → `http://localhost:8080` (dev 프로필) | Windows MySQL 8 `csquiz` | WSL Redis 7 | `application.yml` + `application-dev.yml` + `bootRun`의 개발용 기본값 |
| 테스트 | `.\gradlew.bat test` | `csquiz_test` (Flyway가 표를 만든다) | WSL Redis 7 | `src/test/resources/application.properties` |
| 확인용 앱 | 8081에 띄우고 확인 뒤 바로 내린다 | `csquiz` | WSL Redis 7 | 로컬 개발과 같다 |
| GitHub Actions | CI/CD, 생성 배치, 감시 | CI는 서비스 컨테이너, 배치는 DB를 쓰지 않는다 | CI는 서비스 컨테이너 | 워크플로 파일 + 저장소 Secrets·Variables |
| 운영 | 서버 한 대의 Docker Compose, `https://도메인` | 컨테이너 MySQL `csquiz` | 컨테이너 Redis | `deploy/docker-compose.yml` + 서버의 `deploy/.env` |

운영 서버는 2026-12-27 기준으로 아직 띄우지 않았다. AWS 가입, 도메인, 구글·카카오 키는 직접 준비해야 한다([DEPLOY_LOG](../DEPLOY_LOG.md) 「남은 일」).

## 2. 계정

| 계정 | 쓰는 곳 | 아이디 | 비밀번호·키가 있는 곳 | 만드는 쪽 |
|---|---|---|---|---|
| 사이트 관리자 | 관리 콘솔 `/admin/` | `ADMIN_USERNAME` (기본 `admin`) | 운영 `.env`의 `ADMIN_PASSWORD`. 로컬은 `bootRun`의 개발용 기본값 | 앱이 뜰 때 관리자가 한 명도 없으면 만든다(`AdminAccountInitializer`). 관리자가 있으면 비밀번호를 바꾸지 않는다 |
| DB 앱 계정 | 앱 → MySQL | `csquiz` | 운영 `.env`의 `DB_PASSWORD`. 로컬은 `docker-compose.yml`·`bootRun` 기본값과 같다 | 운영은 MySQL 컨테이너가 처음 뜰 때 만든다. 이 계정은 `csquiz`·`csquiz_test`만 쓸 수 있다 |
| MySQL root | DB 관리 | `root` | 운영은 무작위로 만들고 쓰지 않는다(`MYSQL_RANDOM_ROOT_PASSWORD`) | MySQL 컨테이너 |
| GitHub | 저장소, Actions, GHCR | 저장소 주인 `minsu0922` | GitHub 계정. Actions 실패 메일이 이 계정으로 온다 | 직접 |
| Anthropic | Claude API | 콘솔 계정 | 키는 GitHub Secrets `ANTHROPIC_API_KEY`, 로컬은 `<GRADLE_USER_HOME>\gradle.properties`의 `anthropicApiKey` | 직접. 요금이 나간다 |
| 구글·카카오 | 소셜 로그인 | 각 개발자 콘솔 | 운영 `.env`의 `GOOGLE_*`·`KAKAO_*` | 직접. 돌아올 주소는 `https://도메인/login/oauth2/code/google`·`kakao` |
| SonarCloud | CI 코드 분석 | GitHub로 로그인 | GitHub Secrets `SONAR_TOKEN` | 직접 |
| AWS Lightsail | 운영 서버 | 아직 없음 | - | 직접 |

## 3. DB

| 항목 | 값 |
|---|---|
| 제품 | MySQL 8.0, 포트 3306, 문자셋 `utf8mb4`, 정렬 `utf8mb4_0900_ai_ci`, 시간대 `Asia/Seoul` |
| DB 이름 | 운영·개발 `csquiz`, 테스트 `csquiz_test` |
| 스키마 | Flyway가 관리한다. 2026-12-27 기준 마지막 판은 `V67__interview_card_review.sql`, 반복 판 `R__domain_stats_view.sql`. 앱은 `ddl-auto: validate`라 표를 스스로 바꾸지 않는다 |
| 콘텐츠 시드 | Flyway에는 표만 둔다. 문서·문제는 배치 파일을 들여오거나 `scripts/export-content.ps1`로 옮긴다 |
| 로컬 접속 | `"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe" -ucsquiz -p csquiz` |
| 운영 접속 | 서버 `deploy/`에서 `docker compose exec mysql sh -c 'MYSQL_PWD=$MYSQL_PASSWORD mysql -ucsquiz csquiz'` |
| 백업 | 서버 cron이 매일 한국 03:00에 `deploy/backup.sh`를 돌려 7일치를 남긴다. Lightsail 스냅샷(04:00)이 서버 밖에 한 벌 더 둔다 |
| 되돌리기 | `./restore.sh backups/<파일>.sql.gz`. 그 뒤에 생긴 가입·풀이 기록은 사라지고 모두 다시 로그인한다 |

표 구조와 관계는 [01-data-model](../db/01-data-model.md)에 있다.

Redis에는 문서 캐시, 로그인 유지 토큰(14일), 요청 제한 버킷이 들어간다. 운영은 64MB가 차면 오래 안 쓴 값부터 지운다.
Redis가 꺼져도 앱은 뜬다. 다만 그동안은 로그인 유지(재발급)가 안 되고 문서를 캐시 없이 DB에서 읽는다.

## 4. 비밀값을 넣는 자리

| 이름 | 하는 일 | 로컬 | GitHub Actions | 운영 | 비우면 |
|---|---|---|---|---|---|
| `DB_PASSWORD` | DB 앱 계정 비밀번호 | `bootRun` 기본값 | 테스트 설정의 시험용 값 | `.env` | 앱이 뜨지 않는다 |
| `JWT_SECRET` | 토큰 서명 키. 48바이트 이상 | `bootRun` 기본값 | 테스트 설정의 시험용 값 | `.env` | 앱이 뜨지 않는다 |
| `ADMIN_PASSWORD` | 첫 관리자 비밀번호 | `bootRun` 기본값 | 테스트 설정의 시험용 값 | `.env` | 앱이 뜨지 않는다 |
| `ANTHROPIC_API_KEY` | Claude 호출 | `gradle.properties`의 `anthropicApiKey` | Secrets | 쓰지 않는다 | AI 기능만 503 |
| `GOOGLE_CLIENT_ID`·`SECRET` | 구글 로그인 | `gradle.properties`(있으면) | - | `.env` | 구글 버튼이 숨는다 |
| `KAKAO_CLIENT_ID`·`SECRET`·`ADMIN_KEY` | 카카오 로그인, 탈퇴 때 연결 끊기 | `gradle.properties`(있으면) | - | `.env` | 카카오 버튼이 숨는다 |
| `GITHUB_ACTIONS_TOKEN` | 관리 콘솔에서 배치 켜고 끄기 | `bootRun`이 `gh auth token`으로 넣는다 | - | `.env` | 배치 스위치가 「쓸 수 없음」으로 뜬다 |
| `SONAR_TOKEN` | 코드 분석 | - | Secrets | - | CI의 분석 단계가 돌지 못한다 |
| `SITE_URL` | 링크 미리보기 주소, 감시 대상 | 비움 | Variables | `.env`의 `DOMAIN`에서 만든다 | 미리보기 태그를 넣지 않고, 감시가 쉰다 |

- 이 PC의 `GRADLE_USER_HOME`은 `C:\Users\Public\gradle-home`이다. `~/.gradle`에 두면 Gradle이 읽지 않는다.
- `application-local.*` 파일은 쓰지 않는다. 권한 규칙으로 막아 두었다.
- 운영 `.env`는 서버에만 있다. 커밋하지 않는다. 틀은 `deploy/env.example`이다.

## 5. 설정 스위치 (`application.yml`)

| 설정 | 지금 값 | 바꾸면 |
|---|---|---|
| `llm.generation.batch-enabled` | `true` | `false`면 매일 생성 배치가 아무것도 만들지 않고 끝난다. 평소 켜고 끄기는 관리 콘솔 버튼으로 한다 |
| `llm.generation.polish-enabled` | `true` | 문서 교정 교열 단계를 켜고 끈다 |
| `llm.generation.reader-check-enabled` | `true` | 문서 독자 점검 단계를 켜고 끈다 |
| `llm.generation.model` | `claude-opus-5-5` | 생성·검수에 쓰는 모델 |
| `llm.generation.cycle-anchor` | `2026-09-03` | 4일 주기의 기준일. 바꾸면 오늘 할 일이 달라진다 |
| `llm.generation.batch-count-by-difficulty` | 초7·중5·고3 | 하루에 만드는 문제 수 |
| `llm.import.enabled` | `true` | 앱이 뜰 때 `generated/` 파일을 초안으로 들여온다 |
| `ratelimit.enabled` | `true` | 부하 시험 때만 잠시 끈다 |
| `jwt.access-token-validity-seconds` | 3600 | access 토큰 수명 |
| `jwt.refresh-token-validity-seconds` | 1209600 | 로그인 유지 수명(14일) |

배치 설정을 바꾸면 main에 병합해야 GitHub Actions가 읽는다. 자세한 뜻은 [16 운영 매뉴얼](../ai-content/16-llm-pipeline-operations.md) 3장에 있다.

## 6. 예약 작업

| 작업 | 언제 (한국 시간) | 어디서 | 실패하면 |
|---|---|---|---|
| 문서·문제 생성 | 매일 01:17 | `llm-daily.yml` | GitHub가 실패 메일을 보낸다. 빠진 날은 수동 실행으로 다시 만든다 |
| 자바 코드 문제 생성 | 일요일 02:47 | `llm-code-problems.yml` | 같다 |
| 사이트 감시 | 10분마다 | `site-monitor.yml` (`SITE_URL`이 있을 때만) | 1분 안에 세 번 실패하면 메일 |
| 백업 확인 | 매일 03:30 | `site-monitor.yml` | 마지막 백업이 26시간보다 오래됐으면 메일 |
| DB 백업 | 매일 03:00 | 운영 서버 cron | 위 백업 확인이 잡는다. 이유는 `deploy/backups/backup.log` |
| 서버 스냅샷 | 매일 04:00 | Lightsail | - |

저장소에 60일 동안 커밋이 없으면 GitHub가 예약 실행을 끈다. 그때 오는 메일을 보고 다시 켠다.

## 7. 자주 하는 작업

### 아침 검수

1. `git pull`로 밤사이 배치가 만든 `generated/` 파일을 받는다.
2. 앱을 다시 띄운다. 뜰 때 새 파일을 초안으로 들여온다.
3. 관리 콘솔 검수함(`/admin/llm.html`)에서 승인하거나 사유를 적어 거절한다.
4. 상단 띠에 「보낼 변경」 칩이 뜨면 눌러 「배치로 보내기」를 한다. 현황 파일이 배치에 닿아야 다음 배치가 중복을 피한다.

### 배치를 손으로 돌리기

```powershell
gh workflow run llm-daily.yml -f type=auto
gh run list --workflow llm-daily.yml --limit 3
```

`type`·`domain`·`difficulty`·`count`로 범위를 정할 수 있다. 실제 API를 불러 요금이 나간다.

### 변경 하나 반영하기

1. SR Issue를 만든다(양식 「SR (서비스 요청)」).
2. `sr/<번호>-<요약>` 브랜치에서 고치고 `.\gradlew.bat test`를 통과시킨다.
3. PR을 올려 병합한다. CI가 이미지를 GHCR에 올린다.
4. 운영에 반영하려면 서버 `deploy/`에서 `./deploy.sh <전체 SHA>`를 실행한다.

### 되돌리기

| 상황 | 할 일 |
|---|---|
| 새 버전이 이상하다 | `deploys.log`에서 전 SHA를 찾아 `./deploy.sh <전 SHA>` |
| 새 버전이 표를 바꿨다 | `./restore.sh <배포 전 백업>` 뒤 `./deploy.sh <전 SHA>` |
| 서버가 통째로 고장 났다 | 스냅샷으로 새 서버를 만들고 그 안의 백업으로 되돌린다 |

### 기록을 dev-notes(옵시디언)에 올리기

Claude에게 `/notes-upload`를 친다. 문서만 올리려면 dev-notes에서 `sync.ps1`을 돌린다.

## 8. 문제가 생기면 먼저 볼 곳

| 증상 | 먼저 볼 곳 |
|---|---|
| 아침에 검수함이 비었다 | Actions 실행 요약 → `generated/`에 새 파일이 있는지 → `git pull` 뒤 앱을 다시 띄웠는지 |
| 앱이 뜨지 않는다 | `DB_PASSWORD`·`JWT_SECRET`·`ADMIN_PASSWORD`가 들어갔는지, MySQL이 떴는지, Flyway 오류 로그 |
| 로그인이 자꾸 풀린다 | Redis가 떠 있는지(로컬은 `wsl -u root -e service redis-server start`) |
| 테스트가 가끔 실패한다 | 요청 제한 테스트는 WSL 시계가 튀어 가끔 실패한다. 다시 돌린다 |
| 빌드가 이유 없이 실패한다 | 사용자 경로의 한글. `GRADLE_USER_HOME`이 ASCII 경로인지 본다 |

더 많은 경우는 [28 콘텐츠 흐름도](../ai-content/28-content-flow.md) 11장과 [16 운영 매뉴얼](../ai-content/16-llm-pipeline-operations.md) 10장에 있다.
