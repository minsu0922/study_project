/* 부엉이 기관사 부우 — 레벨(옷), 표정, 목도리를 받아 SVG를 만든다.
 * 그림 파일을 조합마다 두면 레벨 넷, 표정 여섯으로 24장이라 코드로 그린다.
 * 시안: https://claude.ai/artifact/WXUMEcSYzd5M38jNimjWLv (기관사 부우) */

const BUU_INK = "#14142e";
const BUU_BODY = "#5b57b0";
/** 서버의 StationLevel 이름과 같아야 한다 */
const BUU_LEVELS = ["APPRENTICE", "ASSISTANT", "DRIVER", "CHIEF"];
const BUU_LEVEL_NAMES = { APPRENTICE: "견습", ASSISTANT: "부기관사", DRIVER: "기관사", CHIEF: "수석 기관사" };
/* 직급마다 필요한 불 켠 역 수. 서버 StationLevel과 같다 — 부우 카드의 칸 수를 그리는 데만 쓴다 */
const BUU_LEVEL_FROM = { APPRENTICE: 0, ASSISTANT: 1, DRIVER: 5, CHIEF: 15 };

/**
 * 부우 카드의 안쪽 — 그림, 직급과 이름, 불 켠 역 수, 다음 직급까지 남은 칸. 마이페이지와 도장첩이 같이 쓴다.
 * 바깥 상자(section.mp-buu)는 부르는 쪽이 둔다.
 *
 * @param me  GET /api/me/stations
 * @param opt link: 오른쪽 위 링크 HTML, note: 맨 아래 한 줄(글자)
 */
function buuCardHtml(me, opt = {}) {
  const nick = localStorage.getItem(NICKNAME_KEY) || localStorage.getItem(USERNAME_KEY) || "";
  const nextName = BUU_LEVEL_NAMES[BUU_LEVELS[BUU_LEVELS.indexOf(me.level) + 1]];
  let lamps = "", next;
  if (me.nextLevelAt) {
    const from = BUU_LEVEL_FROM[me.level] ?? 0, total = me.nextLevelAt - from, on = me.litCount - from;
    lamps = `<div class="mp-lamps" aria-hidden="true">${Array.from({ length: total }, (_, i) => `<i class="${i < on ? "on" : ""}"></i>`).join("")}</div>`;
    next = `${me.nextLevelAt - me.litCount}역만 더 켜면 <b>${escapeHtml(nextName)}</b>가 돼요`;
  } else {
    next = "가장 높은 직급이에요. 노선을 다 켜서 목도리를 모아요";
  }
  return `<div class="mp-buu-pic" aria-hidden="true">${buuSvg(me.level, me.litCount ? "happy" : "hello", me.scarf)}</div>
    <div class="mp-buu-text"><span>${escapeHtml(BUU_LEVEL_NAMES[me.level] || "")} · ${escapeHtml(nick)}</span>
      <b>불 켠 역 ${me.litCount}곳</b>${lamps}<p>${next}</p>${opt.note ? `<p>${escapeHtml(opt.note)}</p>` : ""}</div>
    ${opt.link || ""}`;
}

/**
 * @param level 레벨 이름
 * @param mood  hello(기본) point(출발) happy(도착) oops(아차) focus(집중) work(공사)
 * @param scarf 다 켠 노선의 색 번호 배열(CSS 변수 --line-N)
 */
function buuSvg(level = "APPRENTICE", mood = "hello", scarf = []) {
  const lv = Math.max(0, BUU_LEVELS.indexOf(level));
  const coat = ["", "#3a6f9e", "#23225a", "#191838"][lv];
  const sleeve = ["#4b4794", "#4b4794", "#23225a", "#191838"][lv];
  const band = lv === 3 ? "#ffc94d" : lv === 1 ? "#8fb8d8" : "#5ee0d0";
  const metal = lv === 3 ? "#ffc94d" : "#e8ecf5";
  const glove = lv === 0 ? "#4b4794" : "#fff";
  const happy = mood === "happy", point = mood === "point", work = mood === "work";
  const line = n => `var(--line-${Number(n) || 1})`;
  const p = (d, fill, more = "") => `<path d="${d}" fill="${fill}" ${more}/>`;
  const c = (x, y, r, fill, more = "") => `<circle cx="${x}" cy="${y}" r="${r}" fill="${fill}" ${more}/>`;

  let s = p("M86 100 L74 44 L126 74 Z", BUU_BODY) + p("M214 100 L226 44 L174 74 Z", BUU_BODY)
    + p("M112 272 l-12 14 M120 272 v15 M128 272 l10 13 M172 272 l-10 13 M180 272 v15 M188 272 l12 14", "none", `stroke="#ffb238" stroke-width="9"`)
    + p("M150 70 C212 70 228 130 226 190 C224 250 194 276 150 276 C106 276 76 250 74 190 C72 130 88 70 150 70 Z", BUU_BODY);
  if (lv === 0) {
    s += p("M150 168 C190 168 202 200 198 232 C192 260 174 272 150 272 C126 272 108 260 102 232 C98 200 110 168 150 168 Z", "#d8d4ff")
      + p("M124 204 l10 10 l10 -10 M156 204 l10 10 l10 -10 M140 230 l10 10 l10 -10", "none", `stroke="${BUU_BODY}"`);
  } else {
    s += p("M75 180 Q150 208 225 180 C230 244 200 276 150 276 C100 276 70 244 75 180 Z", coat)
      + p("M128 194 L150 228 L172 194 Q150 200 128 194 Z", "#fff") + p("M150 228 V275", "none", `stroke-width="4"`);
    if (!scarf.length) s += p("M143 200 H157 L160 222 L150 232 L140 222 Z", "#5ee0d0", `stroke-width="4"`);
    if (lv > 1) s += [[128, 236], [172, 236], [130, 257], [170, 257]].map(([x, y]) => c(x, y, 6, metal, `stroke-width="3"`)).join("");
    if (lv === 3) s += p("M172 236 Q190 262 204 240", "none", `stroke="#ffc94d" stroke-width="4"`)
      + c(206, 238, 10, "#ffe9a8", `stroke-width="4"`) + p("M206 232 V238 L210 240", "none", `stroke-width="3"`);
  }
  if (happy) {
    s += p("M86 190 C48 172 26 128 36 96 C66 106 98 146 104 182 Z", sleeve) + p("M214 190 C252 172 274 128 264 96 C234 106 202 146 196 182 Z", sleeve)
      + c(36, 94, 13, glove) + c(264, 94, 13, glove);
  } else {
    s += p("M78 176 C52 190 50 238 70 256 C88 244 96 206 92 180 Z", sleeve);
    s += point ? p("M206 182 C232 158 252 152 276 152 L282 174 C258 182 236 204 212 212 Z", sleeve)
        + p("M286 158 L312 152", "none", `stroke-width="15"`) + p("M286 158 L311 152", "none", `stroke="${glove}" stroke-width="7"`) + c(282, 163, 14, glove)
      : p("M222 176 C248 190 250 238 230 256 C212 244 204 206 208 180 Z", sleeve);
  }
  if (lv === 3) s += p("M70 182 Q88 172 106 192 L96 206 Q84 196 72 200 Z", "#ffc94d", `stroke-width="4"`)
    + p("M230 182 Q212 172 194 192 L204 206 Q216 196 228 200 Z", "#ffc94d", `stroke-width="4"`);
  s += c(116, 126, 38, "#fff1c9") + c(184, 126, 38, "#fff1c9");
  s += happy ? p("M98 134 Q117 106 136 134 M164 134 Q183 106 202 134", "none", `stroke-width="7"`)
    : c(118, 128, 22, "#ffb238") + c(182, 128, 22, "#ffb238");
  if (mood === "focus") s += p("M80 114 A38 38 0 0 1 152 114 Z", "#4b4794") + p("M148 114 A38 38 0 0 1 220 114 Z", "#4b4794");
  s += p("M137 150 Q150 142 163 150 L150 176 Z", "#ff9d2e");
  if (lv > 0 && !work) {
    s += p("M88 82 C78 46 112 24 150 24 C188 24 222 46 212 82 Q150 62 88 82 Z", "#23225a") + p("M90 70 Q150 48 210 70 L212 86 Q150 64 88 86 Z", band)
      + p("M84 86 Q150 62 216 86 Q214 106 150 92 Q86 106 84 86 Z", BUU_INK) + c(150, 45, 11, metal, `stroke-width="4"`);
    if (lv === 3) s += p("M138 46 Q122 36 112 46 Q124 54 138 50 M162 46 Q178 36 188 46 Q176 54 162 50", "#ffc94d", `stroke-width="3"`);
    if (lv === 2) s += p("M90 64 Q150 40 210 64", "none", `stroke="#7a3f22" stroke-width="11"`) + c(122, 52, 21, "#9ff0e6") + c(178, 52, 21, "#9ff0e6")
      + p("M112 48 L122 40 M168 48 L178 40", "none", `stroke="#fff"`);
  }
  if (work) s += p("M92 84 C86 46 114 26 150 26 C186 26 214 46 208 84 Z", "#ffc91f") + p("M140 28 V80 M160 28 V80", "none", `stroke="#d99f00"`)
    + `<rect x="80" y="76" width="140" height="15" rx="7" fill="#ffc91f"/>` + c(150, 56, 15, "#fff")
    + p("M252 110 L238 246", "none", `stroke-width="15"`) + p("M252 110 L238 246", "none", `stroke="#a8713d" stroke-width="7"`)
    + p("M222 238 L256 242 L248 274 Q236 284 226 272 Z", "#b9c2cc");
  if (scarf.length) {
    const h = Math.max(8, Math.round(54 / scarf.length));
    s += p("M86 168 Q150 208 214 168 L220 190 Q150 232 80 190 Z", line(scarf[0]))
      + scarf.map((n, i) => `<rect x="98" y="${200 + i * h}" width="34" height="${h}" fill="${line(n)}" stroke-width="4"/>`).join("");
  }
  if (lv === 0 && !happy) s += c(64, 250, 38, "#ffe48a", `opacity=".45" stroke="none"`) + p("M52 234 Q64 214 76 234", "none")
    + `<rect x="47" y="234" width="34" height="40" rx="7" fill="#ffd45c"/>`;
  if (mood === "oops") s += p("M232 92 Q248 116 232 124 Q216 116 232 92 Z", "#7cc7f2", `stroke-width="4"`);

  const dx = point ? 6 : 0, dy = mood === "oops" ? 9 : 0;
  const eyes = happy ? "" : [118, 182].map(x => c(x + dx, 128 + dy, 14, BUU_INK) + c(x + 5 + dx, 122 + dy, 5, "#fff")).join("");
  return `<svg class="buu" viewBox="0 0 320 300" aria-hidden="true"><ellipse cx="150" cy="289" rx="78" ry="8" fill="#0b0b20" opacity=".25"/>
    <g stroke="${BUU_INK}" stroke-width="5" stroke-linejoin="round" stroke-linecap="round">${s}</g>${eyes}</svg>`;
}
