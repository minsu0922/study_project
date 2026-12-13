/* 계정 입력 칸 — 가입·로그인·재설정·마이페이지가 함께 쓴다. 규칙은 서버(NicknameRule, PasswordRule)와 같다. */

/** 닉네임 칸에 형식 규칙을 건다. */
function applyNicknameRule(input) {
  Object.assign(input, { required: true, minLength: 2, maxLength: 12, pattern: "[가-힣A-Za-z0-9_]{2,12}",
    title: "2~12자의 한글·영문·숫자·밑줄(_)" });
}

const PASSWORD_RULES = {
  length: v => v.length >= 8,
  letter: v => /[A-Za-z]/.test(v),
  digit: v => /\d/.test(v),
};

/** 새 비밀번호로 쓸 수 없는 이유. 쓸 수 있으면 빈 문자열이다. */
function passwordProblem(value) {
  if (!Object.values(PASSWORD_RULES).every(ok => ok(value))) return "8자 이상, 영문과 숫자를 함께 넣어 주세요.";
  // 서버가 쓰는 BCrypt는 72바이트까지만 본다
  if (new TextEncoder().encode(value).length > 72) return "비밀번호가 너무 길어요. 영문은 72자, 한글은 24자까지 쓸 수 있어요.";
  return "";
}

/**
 * 새 비밀번호와 확인 칸. 규칙에 안 맞거나 서로 다르면 setCustomValidity로 제출을 막는다 —
 * 화면의 글과 브라우저의 판단이 같은 사실을 말하게 된다.
 * 서로 다르다는 말은 확인 칸에 손을 댄 뒤부터 한다. 아직 다 치지도 않은 사람을 나무라지 않는다.
 *
 * @param error 서로 다를 때 여는 상자
 * @returns 제출 직전에 한 번 더 보는 함수. 보내도 되면 true
 */
function wireNewPassword(pw, pw2, error) {
  let touched = false;
  function check() {
    const mismatch = pw2.value !== "" && pw.value !== pw2.value;
    pw.setCustomValidity(passwordProblem(pw.value));
    pw2.setCustomValidity(mismatch ? "비밀번호가 서로 달라요." : "");
    error.hidden = !(mismatch && touched);
    pw2.classList.toggle("invalid", mismatch && touched);
  }
  pw.addEventListener("input", check);
  pw2.addEventListener("input", () => { touched = true; check(); });
  return () => {
    touched = true;
    check();
    return pw.reportValidity() && pw2.reportValidity();
  };
}

/** 「비밀번호 보기」(#pwReveal) — 칸을 모두 함께 여닫는다. 하나만 열면 지금 보이는 것이 어느 칸인지 되묻게 된다. */
function wirePasswordReveal(...inputs) {
  document.getElementById("pwReveal").addEventListener("change", e =>
    inputs.forEach(el => { el.type = e.target.checked ? "text" : "password"; }));
}

/* [오류 표시와 「쓸 수 있는지」 확인] 칸 id가 x면 xHint·xError·xOk 상자가 아래에 있어야 한다. */

function showFieldError(fieldId, text) {
  const input = document.getElementById(fieldId);
  const box = document.getElementById(fieldId + "Error");
  // 미리 확인한 뒤 제출하는 사이에 남이 먼저 가져갈 수 있다. "쓸 수 있습니다"가 오류 옆에 남지 않게 한다.
  document.getElementById(fieldId + "Ok").hidden = true;
  document.getElementById(fieldId + "Hint").hidden = true;
  box.textContent = text;
  box.hidden = false;
  input.classList.add("invalid");
  input.setAttribute("aria-describedby", box.id);
  input.focus();
}

/* 한 칸의 오류·확인 표시를 모두 거둔다. */
function clearFieldMark(id) {
  document.getElementById(id + "Error").hidden = true;
  document.getElementById(id + "Ok").hidden = true;
  document.getElementById(id + "Hint").hidden = false;   // 결과가 사라지면 규칙 안내가 돌아온다
  document.getElementById(id).classList.remove("invalid");
}

/* [쓸 수 있는지 입력 도중에 확인한다]
 *
 * 전에는 "가입하기"를 눌러야 겹치는지 알 수 있었다. 아이디와 닉네임을 둘 다 고쳐야 하면
 * 두 번 제출해야 했고, 그때마다 인증 요청 제한(분당 5회)을 하나씩 썼다.
 *
 * - 치는 동안에는 0.5초 멈췄을 때만, 형식이 맞을 때만 묻는다. 두 글자째에 "4자 이상"을
 *   띄우면 아직 다 치지도 않은 사람을 나무라게 된다(비밀번호 확인 칸과 같은 판단).
 * - 칸을 떠날 때는 형식이 틀려도 묻는다. 그때는 다 쳤다는 뜻이라 이유를 알려 준다.
 * - 답이 오는 사이에 값이 바뀌었으면 그 답은 버린다. 늦게 온 옛 답이 지금 값 아래에 붙으면
 *   "쓸 수 있습니다"가 거짓이 된다.
 * - 확인이 실패해도(요청 제한, 서버 오류) 조용히 넘긴다. 제출하면 서버가 어차피 다시 본다.
 * - 커서는 옮기지 않는다. 다음 칸을 치고 있는 사람을 끌어오면 안 된다. */
const AVAILABLE_TEXT = { username: "쓸 수 있는 아이디예요.", nickname: "쓸 수 있는 닉네임이에요." };

function wireAvailability(id) {
  const input = document.getElementById(id);
  let timer = null;

  async function check(evenIfMalformed) {
    const value = input.value.trim();
    if (!value) return;
    if (!evenIfMalformed && !input.checkValidity()) return;
    try {
      const r = await api(`/api/auth/availability?${id}=${encodeURIComponent(value)}`);
      if (input.value.trim() !== value) return;   // 그 사이에 값이 바뀌었다
      clearFieldMark(id);
      const box = document.getElementById(id + (r.available ? "Ok" : "Error"));
      box.textContent = r.available ? "✓ " + AVAILABLE_TEXT[id] : r.reason;
      box.hidden = false;
      document.getElementById(id + "Hint").hidden = true;
      input.classList.toggle("invalid", !r.available);
    } catch (e) { /* 확인은 없어도 가입은 된다 */ }
  }

  input.addEventListener("input", () => {
    // 고치기 시작하면 표시를 거둔다 — 이미 바꾼 값 아래에 옛 결과가 남으면 지금 값의 결과인 줄 안다.
    clearFieldMark(id);
    clearTimeout(timer);
    timer = setTimeout(() => check(false), 500);
  });
  input.addEventListener("blur", () => { clearTimeout(timer); check(true); });
}
