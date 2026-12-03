/* 기술 노선도 — GET /api/map (공개, 로그인했으면 내 진도가 실린다).
 * 노선마다 선 하나에 모든 역과 이름을 그린다. 역을 누르면 그 노선 아래에 설명·이어지는 주제·문서가 펼쳐진다.
 * 이어지는 주제는 펼친 칸에서만 두 노선이 만나는 그림과 이유로 보인다. 역마다 표시를 얹거나 노선 사이를 이은 그림은 어지러워서 버렸다.
 * 문서가 없는 역은 숨긴다. 절반이 넘어서 늘 그리면 빈 노선도로 보인다. */

const STATE_LABEL = {
  none: "준비 중", noproblem: "문제 준비 중", unsolved: "아직 어두움", partial: "반 켜짐", done: "불 켜짐", open: "문서 있음",
};

let domains = [];
let links = [];
/** 주제 id → { topic, domain } */
const topicIndex = new Map();
let loggedIn = false;
let selected = null;   // 펼친 주제 id
let showNone = false;  // 문서를 준비 중인 역도 그릴지
/** 좁은 화면에서 펴 둔 분야 코드. 처음엔 다 펴 둔다 */
const openLines = new Set();

const $ = id => document.getElementById(id);
const lineColor = d => `var(--line-${d.colorNo})`;

/**
 * 주제 하나의 진도 상태. 판정은 서버가 한다(light). 편 하나를 마치면 반, 공개된 편을 다 마치면 켜진다.
 * 한번 켜진 역은 새 문제가 붙어도 켜져 있으므로 문제 수로 다시 재지 않는다.
 */
function topicState(t) {
  // 자바 코드 노선의 역은 문서가 없다. 문제가 있으면 열리고, 다 맞히면 켜진다
  if (t.code) return t.problemTotal === 0 ? "none" : t.light === "FULL" ? "done" : "unsolved";
  if (t.documents.length === 0) return "none";
  if (t.light === "FULL") return "done";
  if (t.problemTotal === 0) return "noproblem";
  return t.light === "HALF" ? "partial" : "unsolved";
}

/** 칠할 모양. 비로그인은 진도가 전부 0이라 진도로 나누면 거짓이 된다 — 문서 있음/준비 중 둘만 쓴다 */
function lookOf(t) {
  const s = topicState(t);
  return loggedIn || s === "none" ? s : "open";
}

const isReady = t => t.code ? t.problemTotal > 0 : t.documents.length > 0;

const shownTopics = d => showNone ? d.topics : d.topics.filter(isReady);

/** 숨긴 역을 열려 하면 준비 중인 역을 함께 켠다. 이어지는 주제로 건너가거나 주소로 올 때다 */
function ensureShown(id) {
  if (!id || showNone || isReady(topicIndex.get(id).topic)) return;
  showNone = true;
  renderLegend();
}

/** 이 역과 이어지는 역들. reason은 두 주제가 함께 다루는 장치 한 줄이다 */
function nearOf(id) {
  return links.filter(l => l.a === id || l.b === id)
    .map(l => ({ other: l.a === id ? l.b : l.a, reason: l.reason }))
    .filter(l => topicIndex.has(l.other))
    .map(l => ({ ...topicIndex.get(l.other), reason: l.reason }));
}

/** 역 표시. 준비 중은 흐린 점이다. hub는 펼친 칸의 그림에서 이어진 두 역을 크게 그릴 때만 쓴다 */
function dot(look, hub, c, x = 0, y = 0) {
  const r = hub ? 12 : 8;
  if (look === "none") {
    return `<circle cx="${x}" cy="${y}" r="${hub ? 9 : 4}" style="fill:var(--card);stroke:var(--border-strong)" stroke-width="2"/>`;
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

/** 노선 이름 아래 두 줄. 준비 중인 역은 세지 않는다 */
function lineCount(d) {
  const ready = d.topics.filter(isReady);
  if (ready.length === 0) return ["준비 중"];
  const sum = key => ready.reduce((s, t) => s + t[key], 0);
  const count = state => ready.filter(t => topicState(t) === state).length;
  const done = count("done"), partial = count("partial");
  const stops = loggedIn && done + partial > 0
    ? [done && `켜짐 ${done}`, partial && `반 켜짐 ${partial}`].filter(Boolean).join(", ") : `${ready.length}역`;
  return [stops, loggedIn ? `${sum("solved")} / ${sum("problemTotal")}문제` : `${sum("problemTotal")}문제`];
}

loadMap();

async function loadMap() {
  const message = $("message");
  message.innerHTML = "";
  showLoading(message);
  let data;
  try {
    data = await api("/api/map");
  } catch (e) {
    clearLoading(message);
    showErrorAlert(message, e, "노선도를 불러오지 못했어요");
    addRetry(message, e, loadMap);
    return;
  }
  try {
    // 만료 토큰이면 api()가 지우고 비로그인으로 답한다. 그래서 부른 뒤에 판정한다
    loggedIn = isLoggedIn();
    domains = data.domains || [];
    links = data.links || [];
    if (domains.length === 0) {
      showEmpty(message, "아직 노선도에 올릴 주제가 없어요.");
      return;
    }
    domains.forEach(d => d.topics.forEach(t => {
      t.code = d.kind === "CODE";
      topicIndex.set(t.id, { topic: t, domain: d });
    }));
    domains.forEach(d => openLines.add(d.code));
    selected = topicInHash();
    renderLegend();
    ensureShown(selected);
    if (!loggedIn) {
      message.innerHTML = `<div class="alert info">로그인하면 진도가 칠해져요 <a href="/login.html">로그인하기</a></div>`;
    }
    wire();
    render();
    // 코스 줄이 노선도 위에 들어오며 밀리므로, 주소의 역으로는 코스까지 그린 뒤에 간다
    await loadCourse();
    if (selected) stopOf(selected).scrollIntoView({ block: "center", behavior: "instant" });
  } catch (e) {
    showErrorAlert(message, e, "노선도를 불러오지 못했어요");
  } finally {
    clearLoading(message);
  }
}

function renderLegend() {
  // 비로그인은 진도가 없어 모양이 하나뿐이다. 준비 중인 역을 켰을 때만 설명한다
  const looks = loggedIn ? ["done", "partial", "unsolved"] : showNone ? ["open"] : [];
  if (showNone) looks.push("none");
  const none = [...topicIndex.values()].filter(v => !isReady(v.topic)).length;
  const el = $("mapLegend");
  el.innerHTML = looks.map(k => `<span>${dotIcon(k, false, "var(--text)")}${STATE_LABEL[k]}</span>`).join("")
    + (none ? `<label><input type="checkbox" id="showNone"${showNone ? " checked" : ""}>준비 중인 역 ${none}개도 보기</label>` : "");
  el.hidden = !el.innerHTML;
}

/** 오류 칸에 「다시 시도」를 단다. 로그인해야 풀리는 오류면 달지 않는다 */
function addRetry(box, error, again) {
  if (error.needLogin) return;
  const btn = document.createElement("button");
  btn.type = "button";
  btn.className = "btn-sm btn-outline map-retry";
  btn.textContent = "다시 시도";
  btn.addEventListener("click", () => { btn.disabled = true; again(); });
  box.querySelector(".alert").append(btn);
}

/* ── 주소 ── #NETWORK-1107처럼 펼친 역을 남긴다. 주제 없는 문서의 역은 번호가 음수다(#NETWORK--288). 새로 고치거나 주소를 보내도 같은 역이 열린다 */
function topicInHash() {
  const id = Number((/-(-?\d+)$/.exec(location.hash) || [])[1]);
  return topicIndex.has(id) ? id : null;
}

/* ── 그리기 ── */
const PAD = 22;        // 꺾이는 선이 들어갈 양옆
const ROW_H = 96;      // 한 노선이 꺾였을 때 줄 사이. 아래로 이름 두 줄, 코스 줄은 위로 색 네모가 들어간다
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
  const view = $("mapView");
  view.hidden = false;
  // .ml-stop의 --fs-2와 같은 크기로 재야 이름이 안 겹친다
  const px = parseFloat(getComputedStyle(document.documentElement).fontSize) * .8125;
  ruler.font = `700 ${px}px ${getComputedStyle(document.body).fontFamily}`;
  // 좁은 화면은 노선 이름이 위로 올라가 선이 폭을 다 쓴다. CSS의 767px와 같아야 한다
  const wide = window.matchMedia("(min-width: 768px)").matches;
  const width = Math.max(240, view.clientWidth - 2 - (wide ? 182 : 0));
  const all = domains.every(d => openLines.has(d.code));
  view.innerHTML = `${courseHtml(Math.max(240, view.clientWidth - 2))}${wide ? "" : `<button type="button" class="btn-outline ml-all" data-all="${all ? "close" : "open"}">${all ? "모두 접기" : "모두 펴기"}</button>`}
    <div class="ml">${domains.map(d => lineHtml(d, width, wide)).join("")}</div>`;
}

/** 누른 자리와 상관없이 다시 그릴 때 쓴다(폭 변화, 글꼴·코스 도착). 초점이 있던 단추로 되돌린다 */
function redraw() {
  const view = $("mapView"), el = document.activeElement;
  const keyOf = e => e.tagName + JSON.stringify(e.dataset) + (e.getAttribute("href") || "");
  const key = view.contains(el) ? keyOf(el) : null;
  render();
  if (key) [...view.querySelectorAll("button, a")].find(e => keyOf(e) === key)?.focus({ preventScroll: true });
}

function lineHtml(d, width, wide) {
  if (!wide && !openLines.has(d.code)) return `<section class="ml-line" style="--c:${lineColor(d)}">${plateHtml(d, wide)}</section>`;
  const start = wide ? 0 : PAD;
  const stops = layoutStops({ topics: shownTopics(d) }, width);
  const picked = selected && topicIndex.get(selected);
  const near = new Set(picked ? nearOf(selected).map(o => o.topic.id) : []);
  let svg = `<path d="${linePath(stops, width, start)}" fill="none" style="stroke:var(--c)" stroke-width="8" stroke-linecap="round" stroke-linejoin="round"/>`;
  let html = "";
  stops.forEach(({ t, x, y, lines, pitch }) => {
    const look = lookOf(t), to = nearOf(t.id), on = t.id === selected;
    svg += `<g data-dot="${t.id}">${dot(look, false, "var(--c)", x, y)}</g>`;
    const label = `${t.shortName}, ${STATE_LABEL[look]}${to.length ? `, 이어지는 주제 ${to.map(o => o.domain.label).join(", ")}` : ""}`;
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
  const inner = `<span>${escapeHtml(d.label)}</span><small>${lineCount(d).map(escapeHtml).join("<br>")}</small>`;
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

/** 입문편을 먼저 — 문서 화면의 차례와 같다 */
const docsOf = t => [...t.documents].sort((a, b) => (a.edition === "ADVANCED") - (b.edition === "ADVANCED"));
const docUrl = doc => `/document.html?slug=${encodeURIComponent(doc.slug)}`;

function infoHtml(id) {
  const { topic: t, domain } = topicIndex.get(id), look = lookOf(t);
  let body;
  if (look === "none") {
    body = `<p class="meta">${t.code ? "이 역의 코드 문제는 준비 중이에요." : "이 역의 문서는 준비 중이에요."}</p>`;
  } else if (t.code) {
    body = `<p class="meta">${loggedIn ? `${t.light === "FULL" ? "불 켜짐 · " : ""}${t.problemTotal}문제 중 ${t.solved}문제 맞힘` : `문제 ${t.problemTotal}개`}</p>
      <ul class="map-docs"><li><a href="/#${encodeURIComponent(domain.code)}-${t.id}"><span class="badge">코드</span><span>코드 문제 ${t.problemTotal}개</span><b>문제 풀기</b></a></li></ul>`;
  } else {
    const num = t.problemTotal === 0 ? "이 역의 문제는 준비 중이에요"
      : loggedIn ? `${STATE_LABEL[look]}${t.litAt ? ` (${shortDay(t.litAt.slice(0, 10))})` : ""} · ${t.problemTotal}문제 중 ${t.solved}문제 맞힘${
        t.newProblems ? ` · 새 문제 ${t.newProblems}개` : ""}` : `문제 ${t.problemTotal}개`;
    body = `<p class="meta">${num}</p><ul class="map-docs">${docsOf(t).map(doc => {
      const adv = doc.edition === "ADVANCED";
      return `<li><a href="${docUrl(doc)}">
        <span class="badge edition${adv ? " advanced" : ""}">${adv ? "심화편" : "입문편"}</span><span>${escapeHtml(doc.title)}</span><b>문서 읽기</b></a></li>`;
    }).join("")}</ul>`;
  }
  return `<div class="map-info" id="mapInfo"><button type="button" class="map-info-close" data-close aria-label="닫기">✕</button>
    <h3>${escapeHtml(t.shortName)}</h3>${courseNote(id)}${t.description ? `<p>${escapeHtml(t.description)}</p>` : ""}${nearHtml(id)}${body}</div>`;
}

/* ── 이어지는 주제 ── 설명 바로 아래에 둔다. 문서 목록 뒤에 두면 펼친 칸을 끝까지 내려야 보여서 거의 안 읽혔다 */
function nearHtml(id) {
  const to = nearOf(id);
  if (to.length === 0) return "";
  const wide = window.matchMedia("(min-width: 768px)").matches;
  return `<div class="mn"><h4>이어지는 주제 <span class="mn-count">${to.length}</span></h4><div class="mn-list">${to.map(o => `<article>${jointSvg(id, o, wide)}
    ${o.reason ? `<p>${escapeHtml(o.reason)}</p>` : ""}
    <div class="mn-go"><button type="button" data-go="${o.topic.id}" style="--k:${lineColor(o.domain)}">${escapeHtml(o.topic.shortName)} 보기</button>${nearDocs(o.topic)}</div></article>`).join("")}</div></div>`;
}

function nearDocs(t) {
  if (t.documents.length === 0) return `<span class="meta">문서 준비 중</span>`;
  return docsOf(t).map(doc => `<a href="${docUrl(doc)}" aria-label="${escapeHtml(`${doc.title} ${doc.edition === "ADVANCED" ? "심화편" : "입문편"} 읽기`)}">${
    doc.edition === "ADVANCED" ? "심화편" : "입문편"} 읽기</a>`).join("");
}

/** 두 노선을 앞뒤 역까지 잘라 그리고 이어진 두 역을 세로로 잇는다 */
function jointSvg(id, other, wide) {
  const me = topicIndex.get(id), upper = 56, lower = 124, w = wide ? 400 : 250, x = w / 2;
  return `<svg viewBox="0 0 ${w} 186" role="img" aria-label="${escapeHtml(`${me.topic.shortName} 역과 ${other.topic.shortName} 역이 이어짐`)}">
    ${linePiece(me, upper, true, w, wide)}${linePiece(other, lower, false, w, wide)}
    <path d="M${x} ${upper}V${lower}" style="stroke:var(--text)" stroke-width="10"/><path d="M${x} ${upper}V${lower}" style="stroke:var(--card)" stroke-width="4"/>
    ${dot(lookOf(me.topic), true, lineColor(me.domain), x, upper)}${dot(lookOf(other.topic), true, lineColor(other.domain), x, lower)}</svg>`;
}

/** @param named 앞뒤 역의 이름까지 적는다. 좁은 화면에서는 글자가 겹쳐 원만 그린다 */
function linePiece({ topic: t, domain: d }, y, above, w, named) {
  // 숨긴 역은 앞뒤에도 그리지 않는다. 가운데 역은 준비 중이어도 그린다
  const row = d.topics.filter(v => v === t || showNone || isReady(v));
  const k = row.indexOf(t), c = lineColor(d), x = w / 2;
  let out = `<path d="M${k > 0 ? 12 : x} ${y}H${k < row.length - 1 ? w - 12 : x}" style="stroke:${c}" stroke-width="8"/>`;
  [[k - 1, w * .175], [k + 1, w * .825]].forEach(([i, nx]) => {
    const o = row[i];
    if (!o) return;
    out += dot(lookOf(o), false, c, nx, y);
    if (named) out += `<text x="${nx}" y="${above ? y - 20 : y + 30}" text-anchor="middle" font-size="12" style="fill:var(--muted)">${
      escapeHtml(o.shortName.length > 9 ? `${o.shortName.slice(0, 8)}…` : o.shortName)}</text>`;
  });
  return out + `<text x="${x}" y="${above ? y - 24 : y + 34}" text-anchor="middle" font-size="15" font-weight="800" style="fill:var(--text)">${escapeHtml(t.shortName)}</text>
    <text x="${x}" y="${above ? y - 42 : y + 51}" text-anchor="middle" font-size="12" font-weight="700" style="fill:${c}">${escapeHtml(d.label)}</text>`;
}

/** 가리킨 역과 이어진 역만 진하게 남긴다. 이어진 역이 없으면 그대로 둔다 */
function light(id) {
  const map = document.querySelector(".ml");
  if (!map) return;
  map.querySelectorAll(".is-lit").forEach(el => el.classList.remove("is-lit"));
  const to = id ? nearOf(id) : [];
  map.classList.toggle("is-hover", to.length > 0);
  if (to.length === 0) return;
  [id, ...to.map(o => o.topic.id)].forEach(i =>
    map.querySelectorAll(`.ml-stop[data-topic="${i}"], g[data-dot="${i}"]`).forEach(el => el.classList.add("is-lit")));
}

/* ── 고르기 ── */
const stopOf = id => document.querySelector(`.ml-stop[data-topic="${id}"]`);

/** 부드럽게 움직이면 다음 자리 계산이 움직이는 중의 값을 읽는다 */
const move = dy => window.scrollBy({ top: dy, behavior: "instant" });

/** @param jump 다른 노선의 이어진 역까지 화면을 옮긴다 */
function select(id, jump) {
  const anchor = id ?? selected;
  const before = stopOf(anchor)?.getBoundingClientRect().top;
  selected = id;
  ensureShown(id);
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
  $("mapLegend").addEventListener("change", e => {
    if (e.target.id !== "showNone") return;
    showNone = e.target.checked;
    // 펼쳐 둔 역이 숨으면 그 칸도 닫는다
    if (!showNone && selected && !isReady(topicIndex.get(selected).topic)) clearSelected();
    renderLegend();
    $("showNone").focus({ preventScroll: true });
    render();
  });
  // 손가락에는 가리키기가 없다. 누를 때 흐려졌다 돌아오면 깜빡여 보인다
  if (window.matchMedia("(hover: hover)").matches) {
    $("mapView").addEventListener("pointerover", e => {
      const stop = e.target.closest(".ml-stop[data-topic]");
      light(stop ? Number(stop.dataset.topic) : null);
    });
    $("mapView").addEventListener("pointerleave", () => light(null));
  }
  // 키보드로 옮겨 다닐 때도 이어진 역을 보인다. 마우스로 누른 초점은 가리키기가 맡는다
  $("mapView").addEventListener("focusin", e => {
    const stop = e.target.closest(".ml-stop[data-topic]");
    if (stop && stop.matches(":focus-visible")) light(Number(stop.dataset.topic));
  });
  $("mapView").addEventListener("focusout", () => light(null));
  $("mapView").addEventListener("keydown", e => {
    if (e.key !== "Escape") return;
    if (pickedStep && (e.target.closest(".mc") || !selected)) pickStep(null);
    else if (selected) select(null, false);
  });
  window.addEventListener("hashchange", () => {
    selected = topicInHash();
    ensureShown(selected);
    if (selected) openLines.add(topicIndex.get(selected).domain.code);
    redraw();
    if (selected) stopOf(selected).scrollIntoView({ block: "center" });
  });
  // 줄바꿈 자리가 폭에 달려 있어 폭이 바뀔 때만 다시 그린다
  let width = innerWidth;
  window.addEventListener("resize", () => {
    if (innerWidth === width) return;
    width = innerWidth;
    redraw();
  });
  // 글꼴이 늦게 오면 이름 폭이 달라진다
  document.fonts?.ready.then(redraw);
}
