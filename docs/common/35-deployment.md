# 35. 서버 한 대에 띄우기

메모리 2GB짜리 서버 한 대에 앱, MySQL, Redis, HTTPS 프록시를 함께 띄운다. 구성 파일은 `deploy/`에 있다.
2026-12-26 기준으로 실제 서버에는 아직 올리지 않았다.

## 구성

```
이용자 ──443──▶ Caddy ──8080──▶ 앱 ──▶ MySQL
                                  └──▶ Redis
```

밖으로 여는 포트는 Caddy의 80과 443뿐이다. 80으로 들어오면 443으로 돌려보낸다.
앱, MySQL, Redis는 컨테이너끼리만 통하는 안쪽 네트워크에 둔다.

| 컨테이너 | 메모리 상한 | 정한 이유 |
|---|---|---|
| 앱 | 900MB | 자바 힙은 512MB까지만 쓴다. 나머지는 스레드와 클래스 정보 몫이다 |
| MySQL | 600MB | 데이터가 40MB라 기본 버퍼(128MB)로 충분하다. 성능 통계 기능은 껐다 |
| Redis | 128MB | 64MB가 차면 오래 안 쓴 값부터 지운다 |
| Caddy | 96MB | 인증서 관리와 요청 전달만 한다 |

상한을 모두 더하면 약 1.7GB다. 하나가 메모리를 다 써서 다른 컨테이너까지 죽는 일을 막는다.

## 프록시 뒤에서 접속 정보 알기

Caddy는 HTTPS를 풀어 앱에 HTTP로 넘긴다. 앱이 이 사실을 모르면 두 가지가 틀어진다.

- 소셜 로그인이 `http://` 주소로 돌아오라고 요청한다. 구글과 카카오에 등록한 주소와 달라 거절된다.
- 모든 요청이 Caddy의 IP에서 온 것으로 보인다. 이용자들이 로그인 한도(분당 5회)를 나눠 쓴다.

그래서 `server.request.header.forwarded.strategy: web-server`를 켰다(4.2 전 이름은 `server.forward-headers-strategy: native`). 톰캣이 Caddy가 보낸 `X-Forwarded-*` 헤더를 읽어
이용자 IP와 HTTPS 여부를 바로잡는다. 직접 붙은 상대가 사설 IP일 때만 헤더를 믿는다.
이용자가 헤더를 꾸며 보내도 Caddy가 버리고 새로 쓴다.

요청 제한 필터가 이 헤더를 직접 읽던 코드와 `RATELIMIT_TRUSTED_PROXIES` 설정은 없앴다.
IP만 고칠 뿐 HTTPS 여부는 그대로였고, 프록시 IP를 손으로 적어야 했다.

## 처음 띄우는 순서

1. 도메인의 A 레코드를 서버 IP로 맞추고, 서버 방화벽에서 80과 443을 연다.
2. 서버에 Docker를 설치하고 `git clone https://github.com/minsu0922/study_project.git`으로 저장소를 받는다. 아래 명령은 모두 그 안의 `deploy/`에서 실행한다.
3. `env.example`을 `.env`로 복사해 채운다. 비밀번호와 서명 키는 `openssl rand -hex 32`로 만든다.
4. `docker compose up -d --wait`를 실행한다.
5. `https://도메인`이 열리는지 본다. 인증서는 Caddy가 처음 뜰 때 받는다.

앱은 `.env`의 `DOMAIN`으로 `SITE_URL=https://도메인`을 받는다(docker-compose.yml). 링크 미리보기의
og:url·og:image가 이 주소로 만들어진다. 로컬처럼 비어 있으면 두 태그를 넣지 않는다.

구글과 카카오에는 돌아올 주소를 `https://도메인/login/oauth2/code/google`, `https://도메인/login/oauth2/code/kakao`로 등록한다.

이 순서로 띄우면 DB에는 표만 있고 문서와 문제는 없다. 다음 절에서 채운다.
새 버전으로 바꾸는 법은 「새 버전 배포와 되돌리기」 절에 있다.

## 문서와 문제 옮기기

로컬 DB를 통째로 옮기면 시험 계정과 관리자 비밀번호까지 따라간다. 그래서 콘텐츠 표 13개만 뽑는다.

1. 개발 PC에서 `scripts/export-content.ps1`을 실행한다. `backup/content.sql`이 생긴다.
2. 서버의 `deploy/` 폴더로 파일을 올린다.
3. 앱이 한 번 뜬 뒤에 아래를 실행한다. 표는 앱이 처음 뜰 때 만든다.

```bash
docker compose exec -T mysql sh -c 'MYSQL_PWD=$MYSQL_PASSWORD mysql -ucsquiz csquiz' < content.sql
docker compose restart app
```

| 구분 | 내용 |
|---|---|
| 옮긴다 | 분야, 주제, 태그, 문서, 문제와 보기, 코스, 노선도에서 역이 열린 날 |
| 두고 간다 | 회원, 풀이·복습 기록, 토론, 문의, 공지, 알림, 검수 초안, 수정 이력 |

새 서버에 한 번만 넣는 파일이다. 이미 들어 있으면 번호가 겹쳐 멈추고, 그때까지 한 일도 모두 되돌린다.
옮길 표는 스크립트에 이름을 적은 것뿐이다. 콘텐츠 표를 새로 만들면 스크립트에도 적는다.

공개한 뒤에 로컬에서 만든 문서와 문제를 운영에 더하는 방법은 아직 정하지 않았다.

## 백업과 되돌리기

백업은 두 겹이다.

| 무엇 | 어디에 | 얼마나 남나 |
|---|---|---|
| `backup.sh`가 매일 뜨는 DB 백업 파일 | 서버의 `deploy/backups/` | 7일 |
| Lightsail 자동 스냅샷(서버 디스크 전체) | AWS가 서버 밖에 보관 | 7일 |

백업 파일만 있으면 서버가 통째로 고장 날 때 함께 사라진다. 스냅샷이 백업 파일까지 담아 서버 밖에 둔다.
스냅샷만 있으면 DB가 쓰던 도중의 디스크를 찍어 어긋날 수 있다. 그래서 MySQL이 직접 뜬 백업 파일을 함께 둔다.
그래서 탈퇴한 회원의 정보는 백업에 길어도 14일 남는다. 개인정보 처리방침에도 그렇게 적었다.

서버를 처음 띄운 뒤 두 가지를 켠다.

1. `crontab -e`로 아래 줄을 넣는다. 서버 시계는 UTC라 18시가 한국 새벽 3시다.
2. Lightsail 화면에서 그 서버의 자동 스냅샷을 켜고 시각을 한국 새벽 4시로 둔다. 요금은 켜기 전에 그 화면에서 확인한다.

```
0 18 * * * /home/ubuntu/study_project/deploy/backup.sh >> /home/ubuntu/study_project/deploy/backups/backup.log 2>&1
```

되돌릴 때는 백업 파일을 하나 골라 `./restore.sh backups/csquiz-20270101-030000.sql.gz`를 실행한다.
지금 상태를 먼저 한 벌 떠 두고, 앱을 멈춘 채 DB를 되돌린 뒤 다시 띄운다. 그 뒤로는 모두 다시 로그인해야 한다.
서버가 통째로 고장 났으면 스냅샷으로 새 서버를 만들고, 그 안의 백업 파일로 되돌린다.

백업이 실패하면 메일이 온다. `backup.sh`는 성공할 때마다 그 시각을 `deploy/status/last-backup`에 적는다.
Caddy가 그 숫자만 `https://도메인/backup-status`로 내보내고, 백업 파일은 내보내지 않는다.
감시 워크플로가 매일 한국 새벽 3시 30분에 읽어, 26시간보다 오래됐으면 실패해 메일이 간다.
백업이 실패해도, cron이 돌지 않아도, 서버가 꺼져도 같은 메일이 온다. 왜 실패했는지는 `backups/backup.log`에 있다.

## 감시와 로그

GitHub Actions(`site-monitor.yml`)가 10분마다 `https://도메인/actuator/health/essential`을 부른다.
앱과 MySQL이 둘 다 살아 있어야 `UP`이 온다. 1분 안에 세 번 다 실패하면 워크플로가 실패하고, GitHub가 저장소 주인에게 메일을 보낸다.
따로 가입할 서비스가 없고, 공개 저장소라 요금도 없다.

서버를 띄운 뒤 두 가지를 한다. 그 전에는 꺼 둔다.

```bash
gh variable set SITE_URL --body https://도메인
gh workflow enable site-monitor.yml
```

| 알아 둘 것 | 내용 |
|---|---|
| 늦게 돌 수 있다 | GitHub가 바쁘면 예약 실행이 10분보다 늦는다. 멈춘 것을 알기까지 길면 20~30분 걸린다 |
| 저절로 꺼진다 | 저장소에 60일 동안 커밋이 없으면 GitHub가 예약 실행을 끈다. 그때 오는 메일을 보고 다시 켠다 |
| 메일 설정 | GitHub 설정의 Notifications → Actions에서 실패 알림 메일이 켜져 있어야 한다 |

컨테이너 로그는 컨테이너마다 10MB짜리 파일 세 개, 30MB까지만 남는다. 넘으면 오래된 파일부터 지운다.
MySQL의 binlog(변경 기록)는 껐다. 복제를 하지 않아 쓸 곳이 없는데, 켜 두면 30일치가 디스크에 쌓인다.

## 새 버전 배포와 되돌리기

main에 병합하면 CI가 이미지를 만들어 GHCR에 올린다. 이미지 이름 끝에는 그 커밋의 전체 SHA가 붙는다.
이미지는 공개라 서버에서 로그인 없이 받는다.

1. CI의 「build-and-push-image」가 끝났는지 본다. `gh run list --branch main --limit 1`
2. 배포할 커밋의 전체 SHA를 구한다. `git rev-parse origin/main`
3. 서버의 `deploy/`에서 `./deploy.sh <SHA>`를 실행한다.

`deploy.sh`는 먼저 이미지를 받고 DB를 백업한 뒤 앱 컨테이너만 바꾼다. 바꾸는 동안 15~20초쯤 사이트가 열리지 않는다.
새 앱이 3분 안에 뜨지 않으면 바로 전 이미지로 돌아가고 실패로 끝난다. 쓴 SHA와 결과는 `deploys.log`에 남는다.

배포한 뒤에 문제를 찾았으면 `deploys.log`에서 전 SHA를 찾아 `./deploy.sh <전 SHA>`로 되돌린다.
새 버전이 표를 바꿨다면 전 앱이 뜨지 않을 수 있다. 그때는 배포 전에 뜬 백업으로 DB부터 되돌린다.
`deploy.sh`가 백업 파일 이름을 알려 준다. 배포한 뒤 생긴 가입과 풀이 기록은 사라진다.

```bash
./restore.sh backups/csquiz-20270101-120000.sql.gz
./deploy.sh <전 SHA>
```

`deploy/`의 파일(구성, 스크립트, Caddyfile)이 바뀐 커밋이면 먼저 `git pull`을 하고 `docker compose up -d --wait`로 전체를 다시 띄운다.

## 확인

`deploy/`나 `Dockerfile`을 고친 PR에서는 `deploy-check.yml`이 네 컨테이너를 실제로 띄운다.
HTTPS 접속, 소셜 로그인 주소, 로그인 한도, 닫힌 앱 포트를 확인한다.
개발 PC에는 Docker가 없어서 이 확인은 CI에서만 한다.
