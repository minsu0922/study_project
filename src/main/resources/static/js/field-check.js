/* 아이디·닉네임 칸의 오류 표시와 「쓸 수 있는지」 확인 — 가입(signup.html)과 소셜 가입의 닉네임 화면이 함께 쓴다.
 * 칸 id가 x면 xHint·xError·xOk 상자가 아래에 있어야 한다. */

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
