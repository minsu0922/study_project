/* 홈의 노선도 — 노선 하나를 크게 그리고, 고른 역의 문제와 문서로 보낸다(설계 2026-12-01-subway-home).
 * 모든 노선을 한 화면에 그리는 것은 map.html이 한다. 한 화면에 다 모으면 어지러워서 홈은 하나만 둔다. */

const HM_STATE = { FULL: "불이 다 켜졌어요", HALF: "반만 켜졌어요", NONE: "아직 어두워요", EMPTY: "문제를 준비하고 있어요", BUILD: "공사 중이에요" };
const HM_TALK = {
  FULL: "이 역은 환해요! 다음 역도 켜러 갈까요?", HALF: "남은 편만 풀면 이 역이 환해져요.", NONE: "한 편을 다 맞히면 불이 반 켜져요.",
  EMPTY: "글을 먼저 읽어 두면 좋아요.", BUILD: "새 역을 짓는 중이에요. 열리면 노선도에 나와요.",
};
const HM_MOOD = { FULL: "happy", HALF: "point", NONE: "hello", EMPTY: "focus", BUILD: "work" };

let hmLines = [];
let hmMe = null;
let hmLine = null;      // 고른 노선
let hmTopic = null;     // 고른 역

const hmLook = t => t.documents.length === 0 ? "BUILD" : t.light !== "NONE" ? t.light : t.problemTotal === 0 ? "EMPTY" : "NONE";
const hmOpen = d => d.topics.filter(t => t.light === "FULL" || t.problemTotal > 0);
const hmLit = d => d.topics.filter(t => t.light === "FULL").length;
/** 노선에서 처음 고를 역 — 아직 안 켜진 첫 역, 다 켰으면 첫 역 */
const hmFirst = d => hmOpen(d).find(t => t.light !== "FULL") || d.topics[0];

/** @param me GET /api/me/stations. 못 받았으면 null */
function startHomeMap(map, me, currentKey) {
  hmLines = map.domains;
  hmMe = me;
  if (hmLines.length === 0) return;
  document.getElementById("homeMap").hidden = false;
  if (!pickFromHash()) {
    const want = [me && me.lastLine, (currentKey || "").replace(/^domain:/, "")];
    hmLine = want.map(code => hmLines.find(d => d.code === code)).find(Boolean) || hmLines.find(d => hmOpen(d).length) || hmLines[0];
    hmTopic = hmFirst(hmLine);
  }
  renderHomeMap();
  wireHomeMap();
}

function pickFromHash() {
  const m = /^#([A-Z0-9_]+)-(-?\d+)$/.exec(decodeURIComponent(location.hash));
  const line = m && hmLines.find(d => d.code === m[1]);
  const topic = line && line.topics.find(t => t.id === Number(m[2]));
  if (!topic) return false;
  hmLine = line;
  hmTopic = topic;
  return true;
}

function renderHomeMap() {
  document.getElementById("hmTabs").innerHTML = hmLines.map(d => `
    <button type="button" data-line="${escapeHtml(d.code)}" aria-pressed="${d === hmLine}" style="--c:var(--line-${d.colorNo})">
      ${escapeHtml(d.label)} <span>${hmLit(d)}/${hmOpen(d).length}역</span></button>`).join("")
    + `<a href="/map.html">모든 노선 보기</a>`;
  drawLine();
  renderStation();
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
    return { x: g.x0 + g.dx * (row % 2 ? g.cols - 1 - col : col), y: 92 + row * g.row };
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
    html += `<button type="button" class="hm-stop is-${look.toLowerCase()}" data-topic="${t.id}" aria-pressed="${on}"
      style="left:${p.x}%;top:${p.y - g.r}px;width:${g.dx - 1}%" aria-label="${escapeHtml(`${t.shortName}, ${HM_STATE[look]}`)}"><i style="width:${g.r * 2}px;height:${g.r * 2}px"></i><span>${escapeHtml(t.shortName)}</span></button>`;
  });
  const here = at(topics.indexOf(hmTopic));
  html += `<div class="hm-train" aria-hidden="true" style="left:${here.x}%;top:${here.y - g.r}px"><div>${buuSvg(hmMe ? hmMe.level : "APPRENTICE", "hello")}</div></div>`;
  const build = topics.findIndex(t => hmLook(t) === "BUILD" && t !== hmTopic);
  if (build >= 0) {
    const p = at(build);
    html += `<div class="hm-work" aria-hidden="true" style="left:${p.x}%;top:${p.y - g.r}px">${buuSvg(hmMe ? hmMe.level : "APPRENTICE", "work")}</div>`;
  }
  box.style.setProperty("--c", `var(--line-${hmLine.colorNo})`);
  box.style.height = `${92 + (rows - 1) * g.row + 84}px`;
  box.innerHTML = html;
}

/** 이 역에서 다음에 풀 편 — 아직 다 못 맞힌 편 가운데 입문편이 먼저, 다 맞혔으면 첫 편 */
function nextEdition(t) {
  const docs = [...t.documents].sort((a, b) => (a.edition === "ADVANCED") - (b.edition === "ADVANCED"));
  return docs.find(d => d.problemTotal > 0 && d.solved < d.problemTotal) || docs.find(d => d.problemTotal > 0) || docs[0];
}

function renderStation() {
  const t = hmTopic, look = hmLook(t), k = hmLine.topics.indexOf(t);
  const prev = hmLine.topics[k - 1], next = hmLine.topics[k + 1], doc = nextEdition(t);
  const side = (o, mark, text) => o
    ? `<button type="button" data-topic="${o.id}" aria-label="${text} ${escapeHtml(o.shortName)}">${mark === "◀" ? "◀ " : ""}${escapeHtml(o.shortName)}${mark === "▶" ? " ▶" : ""}</button>`
    : `<span>${text === "앞 역" ? "출발역" : "종점"}</span>`;
  const editions = [...t.documents].sort((a, b) => (a.edition === "ADVANCED") - (b.edition === "ADVANCED")).map(d => {
    const pct = d.problemTotal ? Math.round(d.solved / d.problemTotal * 100) : 0;
    return `<div class="hm-ed"><b>${d.edition === "ADVANCED" ? "심화편" : "입문편"}</b>
      <span class="bar" role="progressbar" aria-label="${d.edition === "ADVANCED" ? "심화편" : "입문편"} 진도" aria-valuemin="0" aria-valuemax="${d.problemTotal}" aria-valuenow="${d.solved}"><i style="width:${pct}%"></i></span>
      <span class="num">${d.problemTotal ? `${d.solved} / ${d.problemTotal}` : "준비 중"}</span></div>`;
  }).join("");
  document.getElementById("hmSide").innerHTML = `
    <div class="sign" style="--c:var(--line-${hmLine.colorNo})">
      <span class="sign-line">${escapeHtml(hmLine.label)} 노선</span>
      <h2>${escapeHtml(t.shortName)}</h2><p>${HM_STATE[look]}${t.newProblems ? ` · 새 문제 ${t.newProblems}개` : ""}</p>
      <div class="sign-foot">${side(prev, "◀", "앞 역")}${side(next, "▶", "다음 역")}</div>
    </div>
    ${t.description ? `<p class="hm-desc">${escapeHtml(t.description)}</p>` : ""}
    <div class="hm-eds">${editions}</div>
    ${doc ? `<div class="hm-go">${t.problemTotal ? `<button type="button" data-solve="${escapeHtml(doc.slug)}">${look === "FULL" && !t.newProblems ? "다시 풀기" : "문제 풀기"}</button>` : ""}
      <a class="btn btn-outline" href="/document.html?slug=${encodeURIComponent(doc.slug)}">문서 읽기</a></div>` : ""}
    <div class="hm-buu">${buuSvg(hmMe ? hmMe.level : "APPRENTICE", HM_MOOD[look], hmMe ? hmMe.scarf : [])}<p>${HM_TALK[look]}</p></div>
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
    if (tab) {
      const line = hmLines.find(d => d.code === tab.dataset.line);
      choose(line, hmFirst(line));
      renderHomeMap();
      root.querySelector(`[data-line="${CSS.escape(line.code)}"]`).focus({ preventScroll: true });
    } else if (stop) {
      const id = Number(stop.dataset.topic), fromSide = stop.closest("#hmSide");
      choose(hmLine, hmLine.topics.find(t => t.id === id));
      // 다시 그리지 않고 표시만 옮겨야 열차가 미끄러져 간다
      moveTrain();
      renderStation();
      if (fromSide) document.querySelector(`#hmMap [data-topic="${id}"]`).focus({ preventScroll: true });
    } else if (solve) {
      goSolve(solve);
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

function moveTrain() {
  const box = document.getElementById("hmMap"), train = box.querySelector(".hm-train");
  box.querySelectorAll(".hm-stop").forEach(b => b.setAttribute("aria-pressed", String(Number(b.dataset.topic) === hmTopic.id)));
  const stop = box.querySelector(`[data-topic="${hmTopic.id}"]`);
  train.style.left = stop.style.left;
  train.style.top = stop.style.top;
}

/** 그 편의 문제는 분야 코스의 단계로 푼다. 단계 번호는 코스에 물어야 안다 */
async function goSolve(btn) {
  btn.disabled = true;
  const key = `domain:${hmLine.code}`;
  try {
    const course = await api(`/api/learning-paths/${encodeURIComponent(key)}`);
    const step = course.steps.find(s => s.documentSlug === btn.dataset.solve);
    if (!step) throw new Error("이 편의 문제를 찾지 못했어요");
    location.href = `/path.html?key=${encodeURIComponent(key)}&solve=${step.seq}`;
  } catch (e) {
    btn.disabled = false;
    showErrorAlert(document.getElementById("hmError"), e, "문제를 열지 못했습니다");
  }
}
