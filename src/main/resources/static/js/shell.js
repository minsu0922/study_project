/* =====================================================================
 * shell.js — 모든 화면을 감싸는 껍데기(내비게이션·권한 판정·로그인 표시)
 * ---------------------------------------------------------------------
 * [왜 api.js에서 떼어냈나 · 2026-09-06 화면 개편]
 * api.js가 하는 일은 토큰 보관·HTTP 호출·응답 봉투 해석이다. 거기에 화면을 그리는
 * 코드가 얹혀 430줄이 됐고, "토큰 만료를 고치러 들어갔다가 메뉴 배열을 지나치는"
 * 상태가 됐다. 두 파일은 <바뀌는 이유>가 다르다 — 메뉴가 하나 늘 때 인증 코드를
 * 다시 읽을 이유가 없고, 토큰 재발급을 손볼 때 메뉴 라벨을 볼 이유도 없다.
 *
 * 곧 셸이 상단 가로바에서 사이드바로 바뀌는데, 그 마크업은 지금보다 크고 본문을
 * 감싼다. 그 코드가 들어올 자리를 먼저 만들어 두는 것이기도 하다.
 *
 * [의존 방향은 한쪽이다] shell.js → api.js. 반대는 없다.
 * api.js는 <화면이 있는지도 모르는 채로> 동작해야 한다. 관리 콘솔도 api.js를 쓰고,
 * 나중에 화면 없이 부를 일이 생겨도 그쪽이 끌려오지 않는다.
 *
 * [로드 순서가 곧 의존성이다] HTML에서 api.js 다음에 온다. 번들러가 없어 전역
 * 함수로 이어 붙이는 구조라, 순서를 사람이 지켜야 한다. 사람이 지키는 규칙은
 * 언젠가 깨지므로 StaticPageStructureTest가 대신 지킨다.
 *
 * [관리 콘솔도 이 파일을 쓴다] authAreaHtml·wireLogout을 admin-common.js가
 * 그대로 부른다. 복사해 두면 서버 토큰 폐기가 빠진 사본이 생겨, 콘솔에서
 * 로그아웃했을 때만 서버에 출입증이 남는 상태가 된다.
 * ===================================================================== */

/* ── 아이콘(선 그림 SVG) ─────────────────────────────────────────
 * 메뉴·종·목록의 그림을 이모지에서 바꿨다(2026-10-17). 이모지는 OS마다 그림이 다르고(윈도·맥·안드로이드)
 * 원색이라 남색 한 색으로 맞춘 화면에서 혼자 튄다. 이 선 그림은 글자색(currentColor)을 따라가
 * 활성 메뉴는 남색, 보조 글자는 회색이 되고 다크 모드도 따로 손볼 것이 없다.
 * 라이브러리를 들이지 않고 필요한 것만 적는다 — 빌드 도구가 없는 구조라 스크립트 하나가 화면 열 몇 개에 붙는다.
 * 모양은 Lucide(ISC 라이선스)의 선 굵기·끝 처리를 따라 그렸다. */
const ICON_PATHS = {
  sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>',
  list: '<path d="M9 6h12M9 12h12M9 18h12M4 6h.01M4 12h.01M4 18h.01"/>',
  repeat: '<path d="M21 12a9 9 0 1 1-2.6-6.4L21 8"/><path d="M21 3v5h-5"/>',
  book: '<path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20V3H6.5A2.5 2.5 0 0 0 4 5.5z"/><path d="M4 19.5A2.5 2.5 0 0 0 6.5 22H20v-5"/>',
  message: '<path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/>',
  user: '<circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/>',
  sliders: '<path d="M4 21v-7M4 10V3M12 21v-9M12 8V3M20 21v-5M20 12V3M1 14h6M9 8h6M17 16h6"/>',
  bell: '<path d="M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9"/><path d="M10.3 21a1.9 1.9 0 0 0 3.4 0"/>',
  wrench: '<path d="M14.7 6.3a1 1 0 0 0 0 1.4l1.6 1.6a1 1 0 0 0 1.4 0l3.8-3.8a6 6 0 0 1-7.9 7.9l-6.9 6.9a2.1 2.1 0 0 1-3-3l6.9-6.9a6 6 0 0 1 7.9-7.9z"/>',
  chart: '<path d="M3 3v18h18"/><path d="M8 17v-4M13 17V8M18 17v-7"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  noteX: '<path d="M14 3H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V9z"/><path d="M14 3v6h6M10 13l4 4M14 13l-4 4"/>',
  star: '<path d="m12 3 2.9 5.9 6.1.9-4.5 4.3 1.1 6.1L12 17.3l-5.6 2.9 1.1-6.1L3 9.8l6.1-.9z"/>',
  key: '<circle cx="7.5" cy="15.5" r="4.5"/><path d="M10.7 12.3 21 2M16 7l3 3M18.5 4.5l2 2"/>',
  shield: '<path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/>',
  logout: '<path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9"/>',
  calendar: '<rect x="3" y="4" width="18" height="18" rx="2"/><path d="M16 2v4M8 2v4M3 10h18"/>',
  thumb: '<path d="M7 10v11M15 5.9 14 10h5.8a2 2 0 0 1 2 2.3l-1.4 7A2 2 0 0 1 18.4 21H7V10l4-8a3 3 0 0 1 4 3.9z"/>',
  reply: '<path d="m9 17-5-5 5-5"/><path d="M20 18v-2a4 4 0 0 0-4-4H4"/>',
  checkCircle: '<circle cx="12" cy="12" r="9"/><path d="m8 12 3 3 5-6"/>',
  route: '<circle cx="6" cy="19" r="3"/><path d="M9 19h8.5a3.5 3.5 0 0 0 0-7h-11a3.5 3.5 0 0 1 0-7H15"/><circle cx="18" cy="5" r="3"/>',
  // 관리 콘솔 메뉴(admin-shell.js ADMIN_MENUS)가 쓰는 것
  transit: '<circle cx="6" cy="6" r="2.5"/><circle cx="18" cy="18" r="2.5"/><path d="M8.5 6H14a4 4 0 0 1 4 4v5.5M3 18h9"/>',
  clipboard: '<rect x="8" y="2" width="8" height="4" rx="1"/><path d="M16 4h2a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h2M9 13l2 2 4-4"/>',
  flag: '<path d="M4 22V4M4 15s1-1 4-1 5 2 8 2 4-1 4-1V3s-1 1-4 1-5-2-8-2-4 1-4 1"/>',
  sparkles: '<path d="m12 3 1.9 5.1L19 10l-5.1 1.9L12 17l-1.9-5.1L5 10l5.1-1.9zM19 3v4M21 5h-4M5 17v4M7 19H3"/>',
  queue: '<path d="M3 6h18M3 12h12M3 18h8M17 15l4 3-4 3z"/>',
  wand: '<path d="m15 4 5 5L9 20H4v-5zM13 6l5 5"/>',
  pie: '<path d="M21 12A9 9 0 1 1 12 3v9z"/><path d="M15 3.5A9 9 0 0 1 20.5 9H15z"/>',
  target: '<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="5"/><circle cx="12" cy="12" r="1"/>',
  fileText: '<path d="M14 3H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V9z"/><path d="M14 3v6h6M8 13h8M8 17h5"/>',
  // 관리 콘솔 화면 안(경고 줄·테마 단추)
  alert: '<path d="M10.3 3.9 1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z"/><path d="M12 9v4M12 17h.01"/>',
  moon: '<path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z"/>',
  contrast: '<circle cx="12" cy="12" r="9"/><path d="M12 3a9 9 0 0 1 0 18z" fill="currentColor"/>',
};

/**
 * 아이콘 SVG 한 개. 크기는 글자 크기를 따른다(.i). 뜻은 옆 글자나 aria-label이 말하므로 그림은 읽지 않게 숨긴다.
 * @param name ICON_PATHS의 이름. 모르는 이름이면 빈 문자열
 */
function icon(name) {
  const d = ICON_PATHS[name];
  if (!d) return "";
  return `<svg class="i" viewBox="0 0 24 24" aria-hidden="true" focusable="false" fill="none" stroke="currentColor"
    stroke-width="2" stroke-linecap="round" stroke-linejoin="round">${d}</svg>`;
}

/* ── 권한 세 등급 ─────────────────────────────────────────────
 * 비로그인(anon) → 로그인 사용자(user) → 관리자(admin). 넓은 쪽이 좁은 쪽을 포함한다 —
 * 관리자도 학습자이므로 사용자 화면을 그대로 쓴다(관리 콘솔만 따로 있다).
 *
 * [이건 UX이지 보안이 아니다] 메뉴를 감추는 것은 "누를 곳을 줄여 주는 것"이지 막는 것이
 * 아니다. JWT payload는 조작할 수 있으므로 아래 판정은 전부 장식이다. 진짜 방어는 서버
 * 두 겹이다 — API는 SecurityConfig의 hasRole, 관리 화면 파일은 AdminGateFilter의 쿠키.
 * 그래서 이 표가 틀려도 데이터는 새지 않는다. 반대로 서버만 있고 이 표가 없으면
 * "눌렀더니 401"이 반복돼 화면이 고장 난 것처럼 보인다. */
const ROLE_RANK = { public: 0, user: 1, admin: 2 };

/**
 * 비로그인일 때만 다르게 부르는 메뉴 이름 — 2026-09-08.
 *
 * <p>"오늘"은 로그인한 사람의 화면 이름이다. 그 자리에 뜨는 것이 <b>오늘 할 일</b>이라서
 * 그렇게 지었는데, 비로그인에게 같은 주소가 보여 주는 것은 소개 화면이다. 메뉴는 "오늘"이라
 * 적힌 채 굵게 켜져 있고 본문은 서비스 소개인, <b>이름과 내용이 어긋난</b> 상태였다.
 *
 * <p>메뉴를 하나 더 만들지 않고 이름만 가는 이유: 주소도 화면도 하나다. 항목을 나누면
 * MENUS에 같은 href가 둘이 되고, 활성 표시가 어느 쪽에 붙는지를 또 정해야 한다.
 */
const ANON_LABELS = { today: "소개" };

/** 기둥·탭바에 적을 이름. 비로그인이면 위 표가 먼저다. */
function menuLabel(m, forTab = false) {
  return (!isLoggedIn() && ANON_LABELS[m.key]) || (forTab && m.tabLabel) || m.label;
}

/** 지금 이 브라우저의 등급. */
function currentRole() {
  if (isAdmin()) return "admin";
  if (isLoggedIn()) return "user";
  return "anon";
}

/** need("public"|"user"|"admin") 이상의 권한을 가졌는가. 페이지 가드도 이걸 쓰면 된다. */
function hasRole(need) {
  const have = { anon: 0, user: 1, admin: 2 }[currentRole()];
  return have >= (ROLE_RANK[need] ?? 0);
}

/**
 * 메뉴 선언 — <b>"이 메뉴는 어느 권한이 필요한가"를 적어 두는 유일한 곳</b>.
 *
 * 예전에는 상단 가로바를 그리는 함수 안에 링크가 하드코딩돼 있었고 관리자 링크만 조건부였다. 그래서
 * 비로그인 방문자에게도 복습·오답노트가 보였고, 누르면 그제야 "로그인하세요"가 떴다.
 * 권한이 셋이 된 지금 그 방식은 조건문이 링크 수만큼 흩어진다는 뜻이라, 표로 옮긴다.
 * 메뉴가 늘어도 여기 한 줄만 추가하면 내비게이션이 알아서 걸러 준다.
 *
 * 메뉴 이름은 기능명이 아니라 "언제 누르는지"가 드러나게 짓는다(UX 1단계 개편) —
 * "문서"는 무엇의 문서인지 모호해 "개념 문서"로 바꿨다.
 *
 * <h2>여섯에서 넷으로 (2026-08-29)</h2>
 *
 * <p>메뉴를 코드로 훑어 보니 셋이 어긋나 있었다.
 * <ul>
 *   <li><b>오늘의 퀴즈가 메뉴에 없었다.</b> 이 앱이 내건 약속은 "매일 조금씩"이고 매일 하는
 *       행동이 데일리인데, 거기 가려면 홈의 히어로 버튼이나 자유 퀴즈 안내문의 링크를
 *       찾아야 했다. 가장 중요한 행동이 메뉴에 없는 상태였다.
 *   <li><b>"자유 퀴즈"와 "문제"가 같은 일을 했다.</b> 둘 다 풀 것을 고르는 자리다 — 한쪽은
 *       조건을 걸고 무작위 열 문제, 다른 쪽은 목록에서 하나. 이름만 봐서는 어디로 들어가야
 *       하는지 안 갈린다. 자유 퀴즈는 문제 목록 안의 <b>"무작위로 10문제"</b> 버튼이 됐다.
 *   <li><b>"복습"과 "오답노트"도 한 쌍이었다.</b> 복습 화면이 아예 "내 답·해설을 다시 읽고
 *       싶으면 → 오답노트"라고 안내한다 — 화면이 스스로 자기가 반쪽이라고 말한 셈이다.
 *       둘을 한 구역으로 묶고 화면 안 탭으로 오간다.
 * </ul>
 *
 * <p>홈이 <b>"오늘"</b>이 됐다. 첫 화면이 광고가 아니라 오늘 할 일이 되므로 이름도 그것을
 * 가리켜야 한다. 데일리 화면(daily.html)도 이 메뉴에 걸린다 — 같은 구역이다.
 *
 * <p>"개념 문서"는 줄이지 않았다. 시안에서는 "개념"으로 짧게 뒀지만, 위 주석에 적힌
 * 과거 판단("문서만으로는 무엇의 문서인지 모호하다")이 여전히 맞다. 넷이면 자리가 넉넉하다.
 *
 * <h2>넷에서 여섯으로, 그리고 탭 다섯 (2026-09-06)</h2>
 *
 * <p>내 기록·설정이 생기면서 항목이 여섯이 됐다. 사이드바에는 여섯이 이름째로 들어가지만
 * <b>폰 탭바는 다섯이 상한</b>이다 — 375px에서 여섯을 넣으면 "개념 문서"가 두 줄이 되거나
 * 잘린다. 그래서 {@code tab}이 있는 것만 탭바에 오르고, 설정은 탭에서 빠져 내 기록 화면
 * 안의 입구로 들어간다("나" 탭 하나가 둘을 대표한다).
 *
 * <p><b>관리 콘솔에 tab이 없는 이유</b>는 자리가 모자라서가 아니다. 콘솔은 다른 영역이라
 * 학습하다 잘못 눌러 넘어가면 안 된다 — admin-common.js가 같은 이유로 콘솔 쪽에
 * 학습 메뉴를 두지 않는다.
 */
const MENUS = [
  { key: "today", label: "오늘", href: "/", need: "public", tab: true, icon: "sun" },
  // 문제 목록은 비로그인에게도 연다(2026-10-18). 내 기록 칸만 감춘 카탈로그로 보인다(problems.html anon)
  { key: "problems", label: "문제", href: "/problems.html", need: "public", tab: true, icon: "list" },
  // 학습 로드맵(2026-10-20, docs/26). 코스와 단계는 비로그인에게도 보인다.
  // 탭 없음: 다섯 칸이 차 있다. 폰에서는 상단 바 아이콘으로 가고, 홈의 "이어서 하기" 카드가 입구를 겸한다
  { key: "paths", label: "로드맵", href: "/paths.html", need: "public", icon: "route" },
  // 백엔드 기술 지도(2026-11-28). 주제마다 점 하나, 내 진도로 칠한다. 비로그인에게도 보인다.
  // 아이콘이 route가 아닌 이유: 로드맵이 이미 쓴다. 바로 옆 두 메뉴가 같은 그림이면 안 갈린다
  { key: "map", label: "기술 지도", href: "/map.html", need: "public", icon: "target" },
  // 배지는 "오늘 복습할 게 남았다"를 어느 화면에서든 보이게 하는 장치(loadReviewBadge)
  { key: "review", label: "복습", href: "/review.html", need: "user", badge: "reviewBadge", tab: true, icon: "repeat" },
  { key: "docs", label: "개념 문서", href: "/documents.html", need: "public", tab: true, icon: "book" },
  // 커뮤니티(문제별 토론방의 최근 글). 읽기가 비로그인까지 열려 있어 메뉴도 누구에게나 보인다.
  // 탭 없음: 다섯 칸을 학습 화면이 다 쓴다. 폰에서는 상단 바의 아이콘으로 간다.
  { key: "community", label: "커뮤니티", href: "/community.html", need: "public", icon: "message" },
  // 탭 라벨만 "나"로 줄인다 — 탭 다섯 칸에 "내 기록"은 안 들어간다
  { key: "me", label: "내 기록", href: "/me.html", need: "user", tab: true, icon: "user", tabLabel: "나" },
  // 마이페이지(계정) — 2026-09-08 신설. 탭 없음: 다섯 상한을 학습 화면이 다 쓴다.
  //
  // [왜 내 기록과 따로인가] 한 번은 내 기록 안에 넣었다가 갈랐다. 통계와 진도를 보러 온
  // 화면 끝에 탈퇴 폼이 달려 있었기 때문이다 — 설정 화면이 겪던 문제를 그대로 옮긴 셈이었다.
  // 지금은 셋이 각자 한 가지만 한다: 내 기록=학습 데이터, 마이페이지=계정, 설정=취향.
  { key: "mypage", label: "마이페이지", href: "/mypage.html", need: "user", icon: "user" },
  // 탭 없음: 다섯 상한을 지키느라 뺐다. 입구는 사이드바와 내 기록 화면 안에 있다
  { key: "settings", label: "설정", href: "/settings.html", need: "user", icon: "sliders" },
  // 관리 콘솔은 "다른 영역으로 나간다"는 뜻이라 화살표를 붙여 다른 메뉴와 구분한다.
  //
  // need:"admin"이라 <관리자에게만> 보인다. 일반 사용자에게는 이 항목 자체가 안 그려지고,
  // 주소를 직접 쳐도 AdminGateFilter가 404로 막는다(화면과 서버 두 겹).
  //
  // [자리를 맨 아래에서 맨 위로 옮겼다 — 2026-09-07]
  // 처음에는 "다른 방으로 나가는 문이지 이 화면의 메뉴가 아니다"라는 이유로 기둥
  // 맨 아래(spacer 뒤)에 뒀다. 분류로는 맞았지만 <쓰는 사람>을 못 봤다 — 관리자에게
  // 콘솔은 가끔 들르는 부록이 아니라 매일 들어가는 작업장이고(검수·제보가 쌓인다),
  // spacer 뒤는 화면 높이에 따라 위치가 달라져 눈이 매번 다시 찾아야 한다.
  // 맨 위는 어느 화면에서나 같은 자리다. "다른 방"이라는 뜻은 구분선과 ↗로 지킨다.
  { key: "admin", label: "관리 콘솔 ↗", href: "/admin/llm.html", need: "admin", icon: "wrench",
    badge: "adminBadge" },
];

/**
 * 화면을 감싸는 껍데기를 그린다 — 넓으면 위 헤더, 좁으면 위 얇은 바 + 아래 탭바.
 *
 * <p><b>[기둥에서 헤더로 — 2026-10-05]</b> 넓은 화면의 메뉴는 왼쪽 기둥이었다. 기둥은 메뉴가
 * 많은 도구에 맞는 틀인데 이 앱의 메뉴는 로그인해도 여덟, 비로그인은 셋이라, 화면 높이
 * 전체를 쓰는 기둥이 대부분 비어 있었다(사용자가 "제일 비어 보인다"고 짚은 곳). 메뉴를 위
 * 한 줄로 올리고 기둥이 쓰던 208px을 본문에 돌려줬다. 관리 콘솔은 기둥을 그대로 쓴다 —
 * 그쪽은 항목이 묶음째로 열 개가 넘는다(admin-shell.js).
 *
 * <p><b>[왜 HTML마다 안 적고 JS가 그리나]</b> 이 프로젝트는 빌드 도구도, head를 공유하는
 * 틀도 없다. 사이드바 마크업을 HTML 열몇 개에 복붙하면 화면이 하나 늘 때마다
 * <b>빠뜨릴 자리가 같이 는다</b>. 실제로 포커스 링 규칙이 한 화면에만 있던 일이 있었다.
 *
 * <p><b>[한 벌로 둘을 그린다]</b> 사이드바와 탭바를 같은 {@link MENUS}에서 만든다.
 * 둘을 따로 적으면 메뉴를 하나 더할 때 한쪽만 고치고 넘어가게 된다.
 *
 * <p><b>[본문을 감싸지 않는다]</b> 셸이 본문을 innerHTML로 감싸면 각 화면이 이미 잡아 둔
 * DOM 참조가 끊긴다. 대신 셸을 본문의 <b>형제</b>로 두고 CSS grid가 자리를 옮긴다 —
 * 마크업 순서와 화면 배치를 떼어놓는 것이 grid를 쓰는 이유다.
 *
 * <p><b>[비로그인도 셸을 본다]</b> 로그인·가입 화면에도 그린다. 예전에는 그 화면들도
 * 상단 바를 띄웠고, 없애면 "여기가 어디지"가 된다. 메뉴는 권한 필터가 알아서 줄인다.
 *
 * @param active MENUS의 key. 지금 화면을 굵게 표시한다. 해당 없으면 빈 문자열
 * @param title  폰 상단 바에 뜨는 화면 이름. 좁은 화면에는 기둥이 없어
 *               "지금 어디인지"를 말해 줄 자리가 여기밖에 없다
 */
/* 쓰기 요청에서 세션이 끝나면 화면은 그대로 두고 셸만 로그아웃 모양으로 다시 그린다(api.js onSessionExpired) */
let lastShellArgs = null;
window.addEventListener("csquiz:session-expired", () => {
  if (lastShellArgs) renderShell(lastShellArgs);
});

function renderShell({ active = "", title = "" } = {}) {
  lastShellArgs = { active, title };
  applyStoredTheme();
  applyStoredFontSize();

  const el = document.getElementById("shell");
  if (!el) return;

  const visible = MENUS.filter(m => hasRole(m.need));
  // 학습 메뉴 / 개인 메뉴 / 콘솔 — 사이드바에서 가로줄로 나뉘는 세 묶음.
  // 묶음을 key로 집어 나누는 이유: 순서만으로 나누면 MENUS에 항목을 끼워 넣을 때
  // 엉뚱한 묶음에 들어가고, 그 사고는 화면을 봐야만 보인다.
  // 내 것을 보는 화면 — 학습 행동과 성격이 다르다. 셋의 역할은 서로 겹치지 않는다:
  // me=학습 데이터, mypage=계정, settings=이 브라우저의 취향(MENUS의 mypage 주석).
  const PERSONAL = ["me", "mypage", "settings"];
  const study = visible.filter(m => !PERSONAL.includes(m.key) && m.key !== "admin");
  const personal = visible.filter(m => PERSONAL.includes(m.key));
  const console_ = visible.filter(m => m.key === "admin");

  // 탭바는 tab이 있는 것만, 그리고 다섯까지. slice는 안전장치다 —
  // 나중에 tab을 단 항목이 여섯 번째로 늘어도 탭바가 무너지지 않는다.
  const tabs = visible.filter(m => m.tab).slice(0, 5);

  /* 계정 영역의 <자리>가 로그인 여부로 갈린다 — 2026-09-08.
   *
   * 기둥 맨 아래는 "가장 덜 중요한 자리"라, 로그인한 사람의 아이디 표시에는 맞다.
   * 그런데 비로그인에게 그 자리에 놓인 것은 표시가 아니라 <이 화면에서 할 수 있는
   * 거의 유일한 행동> 둘이다(로그인·회원가입). 소개 화면에서 가장 중요한 것을 화면
   * 왼쪽 맨 아래 끝에 두고 있었던 셈이다.
   *
   * 성격이 다른 둘을 한 자리에 넣어 둔 것이 원인이라, 자리를 갈랐다.
   * 비로그인은 브랜드 바로 아래 — 눈이 처음 닿는 곳이고, 어느 화면에서나 같은 높이다
   * (맨 아래는 spacer 뒤라 화면 높이에 따라 위치가 달라진다. 관리 콘솔 링크를
   * 맨 아래에서 맨 위로 옮긴 것과 같은 이유다 — MENUS의 admin 항목 주석). */
  const anon = !isLoggedIn();


  el.innerHTML = `
    <!-- 반복 영역 건너뛰기 — 평소에는 화면 밖에 있다가 탭으로 초점을 받으면 나타난다.
         (KWCAG 5.1.2 · WCAG 2.4.1)

         [왜 필요한가] 키보드만 쓰는 사람은 화면을 옮길 때마다 메뉴 일고여덟 개를 탭으로
         지나야 본문에 닿는다. 화면 열 몇 개를 오가는 앱에서 그 비용은 매번 붙는다.
         랜드마크(main·nav)는 스크린리더에게만 우회로를 주고 <키보드만 쓰는 사람에게는
         아무 도움이 안 된다> — 그래서 링크가 따로 있어야 한다.

         [왜 셸이 그리나] 화면마다 손으로 넣으면 새 화면에서 반드시 빠뜨린다.
         셸은 모든 화면이 부르는 한 곳이라, 여기 있으면 빠질 자리가 없다. -->
    <a class="skip-link" href="#main">본문 바로가기</a>

    <header class="shell-top">
      <a class="brand" href="/">csquiz</a>
      ${title ? `<span class="shell-title">${escapeHtml(title)}</span>` : ""}
      <span class="spacer"></span>
      <!-- 좁은 화면에서 콘솔로 가는 <유일한> 입구다. 기둥은 숨겨지고, 아래 탭바는
           tab 속성이 있는 것만 담는데 콘솔에는 그것이 없다(다섯 칸을 학습 화면이
           다 쓴다). 그래서 폰에서 관리자는 주소를 직접 치는 수밖에 없었다.
           콘솔 쪽 띠에 있는 "← 학습 화면으로"와 짝이 되는 문이다. -->
      ${console_.length ? `<a class="shell-door" href="/admin/llm.html" aria-label="관리 콘솔">${icon("wrench")}<span class="door-text">&nbsp;관리</span><span id="adminBadge-door"></span></a>` : ""}
      <!-- 탭바에 자리를 못 얻은 메뉴(커뮤니티·마이페이지·설정)로 가는 길 — 2026-09-08.
           탭 다섯은 학습 화면이 다 쓰고, 기둥은 좁은 화면에서 숨는다. 그래서 그전에는
           내 기록 화면 본문에 입구를 뒀는데, 그건 <메뉴에 이미 있는 화면을 본문이 또
           가리키는> 모양이라 걷어냈다. 길을 내는 것은 셸의 일이다.
           글자 없이 아이콘만 두는 이유: 375px에서 브랜드·화면 이름과 함께 서야 한다.
           title로 이름을 준다(마우스 툴팁 겸 스크린리더 이름). -->
      ${[...study, ...personal].filter(m => !m.tab).map(m =>
        `<a class="shell-icon" href="${m.href}" title="${escapeHtml(m.label)}"
            aria-label="${escapeHtml(m.label)}">${icon(m.icon) || "•"}</a>`).join("")}
      ${anon ? "" : `<a class="shell-icon" href="/notifications.html" title="알림"
            aria-label="알림">${icon("bell")}<span id="notiBadge-top"></span></a>`}
      ${authAreaHtml()}
    </header>

    <!-- 넓은 화면의 헤더. 폰에서는 숨고 위의 얇은 바와 아래 탭바가 대신한다(style.css).
         왼쪽부터 브랜드 / 학습 메뉴 / (관리자면 콘솔 문) / 계정. 개인 메뉴 셋(내 기록·
         마이페이지·설정)은 계정 이름을 눌러 펴는 목록 안에 둔다 — 한 줄에 여덟을 늘어놓으면
         학습 메뉴 다섯이 그 사이에 묻힌다. -->
    <header class="shell-head">
      <div class="shell-head-inner">
        <a class="brand" href="/">csquiz</a>
        <nav class="shell-nav" aria-label="주 메뉴">${headLinks(study, active)}</nav>
        <span class="spacer"></span>
        ${console_.length ? `<a class="shell-door" href="/admin/llm.html">${icon("wrench")} 관리 콘솔<span id="adminBadge"></span></a>` : ""}
        <!-- 알림 종은 계정 메뉴 밖에 둔다. 메뉴 안에 넣으면 펴 보기 전에는 새 알림이 있는지 모른다. -->
        ${anon ? "" : `<a class="shell-bell" href="/notifications.html" title="알림"
              aria-label="알림">${icon("bell")}<span id="notiBadge"></span></a>`}
        ${anon ? `<div class="shell-head-auth">${authAreaHtml()}</div>` : accountMenuHtml(personal, active)}
      </div>
    </header>

    <!-- 푸터 — 모든 화면의 맨 아래(폰에서는 탭바 바로 위). 내용은 footerHtml 주석 참고. -->
    ${footerHtml()}

    <nav class="shell-tabs" aria-label="주 메뉴">
      ${tabs.map(m => `
        <a class="shell-tab${m.key === active ? " active" : ""}" href="${m.href}"
           ${m.key === active ? 'aria-current="page"' : ""}>
          <span class="ic">${icon(m.icon)}</span>${escapeHtml(menuLabel(m, true))}
          ${m.badge ? `<span id="${m.badge}-tab"></span>` : ""}
        </a>`).join("")}
    </nav>`;

  /* 건너뛰기 링크가 닿을 자리를 여기서 챙긴다.
   *
   * 화면마다 <main id="main">이라고 적게 하면 새 화면에서 반드시 빠뜨린다.
   * 셸은 모든 화면이 부르는 한 곳이므로 여기서 붙이면 빠질 자리가 없다.
   *
   * tabindex="-1"이 함께 필요하다. 없으면 브라우저에 따라 <스크롤만 내려가고 초점은
   * 메뉴에 남는다> — 그러면 다음 탭이 본문이 아니라 메뉴의 그다음 항목으로 간다.
   * -1이라 탭 순서에는 안 들어가고, 링크로 보낼 때만 초점을 받는다. */
  const main = document.querySelector("main");
  if (main) {
    if (!main.id) main.id = "main";
    main.setAttribute("tabindex", "-1");
    sessionExpiredNote(main);
  }

  // 정적 HTML에 박힌 그림 자리(<span data-icon="calendar">)를 채운다. HTML에서는 icon()을 부를 수 없다
  document.querySelectorAll("[data-icon]").forEach(el => { if (!el.firstChild) el.innerHTML = icon(el.dataset.icon); });

  loadReviewBadge();
  loadNotificationBadge();
  loadAdminBadge();
  loadFooterStats();
  loadNickname();
  wireAccountMenu();
  wireLogout();
}

/**
 * 세션이 끝나 새로 고친 화면이면 맨 위에 한 줄 알린다. 말 없이 로그아웃 모양으로 바뀌면
 * 무엇을 잘못 눌렀나 싶다. 한 번 보이고 지운다. 로그인 화면에서는 링크를 빼고 말만 둔다.
 */
function sessionExpiredNote(main) {
  let expired = false;
  try {
    expired = sessionStorage.getItem(SESSION_EXPIRED_KEY) === "1";
    sessionStorage.removeItem(SESSION_EXPIRED_KEY);
  } catch (e) { return; }
  if (!expired || main.querySelector(".session-note")) return;
  const link = location.pathname === "/login.html" ? "" : ` <a href="/login.html">다시 로그인</a>`;
  main.insertAdjacentHTML("afterbegin",
    `<div class="alert info session-note" role="status">로그인이 만료돼 로그아웃했어요.${link}</div>`);
}

/**
 * 헤더의 학습 메뉴 한 줄. 아이콘 없이 글자만 둔다 — 가로 한 줄에서는 그림이 글자 사이를
 * 벌려 놓기만 한다. 그림은 폰 탭바에서 쓴다(글자가 10px이라 그림이 표적 노릇을 한다).
 */
/**
 * "나" 구역의 사이드바 — 내 기록·풀이 이력·북마크·알림·계정·설정을 한곳에서 오간다(2026-10-17).
 *
 * <p>예전에는 이 화면들이 서로 이어지지 않았다. 마이페이지는 계정 일 넷을 한 줄로 쌓아 두었고,
 * 풀이 이력·북마크는 내 기록 화면 맨 아래 "열기" 단추로만 갔다. 관리 콘솔의 기둥처럼 묶어서
 * 어느 화면에서든 옆 화면으로 바로 간다. 계정 일 넷은 마이페이지 안에서 #주소로 하나씩 연다.
 *
 * <p>위 헤더 메뉴(MENUS)와 따로 둔다. 헤더는 앱 전체의 길이고, 이것은 "나" 구역 안의 길이다.
 * 오답노트는 링크만 둔다. 2026-10-20부터 복습 화면의 "틀린 문제" 목록이라 그 자리(#list)로 보낸다.
 */
const MY_MENUS = [
  { group: "학습", items: [
    { key: "me",            label: "내 기록",   href: "/me.html",            icon: "chart" },
    { key: "history",       label: "풀이 이력", href: "/history.html",       icon: "clock" },
    { key: "wrong",         label: "오답노트",  href: "/review.html#list",    icon: "noteX" },
    { key: "bookmarks",     label: "북마크",    href: "/bookmarks.html",     icon: "star" },
  ] },
  { group: "활동", items: [
    { key: "notifications", label: "알림",      href: "/notifications.html", icon: "bell" },
  ] },
  { group: "계정", items: [
    { key: "profile",       label: "프로필",    href: "/mypage.html#profile",  icon: "user" },
    { key: "password",      label: "비밀번호",  href: "/mypage.html#password", icon: "key" },
    { key: "recovery",      label: "복구 코드", href: "/mypage.html#recovery", icon: "shield" },
    { key: "leave",         label: "회원 탈퇴", href: "/mypage.html#leave",    icon: "logout" },
  ] },
  { group: "설정", items: [
    { key: "settings",      label: "화면 설정", href: "/settings.html",      icon: "sliders" },
  ] },
];

/**
 * "나" 사이드바를 #mySide에 그린다. 넓은 화면에서는 왼쪽 기둥, 좁으면 가로로 밀어 보는 한 줄이다.
 * 같은 화면 안에서 고르는 것(마이페이지의 #주소)도 있어, 고른 뒤 다시 부르면 표시만 옮긴다.
 *
 * @param active MY_MENUS의 key
 */
function renderMySide(active) {
  const el = document.getElementById("mySide");
  if (!el) return;
  el.innerHTML = MY_MENUS.map(g => `
    <div class="my-group">${escapeHtml(g.group)}</div>
    ${g.items.map(m => `
      <a class="my-link${m.key === active ? " active" : ""}" href="${m.href}" data-key="${m.key}"
         ${m.key === active ? 'aria-current="page"' : ""}>
        ${icon(m.icon)}<span>${escapeHtml(m.label)}</span>
      </a>`).join("")}`).join("");
  // 좁은 화면의 가로 줄에서는 고른 항목이 화면 밖에 있을 수 있다. 보이는 자리로 당겨 둔다
  el.querySelector(".my-link.active")?.scrollIntoView({ block: "nearest", inline: "center" });
}

function headLinks(items, active) {
  return items.map(m =>
    `<a class="shell-nav-link${m.key === active ? " active" : ""}" href="${m.href}"
        ${m.key === active ? 'aria-current="page"' : ""}>${escapeHtml(menuLabel(m))}${
        m.badge ? `<span id="${m.badge}"></span>` : ""}</a>`).join("");
}

/**
 * 푸터 — 이 사이트가 무엇인지 한 줄, 바로가기, 만든 곳.
 *
 * <p>화면이 끝났다는 표시이기도 하다. 본문이 짧은 화면은 내용 아래가 그냥 비어 있어서
 * "덜 만든 화면"처럼 보였다. 숫자 한 줄(문제·분야·문서 수)은 {@link loadFooterStats}가 채운다.
 *
 * <p>바로가기는 메뉴를 되풀이하지 않고 <b>비로그인도 갈 수 있는 곳</b>만 둔다. 문제 목록과
 * 복습은 로그인해야 열리는데, 화면 맨 아래에서 눌렀다가 로그인으로 튕기면 길을 잃는다.
 */
function footerHtml() {
  return `<footer class="shell-foot">
    <div class="shell-foot-inner">
      <div class="shell-foot-about">
        <div class="brand">csquiz</div>
        <div>CS 면접 문제를 매일 조금씩 풀고, 틀린 문제는 잊을 때쯤 다시 만나는 학습 사이트입니다.</div>
        <div id="footStats"></div>
      </div>
      <nav class="shell-foot-links" aria-label="바로가기">
        <span class="shell-foot-label">바로가기</span>
        <a href="/">${isLoggedIn() ? "오늘" : "소개"}</a>
        <a href="/documents.html">개념 문서</a>
        <a href="/community.html">커뮤니티</a>
      </nav>
      <div class="shell-foot-links">
        <span class="shell-foot-label">만든 곳</span>
        <a href="https://github.com/minsu0922/study_project" target="_blank" rel="noopener">GitHub 저장소 ↗</a>
        <span>백엔드 CS 개념을 하나씩 실증하며 만든 학습용 프로젝트</span>
      </div>
    </div>
  </footer>`;
}

/**
 * 푸터의 숫자 한 줄. 한 번 읽으면 이 탭이 열려 있는 동안 다시 묻지 않는다 —
 * 모든 화면이 푸터를 그리므로 그냥 두면 화면을 옮길 때마다 요청이 하나씩 는다.
 * 못 읽으면 줄을 비운다. 없어도 되는 정보다.
 */
async function loadFooterStats() {
  const el = document.getElementById("footStats");
  if (!el) return;
  const KEY = "csquiz_foot_stats";
  try {
    let s = JSON.parse(sessionStorage.getItem(KEY) || "null");
    if (!s) {
      s = await api("/api/stats");
      sessionStorage.setItem(KEY, JSON.stringify(s));
    }
    el.textContent = `문제 ${s.problemCount}개 · 분야 ${s.domainCount}개 · 개념 문서 ${s.documentCount}편`;
  } catch (e) { /* 숫자는 없어도 된다 */ }
}

/** 닉네임을 이 브라우저에 적어 두는 키. 로그아웃하면 지운다(api.js clearLogin). */
const NICKNAME_KEY = "csquiz_nickname";

/**
 * 헤더 오른쪽의 계정 메뉴 — 이름을 누르면 내 기록·마이페이지·설정·로그아웃이 펴진다.
 *
 * <p><b>이름은 닉네임이다.</b> 다른 사람에게 보이는 이름이 닉네임인데 본인 화면에는 로그인
 * 아이디만 보였다. 닉네임은 로그인 응답에 없어서 한 번 물어 와 적어 둔다({@link loadNickname}).
 * 아직 모르면 아이디를 먼저 보여 주고, 답이 오면 바꾼다.
 *
 * <p><b>details를 쓴다.</b> 여닫기가 브라우저 기본 동작이라 키보드(Enter·Space)와 스크린리더가
 * 그대로 동작한다. 바깥을 누르면 닫히는 것만 따로 붙인다({@link wireAccountMenu}).
 */
function accountMenuHtml(personal, active) {
  const name = escapeHtml(localStorage.getItem(NICKNAME_KEY) || localStorage.getItem(USERNAME_KEY) || "");
  return `<details class="shell-account">
    <summary><span id="accountName">${name}</span><span class="caret" aria-hidden="true">▾</span></summary>
    <div class="shell-account-menu">
      ${personal.map(m => `<a href="${m.href}"${m.key === active ? ' aria-current="page" class="active"' : ""}>${
        escapeHtml(menuLabel(m))}</a>`).join("")}
      <a href="#" data-action="logout">로그아웃</a>
    </div>
  </details>`;
}

/** 계정 메뉴 바깥을 누르거나 Esc를 누르면 닫는다. details만으로는 열린 채 남는다. */
function wireAccountMenu() {
  const menu = document.querySelector(".shell-account");
  if (!menu) return;
  document.addEventListener("click", e => { if (!menu.contains(e.target)) menu.open = false; });
  document.addEventListener("keydown", e => { if (e.key === "Escape") menu.open = false; });
}

/**
 * 닉네임을 한 번 물어 와 헤더에 적고 이 브라우저에 적어 둔다. 실패하면 아이디가 그대로 남는다.
 * 닉네임이 없는 옛 계정도 아이디가 남는다.
 */
async function loadNickname() {
  if (!isLoggedIn() || localStorage.getItem(NICKNAME_KEY)) return;
  try {
    const { nickname } = await api("/api/me/nickname");
    if (!nickname) return;
    localStorage.setItem(NICKNAME_KEY, nickname);
    const el = document.getElementById("accountName");
    if (el) el.textContent = nickname;
  } catch (e) { /* 이름은 없어도 메뉴는 쓸 수 있다 */ }
}

/**
 * 계정 영역 — 폰 상단 바와, 비로그인일 때의 헤더 오른쪽에 같은 것이 들어간다.
 *
 * <h2>로그아웃이 여기 없다 (2026-09-07)</h2>
 *
 * <p>예전에는 이 마크업에 로그아웃 링크가 들어 있었다. 그런데 이 함수를 셸이 <b>두 번</b>
 * 부른다(상단 바 · 기둥). 링크에 {@code id="logoutLink"}가 박혀 있었으므로 문서에 같은 id가
 * 둘이 됐고, {@code getElementById}는 그중 <b>먼저 나오는 상단 바 것</b>만 돌려준다.
 * 넓은 화면에서 상단 바는 {@code display:none}이라, <b>보이는 쪽 링크에는 아무 동작도
 * 안 붙어 있었다</b> — 눌러도 조용히 아무 일이 없었다. 설정 화면에는 같은 id가 셋이었다.
 *
 * <p>고치는 방법이 둘이었다. id를 자리마다 다르게 주고 배선을 늘리거나, <b>로그아웃을
 * 한 자리에만 두거나</b>. 뒤를 골랐고, 로그아웃은 설정 화면 안으로 들어갔다.
 *
 * <h2>다시 기둥으로 꺼냈다 (2026-09-08)</h2>
 *
 * <p>사용자가 "로그아웃 버튼이 안 보여 불편하다"고 했다. 맞는 지적이다 — 그 사이 로그아웃은
 * 설정에서 마이페이지로 한 번 더 옮겨 갔고, <b>어느 화면에서도 보이지 않는 동작</b>이 됐다.
 * 드물게 쓰는 동작인 것과 <b>찾을 수 없는 것</b>은 다르다.
 *
 * <p>2026-09-07에 뺐던 이유(같은 id 둘)는 <b>이미 사라졌다</b>. 배선이 id가 아니라
 * {@code data-action="logout"}을 <b>전부</b> 훑는 방식으로 바뀌어({@link #wireLogout}),
 * 자리가 몇 곳이든 다 동작한다. 그때의 결정은 그때의 구조에 맞는 것이었고, 구조가 바뀌었으니
 * 결정도 다시 본다.
 *
 * <p>지금 로그아웃은 <b>기둥 맨 아래</b>(아이디 바로 밑)와 마이페이지 두 곳에 있다.
 * 관리 콘솔은 제 띠에 따로 둔다.
 *
 * <p>아이디는 <b>마이페이지로 가는 링크</b>가 됐다. 좁은 화면에는 기둥이 없어 로그아웃이
 * 안 보이는데, 거기서는 "내 이름을 누르면 내 계정 화면"이 가장 익숙한 길이다.
 *
 * <p>비로그인 상태에서는 <b>회원가입이 주 버튼</b>이다. 처음 온 사람에게 이 자리에서
 * 가장 중요한 것이 그것인데, 예전에는 로그인과 나란한 테두리 버튼이라 무게가 같았다.
 */
function authAreaHtml() {
  const name = escapeHtml(localStorage.getItem(USERNAME_KEY) || "");
  if (isLoggedIn()) {
    // 폰 상단 바에만 쓰인다(넓은 화면은 accountMenuHtml). 자리가 좁아 긴 아이디는 잘리므로 title을 준다.
    return `<a class="user-email" href="/mypage.html" title="${name} — 마이페이지">${name}</a>`;
  }
  /* 지금 있는 화면으로 가는 링크는 빼고 그린다 — 2026-09-08.
   *
   * 가입 화면 왼쪽에 "회원가입" 버튼이 그대로 떠 있었다. 눌러도 제자리인 버튼인데,
   * 화면에서 가장 눈에 띄는 모양(꽉 찬 남색 판)을 하고 있어 <이 화면의 주 동작>처럼 보였다.
   * 정작 주 동작은 폼 아래 "가입하기"다. 같은 무게의 버튼 둘이 서로 다른 일을 하는 셈이었다.
   *
   * 감추기만 하고 "여기 있습니다" 표시를 따로 두지 않는 이유: 화면 제목(h1)이 이미 그 말을
   * 하고 있다. 두 자리에서 같은 말을 하면 다음에 제목을 고칠 때 한쪽만 고쳐진다. */
  const here = location.pathname;
  const login = here === "/login.html" ? "" : `<a href="/login.html">로그인</a>`;
  const signup = here === "/signup.html" ? "" : `<a href="/signup.html" class="btn">회원가입</a>`;
  return `${login}\n       ${signup}`;
}

/**
 * 로그아웃에 동작을 붙인다 — <b>{@code data-action="logout"}인 것 전부</b>.
 *
 * <p>id로 하나만 잡던 것을 속성으로 바꿨다. id는 문서에 하나여야 하는데 로그아웃이 놓이는
 * 자리가 여럿이라(설정 화면 · 관리 콘솔 띠) 규칙을 어기고 있었고, 그 대가로 <b>보이는
 * 버튼이 안 눌리는</b> 버그가 있었다({@link authAreaHtml} 주석).
 *
 * <p><b>두 번 걸지 않는다.</b> 설정 화면은 셸이 그려진 뒤 자기도 이 함수를 부른다.
 * 그 버튼은 정적 마크업이라 셸 차례에 이미 걸려 있어서, 표시가 없으면 리스너가 둘이 되고
 * 로그아웃 요청이 두 번 나간다. 걸어 둔 자리에 표를 남겨 두 번째를 건너뛴다.
 */
function wireLogout() {
  document.querySelectorAll('[data-action="logout"]').forEach(el => {
    if (el.dataset.logoutWired) return;
    el.dataset.logoutWired = "1";
    el.addEventListener("click", onLogout);
  });
}

/**
 * 로그아웃 본체.
 *
 * 복사해 두면 안 되는 코드다: 서버의 refresh 토큰 폐기가 빠진 사본이 생기면
 * "로그아웃했는데 서버에는 14일짜리 출입증이 살아 있는" 상태가 그쪽 화면에서만 생긴다.
 */
async function onLogout(e) {
  e.preventDefault();
  // 서버의 refresh 토큰을 먼저 폐기(로드맵 2) — 브라우저만 지우면 서버엔 14일짜리
  // 출입증이 살아 있는 셈이라, "로그아웃 = 서버에서도 회수"가 올바른 순서다.
  // 관리 화면 출입증 쿠키도 이 응답에서 함께 지워진다(AdminGateCookie).
  // refresh 토큰은 HttpOnly 쿠키라 여기서 읽을 수 없다 — 브라우저가 실어 보낸다.
  try {
    await fetch("/api/auth/logout", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(legacyRefreshBody()),
    });
  } catch (err) { /* 서버 폐기 실패해도 로컬 로그아웃은 진행(TTL이 안전망) */ }
  clearLogin();
  location.href = "/"; // 로그아웃 후 첫 화면으로
}

/**
 * 복습 메뉴 배지 — "오늘 복습할 문제 N개"를 메뉴에 작은 숫자로 표시한다.
 *
 * 이유: 간격 반복(로드맵 4)은 "때가 됐을 때 다시 보는 것"이 핵심이라, 사용자가
 * 복습 페이지에 일부러 들어가지 않아도 할 일이 있음을 어디서든 알 수 있어야 한다.
 * size=1로 요청하는 이유: 필요한 건 목록이 아니라 totalElements(개수)뿐이라
 * 본문 전송을 최소화한다. 실패는 조용히 무시 — 배지는 있으면 좋은 정보일 뿐,
 * 이것 때문에 페이지가 에러를 띄우면 주객전도다.
 */
async function loadReviewBadge() {
  if (!isLoggedIn()) return;
  try {
    const data = await api("/api/me/reviews/today?size=1");
    if (data.totalElements > 0) {
      const html = `<span class="nav-badge">${data.totalElements}</span>`;
      // 같은 숫자가 두 자리에 뜬다 — 넓은 화면은 사이드바, 좁은 화면은 탭바.
      // 둘 중 하나만 화면에 보이지만 어느 쪽인지는 CSS가 정하므로 여기서는 둘 다 채운다.
      ["reviewBadge", "reviewBadge-tab"].forEach(id => {
        const el = document.getElementById(id);
        if (el) el.innerHTML = html;
      });
    }
  } catch (e) { /* 배지 실패는 무시(위 주석) */ }
}

/** 알림 종의 안 읽은 수. 복습 배지와 같은 규칙 — 0이면 안 그리고, 실패는 조용히 넘긴다. */
async function loadNotificationBadge() {
  if (!isLoggedIn()) return;
  try {
    const { count } = await api("/api/me/notifications/unread-count");
    if (count > 0) {
      const html = `<span class="nav-badge">${count > 99 ? "99+" : count}</span>`;
      ["notiBadge", "notiBadge-top"].forEach(id => {
        const el = document.getElementById(id);
        if (el) el.innerHTML = html;
      });
    }
  } catch (e) { /* 배지 실패는 무시 */ }
}

/**
 * 관리 콘솔 배지 — "지금 들어갈 이유"를 학습 화면에서 알려 준다.
 *
 * <h2>왜 학습 화면에 다나</h2>
 *
 * <p>콘솔 <b>안</b>에는 이미 검수·제보 배지가 있다. 그런데 그건 <b>들어간 뒤에야</b>
 * 보인다 — 들어갈지 말지를 정할 때는 못 본다. 관리자는 학습자이기도 해서 하루 대부분을
 * 이쪽 화면에서 보내는데, 그동안 콘솔에 무엇이 쌓였는지 알 방법이 없었다.
 * 복습 배지가 "오늘 복습할 게 남았다"를 어느 화면에서든 알려 주는 것과 같은 이유다.
 *
 * <h2>무엇을 세나</h2>
 *
 * <p><b>사람이 판정해야 하는 것</b>만 센다 — 검수 대기(문제 초안 + 문서 초안)와
 * 제보 대기. 셋 다 "읽고 결정한다"는 같은 종류의 일이라 한 숫자로 묶어도 뜻이 흐려지지
 * 않는다.
 *
 * <p>주제 대기열은 <b>일부러 뺐다</b>. 그 값은 0일 때가 문제인데(생성이 멈춘다),
 * 그러면 "0이면 숨긴다"는 배지의 규칙과 뜻이 정반대가 된다. 한 배지에 방향이 다른 두
 * 신호를 섞으면 숫자가 커진 것이 좋은 소식인지 나쁜 소식인지 알 수 없어진다.
 * 그건 콘솔 안의 "주제 대기열" 배지가 따로 맡는다.
 *
 * <h2>비용</h2>
 *
 * <p>콘솔 배지와 같은 개수 API 하나만 부른다(2026-10-15 — 따로 셋을 부르던 것이 요청 한도를
 * 갉아먹었다). 관리자가 아니면 <b>한 번도</b> 안 부른다 — 일반 사용자에게는 이 링크 자체가
 * 그려지지 않기 때문이다. 실패는 조용히 넘긴다. 배지는 있으면 좋은 정보일 뿐, 이것 때문에
 * 학습 화면이 에러를 띄우면 주객전도다.
 */
async function loadAdminBadge() {
  if (!isAdmin()) return;
  let c;
  try { c = await api("/api/admin/badge-counts"); } catch (e) { return; }
  const 문제 = c.problems, 문서 = c.documents, 제보 = c.reports;
  const 합 = 문제 + 문서 + 제보;
  if (합 === 0) return;   // 0은 안 띄운다 — 늘 붙어 있으면 숫자가 신호이기를 그만둔다

  // 무엇으로 이루어진 숫자인지 마우스를 올리면 보이게 한다. 배지는 좁아서 한 숫자만
  // 들어가는데, 3이 "제보 3"인지 "검수 3"인지에 따라 갈 화면이 다르다.
  const 풀이 = `검수 대기 ${문제 + 문서} · 제보 대기 ${제보}`;
  const html = `<span class="nav-badge" title="${풀이}">${합}</span>`;
  // 넓은 화면은 기둥, 좁은 화면은 상단 바의 문. 어느 쪽이 보이는지는 CSS가 정하므로
  // 여기서는 둘 다 채운다(복습 배지와 같은 방식).
  ["adminBadge", "adminBadge-door"].forEach(id => {
    const el = document.getElementById(id);
    if (el) el.innerHTML = html;
  });
}

/* ═════════════════════════════════════════════════════════════════════
 * 사용자 설정 — 브라우저에만 저장한다 (2026-09-06)
 * ---------------------------------------------------------------------
 * [왜 서버가 아닌가] 이 값들(테마·글자 크기·퀴즈 기본값)은 <기기의 성질>이지 계정의
 * 성질이 아니다. 낮에 회사 모니터에서 라이트, 밤에 폰에서 다크가 자연스럽다.
 * 서버에 두면 기기를 옮길 때마다 도로 바뀐다.
 *
 * [대가] 브라우저 데이터를 지우면 사라진다. 그래서 설정 화면에 "지금 쓰는 브라우저에만
 * 저장됩니다"라고 적는다 — 사라지는 것이 버그로 보이지 않게.
 *
 * [기본값이 한 곳에 있다] 부르는 쪽마다 기본값을 적으면 "이 설정의 기본이 뭔가"의 답이
 * 여러 곳에 생기고, 하나만 고치면 화면마다 다르게 동작한다.
 *
 * [try/catch를 두르는 이유] 시크릿 모드나 사이트 데이터 차단에서는 localStorage에
 * <접근하는 것 자체>가 예외를 던진다. 설정을 못 읽는다고 앱이 멈추면 안 된다.
 * ═══════════════════════════════════════════════════════════════════ */
const PREF_DEFAULTS = {
  csquiz_theme: "auto",       // auto | light | dark
  csquiz_fontsize: "normal",  // small | normal | large
  csquiz_quizsize: "10",      // 자유 퀴즈 한 판의 문제 수
  csquiz_keyhint: "on",       // on | off — 보기 아래 숫자키 안내 줄
};

/** 저장된 값(없으면 기본값). 읽기가 실패해도 기본값으로 계속 간다. */
function getPref(key) {
  try {
    return localStorage.getItem(key) ?? PREF_DEFAULTS[key];
  } catch (e) {
    return PREF_DEFAULTS[key];
  }
}

/** 저장. 실패해도 조용히 넘어간다 — 이번 화면에는 이미 적용돼 있다. */
function setPref(key, value) {
  try { localStorage.setItem(key, value); } catch (e) { /* 저장 못 해도 진행 */ }
}

/**
 * 저장된 테마를 <html>에 붙인다.
 *
 * <p>"auto"는 <b>속성을 지우는 것</b>으로 표현한다. 값을 넣지 않으면 기기 설정을 보는
 * 미디어 쿼리가 살아나기 때문이다 — 즉 자동은 "아무것도 강제하지 않음"이다.
 *
 * <p>첫 그림이 번쩍이는 것(FOUC)을 막는 진짜 장치는 각 화면 {@code <head>}의 인라인
 * 한 줄이다(개편 마지막 단계). 이 함수는 그 뒤에 한 번 더 부르는 안전망이라,
 * head 한 줄을 빠뜨린 화면이 생겨도 늦게나마 맞는다.
 */
function applyStoredTheme() {
  try {
    const t = getPref("csquiz_theme");
    if (t === "dark" || t === "light") document.documentElement.dataset.theme = t;
    else delete document.documentElement.dataset.theme;
  } catch (e) { /* 기본(자동)으로 둔다 */ }
}

/**
 * 글자 크기 — <html>에 클래스를 붙이고 CSS가 <b>문제 지문만</b> 키운다.
 *
 * <p>본문 전체를 키우지 않는 이유: 메뉴·목록까지 커지면 한 화면에 들어가는 줄이 줄어
 * 오히려 읽기 나빠진다. 키워서 득을 보는 것은 오래 들여다보는 문제 지문이다.
 */
function applyStoredFontSize() {
  const v = getPref("csquiz_fontsize");
  document.documentElement.classList.remove("fs-small", "fs-large");
  if (v === "small") document.documentElement.classList.add("fs-small");
  if (v === "large") document.documentElement.classList.add("fs-large");
}
