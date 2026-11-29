/* 기술 지도(노선도) — GET /api/map (공개, 로그인했으면 내 진도가 실린다).
 * 화면은 둘이고 주소의 #이 가른다. 뒤로 가기가 그대로 먹는다.
 *   #없음            전체 노선 — 노선마다 곧은 선과 역 원. 이름과 환승 선은 없다
 *   #NETWORK         상세 노선 — 고른 노선만 크게, 역 이름과 환승 이름표
 *   #NETWORK-1107    상세 노선에서 그 역을 펼친 것
 * 모든 노선에 이름과 환승 통로를 함께 그린 첫 구현은 어지러워서 버렸다(설계 문서 2026-11-29). */

const STATE_LABEL = {
  none: "준비 중", unsolved: "아직 안 풂", partial: "푸는 중", done: "다 맞힘", open: "문서 있음",
};

let domains = [];
let links = [];
/** 주제 id → { topic, domain } */
const topicIndex = new Map();
let loggedIn = false;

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
    window.addEventListener("hashchange", () => { render(); moveFocus(); });
    wire();
    render();
    if (route().topicId) showStation(route().topicId);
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
    + `<span>${dotIcon("none", false)}공사 중(문서 준비 중)</span><span>${dotIcon("open", true)}환승역</span>`;
  el.hidden = false;
  if (!loggedIn) {
    $("message").innerHTML = `<div class="alert info">로그인하면 진도가 칠해집니다 <a href="/login.html">로그인하기</a></div>`;
  }
}

/* ── 주소 ── */
/** 모르는 노선이나 역이면 전체 노선으로 본다 */
function route() {
  const m = /^#([A-Z0-9_]+)(?:-(\d+))?$/.exec(location.hash);
  const domain = m && domains.find(d => d.code === m[1]);
  if (!domain) return { domain: null, topicId: null };
  const id = Number(m[2]);
  return { domain, topicId: domain.topics.some(t => t.id === id) ? id : null };
}

const hashOf = (d, t) => `#${d.code}${t ? `-${t.id}` : ""}`;

function render() {
  const { domain, topicId } = route();
  const view = $("mapView");
  view.hidden = false;
  if (!domain) {
    $("mapSummary").textContent = `노선 ${domains.length}개, 역 ${topicIndex.size}개. 노선을 누르면 역 이름과 갈아탈 곳이 나와요.`;
    view.innerHTML = wholeHtml();
    return;
  }
  $("mapSummary").textContent = "역 이름을 누르면 설명과 문서가 나와요. 역 위 이름표를 누르면 그 노선으로 갈아타요.";
  view.innerHTML = detailHtml(domain, topicId);
}

/* ── 전체 노선 ── */
function wholeHtml() {
  const most = Math.max(2, ...domains.map(d => d.topics.length));
  const at = k => k / (most - 1) * 100;
  return `<div class="mw" style="--most:${most - 1}">${domains.map(d => `
    <div class="mw-row" style="--c:${lineColor(d)}">
      <a class="mw-plate" href="${hashOf(d)}"><span>${escapeHtml(d.label)}</span><small>${escapeHtml(lineCount(d))}</small></a>
      <div class="mw-track"><i class="mw-line" style="width:${at(d.topics.length - 1)}%"></i>${d.topics.map((t, k) => {
        const look = lookOf(t);
        // 이름은 노선 상세에 다 있어 역은 탭 이동에서 뺀다. 넣으면 이 화면을 지나는 데 백 번 눌러야 한다
        return `<a class="mw-st" tabindex="-1" href="${hashOf(d, t)}" data-name="${escapeHtml(t.shortName)}" style="left:${at(k)}%"
          aria-label="${escapeHtml(`${t.shortName}, ${STATE_LABEL[look]}`)}">${dotIcon(look, transfersOf(t.id).length > 0, "var(--c)")}</a>`;
      }).join("")}</div>
    </div>`).join("")}</div>`;
}

/* ── 상세 노선 ── */
const ROW_H = 152;    // 줄 사이. 위로 환승 이름표 둘, 아래로 역 이름 세 줄이 들어간다
const FIRST_Y = 72;
const EDGE = 14;      // 꺾이는 선과 테두리 사이

function detailHtml(d, topicId) {
  const width = Math.max(260, $("mapView").clientWidth - 2);
  const perRow = Math.max(2, Math.min(8, Math.floor((width - 60) / 122)));
  const step = (width - 60) / perRow;
  // 줄마다 방향을 바꿔 선이 한 번에 이어지게 한다
  const stops = d.topics.map((t, k) => {
    const row = Math.floor(k / perRow), col = k % perRow;
    return { t, x: Math.round(30 + step * ((row % 2 ? perRow - 1 - col : col) + .5)), y: FIRST_Y + row * ROW_H };
  });
  let path = "";
  stops.forEach((s, k) => {
    const prev = stops[k - 1];
    if (!prev) path = `M${s.x} ${s.y}`;
    else if (prev.y === s.y) path += `H${s.x}`;
    else {
      const side = prev.x > width / 2 ? 1 : -1, edge = side > 0 ? width - EDGE : EDGE;
      path += `H${edge - side * 22}Q${edge} ${prev.y} ${edge} ${prev.y + 22}V${s.y - 22}Q${edge} ${s.y} ${edge - side * 22} ${s.y}H${s.x}`;
    }
  });
  let svg = `<path d="${path}" fill="none" style="stroke:var(--c)" stroke-width="10" stroke-linecap="round" stroke-linejoin="round"/>`;
  let html = "";
  stops.forEach(({ t, x, y }) => {
    const look = lookOf(t), near = transfersOf(t.id), on = t.id === topicId;
    if (near.length) svg += `<path d="M${x} ${y - 12}V${y - 26}" style="stroke:var(--text)" stroke-width="3"/>`;
    svg += dot(look, near.length > 0, "var(--c)", x, y);
    html += `<button type="button" class="ms-name${look === "none" ? " is-none" : ""}${on ? " is-on" : ""}" data-topic="${t.id}" aria-expanded="${on}"
      style="left:${x}px;top:${y + 17}px" aria-label="${escapeHtml(`${t.shortName}, ${STATE_LABEL[look]}`)}">${escapeHtml(t.shortName)}</button>`;
    near.forEach((o, i) => {
      html += `<a class="ms-transfer" href="${hashOf(o.domain, o.topic)}" style="--c:${lineColor(o.domain)};left:${x}px;top:${y - 47 - i * 21}px"
        title="${escapeHtml(`${o.domain.label} ${o.topic.shortName}`)}" aria-label="${escapeHtml(`${o.domain.label} ${o.topic.shortName} 역으로 갈아타기`)}">${escapeHtml(o.topic.shortName)}</a>`;
    });
  });
  const height = (stops.length ? stops[stops.length - 1].y : FIRST_Y) + 86;
  return `<div class="ms" style="--c:${lineColor(d)}">
    <div class="ms-head"><a class="btn btn-outline" href="#">← 전체 노선</a>
      <h2 id="lineTitle" tabindex="-1">${escapeHtml(d.label)}</h2><span class="meta">${escapeHtml(lineCount(d))}</span></div>
    <div class="ms-strip" style="height:${height}px"><svg width="${width}" height="${height}" aria-hidden="true">${svg}</svg>${html}</div>
    <div id="mapInfo" aria-live="polite">${topicId ? infoHtml(topicId) : ""}</div>
  </div>`;
}

function infoHtml(id) {
  const { topic: t, domain: d } = topicIndex.get(id), look = lookOf(t);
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
  const near = transfersOf(id).map(o => `<a class="map-transfer" href="${hashOf(o.domain, o.topic)}" style="--c2:${lineColor(o.domain)}">
    갈아타기 <b>${escapeHtml(o.domain.label)}</b> ${escapeHtml(o.topic.shortName)}</a>`).join("");
  return `<section class="map-info" style="--c:${lineColor(d)}"><a class="map-info-close" href="${hashOf(d)}" aria-label="닫기">✕</a>
    <h3>${escapeHtml(t.shortName)}</h3>${t.description ? `<p>${escapeHtml(t.description)}</p>` : ""}${body}${near ? `<div class="map-go">${near}</div>` : ""}</section>`;
}

/* ── 이동 ── */
function showStation(id) {
  document.querySelector(`.ms-name[data-topic="${id}"]`)?.scrollIntoView({ block: "center" });
}

/** 화면을 다시 그리면 초점이 사라진다. 펼친 역이나 노선 제목으로 옮긴다 */
function moveFocus() {
  const { domain, topicId } = route();
  if (topicId) {
    const btn = document.querySelector(`.ms-name[data-topic="${topicId}"]`);
    btn?.focus({ preventScroll: true });
    const r = btn?.getBoundingClientRect();
    // 이미 보이면 두고, 설명 칸에 가리거나 화면 밖이면 가운데로 옮긴다
    const bottom = document.querySelector(".map-info")?.getBoundingClientRect().top ?? innerHeight;
    if (r && (r.top < 150 || r.bottom > Math.min(bottom, innerHeight))) showStation(topicId);
  } else if (domain) {
    const title = $("lineTitle");
    title.focus({ preventScroll: true });
    const top = title.getBoundingClientRect().top;
    if (top < 60 || top > innerHeight) window.scrollTo(0, 0);
  } else {
    window.scrollTo(0, 0);
  }
}

function wire() {
  $("mapView").addEventListener("click", e => {
    const name = e.target.closest(".ms-name");
    if (!name) return;
    const { domain, topicId } = route(), id = Number(name.dataset.topic);
    // 같은 역을 다시 누르면 접는다. 역을 훑을 때마다 뒤로 가기가 쌓이지 않게 주소만 갈아 끼운다
    location.replace(id === topicId ? hashOf(domain) : hashOf(domain, { id }));
  });
  // 줄바꿈 자리가 폭에 달려 있어 폭이 바뀔 때만 다시 그린다
  let width = innerWidth;
  window.addEventListener("resize", () => {
    if (innerWidth === width) return;
    width = innerWidth;
    if (route().domain) render();
  });
}
