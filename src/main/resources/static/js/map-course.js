/* 노선도 위의 추천 코스 한 줄 — GET /api/learning-paths, /api/learning-paths/{key}.
 * 고른 코스의 단계를 순서대로 한 줄에 그리고, 단계를 누르면 그 줄 아래에 문서와 문제가 펼쳐진다.
 * 노선도의 역에 순서 번호를 겹치는 안은 버렸다 — 번호를 찾아 노선 사이를 오가야 했다.
 * 분야별 코스는 노선과 같은 것이라 고르는 칸에 넣지 않는다. 설계는 docs/superpowers/specs/2026-11-29-tech-map-line-design.md.
 *
 * map.js보다 먼저 싣는다. 여기서 쓰는 $·topicIndex·layoutStops·render는 부를 때 map.js에 있다. */

let courseList = [];      // 추천 코스 요약
let course = null;        // 고른 코스 상세 { summary, steps }
let pickedStep = null;    // 펼친 단계 번호
let pickNo = 0;           // 코스를 고른 차례. 늦게 온 앞 코스의 응답을 버린다
/** 문서 slug → 주제 id. 지도에 없는 문서면 없다 */
const topicBySlug = new Map();

/** 코스를 못 받아도 노선도는 그대로 쓴다 */
async function loadCourses() {
  let failed = null;
  topicIndex.forEach(({ topic }, id) => topic.documents.forEach(doc => topicBySlug.set(doc.slug, id)));
  try {
    courseList = (await api("/api/learning-paths")).filter(c => c.kind === "CUSTOM");
  } catch (e) {
    courseList = [];
    failed = e;
  }
  courseAlert(failed, "추천 코스를 불러오지 못했습니다");
  if (failed) {
    addRetry($("courseAlert"), failed, loadCourses);
    redraw();
    return;
  }
  const key = new URLSearchParams(location.search).get("course");
  if (key && courseList.some(c => c.key === key)) {
    await pickCourse(key);
    return;
  }
  if (key) {
    courseAlert("주소에 적힌 코스를 찾을 수 없어 전체 노선을 보여 드려요.");
    syncAddress();
  }
  redraw();
}

/** 로그인 안내를 지우지 않게 따로 칸을 만든다. 빈 값이면 거둔다 */
function courseAlert(error, prefix) {
  $("courseAlert")?.remove();
  if (!error) return;
  const box = document.createElement("div");
  box.id = "courseAlert";
  showErrorAlert(box, error, prefix);
  $("message").prepend(box);
}

/** @param key 빈 값이면 코스를 거둔다 */
async function pickCourse(key) {
  const no = ++pickNo;
  let detail = null, error = null;
  if (key) {
    try {
      detail = await api(`/api/learning-paths/${encodeURIComponent(key)}`);
    } catch (e) {
      error = e;
    }
    if (no !== pickNo) return;   // 그사이 다른 코스를 골랐다
  }
  course = detail;
  pickedStep = null;
  courseAlert(error, "코스를 불러오지 못했습니다");
  syncAddress();
  redraw();
}

const stepTopic = s => (s.documentSlug && topicBySlug.get(s.documentSlug)) || null;

/** 역 이름이 있으면 역 이름, 지도에 없는 단계면 괄호 앞까지의 문서 제목 */
function stepName(s) {
  const id = stepTopic(s);
  return id ? topicIndex.get(id).topic.shortName : s.title.split(" (")[0];
}

function stepState(s) {
  if (s.done) return "done";
  return s.seq === course.summary.nextSeq ? "next" : "todo";
}

/** 노선도에서 펼친 역이 고른 코스의 몇 단계인지 */
function courseNote(topicId) {
  if (!course) return "";
  const steps = course.steps.filter(s => stepTopic(s) === topicId);
  return steps.length === 0 ? ""
    : `<p class="mc-note">${escapeHtml(course.summary.title)} ${steps.map(s => `${s.seq}단계`).join(", ")}</p>`;
}

function courseHtml(width) {
  if (courseList.length === 0) return "";
  const key = course?.summary.key;
  return `<div class="mc-picks" role="group" aria-label="코스 고르기">
    <button type="button" data-course="" aria-pressed="${!course}">전체 노선</button>${courseList.map(c =>
      `<button type="button" data-course="${escapeHtml(c.key)}" aria-pressed="${c.key === key}">${escapeHtml(c.title)}</button>`).join("")}
  </div>${course ? `<section class="mc" aria-label="${escapeHtml(course.summary.title)}">${barHtml()}${stripHtml(width)}${stepHtml()}</section>` : ""}`;
}

const courseUrl = (key, seq) => `/path.html?key=${encodeURIComponent(key)}${seq ? `&solve=${seq}` : ""}`;

function barHtml() {
  const s = course.summary, done = course.steps.filter(v => v.done).length;
  const next = course.steps.find(v => v.seq === s.nextSeq);
  // 다 풀어 본 뒤에는 못 맞힌 문제가 남은 첫 단계로 보낸다(path.html과 같다)
  const retry = !next && loggedIn ? course.steps.find(v => v.total > 0 && v.solved < v.total) : null;
  const go = next ? `<a class="btn" href="${courseUrl(s.key, next.seq)}">${s.attempted > 0 ? "이어서 하기" : "첫 단계 시작"}</a>`
    : retry ? `<a class="btn" href="${courseUrl(s.key, retry.seq)}">못 맞힌 문제 다시 풀기</a>` : "";
  return `<div class="mc-bar"><b>${escapeHtml(s.title)}</b>
    <span class="meta">${loggedIn ? `${course.steps.length}단계 중 ${done}단계 다 맞힘` : `${course.steps.length}단계`}</span>
    ${next ? `<span class="meta">다음: ${next.seq}단계 ${escapeHtml(stepName(next))}</span>` : ""}
    <span class="mc-go"><a class="btn btn-outline" href="${courseUrl(s.key)}">코스 화면</a>${go}</span></div>`;
}

/** 번호 원. 다 맞힌 단계는 체크, 다음 단계는 칠한 원, 나머지는 그 분야 색 테두리 */
function stepDot(state, seq, c, x, y) {
  const fill = { done: "var(--text)", next: "var(--primary)", todo: "var(--card)" }[state];
  const edge = state === "todo" ? c : fill;
  const inner = state === "done"
    ? `<path d="M${x - 5} ${y}l4 4.4 7-8.4" fill="none" style="stroke:var(--card)" stroke-width="2.4"/>`
    : `<text x="${x}" y="${y + 4.5}" text-anchor="middle" style="fill:${state === "next" ? "var(--on-primary)" : "var(--text)"}" font-size="12.5" font-weight="800">${seq}</text>`;
  return `<circle cx="${x}" cy="${y}" r="13" style="fill:${fill};stroke:${edge}" stroke-width="3"/>${inner}`;
}

function stripHtml(width) {
  const stops = layoutStops({ topics: course.steps.map(s => ({ shortName: stepName(s), step: s })) }, width);
  if (stops.length === 0) return "";
  let svg = `<path d="${linePath(stops, width, PAD)}" fill="none" style="stroke:var(--border-strong)" stroke-width="8" stroke-linecap="round" stroke-linejoin="round"/>`;
  let html = "";
  stops.forEach(({ t, x, y, lines, pitch }) => {
    const s = t.step, id = stepTopic(s), d = id && topicIndex.get(id).domain, state = stepState(s);
    const c = d ? lineColor(d) : "var(--muted)", on = s.seq === pickedStep;
    svg += stepDot(state, s.seq, c, x, y);
    if (d) svg += `<rect x="${x - 5}" y="${y - 30}" width="10" height="10" style="fill:${c}"/>`;
    const label = `${s.seq}단계 ${stepName(s)}${s.edition ? ` ${s.edition}` : ""}${d ? `, ${d.label}` : ", 노선도에 없음"}${
      state === "done" ? ", 다 맞힘" : state === "next" ? ", 다음 단계" : ""}`;
    html += `<button type="button" class="ml-stop${state === "next" ? " is-next" : ""}${on ? " is-on" : ""}" data-step="${s.seq}" aria-expanded="${on}"
      style="left:${x}px;top:${y - 14}px;width:${Math.round(pitch - 4)}px" aria-label="${escapeHtml(label)}"><span>${lines.map(escapeHtml).join("<br>")}</span></button>`;
  });
  const height = stops[stops.length - 1].y + 58;
  return `<div class="ml-strip" style="height:${height}px"><svg width="${width}" height="${height}" aria-hidden="true">${svg}</svg>${html}</div>`;
}

function stepHtml() {
  const s = course.steps.find(v => v.seq === pickedStep);
  if (!s) return "";
  const id = stepTopic(s), key = course.summary.key, c = id ? lineColor(topicIndex.get(id).domain) : "var(--muted)";
  const num = s.total === 0 ? "아직 문제가 없어요" : loggedIn ? `${s.total}문제 중 ${s.solved}문제 맞힘` : `문제 ${s.total}개`;
  return `<div class="map-info" id="stepInfo" style="--c:${c}"><button type="button" class="map-info-close" data-step-close aria-label="닫기">✕</button>
    <h3>${s.seq}단계 ${escapeHtml(s.title)}${s.edition ? ` <span class="badge source">${escapeHtml(s.edition)}</span>` : ""}</h3>
    <p class="meta">${num}${id ? "" : " · 노선도에 없는 단계예요"}</p>
    <div class="map-go">${s.documentSlug ? `<a class="btn btn-outline" href="/document.html?slug=${encodeURIComponent(s.documentSlug)}&course=${
      encodeURIComponent(key)}&step=${s.seq}">문서 읽기</a>` : ""}${s.total > 0 ? `<a class="btn" href="${courseUrl(key, s.seq)}">문제 풀기 ${s.total}</a>` : ""}${
      id ? `<button type="button" class="btn-outline" data-go="${id}">노선도에서 이 역 보기</button>` : ""}</div></div>`;
}

/** 같은 단계를 다시 누르면 접는다. 코스 줄은 맨 위라 펼쳐도 누른 자리가 안 밀린다 */
function pickStep(seq) {
  const from = seq ?? pickedStep;
  pickedStep = seq === pickedStep ? null : seq;
  render();
  document.querySelector(`[data-step="${from}"]`)?.focus({ preventScroll: true });
  const over = ($("stepInfo")?.getBoundingClientRect().bottom ?? 0) + 80 - innerHeight;
  if (over > 0) move(over);
}

/** @returns 코스 쪽에서 처리했으면 true */
function onCourseClick(e) {
  const pick = e.target.closest("[data-course]"), step = e.target.closest("[data-step]");
  if (pick) {
    pick.focus({ preventScroll: true });   // 누른 단추에 초점을 안 주는 브라우저가 있다
    pickCourse(pick.dataset.course);
    return true;
  }
  if (step) {
    pickStep(Number(step.dataset.step));
    return true;
  }
  if (e.target.closest("[data-step-close]")) {
    pickStep(null);
    return true;
  }
  return false;
}
