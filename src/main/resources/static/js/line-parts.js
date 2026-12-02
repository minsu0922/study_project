/* 노선도 부품 — 역 찾기, 역 이름표, 역명판, 급행 코스의 역 점.
 * 홈과 코스 목록이 함께 쓴다(2026-12-02 「노선도 홈 아래쪽 통일」 A안). 노선도는 GET /api/map이다. */

const lineIndex = { lines: [], bySlug: new Map(), byId: new Map() };

/** /api/map 응답으로 색인을 만든다. 못 받았으면(null) 빈 색인이라 부품이 조용히 빠진다 */
function indexLines(map) {
  if (!map) return;
  lineIndex.lines = map.domains;
  map.domains.forEach(line => line.topics.forEach(topic => {
    lineIndex.byId.set(topic.id, { line, topic });
    topic.documents.forEach(doc => lineIndex.bySlug.set(doc.slug, { line, topic, doc }));
  }));
}

/** 문서 슬러그나 코드 주제로 역을 찾는다. 코드 주제가 먼저다 — 코드 문제는 문서가 없다 */
function stationOf(slug, topicId) {
  return (topicId && lineIndex.byId.get(topicId)) || (slug && lineIndex.bySlug.get(slug)) || null;
}

/** 역 이름표(노선 색 테두리). 역이 없으면 빈 문자열 */
function stationTagHtml(at) {
  return at ? `<span class="pl-tag" style="--c:var(--line-${at.line.colorNo})">${escapeHtml(at.topic.shortName)}</span>` : "";
}

/** 작은 역명판. 불이 켜진 역은 노랗다. 역이 없으면 자리만 둔다 */
function stationSignHtml(at) {
  if (!at) return `<span class="doc-sign is-none" aria-hidden="true"></span>`;
  const lit = isLoggedIn() && at.topic.light === "FULL";
  return `<span class="doc-sign${lit ? " is-lit" : ""}" style="--c:var(--line-${at.line.colorNo})"><b>${escapeHtml(at.topic.shortName)}</b>${
    lit ? `<span class="visually-hidden">, 불 켜짐</span>` : ""}</span>`;
}

/**
 * 코스 단계를 역 점으로 — 단계마다 그 역의 노선 색, 다 맞힌 단계는 노란 점, 다음 단계는 노란 테두리.
 * @param detail GET /api/learning-paths/{key}
 * @return { html, done, total } — total은 역 수다(합친 뒤)
 */
function courseTrackHtml(detail) {
  // 노선 코스는 입문편·심화편이 한 단계씩이라 같은 역이 두 번 나온다(입문편을 다 돈 뒤 심화편이 오기도 한다).
  // 같은 역은 처음 나온 자리의 점 하나로 합친다 — 두 편을 다 맞혀야 지난 역이다(불 켜기와 같은 규칙)
  const steps = [];
  const byStation = new Map();
  detail.steps.forEach(s => {
    const at = stationOf(s.documentSlug, s.topicId);
    const seen = at && byStation.get(at.topic);
    if (seen) {
      seen.s = { ...seen.s, done: seen.s.done && s.done };
      return;
    }
    const step = { s, at, color: at ? `var(--line-${at.line.colorNo})` : "var(--muted)" };
    if (at) byStation.set(at.topic, step);
    steps.push(step);
  });
  const loggedIn = isLoggedIn();
  const next = loggedIn ? steps.find(x => !x.s.done) : null;
  const rail = steps.map((x, i) => `${x.color} ${i / steps.length * 100}% ${(i + 1) / steps.length * 100}%`).join(", ");
  const html = `<span class="lp-track" aria-hidden="true" style="--rail:linear-gradient(90deg, ${rail})">${steps.map(x =>
      `<i class="${loggedIn && x.s.done ? "done" : ""}${x === next ? " next" : ""}" style="--c:${x.color}"></i>`).join("")}</span>
    ${next ? `<span class="lp-next">${next === steps[0] ? "출발역" : "다음 역"} · ${escapeHtml(next.at ? next.at.topic.shortName : next.s.title)}</span>` : ""}`;
  return { html, done: steps.filter(x => x.s.done).length, total: steps.length };
}

/** 묶음 제목 — 도현체 제목, 노란 점자 줄, 오른쪽 링크. 홈의 아래쪽 묶음이 모두 이 모양이다 */
function sectionHeadHtml(title, href, linkText) {
  return `<div class="home-sec-head"><h2>${escapeHtml(title)}</h2><i aria-hidden="true"></i>${
    href ? `<a href="${href}">${escapeHtml(linkText)} →</a>` : ""}</div>`;
}
