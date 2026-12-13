# 34. 소셜 로그인: 구글과 카카오

> 2026-12-12 설계, 같은 날 구글(SR #154)과 카카오(SR #156)를 구현했다. 진짜 키로는 아직 확인하지 않았다.

구글과 카카오는 본인 확인만 맡는다. 확인이 끝나면 지금 쓰는 access·refresh 토큰([06](06-security-jwt.md))을 똑같이 내준다.
그래서 로그인한 뒤의 권한 검사와 토큰 재발급은 바꾸지 않는다.

## 결정

| 정한 것 | 이유 | 버린 안 |
|---|---|---|
| 소셜 계정은 `social_account` 표에 따로 둔다 | 한 회원이 구글과 카카오를 함께 연결한다 | `user`에 칸 추가: 로그인 방법이 늘 때마다 칸이 는다 |
| 회원은 제공자가 주는 고유 번호로 찾는다 | 이메일은 바뀌고, 카카오는 주지 않을 때가 있다 | 이메일로 찾기 |
| 이메일이 같아도 자동으로 잇지 않는다. 로그인한 사람이 마이페이지에서 연결한다 | 남의 이메일로 만든 소셜 계정이 그 회원의 계정에 들어올 수 있다 | 자동 연결 |
| 고유 번호 말고는 받지 않는다(구글 scope는 `openid` 하나) | 이메일·이름·사진을 쓸 곳이 없다. 받으면 지켜야 할 개인정보만 는다 | 프로필까지 받기 |
| `spring-boot-starter-oauth2-client`를 쓴다 | 위조 방지 값(state) 확인과 구글 서명 검증을 검증된 코드에 맡긴다 | 직접 구현 |
| 구글을 오가는 동안의 상태는 서버 세션에 둔다 | 길어야 10분이고 서버가 한 대다. 로그인 상태는 지금처럼 토큰만 본다 | 서명한 쿠키, Redis |

세션은 앱을 다시 띄우면 사라진다. 그때 구글 화면에 가 있던 사람은 버튼을 다시 누르면 된다.
서버를 두 대 이상으로 늘리면 세션을 Redis로 옮긴다.

## 데이터

V65에서 바꾼다.

```sql
CREATE TABLE social_account (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    user_id          BIGINT       NOT NULL,
    provider         VARCHAR(20)  NOT NULL,
    provider_user_id VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at       DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_social_provider_user UNIQUE (provider, provider_user_id),
    CONSTRAINT uk_social_user_provider UNIQUE (user_id, provider),
    CONSTRAINT fk_social_user FOREIGN KEY (user_id) REFERENCES `user` (id) ON DELETE CASCADE
);
ALTER TABLE `user` MODIFY COLUMN username VARCHAR(30) NULL;
ALTER TABLE `user` MODIFY COLUMN password_hash VARCHAR(255) NULL;
```

- `provider_user_id`는 대소문자를 구분해 비교한다. DB 기본 설정은 구분하지 않아서 그대로 두면 다른 사람을 같은 사람으로 볼 수 있다.
- 소셜로 가입한 회원은 아이디·비밀번호·복구 코드가 모두 비어 있다.
- 탈퇴하면 `social_account` 행도 함께 지워진다.

## 흐름

구글로 보내기 전에 무엇을 하려는지(로그인, 연결, 본인 확인)를 정한다. 돌아오면 그에 맞게 처리한다.

| 하려는 일 | 돌아왔을 때 |
|---|---|
| 로그인, 연결된 회원이 있음 | refresh 쿠키를 주고 로그인 화면으로 보낸다. 화면이 재발급을 불러 access 토큰을 받고 원래 보던 화면으로 간다 |
| 로그인, 처음 온 사람 | 고유 번호를 세션에 두고 닉네임 화면으로 보낸다. 닉네임을 정하면 회원과 소셜 계정을 함께 만든다 |
| 연결 | 그 회원에 소셜 계정을 더한다. 다른 회원에 이미 연결된 계정이면 거절한다 |
| 본인 확인(탈퇴) | 그 회원에 연결된 계정이 맞으면 5분 동안 탈퇴를 허락한다 |
| 비밀번호가 없는 회원의 연결 | 이미 연결한 제공자로 먼저 확인하고, 돌아오는 길에 새 제공자로 이어서 간다 |
| 취소하거나 실패 | 출발한 화면으로 돌려보내고 이유를 보여 준다 |

- access 토큰은 주소에 싣지 않는다. 주소는 브라우저 기록과 서버 로그에 남는다.
- 연결과 본인 확인은 먼저 토큰이 있는 API를 불러 세션에 회원 번호를 적고 출발한다. 주소만으로 시작되면 남이 보낸 링크를 눌렀다가 엉뚱한 계정끼리 이어진다.
- 연결은 지금 비밀번호를 먼저 묻는다. 잠깐 비운 자리에서 남이 자기 구글 계정을 붙이면, 비밀번호를 바꿔도 계속 들어온다.
- 하려는 일은 구글로 보내는 요청 하나에 묶는다. 연결하다 만 기록이 다음 로그인에 섞이지 않는다.

## API

| 메서드 | 경로 | 하는 일 |
|---|---|---|
| GET | `/api/auth/social` | `providers`는 지금 쓸 수 있는 제공자(화면은 여기 있는 버튼만 그린다), `pending`은 닉네임만 남은 제공자 |
| GET | `/oauth2/authorization/{provider}` | 구글(`google`)이나 카카오(`kakao`)로 보낸다 |
| GET | `/login/oauth2/code/{provider}` | 제공자가 돌려보내는 주소 |
| POST | `/api/auth/social/signup` | 바디 `{nickname, agreed}`를 받아 가입을 끝낸다. 요청 제한은 `auth`([09](09-rate-limiting.md)) |
| GET | `/api/me/social` | 내 로그인 방법: 아이디, 비밀번호가 있는지, 연결한 제공자, 본인 확인을 마쳤는지 |
| POST | `/api/me/social/{provider}/link` | 연결을 시작한다. 바디 `{currentPassword}`, 응답 `{url}`로 화면이 이동한다 |
| POST | `/api/me/social/{provider}/confirm` | 탈퇴하기 전 본인 확인을 시작한다. 응답 `{url}` |
| DELETE | `/api/me/social/{provider}` | 연결을 끊는다. 남는 로그인 방법이 없으면 거절한다. 카카오면 카카오 쪽 연결도 해제한다 |
| DELETE | `/api/me` | 지금 API. 비밀번호가 없는 회원은 비밀번호 대신 5분 안의 본인 확인을 본다 |

## 화면

시안: <https://claude.ai/artifact/4Ycf4hxiwBFhd9tRq4BfUg>

- 로그인·회원가입: 소셜 버튼을 더한다. 로그인은 「로그인」 버튼 아래에, 회원가입은 긴 입력칸에 묻히지 않게 위에 둔다. 카카오 버튼은 글자를 「카카오 로그인」으로만 쓴다. 카카오 디자인 가이드가 정한 글자라 시안의 「카카오로 계속하기」와 다르다.
- 닉네임 정하기: 새 화면이다. 이미 계정이 있는 사람에게 연결하는 길을 알려 준다. 모르고 시작하면 계정이 둘이 된다.
- 마이페이지 계정: 제공자마다 줄을 하나 둔다. 비밀번호가 없는 회원에게는 비밀번호와 복구 코드 줄을 감춘다.
- 관리 콘솔 사용자: 아이디 자리에 「소셜 가입」이라고 적는다.

## 설정

| 값 | 로컬 | 운영 |
|---|---|---|
| 구글 클라이언트 ID·비밀 | `<GRADLE_USER_HOME>\gradle.properties`의 `googleClientId`·`googleClientSecret` | 환경변수 `GOOGLE_CLIENT_ID`·`GOOGLE_CLIENT_SECRET` |
| 카카오 REST API 키·클라이언트 시크릿 | 같은 파일의 `kakaoClientId`·`kakaoClientSecret` | `KAKAO_CLIENT_ID`·`KAKAO_CLIENT_SECRET` |
| 카카오 어드민 키 | 같은 파일의 `kakaoAdminKey` | `KAKAO_ADMIN_KEY` |
| 돌아오는 주소 | `http://localhost:8080/login/oauth2/code/google`, 확인용 8081. 카카오는 끝이 `kakao` | `https://<도메인>/login/oauth2/code/google` |

카카오 콘솔에서는 「카카오 로그인」과 「OpenID Connect」를 둘 다 켠다. OpenID Connect가 꺼져 있으면 고유 번호가 담긴 ID 토큰이 오지 않아 로그인이 실패한다.

키가 없는 제공자는 운영에서 버튼이 안 보이고 앱은 그대로 뜬다. 테스트와 CI도 키 없이 돈다.

### 로컬에서 해 보기

`bootRun`으로 띄우면 키가 없는 제공자는 연습용 확인 화면(`PracticeProvider`)으로 간다. 연습 계정 둘과 취소가 있어 가입부터 탈퇴까지 해 본다.
IntelliJ 실행 버튼은 Gradle을 거치지 않는다. 공유 실행 구성 「StudyProjectApplication (local)」에는 `SPRING_PROFILES_ACTIVE=dev`가 들어 있다.
직접 만든 실행 구성에는 이 값을 넣어야 버튼이 보인다. 진짜 키도 `gradle.properties`에서 오지 않으므로 실행 구성의 환경변수에 `KAKAO_CLIENT_ID` 같은 이름으로 넣는다.
키를 넣은 제공자는 진짜로 간다. 연습용 화면은 `dev` 프로필에서만 뜨므로 운영에는 없다.
연습 계정은 진짜 계정과 번호가 달라서, 키를 넣은 뒤에는 그 회원으로 다시 들어갈 수 없다.

## 카카오 연결 해제

카카오는 서비스가 [탈퇴 과정에 연결 해제를 반드시 넣으라고](https://developers.kakao.com/docs/ko/kakaologin/prerequisite) 정했다. 그래서 탈퇴·강제 탈퇴·연결 끊기가 DB에 확정된 뒤 `KakaoUnlinker`가 카카오에 알린다.
사용자 토큰을 저장하지 않으므로 어드민 키와 회원번호로 부른다. 카카오가 실패해도 탈퇴는 그대로 끝나고 로그에 회원번호가 남는다. 그때는 손으로 해제한다.

운영에는 도메인과 HTTPS가 있어야 한다. 구글은 localhost 말고는 `http`와 IP 주소를 받지 않는다.

## 남는 한계

- Redis가 죽으면 소셜 로그인은 안 된다. access 토큰을 refresh 쿠키로 받아 오기 때문이다. 아이디 로그인은 그대로 된다.
- 탈퇴하기 전 본인 확인은 비밀번호보다 약하다. 브라우저에 구글이 로그인돼 있으면 계정을 고르기만 해도 통과한다.
- 구글 계정 하나만 연결한 회원이 그 계정을 잃으면 되찾을 길이 없다. 마이페이지가 다른 제공자도 연결하라고 권한다.
- 탈퇴해도 구글 계정의 「연결된 앱」 목록에는 csquiz가 남는다. 구글은 사용자 토큰이 있어야 끊을 수 있는데 토큰을 저장하지 않는다.
- 카카오 연결 해제가 실패하면 다시 시도하지 않는다.
- 이용자가 카카오 쪽에서 연결을 끊은 일은 csquiz가 모른다. 다시 로그인하면 같은 회원으로 들어온다.

## 코드와 시험

- 구글·카카오에 다녀오는 길은 `auth/social/SocialLoginFlow`, 회원과 소셜 계정을 잇는 일은 `user/service/SocialAccountService`가 맡는다.
- 시험은 연습용 서버(`PracticeProvider`)에 실제로 다녀온다. state·nonce·서명 확인까지 함께 돈다.
- 남은 것: 진짜 구글·카카오 키로 확인.
