/* 역에 불이 켜진 소식 — 채점 응답의 arrival(서버 StationArrival)을 그린다.
 * 푸는 동안에는 한 줄만, 다 푼 뒤에는 결과 화면 맨 위에 도착 화면을 둔다(player.js).
 * 설계: docs/superpowers/specs/2026-12-01-station-light-design.md */

/** 채점 칸에 넣는 한 줄. 풀던 문제를 끊지 않는다 */
function arrivalNote(a) {
  if (!a) return "";
  return `<div class="fb-lit">${escapeHtml(arrivalTitle(a))}</div>`;
}

function arrivalTitle(a) {
  return a.light === "FULL" ? `${a.stationName}역에 불이 켜졌어요` : `${a.stationName}역의 불이 반 켜졌어요`;
}

/** 이번 풀이에서 받은 소식들을 한 화면으로. 없으면 빈 문자열 */
function arrivalHtml(list) {
  if (list.length === 0) return "";
  const main = list.findLast(a => a.light === "FULL") ?? list.at(-1);
  const last = list.at(-1);   // 레벨과 목도리는 마지막 값이 지금 값이다
  const full = main.light === "FULL";
  // 같은 역이 반 켜졌다가 다 켜졌으면 켜진 것만 알린다
  const rest = list.filter(a => a !== main && a.stationId !== main.stationId
    && !(a.light === "HALF" && list.some(b => b.stationId === a.stationId && b.light === "FULL")));
  const cleared = list.filter(a => a.lineCleared);
  const dots = Array.from({ length: main.lineTotal }, (_, i) => `<i${i < main.lineLit ? ` class="on"` : ""}></i>`).join("");
  const next = full && main.next;

  return `
    <section class="arrival ${full ? "is-full" : "is-half"} fade-in" style="--c:var(--line-${Number(main.colorNo) || 1})">
      <p class="visually-hidden" role="status" id="arrivalStatus"></p>
      <div class="ar-scene">
        <div class="ar-lamps" aria-hidden="true"><i></i><i></i><i></i><i></i></div>
        <div class="ar-sign"><span>${escapeHtml(main.lineLabel)} 노선</span><b>${escapeHtml(main.stationName)}</b></div>
        <div class="ar-cast">${buuSvg(last.level, full ? "happy" : "point", last.scarf)}${full
          ? `<div class="ar-stamp" aria-hidden="true"><span>불 켬</span><b>${escapeHtml(main.stationName.length > 10 ? main.lineLabel : main.stationName)}</b><span>${todayStamp()}</span></div>` : ""}</div>
      </div>
      <div class="ar-body">
        <h2>${escapeHtml(arrivalTitle(main))}${full ? "!" : ""}</h2>
        ${list.some(a => a.levelUp) ? `<p class="ar-news">${BUU_LEVEL_NAMES[last.level]}가 됐어요!</p>` : ""}
        ${cleared.map(a => `<p class="ar-news">${escapeHtml(a.lineLabel)} 노선을 다 켰어요! 부우가 새 목도리를 둘렀어요.</p>`).join("")}
        <p>${full ? `${escapeHtml(main.lineLabel)} ${main.lineTotal}역 중 <b>${main.lineLit}역</b>이 환해요.`
          : `${STATION_EDITION_NAMES[main.clearedEdition] || "이 편"}을 마쳤어요. 남은 편까지 마치면 이 역이 환해져요.`}</p>
        <div class="ar-dots" aria-hidden="true">${dots}</div>
        ${rest.length ? `<ul class="ar-rest">${rest.map(a => `<li>${escapeHtml(arrivalTitle(a))}</li>`).join("")}</ul>` : ""}
        <div class="actions">
          ${next ? `<a class="btn" href="${next.slug ? `/document.html?slug=${encodeURIComponent(next.slug)}` : `/#${encodeURIComponent(main.lineCode)}-${next.id}`}">다음 역, ${escapeHtml(next.name)}</a>` : ""}
          <a class="btn btn-outline" href="/map.html#${encodeURIComponent(main.lineCode)}-${main.stationId}">노선도 보기</a>
        </div>
      </div>
    </section>`;
}

/** 그린 뒤에 부른다. 빈 칸에 글자를 넣어야 화면 낭독기가 읽는다 */
function announceArrival(root) {
  const status = root.querySelector("#arrivalStatus");
  if (!status) return;
  const text = [root.querySelector(".ar-body h2"), ...root.querySelectorAll(".ar-news")].map(el => el.textContent).join(" ");
  setTimeout(() => { status.textContent = text; }, 100);
}

function todayStamp() {
  const now = new Date();
  return `${now.getMonth() + 1}월 ${now.getDate()}일`;
}
