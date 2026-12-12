/* 홈의 노선도 — 노선 하나를 크게 그리고, 고른 역의 문제와 문서로 보낸다(설계 2026-12-01-subway-home).
 * 모든 노선을 한 화면에 그리는 것은 map.html이 한다. 한 화면에 다 모으면 어지러워서 홈은 하나만 둔다. */

const HM_STATE = { FULL: "불이 다 켜졌어요", HALF: "반만 켜졌어요", NONE: "아직 어두워요", EMPTY: "문제를 준비하고 있어요", BUILD: "공사 중이에요" };
const HM_TALK = {
  FULL: "이 역은 환해요! 다음 역도 켜러 갈까요?", HALF: "남은 편만 풀면 이 역이 환해져요.", NONE: "한 편을 다 맞히면 불이 반 켜져요.",
  EMPTY: "글을 먼저 읽어 두면 좋아요.", BUILD: "새 역을 짓는 중이에요. 열리면 노선도에 나와요.",
};
const HM_MOOD = { FULL: "happy", HALF: "point", NONE: "hello", EMPTY: "focus", BUILD: "work" };
/** 열린 지 이만큼 안 된 역에 「새 역」을 붙인다(설계 2026-12-02-new-station) */
const HM_FRESH_DAYS = 7;
/** 닫은 새 역 띠. 이 기기에서만 기억한다 — 다른 기기에서 한 번 더 보여도 해가 없다 */
const HM_SEEN_KEY = "csquiz_seen_stations";
/** 눌러 본 새 역. 띠를 닫은 것과 나눠 적는다 — 합치면 띠만 닫아도 안 눌러 본 역의 표시까지 사라진다 */
const HM_VISITED_KEY = "csquiz_visited_stations";

let hmLines = [];
let hmMe = null;
let hmLine = null;      // 고른 노선
let hmTopic = null;     // 고른 역

/* 자바 코드 노선(kind CODE)의 역은 문서가 없다. 문제가 생기면 열리고, 다 맞히면 켜진다. 반만 켜지는 단계는 없다 */
const hmLook = t => t.code ? (t.problemTotal === 0 ? "BUILD" : t.light === "FULL" ? "FULL" : "NONE")
  : t.documents.length === 0 ? "BUILD" : t.light !== "NONE" ? t.light : t.problemTotal === 0 ? "EMPTY" : "NONE";
const hmOpen = d => d.topics.filter(t => t.light === "FULL" || t.problemTotal > 0);
const hmLit = d => d.topics.filter(t => t.light === "FULL").length;
const hmVisited = new Set(readIds(HM_VISITED_KEY));
const hmFresh = t => !!t.openedAt && !hmVisited.has(t.id) && Date.now() - Date.parse(t.openedAt) < HM_FRESH_DAYS * 864e5;
const hmNew = `<em class="hm-new">새 역</em>`;
/** 노선에서 처음 고를 역 — 아직 안 켜진 첫 역, 다 켰으면 첫 역 */
const hmFirst = d => hmOpen(d).find(t => t.light !== "FULL") || d.topics[0];

/** @param me GET /api/me/stations. 못 받았으면 null */
function startHomeMap(map, me, currentKey) {
  hmLines = map.domains;
  hmLines.forEach(d => d.topics.forEach(t => { t.code = d.kind === "CODE"; }));
  hmMe = me;
  if (hmLines.length === 0) return;
  document.getElementById("homeMap").hidden = false;
  if (!pickFromHash()) {
    const want = [me && me.lastLine, (currentKey || "").replace(/^domain:/, "")];
    hmLine = want.map(code => hmLines.find(d => d.code === code)).find(Boolean) || hmLines.find(d => hmOpen(d).length) || hmLines[0];
    hmTopic = hmFirst(hmLine);
  }
  renderBanner();
  renderHomeMap();
  wireHomeMap();
}

function readIds(key) {
  try { return JSON.parse(localStorage.getItem(key)) || []; } catch (e) { return []; }
}

function addIds(key, ids) {
  try { localStorage.setItem(key, JSON.stringify([...new Set([...readIds(key), ...ids])].slice(-50))); } catch (e) { /* 못 적으면 다음에 한 번 더 보인다 */ }
}

/** 새 역을 눌러 봤다고 적는다. 이때부터 hmFresh가 거짓이다 */
function visit(t) {
  if (!hmFresh(t)) return;
  hmVisited.add(t.id);
  addIds(HM_VISITED_KEY, [t.id]);
}

/** 최근에 열린 역 가운데 가장 새것 하나를 노선도 위에 띄운다. 닫으면 지금 띠에 든 역은 다시 안 띄운다 */
function renderBanner() {
  const box = document.getElementById("hmNewBox"), seen = readIds(HM_SEEN_KEY);
  const fresh = hmLines.flatMap(d => d.topics.filter(t => hmFresh(t) && !seen.includes(t.id)).map(t => ({ d, t })))
    .sort((a, b) => Date.parse(b.t.openedAt) - Date.parse(a.t.openedAt));
  if (!fresh.length) { box.innerHTML = ""; return; }
  const { d, t } = fresh[0];
  const edText = t.code ? "코드 문제" : stationDocs(t).map(stationEditionName).join("·");
  box.innerHTML = `<section class="hm-newbar" aria-label="새 역 소식">
    <div class="hm-newbar-text"><b>${escapeHtml(d.label)} 노선에 새 역이 열렸어요</b>
      <span>${escapeHtml(t.shortName)} · ${edText}${t.problemTotal ? `, 문제 ${t.problemTotal}개` : ""}${fresh.length > 1 ? ` · 그 밖에 ${fresh.length - 1}곳` : ""}</span></div>
    <button type="button" data-new-go="${escapeHtml(d.code)}-${t.id}">가 보기</button>
    <button type="button" class="hm-newbar-x" data-new-close aria-label="새 역 소식 닫기">✕</button>
  </section>`;
  box.querySelector("[data-new-go]").addEventListener("click", () => {
    addIds(HM_SEEN_KEY, fresh.map(f => f.t.id));
    visit(t);
    choose(d, t);
    renderBanner();
    renderHomeMap();
    document.querySelector(`#hmMap [data-topic="${t.id}"]`).focus();
  });
  box.querySelector("[data-new-close]").addEventListener("click", () => {
    addIds(HM_SEEN_KEY, fresh.map(f => f.t.id));
    renderBanner();
    document.getElementById("hmTabs").querySelector("button").focus();
  });
}

function pickFromHash() {
  const m = /^#([A-Z0-9_]+)-(-?\d+)$/.exec(decodeURIComponent(location.hash));
  const line = m && hmLines.find(d => d.code === m[1]);
  const topic = line && line.topics.find(t => t.id === Number(m[2]));
  if (!topic) return false;
  visit(topic);   // 「역이 열렸어요」 알림은 이 주소로 들어온다
  hmLine = line;
  hmTopic = topic;
  return true;
}

function renderHomeMap() {
  // 칩은 한 줄이다. 켠 역 수는 고른 노선에만 단다 — 열한 개에 다 달면 줄이 넘치고 숫자만 어지럽게 반복됐다
  const tabs = document.getElementById("hmTabs");
  tabs.innerHTML = hmLines.map(d => `
    <button type="button" data-line="${escapeHtml(d.code)}" aria-pressed="${d === hmLine}" style="--c:var(--line-${d.colorNo})"
      aria-label="${escapeHtml(`${d.label}, ${hmLit(d)}/${hmOpen(d).length}역 켜짐`)}">
      <b class="hm-name">${escapeHtml(d.label)}</b>${d === hmLine ? `<span>${hmLit(d)}/${hmOpen(d).length}역</span>` : ""}${d.topics.some(hmFresh) ? hmNew : ""}</button>`).join("")
    // 넓은 화면의 고른 격자에서는 이 칸이 마지막 칸이 된다. 한 줄 밀기에서는 숨기고 줄 밖 링크(.hm-all)를 쓴다
    + `<a class="hm-all-cell" href="/map.html">모든 노선 보기 →</a>`;
  // 뒤쪽 노선을 고르고 들어오면(새 역 띠, 주소) 그 칩이 줄 밖에 숨지 않게 보이는 자리로 민다
  const on = tabs.querySelector('[aria-pressed="true"]');
  // 다 보이는 칩은 건드리지 않는다. 누를 때마다 줄이 움직이면 누른 자리가 손 밑에서 사라진다.
  // .hm-tabs가 relative라 offsetLeft는 줄 안 자리다. 오른쪽 32px은 흐리게 가린 자리라 안 보이는 셈 친다
  if (on && (on.offsetLeft < tabs.scrollLeft || on.offsetLeft + on.offsetWidth > tabs.scrollLeft + tabs.clientWidth - 32)) {
    tabs.scrollLeft = Math.max(0, on.offsetLeft - (tabs.clientWidth - on.offsetWidth) / 2);
  }
  wireTabScroll(tabs);
  drawLine();
  renderStation();
}

/**
 * 칩 줄 옆으로 밀기. 스크롤 막대를 숨겨서 마우스로는 밀 길이 없었다.
 * 양 끝 ‹ › 단추와 휠(세로 휠을 가로로 돌린다)로 민다. 손가락은 원래 밀린다.
 * 단추와 흐린 끝은 그쪽으로 더 볼 칩이 있을 때만 보인다.
 */
function wireTabScroll(tabs) {
  const row = tabs.closest(".hm-tabs-row");
  const btns = row.querySelectorAll("[data-scroll]");
  const sync = () => {
    const left = tabs.scrollLeft > 1, right = tabs.scrollLeft + tabs.clientWidth < tabs.scrollWidth - 1;
    btns[0].hidden = !left;
    btns[1].hidden = !right;
    tabs.classList.toggle("can-left", left);
    tabs.classList.toggle("can-right", right);
  };
  if (!tabs.dataset.wired) {
    tabs.dataset.wired = "1";
    tabs.addEventListener("scroll", sync, { passive: true });
    window.addEventListener("resize", sync);
    btns.forEach(b => b.addEventListener("click", () =>
      tabs.scrollBy({ left: Number(b.dataset.scroll) * tabs.clientWidth * 0.7, behavior: "smooth" })));
    tabs.addEventListener("wheel", e => {
      // 가로로 밀 자리가 없거나 이미 가로 휠이면(트랙패드) 그대로 둔다
      if (tabs.scrollWidth <= tabs.clientWidth || Math.abs(e.deltaX) > Math.abs(e.deltaY)) return;
      e.preventDefault();
      tabs.scrollLeft += e.deltaY;
    }, { passive: false });
  }
  sync();
}

/** 칸 수와 자리. 값은 노선도 칸의 백분율이다. edge는 꺾이는 선의 폭 */
function hmGrid(width, count) {
  const g = width >= 740 ? { cols: 6, x0: 13, dx: 14.8, edge: 10.5, row: 148, r: 17 }
    : width >= 520 ? { cols: 4, x0: 14, dx: 24, edge: 11, row: 136, r: 15 }
    : { cols: 3, x0: 22, dx: 28, edge: 18, row: 132, r: 14 };
  if (count > g.cols) return g;
  // 한 줄에 다 들어가는 짧은 노선은 가운데에 벌려 놓는다
  const dx = count > 1 ? Math.min(30, 74 / (count - 1)) : 30;
  return { ...g, cols: count, dx, x0: (100 - dx * (count - 1)) / 2 };
}

function drawLine() {
  const box = document.getElementById("hmMap"), topics = hmLine.topics, g = hmGrid(box.clientWidth, topics.length);
  const at = k => {
    const row = Math.floor(k / g.cols), col = k % g.cols;
    return { x: g.x0 + g.dx * (row % 2 ? g.cols - 1 - col : col), y: 44 + row * g.row };
  };
  const rows = Math.ceil(topics.length / g.cols), lastX = g.x0 + g.dx * (g.cols - 1);
  let html = "";
  for (let r = 0; r < rows; r++) {
    const a = at(r * g.cols), b = at(Math.min(topics.length, (r + 1) * g.cols) - 1);
    html += `<span class="hm-rail" style="left:${Math.min(a.x, b.x)}%;width:${Math.abs(a.x - b.x)}%;top:${a.y - 6}px"></span>`;
    if (r < rows - 1) html += `<span class="hm-bend ${r % 2 ? "left" : "right"}" style="left:${r % 2 ? g.x0 - g.edge : lastX}%;width:${g.edge}%;top:${a.y - 6}px;height:${g.row + 12}px"></span>`;
  }
  topics.forEach((t, k) => {
    const p = at(k), look = hmLook(t), on = t === hmTopic;
    const fresh = hmFresh(t), part = t.code && look === "NONE" && t.solved > 0;
    html += `<button type="button" class="hm-stop is-${look.toLowerCase()}${fresh ? " is-fresh" : ""}${part ? " is-part" : ""}" data-topic="${t.id}" aria-pressed="${on}"
      style="left:${p.x}%;top:${p.y - g.r}px;width:${g.dx - 1}%${part ? `;--p:${Math.round(t.solved / t.problemTotal * 360)}deg` : ""}" aria-label="${escapeHtml(`${t.shortName}, ${fresh ? "새 역, " : ""}${HM_STATE[look]}`)}"><i style="width:${g.r * 2}px;height:${g.r * 2}px"></i><span>${escapeHtml(t.shortName)}</span>${fresh ? hmNew : ""}</button>`;
  });
  box.style.setProperty("--c", `var(--line-${hmLine.colorNo})`);
  // 「새 역」 표시가 역 이름 아래에 한 줄 더 붙는다. 맨 아랫줄에서 잘리지 않게 자리를 둔다
  box.style.height = `${44 + (rows - 1) * g.row + 84 + (topics.some(hmFresh) ? 28 : 0)}px`;
  box.innerHTML = html;
}

/** 이 역에서 다음에 풀 편 — 아직 다 못 맞힌 편 가운데 앞 편(개념편·입문편·심화편 순)이 먼저, 다 맞혔으면 첫 편 */
function nextEdition(t) {
  const docs = stationDocs(t);
  return docs.find(d => d.problemTotal > 0 && d.solved < d.problemTotal) || docs.find(d => d.problemTotal > 0) || docs[0];
}

function renderStation() {
  const t = hmTopic, look = hmLook(t), k = hmLine.topics.indexOf(t);
  const prev = hmLine.topics[k - 1], next = hmLine.topics[k + 1], doc = nextEdition(t);  const side = (o, mark, text) => o
    ? `<button type="button" data-topic="${o.id}" aria-label="${text} ${escapeHtml(o.shortName)}">${mark === "◀" ? "◀ " : ""}${escapeHtml(o.shortName)}${mark === "▶" ? " ▶" : ""}</button>`
    : `<span>${text === "앞 역" ? "출발역" : "종점"}</span>`;
  const editions = t.code ? (t.problemTotal ? `<div class="hm-ed"><b>코드 문제</b>
      <span class="bar" role="progressbar" aria-label="코드 문제 진도" aria-valuemin="0" aria-valuemax="${t.problemTotal}" aria-valuenow="${t.solved}"><i style="width:${Math.round(t.solved / t.problemTotal * 100)}%"></i></span>
      <span class="num">${t.solved} / ${t.problemTotal}</span></div>` : "") : stationDocs(t).map(d => {
    const pct = d.problemTotal ? Math.round(d.solved / d.problemTotal * 100) : 0;
    return `<div class="hm-ed"><b>${stationEditionName(d)}</b>
      <span class="bar" role="progressbar" aria-label="${stationEditionName(d)} 진도" aria-valuemin="0" aria-valuemax="${d.problemTotal}" aria-valuenow="${d.solved}"><i style="width:${pct}%"></i></span>
      <span class="num">${d.problemTotal ? `${d.solved} / ${d.problemTotal}` : "준비 중"}</span></div>`;
  }).join("");
  document.getElementById("hmSide").innerHTML = `
    <div class="sign" style="--c:var(--line-${hmLine.colorNo})">
      <span class="sign-line">${escapeHtml(hmLine.label)} 노선</span>
      <h2>${escapeHtml(t.shortName)}</h2><p>${hmFresh(t) ? "새로 열린 역 · " : ""}${t.code && look === "NONE" && t.solved ? `${t.problemTotal}문제 중 ${t.solved}개를 맞혔어요` : HM_STATE[look]}${t.newProblems ? ` · 새 문제 ${t.newProblems}개` : ""}</p>
      <div class="sign-foot">${side(prev, "◀", "앞 역")}${side(next, "▶", "다음 역")}</div>
    </div>
    ${t.description ? `<p class="hm-desc">${escapeHtml(t.description)}</p>` : ""}
    <div class="hm-eds">${editions}</div>
    ${look === "BUILD" ? `<div class="hm-watch"><button type="button" data-watch aria-pressed="${t.watching}">${t.watching ? "알림을 받기로 했어요" : "열리면 알려 주세요"}</button>
      <p class="meta">${t.watching ? "다시 누르면 신청을 취소해요." : "역이 열리면 알림으로 알려 줘요."}</p></div>` : ""}
    ${t.code && t.problemTotal ? `<div class="hm-go"><button type="button" data-solve="">${look === "FULL" && !t.newProblems ? "다시 풀기" : t.solved ? "이어서 풀기" : "코드 문제 풀기"}</button></div>` : ""}
    ${doc ? `<div class="hm-go">${t.problemTotal ? `<button type="button" data-solve="${escapeHtml(doc.slug)}">${look === "FULL" && !t.newProblems ? "다시 풀기" : "문제 풀기"}</button>` : ""}
      <a class="btn btn-outline" href="/document.html?slug=${encodeURIComponent(doc.slug)}">문서 읽기</a></div>` : ""}
    <div class="hm-buu">${buuSvg(hmMe ? hmMe.level : "APPRENTICE", look === "BUILD" && t.watching ? "happy" : HM_MOOD[look], hmMe ? hmMe.scarf : [])}<p>${look === "BUILD" && t.watching ? "열리는 날 바로 알려 줄게요!" : t.code && look === "NONE" ? `${t.problemTotal}문제를 다 맞히면 불이 켜져요. 코드를 한 줄씩 따라가 봐요.` : HM_TALK[look]}</p></div>
    ${hmMe ? `<p class="hm-level"><b>${BUU_LEVEL_NAMES[hmMe.level]}</b> · 불 켠 역 ${hmMe.litCount}${hmMe.nextLevelAt ? ` · 다음까지 ${hmMe.nextLevelAt - hmMe.litCount}역` : ""}
      <a href="/stamps.html">도장첩</a></p>` : ""}
    <div id="hmError"></div>`;
}

function choose(line, topic) {
  hmLine = line;
  hmTopic = topic;
  history.replaceState(null, "", `${location.pathname}#${line.code}-${topic.id}`);
}

function wireHomeMap() {
  const root = document.getElementById("homeMap");
  root.addEventListener("click", e => {
    const tab = e.target.closest("[data-line]"), stop = e.target.closest("[data-topic]"), solve = e.target.closest("[data-solve]");
    const watch = e.target.closest("[data-watch]");
    if (tab) {
      const line = hmLines.find(d => d.code === tab.dataset.line);
      choose(line, hmFirst(line));
      renderHomeMap();
      root.querySelector(`[data-line="${CSS.escape(line.code)}"]`).focus({ preventScroll: true });
    } else if (stop) {
      const id = Number(stop.dataset.topic), fromSide = stop.closest("#hmSide");
      choose(hmLine, hmLine.topics.find(t => t.id === id));
      visit(hmTopic);
      // 다시 그리지 않고 표시만 옮겨야 열차가 미끄러져 간다
      moveTrain();
      renderStation();
      if (fromSide) document.querySelector(`#hmMap [data-topic="${id}"]`).focus({ preventScroll: true });
    } else if (solve) {
      goSolve(solve);
    } else if (watch) {
      toggleWatch(watch);
    }
  });
  window.addEventListener("hashchange", () => { if (pickFromHash()) renderHomeMap(); });
  let width = innerWidth;
  window.addEventListener("resize", () => {
    if (innerWidth === width) return;
    width = innerWidth;
    drawLine();
  });
}

/** 공사 중 역의 알림 신청과 취소 */
async function toggleWatch(btn) {
  const t = hmTopic, on = !t.watching;
  btn.disabled = true;
  try {
    await api(`/api/me/stations/${t.id}/watch`, { method: on ? "PUT" : "DELETE" });
    t.watching = on;
    renderStation();
    document.querySelector("#hmSide [data-watch]").focus();
  } catch (e) {
    btn.disabled = false;
    showErrorAlert(document.getElementById("hmError"), e, "알림 신청을 바꾸지 못했어요");
  }
}

/** 고른 역 표시를 옮기고, 그 역의 「새 역」을 뗀다. 고른 역은 역 이름이 어두운 띠로 바뀐다(aria-pressed) */
function moveTrain() {
  const box = document.getElementById("hmMap");
  box.querySelectorAll(".hm-stop").forEach(b => b.setAttribute("aria-pressed", String(Number(b.dataset.topic) === hmTopic.id)));
  const stop = box.querySelector(`[data-topic="${hmTopic.id}"]`), mark = stop.querySelector(".hm-new");
  if (!mark) return;
  mark.remove();
  stop.classList.remove("is-fresh");
  stop.setAttribute("aria-label", `${hmTopic.shortName}, ${HM_STATE[hmLook(hmTopic)]}`);
  const tabMark = document.querySelector('#hmTabs [aria-pressed="true"] .hm-new');
  if (tabMark && !hmLine.topics.some(hmFresh)) tabMark.remove();
}

/** 그 편의 문제는 분야 코스의 단계로 푼다. 코드 역은 자바 코드 코스의 단계 하나다. 단계 번호는 코스에 물어야 안다 */
async function goSolve(btn) {
  btn.disabled = true;
  const code = hmLine.kind === "CODE", key = code ? "code:java" : `domain:${hmLine.code}`;
  try {
    const course = await api(`/api/learning-paths/${encodeURIComponent(key)}`);
    const step = course.steps.find(s => code ? s.topicId === hmTopic.id : s.documentSlug === btn.dataset.solve);
    if (!step) throw new Error("이 편의 문제를 찾지 못했어요");
    location.href = `/path.html?key=${encodeURIComponent(key)}&solve=${step.seq}`;
  } catch (e) {
    btn.disabled = false;
    showErrorAlert(document.getElementById("hmError"), e, "문제를 열지 못했어요");
  }
}
