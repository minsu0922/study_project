/* 소셜 로그인(docs/34) — 로그인·가입·닉네임·마이페이지가 함께 쓰는 버튼과 안내 문구.
 *
 * 구글에 다녀온 결과는 화면 주소의 ?social=로 온다(SocialLoginFlow). 토큰은 주소에 없다. */

const SOCIAL_LABEL = { GOOGLE: "Google" };

/* 구글이 정한 로고다. 색과 모양을 바꾸면 안 된다. */
const SOCIAL_LOGO = {
  GOOGLE: `<svg aria-hidden="true" width="20" height="20" viewBox="0 0 48 48"><path fill="#EA4335" d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"/><path fill="#4285F4" d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"/><path fill="#FBBC05" d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"/><path fill="#34A853" d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"/></svg>`,
};

const SOCIAL_RESULT = {
  cancelled: "Google 확인을 취소했어요.",
  failed: "Google에서 확인을 끝내지 못했어요. 다시 시도해 주세요.",
  unavailable: "지금은 Google 로그인을 쓸 수 없어요. 잠시 뒤 다시 시도해 주세요.",
  linked: "Google을 연결했어요. 이제 Google로도 로그인할 수 있어요.",
  taken: "그 Google 계정은 연결할 수 없어요. 다른 계정에 이미 연결돼 있거나, 이 계정에 다른 Google 계정이 연결돼 있어요.",
  mismatch: "이 계정에 연결된 Google 계정이 아니에요. 가입할 때 쓴 Google 계정을 골라 주세요.",
  confirmed: "본인 확인이 끝났어요. 5분 안에 탈퇴하기를 눌러 주세요.",
};

/** 다녀온 결과 이름. 없으면 null. 새로 고칠 때 같은 안내가 또 뜨지 않게 주소에서 지운다. */
function takeSocialResult() {
  const result = new URLSearchParams(location.search).get("social");
  if (result) history.replaceState(null, "", location.pathname + location.hash);
  return result;
}

/** 결과 안내 상자. 모르는 이름이면 빈 문자열이다. */
function socialResultHtml(result) {
  if (!Object.hasOwn(SOCIAL_RESULT, result ?? "")) return "";
  const tone = ["linked", "confirmed", "cancelled"].includes(result) ? "info" : "error";
  return `<div class="alert ${tone}">${SOCIAL_RESULT[result]}</div>`;
}

/**
 * 지금 쓸 수 있는 제공자의 버튼을 상자에 그리고 상자를 연다. 하나도 없으면 상자는 감춰 둔 채다.
 * 못 물어봐도 조용히 넘긴다 — 아이디로 하는 길은 그대로 있다.
 *
 * @param verb "계속하기" 같은 버튼 끝말
 * @returns 버튼을 그렸는가
 */
async function mountSocialButtons(box, verb) {
  try {
    const { providers } = await api("/api/auth/social");
    if (!providers.length) return false;
    box.querySelector(".social-buttons").innerHTML = providers.map(p =>
      `<a class="btn social-btn" href="/oauth2/authorization/${p.toLowerCase()}">${SOCIAL_LOGO[p]}<span>${SOCIAL_LABEL[p]}로 ${verb}</span></a>`).join("");
    box.hidden = false;
    return true;
  } catch (e) {
    return false;
  }
}
