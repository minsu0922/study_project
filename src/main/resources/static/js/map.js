/* 기술 지도(노선도) — GET /api/map (공개, 로그인했으면 내 진도가 실린다).
 * 노선마다 선 하나에 모든 역과 이름을 그린다. 역을 누르면 그 노선 아래에 설명·문서·갈아타기가 펼쳐진다.
 * 환승은 상대 노선 색 네모와 「갈아타기」로만 보인다. 노선 사이를 선으로 이은 그림은 어지러워서 버렸다(설계 문서 2026-11-29). */

const STATE_LABEL = {
  none: "준비 중", unsolved: "아직 안 풂", partial: "푸는 중", done: "다 맞힘", open: "문서 있음",
};

let domains = [];
let links = [];
/** 주제 id → { topic, domain } */
const topicIndex = new Map();
let loggedIn = false;
let selected = null;   // 펼친 주제 id
/** 좁은 화면에서 펴 둔 분야 코드. 처음엔 다 접혀 있다 — 다 펴면 노선도가 3000px을 넘는다 */
const openLines = new Set();

const $ = id => document.getElementById(id);
const lineColor = d => `var(--line-${d.colorNo})`;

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

/** 이 역에서 갈아탈 수 있는 역들 */
function transfersOf(id) {
  return links.filter(p => p.includes(id)).map(p => (p[0] === id ? p[1] : p[0]))
    .filter(j => topicIndex.has(j)).map(j => topicIndex.get(j));
}

/** 역 표시. 환승역은 크게, 준비 중은 회색으로 작게 그린다 */
function dot(look, hub, c, x = 0, y = 0) {
  const r = hub ? 12 : 8;
  if (look === "none") {
    return `<circle cx="${x}" cy="${y}" r="${hub ? 9 : 6}" style="fill:var(--card);stroke:var(--muted)" stroke-width="2.5"/>`;
  }
  const edge = hub || look === "done" || look === "partial" ? "var(--text)" : c;
  let out = `<circle cx="${x}" cy="${y}" r="${r}" style="fill:${look === "done" ? "var(--text)" : "var(--card)"};stroke:${edge}" stroke-width="3"/>`;
  if (look === "done") {
    const k = r / 8;
    out += `<path d="M${x - 4 * k} ${y}l${2.9 * k} ${3.2 * k} ${5.1 * k} ${-6.2 * k}" fill="none" style="stroke:var(--card)" stroke-width="2.2"/>`;
  } else if (look === "partial") {
    out += `<path d="M${x} ${y - r}A${r} ${r} 0 0 0 ${x} ${y + r}Z" style="fill:var(--text)"/>`;
  }
  return out;
}

function dotIcon(look, hub, c) {
  return `<svg viewBox="-15 -15 30 30" aria-hidden="true">${dot(look, hub, c)}</svg>`;
}

/** 노선 이름 아래 숫자. 로그인이면 다 맞힌 역 수, 아니면 열린 역 수 */
function lineCount(d) {
  if (loggedIn) return `${d.topics.length}역 중 ${d.topics.filter(t => topicState(t) === "done").length}역 다 맞힘`;
  return `${d.topics.length}역 중 ${d.topics.filter(t => t.documents.length).length}역 열림`;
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
    renderLegend();
    selected = topicInHash();
    if (selected) openLines.add(topicIndex.get(selected).domain.code);
    wire();
    render();
    // 코스 줄이 노선도 위에 들어오며 밀리므로, 주소의 역으로는 코스까지 그린 뒤에 간다
    await loadCourses();
    if (selected) stopOf(selected).scrollIntoView({ block: "center", behavior: "instant" });
  } catch (e) {
    showErrorAlert(message, e, "노선도를 불러오지 못했습니다");
  } finally {
    clearLoading(message);
  }
}

function renderLegend() {
  const looks = loggedIn ? ["done", "partial", "unsolved"] : ["open"];
  const el = $("mapLegend");
  el.innerHTML = looks.map(k => `<span>${dotIcon(k, false, "var(--text)")}${STATE_LABEL[k]}</span>`).join("")
    + `<span>${dotIcon("none", false)}공사 중(문서 준비 중)</span><span>${dotIcon("open", true)}환승역(위 색은 갈아탈 노선)</span>`;
  el.hidden = false;
  if (!loggedIn) {
    $("message").innerHTML = `<div class="alert info">로그인하면 진도가 칠해집니다 <a href="/login.html">로그인하기</a></div>`;
  }
}

/* ── 주소 ── #NETWORK-1107처럼 펼친 역을 남긴다. 새로 고치거나 주소를 보내도 같은 역이 열린다 */
function topicInHash() {
  const id = Number((/-(\d+)$/.exec(location.hash) || [])[1]);
  return topicIndex.has(id) ? id : null;
}

/* ── 그리기 ── */
const PAD = 22;        // 꺾이는 선이 들어갈 양옆
const ROW_H = 96;      // 한 노선이 꺾였을 때 줄 사이. 위로 환승 점, 아래로 이름 두 줄이 들어간다
const FIRST_Y = 34;
const NAME_GAP = 12;   // 옆 이름과의 틈
const ruler = document.createElement("canvas").getContext("2d");

function textWidth(s) {
  return ruler.measureText(s).width;
}

/** 역 이름을 두 줄까지 나눈다. 띄어쓰기 가운데 두 줄 길이가 가장 고른 자리를 고른다 */
function nameLines(name) {
  const words = name.split(" ");
  let best = [name], width = textWidth(name);
  if (width <= 62) return { lines: best, width };
  for (let k = 1; k < words.length; k++) {
    const pair = [words.slice(0, k).join(" "), words.slice(k).join(" ")];
    const w = Math.max(...pair.map(textWidth));
    if (w < width) { best = pair; width = w; }
  }
  return { lines: best, width };
}

function render() {
  $("mapSummary").textContent = `노선 ${domains.length}개, 역 ${topicIndex.size}개. 역을 누르면 설명과 문서, 갈아탈 역이 나와요.`;
  const view = $("mapView");
  view.hidden = false;
  ruler.font = `700 13.5px ${getComputedStyle(document.body).fontFamily}`;
  // 좁은 화면은 노선 이름이 위로 올라가 선이 폭을 다 쓴다. CSS의 767px와 같아야 한다
  const wide = window.matchMedia("(min-width: 768px)").matches;
  const width = Math.max(240, view.clientWidth - 2 - (wide ? 182 : 0));
  const all = domains.every(d => openLines.has(d.code));
  view.innerHTML = `${courseHtml(Math.max(240, view.clientWidth - 2))}${wide ? "" : `<button type="button" class="btn-outline ml-all" data-all="${all ? "close" : "open"}">${all ? "모두 접기" : "모두 펴기"}</button>`}
    <div class="ml">${domains.map(d => lineHtml(d, width, wide)).join("")}</div>`;
}

function lineHtml(d, width, wide) {
  if (!wide && !openLines.has(d.code)) return `<section class="ml-line" style="--c:${lineColor(d)}">${plateHtml(d, wide)}</section>`;
  const start = wide ? 0 : PAD;
  const stops = layoutStops(d, width);
  const picked = selected && topicIndex.get(selected);
  const near = new Set(picked ? transfersOf(selected).map(o => o.topic.id) : []);
  let svg = `<path d="${linePath(stops, width, start)}" fill="none" style="stroke:var(--c)" stroke-width="8" stroke-linecap="round" stroke-linejoin="round"/>`;
  let html = "";
  stops.forEach(({ t, x, y, lines, pitch }) => {
    const look = lookOf(t), to = transfersOf(t.id), on = t.id === selected;
    svg += dot(look, to.length > 0, "var(--c)", x, y);
    // 갈아탈 노선의 색을 원 위에 찍는다. 이름은 펼친 칸에 글자로 나온다
    to.forEach((o, i) => {
      svg += `<rect x="${x - 5 + (i - (to.length - 1) / 2) * 13}" y="${y - 28}" width="10" height="10" style="fill:${lineColor(o.domain)}"/>`;
    });
    const label = `${t.shortName}, ${STATE_LABEL[look]}${to.length ? `, 갈아타기 ${to.map(o => o.domain.label).join(", ")}` : ""}`;
    html += `<button type="button" class="ml-stop${look === "none" ? " is-none" : ""}${on ? " is-on" : ""}${near.has(t.id) ? " is-near" : ""}" data-topic="${t.id}"
      aria-expanded="${on}" style="left:${x}px;top:${y - 14}px;width:${Math.round(pitch - 4)}px" aria-label="${escapeHtml(label)}"><span>${lines.map(escapeHtml).join("<br>")}</span></button>`;
  });
  const height = stops.length ? stops[stops.length - 1].y + 58 : 40;
  return `<section class="ml-line" style="--c:${lineColor(d)}">
    ${plateHtml(d, wide)}
    <div class="ml-strip" style="height:${height}px"><svg width="${width}" height="${height}" aria-hidden="true">${svg}</svg>${html}</div>
    ${picked && picked.domain === d ? infoHtml(selected) : ""}
  </section>`;
}

/** 노선 이름표. 좁은 화면에서는 노선을 접고 펴는 단추다 */
function plateHtml(d, wide) {
  const inner = `<span>${escapeHtml(d.label)}</span><small>${escapeHtml(lineCount(d))}</small>`;
  if (wide) return `<h2 class="ml-plate">${inner}</h2>`;
  return `<h2 class="ml-plate"><button type="button" data-fold="${escapeHtml(d.code)}" aria-expanded="${openLines.has(d.code)}">${inner}</button></h2>`;
}

/** 이름 길이만큼 자리를 주고, 폭을 넘으면 다음 줄로 꺾는다. 홀수 줄은 오른쪽에서 왼쪽으로 간다 */
function layoutStops(d, width) {
  const room = width - PAD * 2;
  const rows = [[]];
  let used = 0;
  d.topics.forEach(t => {
    const { lines, width: w } = nameLines(t.shortName);
    const pitch = Math.min(room, Math.max(54, w + NAME_GAP));
    if (rows[rows.length - 1].length && used + pitch > room) { rows.push([]); used = 0; }
    rows[rows.length - 1].push({ t, lines, pitch });
    used += pitch;
  });
  const out = [];
  rows.forEach((row, r) => {
    // 꺾이는 줄은 끝까지 채운다. 마지막 줄은 늘리지 않아야 역이 둘만 남아도 벌어지지 않는다
    const extra = r < rows.length - 1 ? (room - row.reduce((s, v) => s + v.pitch, 0)) / row.length : 0;
    let x = PAD;
    row.forEach(v => {
      const pitch = v.pitch + extra, center = x + pitch / 2;
      out.push({ ...v, x: Math.round(r % 2 ? width - center : center), y: FIRST_Y + r * ROW_H });
      x += pitch;
    });
  });
  return out;
}

function linePath(stops, width, start) {
  let path = "";
  stops.forEach((s, k) => {
    const prev = stops[k - 1];
    if (!prev) path = `M${start} ${s.y}H${s.x}`;
    else if (prev.y === s.y) path += `H${s.x}`;
    else {
      const side = prev.x > width / 2 ? 1 : -1, edge = side > 0 ? width - 8 : 8;
      path += `H${edge - side * 18}Q${edge} ${prev.y} ${edge} ${prev.y + 18}V${s.y - 18}Q${edge} ${s.y} ${edge - side * 18} ${s.y}H${s.x}`;
    }
  });
  return path;
}

function infoHtml(id) {
  const { topic: t } = topicIndex.get(id), look = lookOf(t);
  let body;
  if (look === "none") {
    body = `<p class="meta">이 역의 문서는 준비 중이에요.</p>`;
  } else {
    const num = t.problemTotal === 0 ? "아직 문제가 없어요"
      : loggedIn ? `${STATE_LABEL[look]} · ${t.problemTotal}문제 중 ${t.solved}문제 맞힘` : `문제 ${t.problemTotal}개`;
    // 입문편을 먼저 — 문서 화면의 차례와 같다
    const docs = [...t.documents].sort((a, b) => (a.edition === "ADVANCED") - (b.edition === "ADVANCED"));
    body = `<p class="meta">${num}</p><ul class="map-docs">${docs.map(doc => {
      const adv = doc.edition === "ADVANCED";
      return `<li><a href="/document.html?slug=${encodeURIComponent(doc.slug)}">
        <span class="badge edition${adv ? " advanced" : ""}">${adv ? "심화편" : "입문편"}</span><span>${escapeHtml(doc.title)}</span></a></li>`;
    }).join("")}</ul>`;
  }
  const near = transfersOf(id).map(o => `<button type="button" class="map-transfer" data-go="${o.topic.id}" style="--c2:${lineColor(o.domain)}">
    갈아타기 <b>${escapeHtml(o.domain.label)}</b> ${escapeHtml(o.topic.shortName)}</button>`).join("");
  return `<div class="map-info" id="mapInfo"><button type="button" class="map-info-close" data-close aria-label="닫기">✕</button>
    <h3>${escapeHtml(t.shortName)}</h3>${courseNote(id)}${t.description ? `<p>${escapeHtml(t.description)}</p>` : ""}${body}${near ? `<div class="map-go">${near}</div>` : ""}</div>`;
}

/* ── 고르기 ── */
const stopOf = id => document.querySelector(`.ml-stop[data-topic="${id}"]`);

/** 부드럽게 움직이면 다음 자리 계산이 움직이는 중의 값을 읽는다 */
const move = dy => window.scrollBy({ top: dy, behavior: "instant" });

/** @param jump 다른 노선으로 갈아타 그 역까지 화면을 옮긴다 */
function select(id, jump) {
  const anchor = id ?? selected;
  const before = stopOf(anchor)?.getBoundingClientRect().top;
  selected = id;
  const d = id && topicIndex.get(id).domain;
  if (d) openLines.add(d.code);
  // 역을 훑을 때마다 뒤로 가기가 쌓이지 않게 주소만 갈아 끼운다
  syncAddress();
  render();
  const stop = stopOf(anchor);
  if (!jump && before !== undefined) {
    // 위쪽에 펼쳐 있던 칸이 닫히면 누른 역이 밀려 올라간다. 밀린 만큼 되돌린다
    move(stop.getBoundingClientRect().top - before);
  }
  stop?.focus({ preventScroll: true });
  if (jump) stop?.scrollIntoView({ block: "center", behavior: "instant" });
  const info = $("mapInfo");
  if (info) {
    // 펼친 칸이 화면 아래로 넘치면 보이는 데까지 올린다. 누른 역이 위로 사라지지는 않게 한다
    const over = info.getBoundingClientRect().bottom + 80 - innerHeight;
    const spare = stop.getBoundingClientRect().top - 110;
    if (over > 0 && spare > 0) move(Math.min(over, spare));
  }
}

/** 접으면 그 노선에 펼쳐 둔 역도 닫는다 */
function foldLine(code) {
  if (openLines.has(code)) {
    openLines.delete(code);
    if (selected && topicIndex.get(selected).domain.code === code) clearSelected();
  } else {
    openLines.add(code);
  }
  const at = () => document.querySelector(`[data-fold="${CSS.escape(code)}"]`);
  const before = at().getBoundingClientRect().top;
  render();
  move(at().getBoundingClientRect().top - before);
  at().focus({ preventScroll: true });
}

function foldAll(open) {
  openLines.clear();
  if (open) domains.forEach(d => openLines.add(d.code));
  else clearSelected();
  render();
  document.querySelector("[data-all]")?.focus({ preventScroll: true });
}

function clearSelected() {
  selected = null;
  syncAddress();
}

/** 고른 코스와 펼친 역을 주소에 남긴다 */
function syncAddress() {
  const query = course ? `?course=${encodeURIComponent(course.summary.key)}` : "";
  const hash = selected ? `#${topicIndex.get(selected).domain.code}-${selected}` : "";
  history.replaceState(null, "", location.pathname + query + hash);
}

function wire() {
  $("mapView").addEventListener("click", e => {
    if (onCourseClick(e)) return;
    const fold = e.target.closest("[data-fold]"), all = e.target.closest("[data-all]");
    if (fold) { foldLine(fold.dataset.fold); return; }
    if (all) { foldAll(all.dataset.all === "open"); return; }
    const stop = e.target.closest(".ml-stop"), go = e.target.closest("[data-go]");
    if (stop) {
      const id = Number(stop.dataset.topic);
      select(id === selected ? null : id, false);   // 같은 역을 다시 누르면 접는다
    } else if (go) {
      select(Number(go.dataset.go), true);
    } else if (e.target.closest("[data-close]")) {
      select(null, false);
    }
  });
  window.addEventListener("hashchange", () => {
    selected = topicInHash();
    if (selected) openLines.add(topicIndex.get(selected).domain.code);
    render();
    if (selected) stopOf(selected).scrollIntoView({ block: "center" });
  });
  // 줄바꿈 자리가 폭에 달려 있어 폭이 바뀔 때만 다시 그린다
  let width = innerWidth;
  window.addEventListener("resize", () => {
    if (innerWidth === width) return;
    width = innerWidth;
    render();
  });
  // 글꼴이 늦게 오면 이름 폭이 달라진다
  document.fonts?.ready.then(render);
}
