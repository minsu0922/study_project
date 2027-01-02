/* =====================================================================
 * csquiz 공용 스크립트 — API 호출 / 토큰 보관
 * ---------------------------------------------------------------------
 * 모든 페이지가 이 파일을 <먼저> 불러온다. 역할 세 가지:
 *   1) api()      : 백엔드 호출을 한 곳으로 통일 (토큰 부착 + 공통 봉투 해석)
 *   2) 토큰 보관   : access 토큰만 localStorage에 저장 (아래 "토큰을 어디에 두나" 참고)
 *   3) 라벨/포맷   : 분야·난이도·유형 이름표와 날짜 표기
 *
 * 화면을 그리는 일은 <b>여기 없다</b> — js/shell.js가 맡는다(2026-09-06에 분리).
 * 이 파일은 화면이 있는지도 모르는 채로 동작해야 한다. 그래야 관리 콘솔처럼
 * 셸이 다른 곳에서도 그대로 쓰이고, 인증을 고치러 들어와 메뉴 배열을 지나치는
 * 일이 없다. 자세한 이유는 shell.js 상단 주석에 있다.
 *
 * [토큰을 어디에 두나]
 * - refresh 토큰(14일): HttpOnly 쿠키. 이 파일은 값을 읽지도 저장하지도 않는다.
 *   스크립트가 주입돼도 14일짜리 토큰은 빼 갈 수 없다.
 * - access 토큰(1시간): localStorage. Authorization 헤더에 실어야 해서 JS가 읽어야 한다.
 *   메모리에만 두지 않는 이유: 화면이 여러 HTML이라 이동할 때마다 재발급을 불러야 하고,
 *   재발급은 분당 5회로 묶여 있어 몇 번 이동하면 로그아웃된다.
 * ===================================================================== */

const TOKEN_KEY = "csquiz_token";
// 쿠키로 옮기기 전에 refresh 토큰을 두던 자리. 남아 있으면 한 번 서버에 보내고 지운다.
const LEGACY_REFRESH_KEY = "csquiz_refresh";
// 내비게이션에 "누구로 로그인했는지" 표시용. V12에서 이메일 → 아이디로 바뀌었다.
// 키 이름까지 바꾼 이유: 옛 키에 이메일이 남아 있으면 로그인하지 않은 화면에
// 옛 주소가 그대로 떠 있게 된다(값의 뜻이 달라졌으니 그릇도 새로 쓴다).
const USERNAME_KEY = "csquiz_username";

/* ── 토큰 보관 ── */
function getToken() { return localStorage.getItem(TOKEN_KEY); }
/** @param username 소셜로 가입한 회원은 아이디가 없다(null) */
function setLogin(accessToken, username) {
  localStorage.setItem(TOKEN_KEY, accessToken);
  localStorage.removeItem(LEGACY_REFRESH_KEY);
  localStorage.setItem(USERNAME_KEY, username || "");
  // 앞 사람의 닉네임이 헤더에 남지 않게 지운다. 로그아웃 없이 다른 계정으로 로그인할 수 있다.
  localStorage.removeItem("csquiz_nickname");
}
function clearLogin() {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(LEGACY_REFRESH_KEY);
  localStorage.removeItem(USERNAME_KEY);
  localStorage.removeItem("csquiz_nickname"); // 헤더가 적어 둔 닉네임(shell.js NICKNAME_KEY)
  localStorage.removeItem("csquiz_email"); // V12 이전 키의 잔재 청소
}
function isLoggedIn() { return !!getToken(); }

/** 재발급·로그아웃 요청 바디. 옛 자리에 토큰이 남은 브라우저만 값을 싣는다. */
function legacyRefreshBody() {
  const legacy = localStorage.getItem(LEGACY_REFRESH_KEY);
  return legacy ? { refreshToken: legacy } : {};
}

/**
 * JWT payload에서 role(USER/ADMIN)을 읽는다 — 관리자 메뉴 표시 여부 판단용.
 *
 * <p>원리: JWT의 가운데 조각(payload)은 암호화가 아니라 base64url <b>인코딩</b>이라
 * 브라우저에서 그냥 풀어 읽을 수 있다(문서 session-vs-jwt 참고).
 * <b>이 값은 UI 편의용일 뿐 보안 장치가 아니다</b> — 값을 조작해 관리자 메뉴를 띄워도
 * 서버(SecurityConfig의 hasRole)가 서명된 토큰의 role로 다시 검사하므로 API는 뚫리지 않는다.
 * "화면은 속일 수 있어도 서버는 못 속인다"가 권한 설계의 기본 전제다.
 */
function getRole() { return tokenPayload().role || null; }
/** 토큰이 없거나 형식이 깨졌으면 빈 객체(비로그인 취급) */
function tokenPayload() {
  try {
    // base64url → base64 변환(-→+, _→/) 후 디코딩
    return JSON.parse(atob(getToken().split(".")[1].replace(/-/g, "+").replace(/_/g, "/")));
  } catch (e) {
    return {};
  }
}
function isAdmin() { return getRole() === "ADMIN"; }

/**
 * 백엔드 API 호출 공통 함수.
 * - 토큰이 있으면 Authorization: Bearer 헤더를 자동으로 붙인다.
 * - 응답 봉투 { success, data, error }를 해석해서, 성공이면 data만 돌려주고
 *   실패면 Error를 던진다(err.code / err.message / err.fieldErrors 사용 가능).
 *   → 각 페이지는 try/catch 한 번으로 성공·실패를 처리하면 된다.
 * - 401(토큰 만료 등)이면 저장된 토큰을 지운다. 1시간짜리 access 토큰이
 *   만료된 채 남아 있으면 "로그인했는데 계속 실패"하는 혼란이 생기기 때문.
 *   그때 던지는 오류에는 err.needLogin이 서고 문구가 로그인 안내로 바뀐다.
 * - 서버에 닿지 못하면 err.code가 "NETWORK", err.status가 0이다.
 */
async function api(path, options = {}) {
  const headers = Object.assign({}, options.headers);
  // FormData(파일 올리기)는 비워 둔다 — boundary가 든 Content-Type을 브라우저가 직접 정해야 한다.
  if (options.body && !(options.body instanceof FormData)) headers["Content-Type"] = "application/json";
  // 공개 API(노선도·코스)는 만료된 토큰에도 401 대신 진도 0을 준다. 그래서 보내기 전에 새로 받는다.
  // 재발급이 실패해도 그대로 보낸다. 로그아웃은 아래 401 처리가 맡는다.
  if (!path.startsWith("/api/auth/") && tokenPayload().exp * 1000 <= Date.now()) await tryRefresh();
  const token = getToken();
  if (token) headers["Authorization"] = "Bearer " + token;

  let res;
  try {
    res = await fetch(path, Object.assign({}, options, { headers }));
  } catch (e) {
    // 응답이 아예 없다(연결 끊김·서버 꺼짐). fetch가 던지는 것은 "Failed to fetch" 같은
    // 브라우저 문구라, 그대로 두면 e.message를 띄우는 화면에 영어가 뜬다.
    const err = new Error("서버에 연결하지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.");
    err.code = "NETWORK";
    err.status = 0;
    err.fieldErrors = [];
    throw err;
  }

  let body = null;
  try { body = await res.json(); } catch (e) { /* 본문 없는 응답(이론상 없음) */ }

  // 로드맵 2: access 만료(401) → refresh 토큰으로 조용히 재발급 후 원래 요청을 1번 재시도.
  // 사용자는 1시간마다 로그아웃당하는 대신 아무것도 못 느낀다. _retried 플래그로
  // 무한 재시도를 막고, 인증 API 자신(로그인/재발급)의 401은 재시도 대상이 아니다.
  //
  // AUTH_003(토큰 없음·만료·위조)일 때만이다. 같은 401이라도 AUTH_002는 "현재 비밀번호가
  // 틀렸다"(/api/me/password 등)는 뜻이라 토큰과 무관하다 — 그걸로 재발급을 돌리면 멀쩡한
  // refresh 토큰을 한 번 태우고, 재발급이 안 되는 상황(Redis 장애)에서는 로그아웃까지 시킨다.
  const tokenRejected = res.status === 401 && !path.startsWith("/api/auth/")
    && (!body || !body.error || body.error.code === "AUTH_003");
  let needLogin = false;
  if (tokenRejected && !options._retried) {
    if (await tryRefresh()) {
      return api(path, Object.assign({}, options, { _retried: true }));
    }
    clearLogin(); // 재발급도 실패 = 진짜 세션 종료 → 재로그인 필요
    needLogin = true;
    if (token) onSessionExpired(options.method);
  }
  if (!res.ok || !body || body.success === false) {
    const errInfo = (body && body.error) || { code: "HTTP_" + res.status, message: "요청에 실패했어요." };
    // 서버 문구("인증 정보가 유효하지 않습니다")는 무엇을 하라는 말이 없다. 여기서 바꿔 두면
    // 오류를 e.message로 띄우는 화면 전부가 고치지 않아도 같은 안내를 한다.
    // 토큰을 들고 있었으면 만료, 처음부터 없었으면 로그인한 적이 없는 것이다.
    const message = !needLogin ? errInfo.message
      : token ? "로그인이 만료됐어요. 다시 로그인해 주세요." : "로그인이 필요해요.";
    const err = new Error(message);
    err.code = errInfo.code;
    err.status = res.status;
    err.fieldErrors = errInfo.fieldErrors || [];
    err.needLogin = needLogin;              // showErrorAlert가 로그인 링크를 붙인다
    err.sessionExpired = needLogin && !!token;
    throw err;
  }
  return body.data;
}

/** 만료로 로그아웃시켰다는 표시. 새로 고친 화면의 셸이 읽고 지운다(shell.js sessionExpiredNote). */
const SESSION_EXPIRED_KEY = "csquiz_session_expired";
let sessionExpiredHandled = false;

/**
 * 세션이 끝났을 때(토큰을 들고 있었는데 재발급도 실패) 화면을 로그아웃 상태로 되돌린다.
 *
 * 토큰만 지우면 이미 그려진 헤더(닉네임·관리 콘솔)와 본문은 로그인한 모습 그대로 남는다.
 * 첫 화면은 "진행 상황을 불러오지 못했어요"만 띄운 채 로그인한 척을 했다.
 * - 읽기(GET)에서 알았으면 화면을 새로 고친다. 화면마다 로그아웃 모양을 따로 그릴 필요가 없다.
 * - 쓰기(POST 등)에서 알았으면 새로 고치지 않는다. 쓰던 글이 날아간다. 셸만 다시 그리고,
 *   무엇이 안 됐는지는 그 화면의 오류 알림(로그인 링크가 붙는다)이 말한다.
 * 동시에 나간 요청 여럿이 함께 401을 받으므로 한 번만 처리한다.
 */
function onSessionExpired(method) {
  if (sessionExpiredHandled) return;
  sessionExpiredHandled = true;
  if (!method || method.toUpperCase() === "GET") {
    try { sessionStorage.setItem(SESSION_EXPIRED_KEY, "1"); } catch (e) { /* 안내 한 줄만 빠진다 */ }
    location.reload();
    return;
  }
  window.dispatchEvent(new Event("csquiz:session-expired"));
}

/**
 * 진행 중인 재발급 Promise(single-flight 공유용). null이면 재발급 중이 아님.
 *
 * [왜 필요한가 — 동시 401 경쟁 상태]
 * access 토큰이 만료된 채 페이지를 열면 요청이 동시에 여러 개 나간다
 * (셸의 복습 배지 + 페이지 본론 API). 둘 다 401을 받고 각자 재발급을
 * 시도하는데, 서버는 보안상 refresh 토큰 "회전"(한 번 쓴 토큰은 즉시 폐기,
 * 재사용은 AUTH_005로 거부 — 탈취 감지 장치)을 하므로 두 번째 재발급은
 * 반드시 실패한다. 그 실패가 api()의 clearLogin()으로 이어져 첫 번째가
 * 방금 받아둔 멀쩡한 새 토큰까지 지워 버린다 → 영문 모를 로그아웃.
 *
 * [해결 — single-flight]
 * 재발급을 "1개만 띄우고 나머지는 그 결과를 같이 기다리게" 한다.
 * 먼저 도착한 호출이 Promise를 만들어 이 변수에 걸어두면, 그 사이에 온
 * 호출들은 새 fetch를 만들지 않고 같은 Promise를 돌려받는다.
 * (JS는 단일 스레드라 "확인 후 대입" 사이에 다른 코드가 끼어들 수 없어
 * 이 패턴만으로 안전하다 — 서버였다면 락이 필요했을 일.)
 * 서버의 회전 정책은 의도된 보안 설계이므로 건드리지 않고 클라이언트만 고친다.
 */
let refreshPromise = null;

/**
 * refresh 토큰으로 access 재발급 시도(single-flight 입구). 성공 시 true.
 * 실제 네트워크 호출은 doRefresh()에 있고, 여기서는 "이미 진행 중이면
 * 그 Promise를 재사용"하는 교통정리만 한다.
 */
function tryRefresh() {
  if (refreshPromise) return refreshPromise; // 이미 누가 재발급 중 → 결과만 같이 기다린다
  // finally로 반드시 비워야 다음 만료 때(1시간 뒤) 새 재발급을 띄울 수 있다.
  // 실패 결과를 계속 물고 있으면 재로그인 후에도 영영 재발급이 안 되는 버그가 된다.
  refreshPromise = doRefresh().finally(() => { refreshPromise = null; });
  return refreshPromise;
}

/** 재발급 실제 수행. 성공 시 새 access 토큰 저장 후 true. tryRefresh()를 통해서만 호출할 것. */
async function doRefresh() {
  // 로그인한 적 없는 방문자는 부르지 않는다 — 쿠키가 없어 반드시 실패하고,
  // 그 실패가 로그인과 같은 요청 제한(분당 5회)을 깎는다.
  if (!isLoggedIn()) return false;
  try {
    const res = await fetch("/api/auth/refresh", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(legacyRefreshBody()),
    });
    const body = await res.json();
    if (!res.ok || !body.success) return false; // 만료·이미 사용(AUTH_005) → 재로그인 필요
    localStorage.setItem(TOKEN_KEY, body.data.accessToken);
    localStorage.removeItem(LEGACY_REFRESH_KEY); // 새 refresh 토큰은 쿠키로 왔다
    return true;
  } catch (e) {
    return false; // 네트워크 오류 등 — 호출부가 로그인 만료로 처리
  }
}

/* ── enum 표시용 상수 (백엔드 global/common enum과 1:1) ──
 *
 * [분야(DOMAINS)만 서버에서 다시 채운다 — 8번 작업]
 * 예전에는 이 배열이 자바 enum과 완전히 따로 있어서, 분야 이름 하나를 고치려면
 * api.js와 Domain.java 두 곳을 같이 고쳐야 했다. enum은 6번 작업에서 사라졌고,
 * 지금은 GET /api/domains가 domain_setting 표(관리자가 9번 작업 화면에서 추가·삭제·
 * 수정하는 등록부 그 자체, docs/21)를 그대로 내려 준다.
 *
 * 그런데도 아래 11개 쌍을 <지우지 않고> 그대로 남겨 뒀다. 이유는 하나다 —
 * 이 배열을 쓰는 자리가 이 파일 하나가 아니라 admin/documents.html·admin/generate.html·
 * admin/problems.html·documents.html·quiz.html·wrong-answers.html 등 정적 페이지
 * 여러 곳에 fillSelect(el, DOMAINS, ...) 꼴로 흩어져 있다. 그 호출을 전부 비동기로
 * 바꾸면(await fillSelect 같은 식) 페이지마다 스크립트 흐름을 다시 짜야 하고, 한 곳만
 * 빠뜨리면 그 화면은 domainLabel이 원본 상수명(BACKEND_FRAMEWORK 같은)을 그대로
 * 돌려줘 학습자에게 날것 그대로 보인다. 그래서 DOMAINS는 <언제나 즉시 쓸 수 있는
 * 동기 배열>로 남기고, 실제 값은 아래 fetchDomains()가 배열의 <내용만> 서버 응답으로
 * 갈아 끼운다(재대입이 아니라 splice — 재대입하면 이 상수를 미리 들고 있던 다른 클로저는
 * 옛 배열을 계속 보게 된다). 요청이 실패하거나 늦어도 이 폴백 11개가 그대로 남아 있어
 * 화면은 항상 오늘과 똑같이 동작한다 — 이 배열은 "나중에 지울 중복"이 아니라
 * <요청이 실패했을 때 화면을 지켜 주는 안전망>이다. */
const DOMAINS = [
  ["NETWORK", "네트워크"], ["OS", "운영체제"], ["DATABASE", "데이터베이스"],
  ["DS_ALGORITHM", "자료구조·알고리즘"], ["SYSTEM_DESIGN", "시스템설계"],
  ["SOFTWARE_ENGINEERING", "소프트웨어공학"], ["SECURITY", "보안"],
  ["LANGUAGE_RUNTIME", "언어·런타임"], ["BACKEND_FRAMEWORK", "스프링"], ["CLOUD_INFRA", "클라우드·인프라"],
  ["INTEGRATED", "통합시나리오"],
];

/**
 * DOMAINS를 GET /api/domains 응답으로 <제자리에서> 바꿔 채운다.
 *
 * splice(0, 길이, ...새값)를 쓰는 이유는 위 DOMAINS 주석과 같다 — `DOMAINS = [...]`처럼
 * 재대입하면 이 시점 이전에 `const arr = DOMAINS`로 참조를 들고 있던 코드는 새 값을
 * 못 본다. 배열 하나를 모두가 공유하는 그릇으로 계속 써야, 부르는 순서를 안 가려도 된다.
 *
 * 실패를 조용히 삼킨다 — 이 함수가 던지면 각 페이지가 전부 try/catch를 달아야 하는데,
 * 그렇게까지 해서 지킬 값이 아니다(실패하면 폴백 11개가 이미 화면과 정확히 같다).
 */
async function fetchDomains() {
  try {
    const res = await api("/api/domains");
    // 빈 응답이면 갈아 끼우지 않는다(최종 리뷰 Minor 1). 첫 배포 때처럼 설정 행이 아직 없는
    // 순간 — Tomcat이 요청을 받기 시작한 뒤 동기화 러너(@Order 4)가 행을 만들기 전 — 에는
    // 서버가 성공(200)으로 빈 배열을 준다. 그대로 splice하면 폴백 11개가 지워져 학습자 화면의
    // 분야 필터가 텅 빈다. 분야가 0개인 상태는 정상적으로 존재하지 않으므로(domain_setting 표가
    // 등록부이고, 빈 표는 기동 시 기본 분야로 한 번 채워진다. 마지막으로 켜진 분야는 끌 수도
    // 지울 수도 없다) 빈 배열은 "아직 모른다"로 읽고, 실패했을 때와 똑같이 폴백을 남긴다.
    if (!Array.isArray(res) || res.length === 0) return;
    DOMAINS.splice(0, DOMAINS.length, ...res.map(d => [d.code, d.displayName]));
  } catch (e) {
    // 네트워크 오류·서버 오류 모두 여기로 온다. DOMAINS는 폴백 값 그대로 남으므로
    // 화면은 오늘까지의 동작과 다르지 않다 — 그래서 로그조차 남기지 않는다.
  }
}

/**
 * "DOMAINS가 서버 값으로 채워졌다"를 기다릴 자리를 위한 약속(Promise).
 *
 * 대부분의 화면은 이것을 <기다리지 않는다> — 위 DOMAINS 주석대로 이미 옳은 폴백을
 * 들고 있어 기다릴 이유가 없고, 기다리면 그만큼 첫 화면이 늦게 뜬다. 다만 분야 필터가
 * <그 화면이 열리자마자 보여 줄 유일한 것>인 학습자 화면(documents.html·quiz.html·
 * wrong-answers.html)은 다르다 — 관리자가 이름을 고친 지 얼마 안 된 시점에 그 화면을
 * 열면, 기다리지 않을 경우 새로고침 없이는 옛 이름이 계속 보인다(아래 이유: fillSelect가
 * <option>을 그 순간의 배열 내용으로 한 번만 굽기 때문에, 나중에 splice로 배열을 고쳐도
 * 이미 그려진 <select>는 저절로 다시 그려지지 않는다). 관리자 화면(admin/**)은 그대로
 * 기다리지 않는다 — 같은 사람이 분야 설정 화면(9번 작업)에서 직접 최신 값을 보고 있으니
 * 여기서 한 박자 늦는 것이 학습자 화면만큼 아프지 않고, 관리 화면은 손댈 곳이 이미 많아
 * 필요 이상으로 흐름을 바꾸면 그만큼 회귀 위험만 커진다.
 */
const domainsReady = fetchDomains();

const DIFFICULTIES = [["BEGINNER", "초급"], ["INTERMEDIATE", "중급"], ["ADVANCED", "고급"]];
// 서술형은 서버가 채점하지 않고, 모범 답안을 보고 스스로 맞음·틀림을 고른다(player.js).
const TYPES = [
  ["MULTIPLE_CHOICE", "객관식"], ["OX", "OX"], ["SHORT_ANSWER", "단답형"],
  ["MATCHING", "짝짓기"], ["ORDERING", "순서 배열"], ["ESSAY", "서술형"],
];

/**
 * 글의 말머리 — 값은 서버의 PostCategory enum과 1:1이다(DOMAINS·TYPES와 같은 방식).
 * 고르는 칸(글쓰기·수정·커뮤니티의 걸러 보기)이 이 목록으로 채워진다.
 */
const POST_CATEGORIES = [
  ["QUESTION", "질문"],
  ["SUMMARY", "정리"],
  ["ERRATA", "오류 지적"],
];

/**
 * 말머리 표시 한 조각. 이름은 서버가 준 label을 쓴다 — 여기서 다시 지으면 이름을 바꿀 때 두 곳을 고친다.
 * 종류마다 색이 다르지만 색만으로 가르지 않는다. 글자가 곧 종류다.
 */
function postCategoryChip(category, label) {
  return `<span class="post-cat" data-cat="${escapeHtml(category)}">${escapeHtml(label)}</span>`;
}

function domainLabel(v) { const f = DOMAINS.find(d => d[0] === v); return f ? f[1] : v; }
function difficultyLabel(v) { const f = DIFFICULTIES.find(d => d[0] === v); return f ? f[1] : v; }
function typeLabel(v) { const f = TYPES.find(d => d[0] === v); return f ? f[1] : v; }
/** 제목 앞에 붙이는 문제 번호(#42). 문의·토론에서 번호로 부를 수 있게 사용자 화면 곳곳에 둔다. 숫자가 아니면 빈 문자열 */
function problemNoHtml(id) {
  const n = Number(id);
  return Number.isInteger(n) && n > 0 ? `<span class="pl-no" title="문제 번호">#${n}</span>` : "";
}

/**
 * 난이도 배지 HTML — 색과 글자를 <한 곳에서> 만든다(2026-08-29 개편 3단계).
 *
 * 난이도가 그려지는 자리는 지금 다섯 곳이다(퀴즈 풀이·오답노트·문제 목록·관리 검수·
 * 관리 문제 목록). 각자 클래스를 손으로 붙이면 난이도가 하나 늘거나 색이 바뀔 때
 * 다섯 곳을 같이 고쳐야 하고, 언젠가 한 곳만 남는다.
 *
 * 색은 DIFFICULTIES의 <순서>에서 나온다 — 그 배열이 이미 초·중·고 오름차순이라
 * 별도의 매핑 표를 두면 두 곳이 어긋날 자리가 생긴다.
 */
function difficultyBadge(v) {
  const i = DIFFICULTIES.findIndex(d => d[0] === v);
  const cls = i >= 0 ? `lv${i + 1}` : "gray";   // 모르는 값은 회색 — 색을 지어내지 않는다
  return `<span class="badge ${cls}">${escapeHtml(difficultyLabel(v))}</span>`;
}

/**
 * 이 편이 심화편인가 — 색을 가르는 <유일한> 판정(2026-09-04).
 *
 * 서버는 편을 표시용 한국어("입문편"/"심화편")로 내려준다(DocumentEdition.getDisplayName).
 * 그래서 화면은 그 낱말을 비교해 색을 고르는데, 그 비교가 두 곳에 생기면 언젠가 한쪽만
 * 남는다 — difficultyBadge를 한 곳으로 모은 것과 같은 이유다.
 *
 * 값이 없으면(짝이 없는 한 편짜리 문서) 서버가 edition을 비워 보낸다. 그때는 배지 자체를
 * 그리지 않으므로 여기서도 그냥 false다.
 */
function isAdvancedEdition(edition) {
  return edition === "심화편";
}

/**
 * 편 배지 HTML — 짝이 없으면 <빈 문자열>이라 마크업 자체가 생기지 않는다.
 *
 * 색은 남색의 농도로 가른다(--ed1, --ed2). 난이도 배지의 초록·빨강은 쓰지 않는다.
 */
function editionBadge(edition) {
  if (!edition) return "";
  return `<span class="badge ${editionClass(edition)}">${escapeHtml(edition)}</span>`;
}

/** 편 이름 → CSS 클래스. 개념편은 테두리, 입문편은 옅은 남색, 심화편은 진한 남색 */
function editionClass(edition) {
  return isAdvancedEdition(edition) ? "edition advanced" : edition === "개념편" ? "edition concept" : "edition";
}

/** 노선도 응답(MapResponse.DocLink)의 편 코드 → 이름. 키 순서가 읽는 순서다 */
const STATION_EDITION_NAMES = { CONCEPT: "개념편", BEGINNER: "입문편", ADVANCED: "심화편" };
const stationEditionName = doc => STATION_EDITION_NAMES[doc.edition] || "입문편";
/** 역의 편을 읽는 순서로 */
function stationDocs(t) {
  const order = Object.keys(STATION_EDITION_NAMES);
  return [...t.documents].sort((a, b) => order.indexOf(a.edition) - order.indexOf(b.edition));
}

/** 심화편 slug의 꼬리 — 서버의 DocumentEditions.ADVANCED_SUFFIX와 같아야 한다. */
const ADVANCED_SLUG_SUFFIX = "-advanced";
/** 개념편 slug의 꼬리 — 서버의 DocumentEditions.CONCEPT_SUFFIX와 같아야 한다. */
const CONCEPT_SLUG_SUFFIX = "-concept";

/**
 * slug만 손에 쥐었을 때 붙일 편 이름 — 심화편이면 "심화편", 아니면 <빈 문자열>(2026-09-05).
 *
 * 왜 editionBadge를 못 쓰나. 두 가지가 다르다.
 *
 * 1) 쓰는 자리가 <option>과 <code>다. <option> 안에서는 HTML이 마크업으로 그려지지 않고
 *    태그가 글자로 보인다. 그래서 배지가 아니라 <글>이어야 한다.
 * 2) 손에 있는 것이 edition이 아니라 slug다. 근거 문서를 보여 주는 자리들
 *    (검수 목록 필터·문제 목록 필터·배치 현황)은 서버에서 slug 문자열만 받는다.
 *    편을 서버가 계산해 주는 곳은 문서 API뿐인데, 그쪽은 짝의 존재까지 DB로 확인한다.
 *
 * <b>입문편은 일부러 비워 둔다.</b> 꼬리가 없다고 입문편인 것이 아니다 — 2026-09-03 이전
 * 문서 15편은 두 편으로 갈리기 전의 <한 편짜리>라 꼬리가 없다. 거기에 "입문편"이라 적으면
 * 읽는 사람이 없는 심화편을 찾아 나선다. 서버가 "짝이 있을 때만 편을 붙인다"고 정한 것과
 * 같은 판단이다(DocumentEditions 클래스 주석). 반대로 -advanced 꼬리는 심화편 생성기만
 * 만들므로, 그 꼬리가 붙었다면 심화편인 것은 <확실하다>. 아는 것만 말한다.
 */
function editionOfSlug(slug) {
  if (typeof slug !== "string") return "";
  if (slug.endsWith(ADVANCED_SLUG_SUFFIX)) return "심화편";
  // 개념편 꼬리도 개념편 생성기만 붙인다. 꼬리뿐인 slug는 개념편이 아니다(서버 isConcept와 같은 판단)
  return slug.length > CONCEPT_SLUG_SUFFIX.length && slug.endsWith(CONCEPT_SLUG_SUFFIX) ? "개념편" : "";
}

/**
 * 근거 문서 slug를 화면에 적을 때 쓰는 한 줄 — 심화편이면 뒤에 "(심화편)"을 붙인다.
 *
 * 두 편은 <제목이 완전히 같고> slug만 꼬리로 갈린다. 그래서 slug를 그대로 찍으면
 * 사람이 줄 끝의 -advanced를 눈으로 찾아내야 한다. 읽는 사람이 글자를 세게 하지 않는다.
 */
function slugWithEdition(slug) {
  const edition = editionOfSlug(slug);
  return edition ? `${escapeHtml(slug)} (${edition})` : escapeHtml(slug);
}

/**
 * 분야 <select>를 채운다 — <b>고른 값을 지킨 채 다시 채울 수 있다.</b>
 *
 * <p>분야만 이 함수를 따로 두는 이유: 난이도·유형과 달리 분야 목록은 <b>서버에서 온다</b>
 * (GET /api/domains → DOMAINS를 제자리에서 교체). 그래서 화면을 그리는 시점과 목록이
 * 도착하는 시점이 다르고, 쓰는 쪽은 보통 <b>두 번</b> 부른다 — 먼저 폴백으로 채우고,
 * {@code domainsReady} 뒤에 한 번 더.
 *
 * <p><b>왜 두 번 채우나.</b> 한 번만, 그것도 응답 뒤에만 채우면 그때까지 칸이 비어 있다.
 * 그 사이에 수정 폼이 열리면(문제 목록의 {@code ?edit=}, 주제 범위 수정) 분야 값을 넣을
 * 자리가 없어 <b>조용히 첫 항목으로 바뀐다</b>. 반대로 폴백으로만 채우면 관리자가 방금
 * 추가한 분야가 목록에 없다(2026-09-23에 실제로 겪었다 — 분야 TEST를 추가했는데
 * "새 범위 추가"의 분야 칸에 안 떴다). 둘 다 피하려면 즉시 + 도착 후, 두 번이다.
 *
 * <p>다시 채울 때 고른 값을 되돌려 놓는 것이 이 함수의 핵심이다. 그러지 않으면 목록이
 * 늦게 도착하는 순간 사용자가 고르던 분야가 초기화된다.
 */
function fillDomainSelect(selectEl, allLabel) {
  if (!selectEl) return;
  const keep = selectEl.value;
  fillSelect(selectEl, DOMAINS, allLabel);
  // 되돌릴 값이 목록에 없으면(그 분야가 삭제된 경우) 브라우저가 무시하고 첫 항목을 남긴다 —
  // 없는 분야를 고른 척하는 것보다 낫다.
  if (keep) selectEl.value = keep;
}

/* ── 목록의 검색 칸과 필터 줄 ──
 * 학습 화면과 관리 콘솔의 모든 목록이 같은 모양을 쓴다: 검색 칸(넓게) → 고르기 칸 → 필터 지우기.
 * 검색은 치기를 멈추고 300ms 뒤에 부른다. 글자마다 부르면 요청 한도(분당 60회)에 금방 닿고,
 * 늦게 온 앞 글자의 답이 뒤 글자의 답을 덮기도 한다. 그래서 "찾기" 단추가 따로 없다. */
const SEARCH_DELAY_MS = 300;

/**
 * 검색 칸을 잇는다. 주소의 ?q=로 채워 두어, 다른 화면이 검색어를 들고 넘어올 수 있다.
 * Enter는 기다리지 않고 바로 찾는다(휴대폰 키보드의 "검색" 단추가 Enter다).
 *
 * @param onSearch 검색어(앞뒤 공백을 뗀 값)를 받아 목록을 다시 부른다
 */
function wireSearchInput(id, onSearch) {
  const el = document.getElementById(id);
  el.value = new URLSearchParams(location.search).get("q") || "";
  let timer = null;
  el.addEventListener("input", () => {
    clearTimeout(timer);
    timer = setTimeout(() => onSearch(el.value.trim()), SEARCH_DELAY_MS);
  });
  el.addEventListener("keydown", e => {
    if (e.key !== "Enter") return;
    e.preventDefault();   // 폼 안에 있어도 화면을 새로 고치지 않는다
    clearTimeout(timer);
    onSearch(el.value.trim());
  });
  return el;
}

/**
 * 필터 줄 — 검색 칸, 고르기 칸들, "필터 지우기". 무엇이 바뀌든 onChange 하나만 부른다.
 * 화면은 거기서 첫 쪽부터 다시 불러 오면 된다.
 *
 * @param cfg.search  검색 칸 id. 없으면 생략
 * @param cfg.selects 고르기 칸 id 목록. 지우면 첫 선택지로 돌아간다(첫 선택지가 기본값이 되게 둔다)
 * @param cfg.reset   "필터 지우기" 단추 id
 * @param cfg.onReset 지우기 때 칸 밖의 조건(태그·칩 등)도 풀어야 하는 화면이 쓴다. onChange 전에 부른다
 */
/**
 * 필터 줄의 칸들을 요청 파라미터로. 빈 칸은 넣지 않는다(서버가 조건을 건너뛴다).
 *
 * @param map {파라미터 이름: 칸 id}
 */
function filterParams(map) {
  const params = new URLSearchParams();
  for (const [key, id] of Object.entries(map)) {
    const value = document.getElementById(id)?.value.trim();
    if (value) params.set(key, value);
  }
  return params;
}

function wireFilterBar({ search, selects = [], reset, onChange, onReset }) {
  if (search) wireSearchInput(search, () => onChange());
  selects.forEach(id => document.getElementById(id).addEventListener("change", () => onChange()));
  if (!reset) return;
  document.getElementById(reset).addEventListener("click", e => {
    e.preventDefault();
    if (search) document.getElementById(search).value = "";
    selects.forEach(id => {
      const sel = document.getElementById(id);
      sel.value = sel.options[0]?.value ?? "";
    });
    if (onReset) onReset();
    onChange();
  });
}

/**
 * 학습 화면의 "필터 지우기"를 조건이 걸렸을 때만 보인다. 지울 것이 없는데 늘 서 있으면 눈만 끈다.
 * 조건은 칩·기둥·주소 등 화면마다 다른 곳에서 바뀐다. 처리기가 끝난 뒤에 다시 묻는다.
 *
 * @param isActive 지금 지울 조건이 있는가
 */
function showResetWhenActive(resetId, isActive) {
  const field = document.getElementById(resetId).closest(".field-reset");
  const form = field.closest(".filters");
  form.tabIndex = -1;
  const update = () => {
    const hide = !isActive();
    if (field.hidden === hide) return;
    // 누른 단추가 사라지면 초점이 문서 처음으로 돌아간다. 검색 칸에 주면 폰에서 키보드가 올라온다
    const focused = hide && field.contains(document.activeElement);
    field.hidden = hide;
    if (focused) form.focus({ preventScroll: true });
  };
  ["click", "input", "change"].forEach(type => document.addEventListener(type, () => setTimeout(update)));
  window.addEventListener("popstate", () => setTimeout(update));
  update();
}

/**
 * 옆 기둥에 그릴 분야 — 항목이 없는 분야는 뺀다. 눌러도 빈 목록뿐이다.
 * 고른 분야는 비어 있어도 남긴다(주소로 들어왔거나 방금 비었을 때 걸린 필터가 안 보이면 안 된다).
 *
 * @param counts   분야 코드 → 수. 아직 못 받았으면 null이고, 그때는 모두 그린다
 * @param selected 지금 고른 분야 코드
 */
function sideDomains(counts, selected) {
  return counts ? DOMAINS.filter(([code]) => counts.get(code) > 0 || code === selected) : DOMAINS;
}

/**
 * 분야 코드 → 노선 색 번호. 옆 기둥의 분야마다 노선 색 점을 단다(문제·개념 문서·커뮤니티·복습이 같은 모양).
 * 노선도를 한 번만 받고, 못 받으면 빈 표라 점 없이 그린다.
 */
let lineColorsReq = null;
function lineColors() {
  if (!lineColorsReq) {
    lineColorsReq = api("/api/map").then(m => new Map(m.domains.map(d => [d.code, d.colorNo]))).catch(() => new Map());
  }
  return lineColorsReq;
}

/** 분야 색 점. 색을 모르면 빈 문자열 */
function swatchHtml(colors, code) {
  const n = colors && colors.get(code);
  return n ? `<i class="pl-swatch" aria-hidden="true" style="--c:var(--line-${n})"></i>` : "";
}

/**
 * 좁은 화면에서 필터 줄의 고르기 칸을 [필터] 단추 뒤로 접는다. 검색 칸은 늘 보인다.
 *
 * 폰에서 커뮤니티를 열면 탭·분야·검색·말머리·정렬·필터 지우기가 첫 화면을 다 먹고,
 * 첫 글이 600px 아래에서 시작했다. 정렬·말머리는 매번 바꾸는 값이 아니라 접어도 된다.
 * 고른 것이 있으면 단추에 개수를 적는다 — 접힌 채로 걸러진 목록을 보고 "글이 왜 적지?"가 되지 않게.
 * 고르기 칸이 없는 줄(검색 + 필터 지우기뿐)은 접을 것이 없어 그대로 둔다. 관리 콘솔은 건드리지 않는다.
 */
function collapseFilterBars() {
  if (location.pathname.startsWith("/admin")) return;
  document.querySelectorAll(".filters").forEach(form => {
    const extras = [...form.querySelectorAll(".field:not(.field-search):not(.field-reset)")];
    if (extras.length === 0) return;
    const wrap = document.createElement("div");
    wrap.className = "field field-toggle";
    wrap.innerHTML = `<label>&nbsp;</label>
      <button type="button" class="btn-outline filter-toggle" aria-expanded="false">필터</button>`;
    const search = form.querySelector(".field-search");
    if (search) search.after(wrap); else form.prepend(wrap);
    form.classList.add("has-toggle");
    const btn = wrap.querySelector("button");
    btn.addEventListener("click", () => {
      const open = form.classList.toggle("open");
      btn.setAttribute("aria-expanded", String(open));
    });

    // 탭에 따라 칸이 숨는 화면(커뮤니티)이 있어, 보이는 칸만 센다.
    // 값이 같으면 쓰지 않는다 — hidden을 같은 값으로 다시 써도 아래 감시자가 깨어나,
    // 감시자 → update → hidden 쓰기 → 감시자로 끝없이 돌아 화면이 멈췄다.
    const update = () => {
      const shown = extras.filter(f => !f.hidden);
      const none = shown.length === 0;
      if (wrap.hidden !== none) wrap.hidden = none;
      const picked = shown.filter(f => {
        const sel = f.querySelector("select");
        return sel && sel.options.length && sel.value !== sel.options[0].value;
      }).length;
      const label = picked ? `필터 · ${picked}` : "필터";
      if (btn.textContent !== label) btn.textContent = label;
    };
    form.addEventListener("change", update);
    // 필터 지우기·탭 전환은 값을 코드로 바꿔 change가 안 난다. 처리기가 끝난 뒤에 다시 센다
    document.addEventListener("click", () => setTimeout(update));
    const watch = new MutationObserver(update);
    extras.forEach(f => watch.observe(f, { attributes: true, attributeFilter: ["hidden"] }));
    update();
  });
}
document.addEventListener("DOMContentLoaded", collapseFilterBars);

/** <select>에 "전체" + 고정 목록 옵션을 채운다 (난이도·유형 등 서버가 안 주는 값) */
function fillSelect(selectEl, pairs, allLabel) {
  selectEl.innerHTML = "";
  if (allLabel) selectEl.append(new Option(allLabel, ""));
  pairs.forEach(([value, label]) => selectEl.append(new Option(label, value)));
}

/**
 * XSS 방지용 이스케이프 — 서버에서 온 텍스트(문서 제목, 문제 지문, 답 등)를
 * innerHTML에 넣기 전 반드시 이 함수를 거친다. (localStorage 토큰 방식의
 * 전제 조건: 파일 상단 주석 참고)
 */
/**
 * 로그인이 필요한 화면에 비로그인으로 들어왔을 때의 안내. 말없이 로그인 화면으로 보내지 않고
 * 왜 필요한지 먼저 말한다(docs/06 「비로그인 이용 기준」).
 *
 * @param why 이유 한 문장(HTML). 우리가 쓴 글자만 넣는다
 */
function loginNotice(why) {
  return `<div class="alert info">${why}
    <a href="/login.html">로그인하기</a> · <a href="/signup.html">가입하기</a></div>`;
}

/**
 * 오류 알림 한 장을 칸에 그린다. 글자는 모두 이스케이프한다 — 링크 같은 마크업을 넣어야 하는
 * 알림은 이 함수를 쓰지 않고 그 화면에서 직접 조립한다.
 *
 * @param el      알림이 들어갈 칸
 * @param error   문자열이거나 api()가 던진 오류. 오류면 서버가 준 칸별 사유(fieldErrors)를 목록으로 붙인다
 * @param prefix  (선택) "문서를 불러오지 못했습니다"처럼 무엇을 하다 실패했는지
 */
function showErrorAlert(el, error, prefix) {
  const isText = typeof error === "string";
  // 로그인이 필요한 실패는 prefix를 붙이지 않는다 — "불러오지 못했습니다: 로그인이 만료됐습니다"는
  // 원인이 아니라 결과를 앞세운 문장이다. 할 일(로그인)로 가는 링크를 대신 붙인다.
  if (!isText && error.needLogin) {
    el.innerHTML = `<div class="alert error">${escapeHtml(error.message)} <a href="/login.html">로그인하기</a></div>`;
    return;
  }
  const text = isText ? error : error.message;
  const details = (isText ? [] : error.fieldErrors || [])
    .map(f => `<li>${escapeHtml(f.reason)}</li>`).join("");
  el.innerHTML = `<div class="alert error">${escapeHtml(prefix ? `${prefix}: ${text}` : text)}${
    details ? `<ul style="margin:6px 0 0">${details}</ul>` : ""}</div>`;
}

/**
 * 빈 목록 한 장. 문구는 부르는 쪽이 정한다 — 왜 비었는지와 다음에 할 일이 화면마다 다르다.
 * 여기서 맞추는 것은 상자 모양 하나다(.empty-state: 점선 테두리라 오류·로딩과 구분된다).
 *
 * @param html 이미 이스케이프한 마크업. 링크를 넣는 화면이 있어 글자로 받지 않는다
 */
function showEmpty(el, html) {
  el.innerHTML = `<div class="empty-state">${html}</div>`;
}

/** 응답이 이보다 빨리 오면 "불러오는 중"을 아예 띄우지 않는다. 곧장 띄우면 글자가 번쩍였다 사라진다. */
const LOADING_DELAY_MS = 300;

/**
 * 목록을 부르기 직전에 건다. 칸이 <비어 있을 때만> 잠시 뒤 "불러오는 중…"을 넣는다.
 *
 * 칸에 이전 목록이 있으면 아무것도 하지 않는다 — 쪽을 넘길 때 목록을 지우고 글자를 띄우면
 * 화면 높이가 줄었다 늘며 덜컥거린다. 이전 목록을 둔 채 새 목록으로 바꾸는 쪽이 낫다.
 *
 * 끝나면 clearLoading을 부른다. 성공하면 목록이 덮어써서 저절로 사라지지만, 오류 알림을
 * <다른 칸>에 그리는 화면에서는 이 줄이 남아 영영 불러오는 것처럼 보인다. finally에 둔다.
 */
function showLoading(el) {
  clearLoading(el);
  if (el.childElementCount > 0) return;
  el._loadingTimer = setTimeout(() => {
    el._loadingTimer = null;
    if (el.childElementCount === 0) {
      el.innerHTML = `<div class="meta loading-line" role="status">불러오는 중…</div>`;
    }
  }, LOADING_DELAY_MS);
}

function clearLoading(el) {
  clearTimeout(el._loadingTimer);
  el._loadingTimer = null;
  el.querySelector(":scope > .loading-line")?.remove();
}

function escapeHtml(s) {
  return String(s ?? "")
    .replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;").replaceAll("'", "&#39;");
}

/** 공지 앞 꼬리표: 고정한 공지는 「고정」, 3일 안에 올린 공지는 「새 글」. 공지 목록과 커뮤니티 띠가 쓴다. */
function noticeBadges(n) {
  const fresh = Date.now() - new Date(n.createdAt).getTime() < 3 * 24 * 3600 * 1000;
  return (n.pinned ? `<span class="badge">고정</span> ` : "") + (fresh ? `<span class="badge orange">새 글</span> ` : "");
}

/**
 * 글자 그대로 보여 줄 본문에서 http(s) 주소만 링크로 바꾼다. 나머지는 escapeHtml과 같다.
 * 이스케이프한 뒤에 찾으므로 주소 안의 따옴표·꺾쇠는 이미 &quot;·&lt;라 속성을 깨지 못한다.
 * 주소는 그 이스케이프 조각(&lt; 등)이나 공백에서 끊고, 문장 끝 마침표·괄호는 주소에서 뺀다.
 */
function linkifyText(s) {
  return escapeHtml(s).replace(/https?:\/\/(?:(?!&(?:lt|gt|quot|#39);)\S)+/g, url => {
    const tail = url.match(/[.,!?)\]]+$/);
    const href = tail ? url.slice(0, -tail[0].length) : url;
    return `<a href="${href}" target="_blank" rel="noopener noreferrer nofollow">${href}</a>${tail ? tail[0] : ""}`;
  });
}

/**
 * 복구 코드 상자를 채운다 — 코드 한 줄 + [복사] 버튼. 가입·재설정·마이페이지 세 곳이 함께 쓴다.
 *
 * 옮겨 적다 한 글자만 틀려도 그 코드는 쓸모가 없고, 틀렸다는 것은 비밀번호를 잊은 날에야 안다.
 * clipboard API는 https·localhost에서만 살아서, 사설 IP로 연 폰에서는 textarea 방식으로 넘어간다.
 * (관리 화면의 copyToClipboard와 이름을 다르게 둔 것은 두 파일을 함께 싣는 화면이 있어서다.)
 */
function showRecoveryCode(box, code) {
  box.innerHTML = `<span class="recovery-code-text"></span>
    <button type="button" class="btn-outline btn-sm recovery-copy">복사</button>`;
  box.querySelector(".recovery-code-text").textContent = code;
  const btn = box.querySelector(".recovery-copy");
  btn.addEventListener("click", async () => {
    let ok = false;
    try {
      if (navigator.clipboard && window.isSecureContext) {
        await navigator.clipboard.writeText(code);
        ok = true;
      }
    } catch (e) { /* 아래 옛 방식으로 */ }
    if (!ok) {
      const ta = document.createElement("textarea");
      ta.value = code;
      ta.readOnly = true;
      ta.style.cssText = "position:fixed; left:-9999px; top:0";
      document.body.appendChild(ta);
      ta.select();
      try { ok = document.execCommand("copy"); } catch (e) { ok = false; }
      ta.remove();
    }
    btn.textContent = ok ? "복사됨" : "복사 실패";
    clearTimeout(btn._timer);
    btn._timer = setTimeout(() => { btn.textContent = "복사"; }, 1800);
  });
}

/**
 * 문제에 딸린 코드를 줄 번호와 함께 그린다. 코드가 없으면 빈 문자열.
 *
 * 해설이 "3행"처럼 줄을 가리키므로 번호가 색보다 먼저다. 색은 줄을 그린 뒤 highlightProblemCode가 입힌다.
 */
function codeBlockHtml(code, focusLine, language) {
  if (!code) return "";
  // 글 자료(text)는 코드가 아니다. 줄 번호·고정폭이 붙으면 한글이 띄엄띄엄 읽힌다(2026-11-28)
  if (language === "text") {
    // 고급 자료의 자바 코드는 코드 상자로 그린다. 저장 값을 java로 두면 자바 코스 문제 수에 섞여서 text로 남긴다
    if (JAVA_EXHIBIT_HEAD.test(String(code).trimStart())) return codeBlockHtml(code, focusLine, "java");
    // 명령 줄($ …)이 있으면 터미널 출력이다 — 칸을 맞춰야 읽히므로 고정폭 검은 창으로 그린다
    const text = String(code).replaceAll("\r\n", "\n");
    if (/^\$ /m.test(text)) {
      return `<div class="q-term"><div class="q-term-bar" aria-hidden="true"><i></i><i></i><i></i><span>터미널 출력</span></div>`
        + `<pre>${text.split("\n").map(line => line.startsWith("$ ")
          ? `<span class="q-term-prompt">$</span>${escapeHtml(line.slice(1))}` : escapeHtml(line)).join("\n")}</pre></div>`;
    }
    return `<div class="q-exhibit">${String(code).replaceAll("\r\n", "\n").split("\n")
      .map(line => `<div>${escapeHtml(line) || " "}</div>`).join("")}</div>`;
  }
  // 손그림 자료는 <img>로 먼저 두고 drawProblemDiagrams가 SVG 원문으로 펼친다(사이트 색을 따르게)
  const figure = problemFigureOf(code);
  if (figure) {
    return `<figure class="q-diagram q-figure" data-figure="${escapeHtml(figure.src)}">`
      + `<img src="${escapeHtml(figure.src)}" alt="${escapeHtml(figure.alt)}"></figure>`;
  }
  const lines = String(code).replaceAll("\r\n", "\n").split("\n");
  // 그림 자료는 원문 상자를 먼저 그리고 drawProblemDiagrams가 그림으로 갈아 끼운다.
  // 못 그리면 원문이 그대로 남는다. 화살표가 적힌 원문은 읽을 수라도 있다.
  const lang = String(language || "").toLowerCase();
  // 언어를 모르는 자료(검수함의 옛 응답 등)는 예전 상자 그대로 둔다
  if (isDiagramSource(code) || !lang) {
    const diagram = isDiagramSource(code) ? ` data-diagram="${escapeHtml(code)}"` : "";
    return `<pre class="q-code"${diagram}><code>${lines.map((line, i) =>
      `<span class="q-code-line${i + 1 === focusLine ? " is-focus" : ""}"><span class="q-code-no">${i + 1}</span>${
        escapeHtml(line) || " "}</span>`
    ).join("\n")}</code></pre>`;
  }
  // 문서의 코드 예제 칸과 같은 모양: 언어 띠 + 코드 배경. 색은 highlightProblemCode가 나중에 입힌다
  return `<div class="q-code-box"><div class="q-code-head"><span>${escapeHtml(PROBLEM_CODE_LABEL[lang] || lang)}</span>`
    + `<span>${lines.length}줄</span></div>`
    + `<pre class="q-code" data-lang="${escapeHtml(lang)}"><code>${lines.map((line, i) =>
    `<span class="q-code-line${i + 1 === focusLine ? " is-focus" : ""}"><span class="q-code-no">${i + 1}</span><span class="q-code-src">${
      escapeHtml(line) || " "}</span></span>`
  ).join("\n")}</code></pre></div>`;
}

/** 자바 코드 자료의 첫 줄: 애너테이션이나 선언. 로그(시각으로 시작)·표·HTTP 줄과 겹치지 않는다 */
const JAVA_EXHIBIT_HEAD = /^(?:@[A-Z]\w*|(?:public|protected|private|class|interface|record|import|package)\s)/;

const PROBLEM_CODE_LABEL = { java: "Java", sql: "SQL", yaml: "YAML", yml: "YAML", bash: "Bash", sh: "Bash",
  json: "JSON", xml: "XML", http: "HTTP", javascript: "JavaScript", js: "JavaScript", kotlin: "Kotlin" };
const PROBLEM_HLJS_SRC = "https://cdn.jsdelivr.net/npm/@highlightjs/cdn-assets@11.9.0/highlight.min.js";
const PROBLEM_HLJS_INTEGRITY = "sha384-F/bZzf7p3Joyp5psL90p/p89AZJsndkSoGwRpXcZhleCWhd8SnRuoYo4d0yirjJp";
let problemHljsLoading = null;

/**
 * root 안의 문제 코드에 문서 코드 예제와 같은 색을 입힌다. 못 받으면 색만 빠지고 칸은 그대로다.
 * 줄 번호·가리키는 줄 띠를 지키려고 줄마다 따로 칠한다.
 * shortcut: 여러 줄에 걸친 주석(/* … *\/)과 텍스트 블록은 둘째 줄부터 색이 빠진다. 문제 코드에 흔해지면 전체를 칠한 뒤 줄로 나눈다.
 */
async function highlightProblemCode(root) {
  const blocks = [...(root ?? document).querySelectorAll("pre.q-code[data-lang]:not([data-lit])")];
  if (blocks.length === 0) return;
  if (!window.hljs) {
    problemHljsLoading ??= new Promise((resolve, reject) => {
      const s = document.createElement("script");
      s.src = PROBLEM_HLJS_SRC;
      s.integrity = PROBLEM_HLJS_INTEGRITY;
      s.crossOrigin = "anonymous";
      s.onload = resolve;
      s.onerror = () => { problemHljsLoading = null; reject(); };
      document.head.appendChild(s);
    });
    try {
      await problemHljsLoading;
    } catch (e) {
      return;
    }
  }
  for (const pre of blocks) {
    const lang = pre.dataset.lang;
    pre.dataset.lit = "1";
    if (!hljs.getLanguage(lang)) continue;   // 모르는 언어는 짐작해 칠하지 않는다
    for (const src of pre.querySelectorAll(".q-code-src")) {
      src.innerHTML = hljs.highlight(src.textContent, { language: lang, ignoreIllegals: true }).value;
    }
  }
}

/**
 * 자료가 그림(mermaid)인가 — 첫 줄로 가린다. 서버 GeneratedProblemItem.exhibitLanguage와 같은 규칙이다.
 * 언어 칸을 보지 않는 이유: 오답 복습·검수함 응답에는 그 칸이 없다.
 */
function isDiagramSource(code) {
  const first = String(code ?? "").trimStart().split("\n")[0].trim();
  return /^(flowchart|graph)\s+(TD|TB|BT|LR|RL)\b/.test(first) || /^(sequenceDiagram|xychart-beta)\b/.test(first);
}

/**
 * 자료가 손그림 한 줄인가 — ![설명](/images/problems/x.svg). 서버 FigureRequests.problemImagePathOf와 같은 규칙이다.
 * 경로를 우리 폴더 한 곳으로 묶어, 자료 칸에 아무 주소나 넣어 바깥 그림을 끌어오지 못하게 한다.
 */
const PROBLEM_FIGURE = /^!\[([^\]\n]*)\]\((\/images\/problems\/[A-Za-z0-9._-]+\.svg)\)$/;
function problemFigureOf(code) {
  const m = String(code ?? "").trim().match(PROBLEM_FIGURE);
  return m ? { alt: m[1], src: m[2] } : null;
}

// document.html과 같은 판이다. 손그림이 있을 때만 받는다
const PROBLEM_PURIFY_SRC = "https://cdn.jsdelivr.net/npm/dompurify@3.2.6/dist/purify.min.js";
const PROBLEM_PURIFY_INTEGRITY = "sha384-JEyTNhjM6R1ElGoJns4U2Ln4ofPcqzSsynQkmEc/KGy6336qAZl70tDLufbkla+3";
let problemPurifyLoading = null;

function loadProblemPurify() {
  if (window.DOMPurify) return Promise.resolve();
  if (!problemPurifyLoading) {
    problemPurifyLoading = new Promise((resolve, reject) => {
      const s = document.createElement("script");
      s.src = PROBLEM_PURIFY_SRC;
      s.integrity = PROBLEM_PURIFY_INTEGRITY;
      s.crossOrigin = "anonymous";
      s.onload = resolve;
      s.onerror = () => { problemPurifyLoading = null; reject(); };
      document.head.appendChild(s);
    });
  }
  return problemPurifyLoading;
}

/** 손그림 자료를 SVG 원문으로 펼친다. <img>로 두면 그림 속이 사이트 색(다크 테마)을 못 받는다. 실패하면 <img>를 그대로 둔다 */
async function drawProblemFigures(root) {
  const boxes = [...(root ?? document).querySelectorAll("figure.q-figure[data-figure]")];
  if (boxes.length === 0) return;
  try {
    await loadProblemPurify();
  } catch (e) {
    return;
  }
  for (const box of boxes) {
    try {
      const res = await fetch(box.dataset.figure);
      if (!res.ok) continue;
      const alt = box.querySelector("img")?.alt ?? "";
      const holder = document.createElement("div");
      holder.innerHTML = DOMPurify.sanitize(await res.text(), { USE_PROFILES: { svg: true } });
      const svg = holder.querySelector("svg");
      if (!svg || !box.isConnected) continue;
      if (alt) svg.setAttribute("aria-label", alt);
      box.replaceChildren(svg);
    } catch (e) {
      // 그림 하나 때문에 문제를 막지 않는다
    }
  }
}

/**
 * 문서 본문의 손그림(/images/docs/*.svg) 줄을 SVG로 펼친다. 문서 화면과 관리 콘솔 문서 검수가 같이 쓴다.
 * DOMPurify는 두 화면이 미리 읽어 둔다. 그림의 id는 상자로 옮긴다. 검수의 「본문 자리로」가 그 id를 가리킨다.
 */
async function renderFigures(root) {
  if (!window.DOMPurify) return;
  for (const img of [...root.querySelectorAll('img[src^="/images/docs/"][src$=".svg"]')]) {
    try {
      const res = await fetch(img.getAttribute("src"));
      if (!res.ok) continue;
      const box = document.createElement("div");
      box.className = "doc-diagram doc-figure";
      box.innerHTML = DOMPurify.sanitize(await res.text(), { USE_PROFILES: { svg: true } });
      const svg = box.querySelector("svg");
      if (!svg) continue;
      if (img.alt) svg.setAttribute("aria-label", img.alt);
      if (img.id) box.id = img.id;
      const p = img.parentElement;
      const alone = p && p.tagName === "P" && p.childElementCount === 1 && p.textContent.trim() === "";
      (alone ? p : img).replaceWith(box);
    } catch (e) {
      // 그림 하나 때문에 글을 막지 않는다
    }
  }
}

/** 문제 줄 앞의 노선 색 역 이름표. 문제 목록과 복습 목록이 같이 쓴다. 역을 못 찾으면 빈 글자 */
function stationTag(p, stationById, stationBySlug) {
  const at = (p.topicId && stationById.get(p.topicId)) || (p.documentSlug && stationBySlug.get(p.documentSlug));
  return at ? `<span class="pl-tag" style="--c:var(--line-${at.line.colorNo})">${escapeHtml(at.topic.shortName)}</span>` : "";
}

// document.html·admin-common.js와 같은 판이어야 한다. 버전을 올리면 세 곳의 해시를 함께 바꾼다
const PROBLEM_MERMAID_SRC = "https://cdn.jsdelivr.net/npm/mermaid@11.4.1/dist/mermaid.min.js";
const PROBLEM_MERMAID_INTEGRITY = "sha384-rbtjAdnIQE/aQJGEgXrVUlMibdfTSa4PQju4HDhN3sR2PmaKFzhEafuePsl9H/9I";
let problemMermaidLoading = null;
let problemDiagramSeq = 0;

function loadProblemMermaid() {
  if (window.mermaid) return Promise.resolve();
  if (!problemMermaidLoading) {
    problemMermaidLoading = new Promise((resolve, reject) => {
      const s = document.createElement("script");
      s.src = PROBLEM_MERMAID_SRC;
      s.integrity = PROBLEM_MERMAID_INTEGRITY;
      s.crossOrigin = "anonymous";
      s.onload = resolve;
      s.onerror = () => { problemMermaidLoading = null; reject(); };
      document.head.appendChild(s);
    });
  }
  return problemMermaidLoading;
}

/**
 * root 안의 그림 자료 상자를 그림으로 바꾼다. codeBlockHtml을 innerHTML로 넣은 뒤 부른다.
 * 라이브러리(2.5MB)는 그림이 있을 때만 받는다. 문법이 틀리거나 못 받으면 원문 상자를 그대로 둔다.
 * securityLevel strict: 자료는 모델이 쓴 글이라 그림 안의 태그·클릭 동작을 살리지 않는다.
 */
async function drawProblemDiagrams(root) {
  drawProblemFigures(root);   // 손그림은 mermaid를 기다리지 않는다
  highlightProblemCode(root);   // 코드 색칠도 그림을 기다리지 않는다
  const boxes = [...(root ?? document).querySelectorAll("pre.q-code[data-diagram]")];
  if (boxes.length === 0) return;
  try {
    await loadProblemMermaid();
  } catch (e) {
    return;
  }
  const t = document.documentElement.dataset.theme;
  const dark = t === "dark" || (t !== "light" && window.matchMedia("(prefers-color-scheme: dark)").matches);
  // 차트 색: neutral 테마의 기본 선은 연회색이라 흰 바탕에서 거의 안 보였다(8081 확인).
  // 첫 계열은 사이트 주 색, 둘째는 그와 갈리는 주황이다. 막대+선 차트에서 둘이 한눈에 갈린다.
  // 바탕·글자도 사이트 색을 따른다. 차트는 다크 테마에서도 흰 바탕을 깔아 다크 화면에서 혼자 튀었다.
  const css = getComputedStyle(document.documentElement);
  const primary = css.getPropertyValue("--primary").trim() || "#4f46e5";
  const text = css.getPropertyValue("--text").trim() || (dark ? "#e5e7eb" : "#1f2937");
  const axis = { titleColor: text, xAxisLabelColor: text, xAxisTitleColor: text, xAxisLineColor: text,
    xAxisTickColor: text, yAxisLabelColor: text, yAxisTitleColor: text, yAxisLineColor: text, yAxisTickColor: text };
  const configure = (chartWidth) => mermaid.initialize({ startOnLoad: false, securityLevel: "strict",
    theme: dark ? "dark" : "neutral", fontFamily: getComputedStyle(document.body).fontFamily,
    // 기본 700px로 그리면 폰에서 40%로 줄어 라벨이 6px이 된다. 480px로 그리고 폰에서는 줄이지 않는다(style.css)
    xyChart: { width: chartWidth, height: 320 },
    themeVariables: { xyChart: { ...axis, backgroundColor: "transparent",
      plotColorPalette: `${primary}, ${dark ? "#fbbf24" : "#f59e0b"}` } } });
  for (const box of boxes) {
    const source = box.dataset.diagram;
    // 가로축 라벨 하나에 60px. 그보다 좁으면 "12:0012:05"처럼 라벨이 붙는다(8081 확인)
    const labels = (source.match(/^\s*x-axis[^\[]*\[(.*)\]/m)?.[1].match(/"[^"]*"/g) ?? []).length;
    configure(Math.max(480, labels * 60));
    if (!(await mermaid.parse(source, { suppressErrors: true }))) {
      box.dataset.diagramBroken = "1";   // 검수함이 이 표시로 문법 오류를 알린다(style.css)
      continue;
    }
    const id = "q-diagram-" + (++problemDiagramSeq);
    try {
      const { svg } = await mermaid.render(id, source);
      if (!box.isConnected) continue;   // 그리는 사이 다음 문제로 넘어갔다
      const figure = document.createElement("figure");
      figure.className = "q-diagram";
      figure.innerHTML = svg;
      box.replaceWith(figure);
    } catch (e) {
      document.getElementById("d" + id)?.remove();   // 실패하면 남는 임시 상자
    }
  }
}

/**
 * 코드로 된 보기들을 그린다. 네 보기에 똑같이 들어 있는 앞·뒤 부분은 흐리게, 서로 다른 부분은 진하게.
 *
 * 한 줄 고치기의 보기는 `if (` … `) {`처럼 앞뒤가 같고 가운데만 다르다. 그대로 두면 학습자가
 * 긴 네 줄을 글자 단위로 견줘야 한다. 다른 부분이 보이면 견줄 것이 그 조각뿐이다.
 *
 * @returns 보기와 같은 순서의 HTML 문자열 배열
 */
function codeChoicesHtml(texts) {
  const list = texts.map(t => String(t ?? ""));
  if (list.length < 2) return list.map(t => `<code class="code-choice">${escapeHtml(t)}</code>`);
  const shortest = Math.min(...list.map(t => t.length));
  let head = 0;
  while (head < shortest && list.every(t => t[head] === list[0][head])) head++;
  let tail = 0;
  while (tail < shortest - head
      && list.every(t => t[t.length - 1 - tail] === list[0][list[0].length - 1 - tail])) tail++;
  // 같은 부분이 두세 글자뿐이면 나누지 않는다. 괄호 하나를 흐리게 해 봐야 읽기만 어지럽다
  if (head < 3) head = 0;
  if (tail < 3) tail = 0;
  return list.map(t => {
    const mid = t.slice(head, t.length - tail);
    return `<code class="code-choice">${head ? `<span class="code-same">${escapeHtml(t.slice(0, head))}</span>` : ""}${
      head || tail ? `<b>${escapeHtml(mid)}</b>` : escapeHtml(mid)}${
      tail ? `<span class="code-same">${escapeHtml(t.slice(t.length - tail))}</span>` : ""}</code>`;
  });
}

/** ISO 날짜 문자열 → "2026-07-05 10:06" 같은 짧은 표기 */
/** 한 번에 보이는 쪽 번호 수. 1~5, 6~10처럼 다섯씩 묶어 보인다 */
const PAGER_BLOCK = 5;

/**
 * 쪽 넘기기 한 벌 — 학습 화면과 관리 콘솔의 모든 목록이 이것을 쓴다.
 * 모양: 왼쪽에 전체 건수, 가운데에 ‹ 1 2 3 4 5 ›. 번호는 다섯씩 묶음으로 보인다.
 *
 * 응답이 두 가지라 둘 다 받는다. 전체 쪽수를 아는 목록(totalPages가 있다)은 그 묶음의 번호를 다 보이고,
 * 다음이 있는지만 아는 목록(토론방 쪽)은 지금 쪽과 다음 쪽까지만 보인다. 쪽이 하나면 번호를 숨긴다.
 * 전체 건수는 쪽이 하나여도 남긴다. 필터를 건 뒤 "몇 건으로 좁혀졌나"가 곧 답인 경우가 많다.
 *
 * 버튼에 id를 주지 않는다 — 퀴즈 플레이어가 nextBtn을 만들어, 같은 문서에 얹히면 id가 겹친다.
 *
 * @param el     빈 틀(<div class="pager" hidden>). 한 화면에 목록이 둘이면 틀도 둘이다
 * @param onMove 옮겨 갈 쪽 번호(0부터)를 받는다. 쪽 번호를 어디에 두는지는 화면이 정한다
 * @returns      { update({page, hasNext, totalPages, totalElements}), hide() }
 */
function mountPager(el, onMove) {
  el.classList.add("pager");
  let current = 0;
  el.addEventListener("click", e => {
    const btn = e.target.closest("[data-page]");
    if (!btn || btn.disabled) return;
    const target = Number(btn.dataset.page);
    if (target !== current) onMove(target);
  });
  return {
    update(data) {
      current = data.page;
      const counted = data.totalPages !== undefined && data.totalPages !== null;
      const last = counted ? Math.max(data.totalPages, 1) - 1 : data.page + (data.hasNext ? 1 : 0);
      const start = Math.floor(data.page / PAGER_BLOCK) * PAGER_BLOCK;
      const end = Math.min(start + PAGER_BLOCK - 1, last);
      const numbers = [];
      for (let p = start; p <= end; p++) {
        numbers.push(p === data.page
          ? `<button type="button" class="pager-num on" data-page="${p}" aria-current="page">${p + 1}</button>`
          : `<button type="button" class="pager-num" data-page="${p}">${p + 1}</button>`);
      }
      const total = data.totalElements !== undefined && data.totalElements !== null
        ? `<span class="pager-total">전체 ${data.totalElements}건</span>` : "";
      const pages = last > 0 ? `
        <span class="pager-pages">
          <button type="button" class="pager-num" data-page="${data.page - 1}" aria-label="이전 쪽"
                  ${data.page === 0 ? "disabled" : ""}>‹</button>
          ${numbers.join("")}
          <button type="button" class="pager-num" data-page="${data.page + 1}" aria-label="다음 쪽"
                  ${data.page >= last ? "disabled" : ""}>›</button>
        </span>` : "";
      el.innerHTML = total + pages;
      el.hidden = !total && !pages;
    },
    hide() { el.hidden = true; },
  };
}

function formatDate(iso) {
  if (!iso) return "";
  return iso.replace("T", " ").substring(0, 16);
}

/**
 * "2026-09-07T18:44:02" 또는 "2026-09-07" → <b>"9월 7일"</b>.
 *
 * <p>목록에서 연도와 분 단위는 정보가 아니라 소음이다. 이 앱의 문서·문제는 전부 올해 것이고,
 * "18:44에 올라왔다"가 읽는 사람의 판단을 바꾸지 않는다. 바꾸는 것은 <b>얼마나 최근인가</b>뿐이다.
 *
 * <p>첫 화면이 쓰던 것을 여기로 올렸다(2026-09-08). 같은 형식을 문서 목록도 쓰게 되면서
 * 화면마다 한 벌씩 두면 언젠가 한쪽만 고쳐진다 — 실제로 문서 목록은 그 사이
 * {@code formatDate}(분까지 찍는 쪽)를 쓰고 있어서 두 화면이 같은 날짜를 다르게 적고 있었다.
 *
 * <p>"오늘"·"어제" 같은 상대 표기는 여기서 하지 않는다. 그건 <b>화면마다 뜻이 다르다</b> —
 * 첫 화면은 "오늘 새 문서가 왔다"가 소식이라 그렇게 적을 값이 있지만, 목록에서는
 * 열 줄 중 하나만 "오늘"이면 정렬 기준이 뒤섞여 보인다. 판단은 부르는 쪽이 한다.
 */
function shortDay(iso) {
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(iso || "");
  return m ? `${Number(m[2])}월 ${Number(m[3])}일` : (iso || "");
}

/* 내비게이션·권한 판정·로그인 표시는 js/shell.js로 옮겼다(2026-09-06 화면 개편).
   이 파일은 <토큰 보관·HTTP 호출·응답 봉투 해석>과 라벨/포맷 헬퍼만 맡는다.
   의존 방향은 shell.js → api.js 한쪽이다 — 이 파일이 화면을 아는 순간
   화면 없이 쓰는 곳(관리 콘솔·테스트)이 셸을 함께 끌고 오게 된다. */
