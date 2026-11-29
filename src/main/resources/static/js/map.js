/* 기술 지도(노선도) — GET /api/map (공개, 로그인했으면 내 진도가 실린다).
 * 왼쪽(좁은 화면은 위)에서 노선을 고르면 그 노선의 역이 모두 나온다. 환승은 역 아래 「갈아타기」로 잇는다.
 * 모든 노선과 환승을 한 그림에 그리는 안은 버렸다 — 통로와 점이 얽혀 어지럽다(설계 문서 2026-11-29). */

const STATE_LABEL = {
  none: "준비 중", unsolved: "아직 안 풂", partial: "푸는 중", done: "다 맞힘", open: "문서 있음",
};

let domains = [];
let links = [];
/** 주제 id → { topic, domain } */
const topicIndex = new Map();
let loggedIn = false;
let line = null;       // 고른 분야 코드
let selected = null;   // 펼친 주제 id

const $ = id => document.getElementById(id);
const lineColor = d => `var(--line-${d.colorNo})`;

/** 역 표시. done=검은 원에 체크, partial=반쪽, unsolved·open=빈 원, none=작은 원 */
function mark(state, x, y, c) {
  if (state === "none") {
    return `<circle cx="${x}" cy="${y}" r="5" style="fill:var(--card);stroke:${c || "var(--muted)"}" stroke-width="2"/>`;
  }
  const base = `<circle cx="${x}" cy="${y}" r="8" style="fill:${state === "done" ? "var(--text)" : "var(--card)"};stroke:var(--text)" stroke-width="2.6"/>`;
  if (state === "done") {
    return base + `<path d="M${x - 4} ${y + .2}l2.8 3.1 5-6.2" fill="none" style="stroke:var(--card)" stroke-width="2.1"/>`;
  }
  return state === "partial"
    ? base + `<path d="M${x} ${y - 7.5}A7.5 7.5 0 0 0 ${x} ${y + 7.5}Z" style="fill:var(--text)"/>` : base;
}

function stateIcon(state, size = 20, c) {
  return `<svg class="map-mark" width="${size}" height="${size}" viewBox="0 0 22 22" aria-hidden="true">${mark(state, 11, 11, c)}</svg>`;
}

/**
 * 주제 하나의 진도 상태.
 * 풀어 봤는데 하나도 못 맞혔으면 partial이다 — 손을 댄 주제와 안 댄 주제를 가르려는 것이다.
 */
function topicState(t) {
  if (t.documents.length === 0) return "none";
  if (t.attempted === 0 || t.problemTotal === 0) return "unsolved";
  return t.solved === t.problemTotal ? "done" : "partial";
}

/** 칠할 모양. 비로그인은 진도가 전부 0이라 넷으로 나누면 거짓이 된다 — 문서 있음/준비 중 둘만 쓴다 */
function lookOf(t) {
  const s = topicState(t);
  return loggedIn || s === "none" ? s : "open";
}

loadMap();

async function loadMap() {
  const message = $("message");
  showLoading(message);
  try {
    const data = await api("/api/map");
    // 만료 토큰이면 api()가 지우고 비로그인으로 답한다. 그래서 부른 뒤에 판정한다
    loggedIn = isLoggedIn();
    domains = data.domains || [];
    links = data.links || [];
    if (domains.length === 0) {
      showEmpty(message, "아직 노선도에 올릴 주제가 없어요.");
      return;
    }
    domains.forEach(d => d.topics.forEach(t => topicIndex.set(t.id, { topic: t, domain: d })));
    line = domains[0].code;
    renderLegend();
    $("mapSummary").textContent = `노선 ${domains.length}개, 역 ${topicIndex.size}개. 노선을 고르면 역이 모두 나와요.`;
    $("mapLayout").hidden = false;
    wire();
    draw();
  } catch (e) {
    showErrorAlert(message, e, "노선도를 불러오지 못했습니다");
  } finally {
    clearLoading(message);
  }
}

function renderLegend() {
  const looks = loggedIn ? ["done", "partial", "unsolved"] : ["open"];
  const el = $("mapLegend");
  el.innerHTML = looks.map(k => `<span>${stateIcon(k)}${STATE_LABEL[k]}</span>`).join("")
    + `<span><svg width="30" height="10" aria-hidden="true"><path d="M0 5H30" style="stroke:var(--muted)" stroke-width="8" stroke-dasharray="8 5"/></svg>공사 중(문서 준비 중)</span>`;
  el.hidden = false;
  if (!loggedIn) {
    $("message").innerHTML = `<div class="alert info">로그인하면 진도가 칠해집니다 <a href="/login.html">로그인하기</a></div>`;
  }
}

/** 노선 이름표·역 목록 제목 아래 숫자. 로그인이면 다 맞힌 역 수, 아니면 열린 역 수 */
function lineCount(d) {
  if (loggedIn) return `${d.topics.length}역 중 ${d.topics.filter(t => topicState(t) === "done").length}역 다 맞힘`;
  return `${d.topics.length}역 중 ${d.topics.filter(t => t.documents.length).length}역 열림`;
}

function draw() {
  $("mapPicks").innerHTML = domains.map(d => `<button type="button" data-line="${escapeHtml(d.code)}"
    aria-pressed="${d.code === line}" style="--c:${lineColor(d)}"><span>${escapeHtml(d.label)}</span>
    <small>${escapeHtml(lineCount(d))}</small></button>`).join("");
  renderBoard();
}

function renderBoard() {
  const d = domains.find(v => v.code === line), board = $("mapBoard");
  board.style.setProperty("--c", lineColor(d));
  board.innerHTML = `<h2>${escapeHtml(d.label)}</h2><p class="meta">${escapeHtml(lineCount(d))}</p>
    <ol class="map-stops">${d.topics.map(t => stopHtml(t, d)).join("")}</ol>`;
}

function stopHtml(t, d) {
  const look = lookOf(t), on = t.id === selected;
  const side = look === "none" ? "공사 중"
    : t.problemTotal === 0 ? "읽기"
      : loggedIn ? `${t.solved}/${t.problemTotal}` : `문제 ${t.problemTotal}`;
  return `<li class="map-stop${look === "none" ? " is-none" : ""}">${stateIcon(look, 22, "var(--c)")}
    <div><button type="button" class="map-stop-btn${on ? " is-on" : ""}" data-topic="${t.id}" aria-expanded="${on}"
      aria-label="${escapeHtml(`${t.shortName}, ${STATE_LABEL[look]}`)}"><span>${escapeHtml(t.shortName)}</span><i>${side}</i></button>
      ${on ? detailHtml(t, look) : ""}${transfersOf(t.id).map(transferHtml).join("")}</div></li>`;
}

function detailHtml(t, look) {
  const desc = t.description ? `<p>${escapeHtml(t.description)}</p>` : "";
  if (look === "none") return `<div class="map-more">${desc}<p class="meta">이 역의 문서는 준비 중이에요.</p></div>`;
  const num = t.problemTotal === 0 ? "아직 문제가 없어요"
    : loggedIn ? `${STATE_LABEL[look]} · ${t.problemTotal}문제 중 ${t.solved}문제 맞힘` : `문제 ${t.problemTotal}개`;
  // 입문편을 먼저 — 문서 화면의 차례와 같다
  const docs = [...t.documents].sort((a, b) => (a.edition === "ADVANCED") - (b.edition === "ADVANCED"));
  return `<div class="map-more">${desc}<p class="meta">${num}</p><ul class="map-docs">${docs.map(doc => {
    const adv = doc.edition === "ADVANCED";
    return `<li><a href="/document.html?slug=${encodeURIComponent(doc.slug)}">
      <span class="badge edition${adv ? " advanced" : ""}">${adv ? "심화편" : "입문편"}</span>
      <span>${escapeHtml(doc.title)}</span></a></li>`;
  }).join("")}</ul></div>`;
}

function transfersOf(id) {
  return links.filter(p => p.includes(id)).map(p => (p[0] === id ? p[1] : p[0])).filter(j => topicIndex.has(j));
}

function transferHtml(id) {
  const { topic: t, domain: d } = topicIndex.get(id);
  return `<button type="button" class="map-transfer" data-topic="${id}" data-go="1" style="--c2:${lineColor(d)}">
    갈아타기 <b>${escapeHtml(d.label)}</b> ${escapeHtml(t.shortName)}</button>`;
}

function wire() {
  $("mapLayout").addEventListener("click", e => {
    const btn = e.target.closest("[data-topic], [data-line]");
    if (!btn) return;
    const code = btn.dataset.line;
    if (code) {
      line = code;
      draw();
      // 다시 그려 사라진 단추 대신 새 단추로 초점을 옮긴다
      document.querySelector(`#mapPicks [data-line="${CSS.escape(code)}"]`)?.focus({ preventScroll: true });
      return;
    }
    const id = Number(btn.dataset.topic);
    const jump = !!btn.dataset.go;
    selected = !jump && selected === id ? null : id;
    line = topicIndex.get(id).domain.code;
    draw();
    const row = document.querySelector(`#mapBoard .map-stop-btn[data-topic="${id}"]`);
    row?.focus({ preventScroll: true });
    if (jump) row?.scrollIntoView({ block: "center", inline: "nearest" });
  });
}
