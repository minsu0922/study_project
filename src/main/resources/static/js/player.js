/* =====================================================================
 * csquiz 퀴즈 플레이어 — "한 문제씩" 진행하는 공용 UI (quiz.html / review.html)
 * ---------------------------------------------------------------------
 * v1은 문제 전부를 세로로 나열하고 문제마다 [제출] 버튼이 있었다.
 * v2는 실제 퀴즈 앱처럼 바꾼다:
 *   - 한 화면에 문제 하나(집중), 상단에 진행 바 + 점수
 *   - 보기는 라디오가 아니라 큰 버튼(모바일에서도 누르기 쉬움)
 *   - 제출 즉시 그 자리에서 정답/오답을 색으로 표시 + 해설
 *   - 마지막 문제 후 점수판 + 틀린 문제 복기
 *   - 키보드 지원: 1~9 보기 선택, Enter 제출/다음
 *
 * 퀴즈와 복습이 같은 파일을 쓰는 이유: "문제를 풀고 채점받는" 경험은 완전히 같고
 * (제출 API도 POST /api/quiz/submit 하나 — docs/10), 다른 건 문제 목록의 출처와
 * 문항에 붙는 배지(복습은 stage 표시)뿐이다. 화면 로직을 두 벌 만들면 반드시 어긋난다.
 *
 * 채점은 항상 서버가 한다(정답이 브라우저에 없다 — docs/03). 그래서 문제당 1회
 * POST /api/quiz/submit을 보내고, 그 응답(correct/correctAnswer/explanation)으로 화면을 그린다.
 *
 * [id는 mountEl 안에서만 찾는다]
 * 이 파일이 만드는 id(nextBtn·submitBtn·feedback·optArea·keyHint…)는 흔한 이름이라,
 * 플레이어를 얹는 화면이 같은 이름을 쓰면 한 문서에 id가 둘 생긴다. 그래서 여기서는
 * document가 아니라 <b>mountEl.querySelector</b>로만 찾는다 — 남의 버튼을 누르지 않기 위해서다.
 * 실제로 복습 화면의 페이저가 nextBtn을 쓰고 있었다(2026-09-09에 그쪽 이름을 비켰다).
 * ===================================================================== */

/**
 * 플레이어 시작. mountEl 안에 전체 UI를 그린다.
 *
 * @param mountEl  플레이어를 그릴 컨테이너 요소
 * @param problems 문제 배열 — 퀴즈 API(id) / 복습 API(problemId) 양쪽 모양 모두 허용
 * @param opts     {
 *   reviewMode: true면 문항에 복습 배지(stage)를 표시,
 *   onExit:     "새 퀴즈/목록으로" 버튼을 눌렀을 때 호출(설정 화면 복귀 등),
 *   exitLabel:  그 버튼의 라벨(기본 "새 퀴즈 만들기"),
 *   onFinish:   결과 화면에 도달했을 때 호출(복습 페이지가 현황 갱신에 사용),
 *
 *   — 아래 넷은 <이미 일부를 푼 세트를 이어서 풀 때> 쓴다(오늘의 퀴즈). 안 주면 예전 그대로다.
 *   offset:      앞서 푼 문제 수 — 진행 표시가 "3 / 10"처럼 세트 기준이 된다,
 *   total:       세트 전체 문제 수(진행 표시와 <결과 점수>의 분모),
 *   offsetScore: 앞서 맞힌 문제 수 — 결과 점수의 앞자리에 더한다,
 *   retry:       false면 결과 화면에서 "같은 문제 다시 풀기"를 감춘다
 *
 *   exam:        { minutes } — 실전 모의고사(docs/learning/37). 푸는 동안 채점하지 않고 답만 모아 두며,
 *                이전·다음으로 오간다. 제출하거나 시간이 다 되면 한꺼번에 채점해 결과 화면으로 간다
 * }
 */
function startPlayer(mountEl, problems, opts = {}) {
  // 상태는 이 클로저 안에만 산다 — 페이지 전역을 오염시키지 않고,
  // "다시 풀기"로 startPlayer를 재호출하면 상태가 통째로 초기화된다.
  const state = {
    idx: 0,                  // 현재 문제 번호(0부터)
    score: 0,
    selected: null,          // 현재 문제에서 고른 답(제출 전)
    answered: false,         // 현재 문제 채점 완료 여부(Enter 키의 의미가 제출→다음으로 바뀜)
    submitting: false,       // 제출 API 진행 중 — 더블클릭/Enter 연타로 중복 제출 방지
    arrivals: [],            // 이번 풀이에서 불이 켜진 역(js/arrival.js)
    misses: [],              // 틀린 문제 기록(결과 화면 복기용). 모양은 wrongCardHtml이 받는 것과 같다
    finished: false,
    // 순서 배열 — 누른 순서대로 담기는 보기 id. 순서를 배열의 위치로만 표현해서
    // 하나를 빼면 뒤 번호가 저절로 당겨진다(toggleOrder 주석).
    order: [],
    // 짝짓기 — 이어진 쌍 [{left: 보기id, token: 오른쪽 토큰}]과 지금 고른 왼쪽.
    pairs: [],
    matchLeft: null,
    // 서술형 — 받아 온 모범 답안. 있으면 "스스로 채점" 단계다(revealModelAnswer).
    essayModel: null,
    // 실전 — 문제마다 고른 답 {selected, order, pairs}, 끝나는 시각, 분야별 [맞힌 수, 문제 수], 안 푼 문제
    answers: [],
    examEndAt: opts.exam ? Date.now() + opts.exam.minutes * 60000 : null,
    examDomains: {},
    unanswered: [],
  };

  // 퀴즈 API는 id, 복습 API는 problemId — 어느 쪽이 와도 동작하게 여기서 흡수한다.
  const pidOf = p => p.id ?? p.problemId;

  // 세트의 토론 글 수를 한 번에 읽어 둔다. 문제마다 따로 물으면 빠르게 푸는 사람이 요청 제한에 가까워진다.
  prefetchRoomCounts(problems.map(pidOf));

  render();
  if (mountEl._examTimer) clearInterval(mountEl._examTimer);
  if (opts.exam) mountEl._examTimer = setInterval(tickExam, 1000);

  /* ── 키보드 지원 ──
   * 문서 전체에 리스너 하나만 건다. 이전 플레이어가 남긴 리스너가 겹치지 않게
   * mountEl에 참조를 저장해 두고, 재시작 시 기존 것을 떼어낸다. */
  if (mountEl._playerKeyHandler) {
    document.removeEventListener("keydown", mountEl._playerKeyHandler);
  }
  const keyHandler = e => {
    if (state.finished) return;
    // 서술형 칸에서는 Enter가 줄바꿈이고 숫자도 글자다. 하나라도 가로채면 글을 쓸 수 없다.
    if (e.target.tagName === "TEXTAREA") return;
    if (e.target.tagName === "INPUT") {          // 단답형 입력 중에는 숫자 키를 가로채면 안 된다
      if (e.key === "Enter") { e.preventDefault(); primaryAction(); }
      return;
    }
    const p = problems[state.idx];
    if (!state.answered && /^[1-9]$/.test(e.key)) {
      // 1~9 = 보기 선택 (OX는 1=O, 2=X)
      const options = p.type === "OX" ? ["O", "X"] : (p.choices || []).map(c => String(c.id));
      const i = Number(e.key) - 1;
      if (i >= options.length) return;
      // 순서 배열은 항목이 빈칸으로 옮겨 다녀 번호가 화면에 없고, 짝짓기는 두 열이라
      // 숫자 하나로 무엇을 가리키는지 정할 수 없다. 둘 다 숫자 단축키를 두지 않는다.
      if (p.type !== "ORDERING" && p.type !== "MATCHING") selectOption(options[i]);
    } else if (e.key === "Enter") {
      primaryAction();
    }
  };
  document.addEventListener("keydown", keyHandler);
  mountEl._playerKeyHandler = keyHandler;

  /** Enter가 하는 일 — 채점 전이면 제출, 채점 후면 다음 문제(마지막이면 결과). */
  function primaryAction() {
    if (state.answered) next();
    else submit();
  }

  /* ── 화면 그리기 ── */

  function render() {
    const p = problems[state.idx];
    if (opts.exam) {
      // 돌아온 문제면 앞서 고른 답을 되살린다
      const saved = state.answers[state.idx] || {};
      state.selected = saved.selected ?? null;
      state.order = [...(saved.order || [])];
      state.pairs = [...(saved.pairs || [])];
      state.matchLeft = null;
    }
    /* 진행 숫자는 <이번에 푸는 묶음>이 아니라 부르는 쪽이 정한 기준으로 센다 — 2026-09-08.
     *
     * 오늘의 퀴즈는 <안 푼 문제만> 플레이어에 넘긴다(daily.html). 그래서 열 문제 중 하나를
     * 이미 푼 사람이 들어오면 "1 / 9"가 떴다. 홈은 바로 앞 화면에서 "9문제 남았어요"라고
     * 하고, 오늘의 퀴즈 카드도 "1 / 10"이라고 하는데, 정작 푸는 화면만 분모가 달랐다.
     * 세 화면이 같은 세트를 두고 서로 다른 숫자를 말하면 어느 것도 못 믿게 된다.
     *
     * opts.offset은 <이미 푼 개수>, opts.total은 <세트 전체>다. 안 주면 지금까지처럼
     * 넘겨받은 배열 기준이다 — 자유 퀴즈와 복습은 그 배열이 곧 전부라 바꿀 것이 없다. */
    const offset = opts.offset || 0;
    const total = opts.total || problems.length;
    const progressPct = ((state.idx + offset) / total) * 100;

    // 복습 모드면 지금 사다리 몇 번째 칸인지 보여준다 — "이 문제를 몇 번째 다시 보는지" 맥락 제공
    const reviewBadge = opts.reviewMode && p.stage !== undefined
      ? `<span class="badge source">복습 ${p.stage + 1}단계</span>` : "";
    // 문제에 badgeText가 실려 있으면 그대로 배지로 — 오늘의 퀴즈가 "왜 이 문제가 나왔는지"
    // (복습/취약 보강/새 문제)를 표시하는 데 쓴다. 페이지가 데이터에 라벨을 실어 보내는
    // 방식이라, 새 모드가 생겨도 플레이어에 모드 분기가 늘지 않는다.
    const extraBadge = p.badgeText
      ? `<span class="badge source">${escapeHtml(p.badgeText)}</span>` : "";

    /* 얇은 띠 + 메타 줄 + 카드. 2026-09-06 개편에서 이 셋으로 갈랐다.
     *
     * [배지가 카드 밖으로 나왔다] 예전에는 문제 카드 안 맨 위에 있었다. 밖으로 내면 카드는
     * 지문과 보기만 담게 되고, "이 문제가 무엇인가"는 카드 위에서 한 번에 읽힌다.
     * 폰에서는 이 줄이 상단 바 아래에 달라붙어, 지문이 길어도 몇 번째인지가 안 사라진다.
     *
     * [맞힌 수를 뺐다] 푸는 중에 점수를 보여 주면 남은 문제를 푸는 태도가 바뀐다 —
     * "이미 셋 틀렸으니 대충"이 되기 쉽다. 점수는 다 끝난 뒤 결과 화면에서 한 번 본다.
     * state.score는 그 결과 화면이 계속 쓴다. */
    mountEl.innerHTML = `
      <div class="play-sticky">
        ${total <= TRAIN_MAX ? trainHtml(total, state.idx + offset, state.idx + offset, "퀴즈 진행률")
          : `<div class="play-rail" role="progressbar" aria-label="퀴즈 진행률"
             aria-valuenow="${state.idx + offset}" aria-valuemin="0" aria-valuemax="${total}"
          ><i style="width:${progressPct}%"></i></div>`}
        <div class="play-head">
          <span class="meta play-no" title="문제 번호">#${Number(p.id)}</span>
          <span class="badge">${escapeHtml(domainLabel(p.domain))}</span>
          ${difficultyBadge(p.difficulty)}
          <span class="badge gray">${escapeHtml(typeLabel(p.type))}</span>
          ${reviewBadge}${extraBadge}
          ${opts.exam ? `<span class="badge exam-timer" id="examTimer" role="timer">${examTimeText()}</span>` : ""}
          <span class="count">${state.idx + 1 + offset} / ${total}</span>
        </div>
      </div>

      <div class="card player-card fade-in">
        ${questionHtml(p.question, codeBlockHtml(p.code, p.codeFocusLine, p.codeLanguage))}
        <div id="optArea">${renderInput(p)}</div>
        <div id="feedback"></div>
        <!-- 모든 유형이 [제출]을 거친다(2026-10-18). 객관식·OX도 보기를 누르면 고르기만 한다(selectOption).
             채점 뒤에는 이 자리가 [다음 문제]로 바뀐다. -->
        <div class="player-actions">
          ${opts.exam ? examActionsHtml()
            : `<button id="submitBtn" disabled>${p.type === "ESSAY" ? "모범 답안 보기" : "제출"}</button>`}
        </div>
        ${keyHint(shortcutHint(p.type))}
      </div>`;
    drawProblemDiagrams(mountEl);

    // 보기 버튼/입력에 이벤트 연결 (innerHTML로 그린 뒤라 여기서 바인딩)
    if (p.type === "SHORT_ANSWER") {
      const input = mountEl.querySelector("#shortInput");
      input.focus();
      // 입력이 생기면 제출 버튼 활성화 — "빈 답 제출"을 버튼 단계에서 차단
      input.addEventListener("input", () => {
        state.selected = input.value.trim();
        const btn = mountEl.querySelector("#submitBtn");
        if (btn) btn.disabled = !state.selected;
      });
    } else if (p.type === "ESSAY") {
      const input = mountEl.querySelector("#essayInput");
      input.focus();
      input.addEventListener("input", () => {
        state.selected = input.value.trim();
        const btn = mountEl.querySelector("#submitBtn");
        if (btn) btn.disabled = !state.selected;
      });
    } else {
      bindOptions(p);
    }
    const submitBtn = mountEl.querySelector("#submitBtn");
    if (submitBtn) submitBtn.addEventListener("click", submit);
    if (opts.exam) bindExam(p);
  }

  /* ── 실전 모의고사: 답 모으기 → 한꺼번에 채점 ── */

  function examActionsHtml() {
    const left = problems.length - state.answers.filter((a, i) => a?.selected && i !== state.idx).length
      - (state.selected ? 1 : 0);
    return `<button id="examPrev" class="btn-outline"${state.idx === 0 ? " disabled" : ""}>◀ 이전</button>
      <button id="examNext" class="btn-outline"${state.idx === problems.length - 1 ? " disabled" : ""}>다음 ▶</button>
      <button id="examSubmit">제출하기${left > 0 ? ` (안 푼 문제 ${left}개)` : ""}</button>`;
  }

  function bindExam(p) {
    if (p.type === "SHORT_ANSWER" && state.selected) mountEl.querySelector("#shortInput").value = state.selected;
    if (state.selected && (p.type === "MULTIPLE_CHOICE" || p.type === "OX")) selectOption(state.selected);
    mountEl.querySelector("#examPrev").addEventListener("click", () => examGo(-1));
    mountEl.querySelector("#examNext").addEventListener("click", () => examGo(1));
    mountEl.querySelector("#examSubmit").addEventListener("click", examSubmitAll);
  }

  // 안 푼 문제 목록용 한 줄. 지문의 마지막 줄이 묻는 문장이다
  function shortQuestion(q) {
    const line = String(q ?? "").trim().split("\n").pop();
    return line.length > 80 ? line.slice(0, 80) + "…" : line;
  }

  function examSave() {
    state.answers[state.idx] = { selected: state.selected, order: [...state.order], pairs: [...state.pairs] };
  }

  function examGo(delta) {
    examSave();
    const to = state.idx + delta;
    if (to < 0 || to >= problems.length) return;
    state.idx = to;
    render();
    window.scrollTo({ top: 0 });
  }

  function examTimeText() {
    const left = Math.max(0, Math.ceil((state.examEndAt - Date.now()) / 1000));
    return `남은 시간 ${String(Math.floor(left / 60)).padStart(2, "0")}:${String(left % 60).padStart(2, "0")}`;
  }

  function tickExam() {
    if (state.finished || state.submitting) return;
    const el = mountEl.querySelector("#examTimer");
    if (el) el.textContent = examTimeText();
    if (Date.now() >= state.examEndAt) examSubmitAll();   // 시간이 다 되면 고른 답으로 낸다
  }

  async function examSubmitAll() {
    if (state.submitting || state.finished) return;
    state.submitting = true;
    clearInterval(mountEl._examTimer);
    examSave();
    mountEl.querySelectorAll(".player-actions button").forEach(b => { b.disabled = true; });
    mountEl.querySelector(".player-actions").insertAdjacentHTML("beforeend", `<span class="meta">채점하고 있어요…</span>`);
    for (let i = 0; i < problems.length; i++) {
      const p = problems[i];
      const selected = state.answers[i]?.selected;
      const d = state.examDomains[p.domain] ??= [0, 0];
      d[1]++;
      // 안 푼 문제는 낼 답이 없다. 채점 API는 빈 답을 받지 않으므로 기록도 남지 않는다
      if (!selected) { state.unanswered.push(p); continue; }
      state.selected = selected;
      try {
        const r = isLoggedIn()
          ? await api("/api/quiz/submit", { method: "POST", body: JSON.stringify({ problemId: pidOf(p), userAnswer: selected }) })
          : await api(`/api/quiz/${pidOf(p)}/check`, { method: "POST", body: JSON.stringify({ userAnswer: selected }) });
        if (r.correct) d[0]++;
        state.answered = false;
        applyResult(p, r, true);
      } catch (e) {
        state.unanswered.push(p);   // 채점에 실패한 문제도 결과에서 따로 보여 다시 풀게 한다
      }
    }
    state.submitting = false;
    finish();
  }

  /**
   * 유형마다 <실제로 되는 것>만 적는다 — 2026-09-08.
   *
   * <p>전에는 모든 유형에 "1~9 보기 선택 · Enter 제출/다음"이 그대로 붙었다. 그런데
   * <b>짝짓기</b>는 두 열이라 숫자 하나로 무엇을 가리킬지 정할 수 없어 단축키를 안 두었고
   * ({@link #renderInput} 주석), <b>단답형</b>에서는 숫자가 답 입력으로 들어간다.
   * 두 유형에서 안내대로 눌러 보면 아무 일도 안 일어난다 — 화면이 <없는 기능>을 안내하는 셈이다.
   *
   * <p>객관식·OX에서만 숫자가 실제로 동작한다(OX는 1=O, 2=X). 순서 배열은 2026-11-28에 뺐다.
   */
  function shortcutHint(type) {
    // 서술형은 Enter가 줄바꿈이라 단축키가 없다. 없는 기능을 안내하지 않는다.
    if (type === "ESSAY") return `답을 적고 모범 답안과 견줘 스스로 채점해요`;
    const enter = `<kbd>Enter</kbd> 제출/다음`;
    if (type === "MATCHING" || type === "SHORT_ANSWER" || type === "ORDERING") return enter;
    return `<kbd>1</kbd>~<kbd>9</kbd> 보기 선택 · ${enter}`;
  }

  /**
   * 숫자키 안내 줄 — 설정에서 끄면 안 그린다.
   *
   * <p><b>여기만 끌 수 있다.</b> 순서 배열의 "순서대로 누르세요"나 짝짓기의 "왼쪽을 누른 뒤
   * 오른쪽을"은 같은 {@code .kbd-hint} 모양이지만 성격이 다르다 — 그건 <b>조작 방법</b>이라
   * 없으면 무엇을 해야 하는지 알 수 없다. 이 줄은 마우스로도 다 되는 일에 대한
   * <b>단축키 안내</b>라, 아는 사람에게는 매 문제 반복되는 소음이다.
   *
   * <p>번호 칩(.opt .key)은 이 설정과 무관하게 남는다. 칩은 힌트가 아니라 <b>보기의 이름</b>이라,
   * 키보드를 안 써도 "3번 보기"라고 말할 수 있어야 한다.
   */
  function keyHint(html) {
    // id를 붙이는 이유: 순서 배열·짝짓기의 조작 안내도 같은 .kbd-hint 모양이라
    // 클래스로 찾으면 <먼저 나오는 그 줄>이 잡힌다(shrinkKeyHint가 엉뚱한 줄을 지운다).
    return getPref("csquiz_keyhint") === "off" ? "" : `<div class="kbd-hint" id="keyHint">${html}</div>`;
  }

  /**
   * 채점이 끝나면 안내를 <남은 동작>만으로 줄인다 — 2026-09-09.
   *
   * <p>제출한 뒤에도 "1~9 보기 선택"이 그대로 남아 있었다. 그 시점에는 숫자키를 눌러도
   * 아무 일도 안 일어난다({@code keyHandler}가 {@code state.answered}에서 막는다) —
   * 화면이 <되지 않는 것>을 안내하고 있었던 셈이고, 이 파일이 유형별 안내를 나눈 이유
   * ({@link #shortcutHint})와 같은 종류의 어긋남이다.
   */
  function shrinkKeyHint(isLast) {
    const hint = mountEl.querySelector("#keyHint");
    if (hint) hint.innerHTML = `<kbd>Enter</kbd> ${isLast ? "결과 보기" : "다음 문제"}`;
  }

  /**
   * 문제 유형별 입력 UI — 객관식·OX는 버튼, 단답형은 텍스트 입력,
   * 순서 배열은 누른 순서대로 번호 매기기, 짝짓기는 두 열을 잇기.
   *
   * 순서 배열에 드래그를 쓰지 않은 이유: 모바일에서 드래그는 스크롤과 싸운다.
   * "순서대로 누른다"는 손가락으로도 정확하고, 키보드 1~9 단축키와도 그대로 이어진다.
   */
  function renderInput(p) {
    /* [보기에 aria-pressed를 다는 이유 — 2026-09-07]
     *
     * 보기는 <button>인데 role도 상태도 없었다. 스크린리더는 "버튼"이라고만 읽어서,
     * 넷 중 하나를 고르는 자리라는 것도, 지금 무엇을 골랐는지도 전달되지 않았다.
     * 화면에는 남보라 테두리가 생기지만 그건 <눈으로만> 보이는 신호다.
     *
     * role="radio"로 가지 않은 이유: 라디오 그룹은 <화살표로 옮기고 탭은 그룹을 통째로
     * 건너뛴다>는 약속이 붙어 있다. 이 화면의 키보드 규약은 이미 다르다 — 숫자키로
     * 고르고 탭으로 보기를 하나씩 지난다. 역할만 라디오로 바꾸면 스크린리더 사용자가
     * 화살표를 눌렀는데 아무 일도 안 일어나는, <말과 행동이 다른> 상태가 된다.
     * 지금 있는 규약을 정확히 설명하는 쪽을 골랐다: 누를 수 있는 것들이고(button),
     * 그중 눌린 것이 있다(aria-pressed).
     *
     * 묶음에는 이름을 준다. 그래야 "보기, 4개 중 1번" 같은 안내가 나온다. */
    if (p.type === "MULTIPLE_CHOICE") {
      // 보기가 코드면 고정폭으로 그리고 서로 다른 부분을 진하게 한다(codeChoicesHtml)
      const texts = p.codeChoices ? codeChoicesHtml(p.choices.map(c => c.text)) : null;
      const opts = p.choices.map((c, i) => `
        <button class="opt" data-value="${c.id}" aria-pressed="false">
          <span class="key">${c.seq}</span>${texts ? texts[i] : `<span>${escapeHtml(c.text)}</span>`}
        </button>`).join("");
      return `<div role="group" aria-label="보기 ${p.choices.length}개">${opts}</div>`;
    }
    if (p.type === "OX") {
      return `<div class="ox-row" role="group" aria-label="보기 2개">
        <button class="opt" data-value="O" aria-pressed="false"><span>O</span></button>
        <button class="opt" data-value="X" aria-pressed="false"><span>X</span></button>
      </div>`;
    }
    if (p.type === "ORDERING") return renderOrdering(p);
    if (p.type === "MATCHING") return renderMatching(p);
    // 500자는 서버의 답안 칸 길이다(QuizSubmitRequest). 넘는 글은 저장되지 않으므로 여기서 막는다.
    if (p.type === "ESSAY") {
      return `<textarea id="essayInput" rows="6" maxlength="500" style="width:100%"
                placeholder="내 말로 설명해 보세요 (500자까지)" aria-label="서술형 답"></textarea>`;
    }
    // SHORT_ANSWER — Enter 제출은 전역 키 핸들러가 처리
    return `<input type="text" id="shortInput" placeholder="답을 입력하세요" autocomplete="off">`;
  }

  /**
   * 순서 배열 — 위에 빈칸 1~N, 아래에 남은 항목. 누른 항목이 다음 빈칸으로 올라간다(2026-11-28).
   * 전에는 고른 항목이 제자리에 남아 번호만 붙어서, 2번이 1번 위에 보이는 등 만든 순서가 한눈에 안 보였다.
   */
  function renderOrdering(p) {
    const textOf = id => escapeHtml(p.choices.find(c => String(c.id) === id)?.text ?? "");
    const slots = p.choices.map((_, i) => {
      const id = state.order[i];
      if (id === undefined) {
        const next = i === state.order.length;
        return `<li class="order-slot${next ? " next" : ""}"><span class="key">${i + 1}</span>
          <span>${next ? "아래에서 고르세요" : ""}</span></li>`;
      }
      return `<li><button class="opt selected" data-order="${id}" aria-label="${i + 1}번째 ${textOf(id)}, 누르면 빠져요">
        <span class="key">${i + 1}</span><span>${textOf(id)}</span><span class="order-undo">빼기</span>
      </button></li>`;
    }).join("");
    const pool = p.choices.filter(c => !state.order.includes(String(c.id))).map(c => `
      <button class="opt" data-order="${c.id}"><span class="key">+</span><span>${escapeHtml(c.text)}</span></button>`).join("");
    return `<div class="play-guide">먼저 하는 것부터 차례로 누르세요.</div>
      <ol class="order-slots" aria-label="내가 놓은 순서">${slots}</ol>
      ${pool ? `<div class="order-pool" role="group" aria-label="남은 항목">${pool}</div>` : ""}`;
  }

  /**
   * 짝짓기 — 왼쪽을 누르고 오른쪽을 누르면 한 쌍. 이어진 둘에는 같은 번호가 붙는다.
   *
   * 선을 그리지 않고 번호로 짝을 보여 주는 이유: 선을 그리려면 두 열의 화면 좌표를 재야 하고,
   * 창 크기가 바뀌거나 글이 줄바꿈될 때마다 다시 그려야 한다. 번호는 그 전부를 안 해도 된다.
   */
  function renderMatching(p) {
    const pairIndexOfLeft = id => state.pairs.findIndex(x => x.left === String(id));
    const pairIndexOfToken = t => state.pairs.findIndex(x => x.token === t);

    const left = p.choices.map(c => {
      const at = pairIndexOfLeft(c.id);
      const active = state.matchLeft === String(c.id);
      return `<button class="opt${at >= 0 ? " selected" : ""}${active ? " active" : ""}"
        data-left="${c.id}" aria-pressed="${at >= 0}">
        <span class="key">${at >= 0 ? at + 1 : "·"}</span><span>${escapeHtml(c.text)}</span>
      </button>`;
    }).join("");

    const right = (p.matchOptions || []).map(o => {
      const at = pairIndexOfToken(o.token);
      return `<button class="opt${at >= 0 ? " selected" : ""}" data-token="${escapeHtml(o.token)}"
        aria-pressed="${at >= 0}">
        <span class="key">${at >= 0 ? at + 1 : "·"}</span><span>${escapeHtml(o.text)}</span>
      </button>`;
    }).join("");

    // 좁은 화면에서는 두 열이 위아래로 쌓인다. 열 제목이 없으면 여섯 줄이 한 목록처럼 보인다(2026-11-28)
    const guide = state.matchLeft ? "이제 ②에서 짝을 누르세요." : "①에서 하나를 누르고, ②에서 그 짝을 누르세요.";
    return `<div class="play-guide">${guide}</div>
      <div class="match-grid">
        <div class="match-col" role="group" aria-labelledby="matchLeftTitle">
          <div class="match-title" id="matchLeftTitle">① 하나 고르기</div>${left}</div>
        <div class="match-col match-right" role="group" aria-labelledby="matchRightTitle">
          <div class="match-title" id="matchRightTitle">② 짝 고르기</div>${right}</div>
      </div>
      <div class="kbd-hint">이어진 것을 다시 누르면 풀려요.</div>`;
  }

  /** 보기 선택(채점 전) — 선택 표시를 바꾸고 제출 버튼을 활성화한다. */
  /**
   * 객관식·OX의 보기 하나를 <b>고른다</b>. 채점은 [제출]이나 Enter로 한다.
   *
   * <p>2026-09-08부터 한동안은 고르는 순간 채점했다. [제출]까지 엄지를 옮기는 한 걸음을
   * 덜려던 것인데, 손이 미끄러져 옆 보기를 누르면 되돌릴 수 없이 오답으로 기록되고
   * 복습 사다리까지 움직였다. 기록이 남는 화면에서 한 걸음보다 그 사고가 더 비쌌다(2026-10-18).
   * 고른 뒤에는 다른 보기를 눌러 바꿀 수 있다.
   */
  function selectOption(value) {
    if (state.answered || state.submitting) return;
    state.selected = value;
    mountEl.querySelectorAll(".opt").forEach(btn => {
      const 눌림 = btn.dataset.value === value;
      btn.classList.toggle("selected", 눌림);
      // 클래스만 바꾸면 <보이는 상태>만 바뀐다. 소리로도 바뀌어야 하므로 함께 적는다.
      btn.setAttribute("aria-pressed", String(눌림));
    });
    const submitBtn = mountEl.querySelector("#submitBtn");
    if (submitBtn) submitBtn.disabled = false;
  }

  /**
   * 순서 배열에서 항목 하나를 눌렀을 때 — 이미 고른 것이면 빼고, 아니면 뒤에 붙인다.
   *
   * 뺄 때 뒤 번호를 다시 매기지 않아도 되는 이유: 순서는 배열의 <위치>로만 표현하므로
   * 하나를 빼면 나머지가 저절로 당겨진다. 번호를 따로 들고 있었다면 여기서 재계산이 필요했다.
   */
  function toggleOrder(id) {
    if (state.answered || state.submitting) return;
    const at = state.order.indexOf(id);
    if (at >= 0) state.order.splice(at, 1);
    else state.order.push(id);
    // 전부 배열했을 때만 제출할 수 있다 — 서버도 개수가 다르면 400으로 막는다(gradeOrdering).
    const p = problems[state.idx];
    state.selected = state.order.length === p.choices.length ? state.order.join("|") : "";
    refreshInput();
  }

  /** 짝짓기에서 왼쪽을 눌렀을 때 — 이미 이어져 있으면 그 쌍을 풀고, 아니면 "고른 왼쪽"이 된다. */
  function pickLeft(id) {
    if (state.answered || state.submitting) return;
    const at = state.pairs.findIndex(x => x.left === id);
    if (at >= 0) {
      state.pairs.splice(at, 1);
      state.matchLeft = null;
    } else {
      // 같은 것을 두 번 누르면 고르기를 취소한다 — 잘못 눌렀을 때 빠져나갈 길을 둔다.
      state.matchLeft = state.matchLeft === id ? null : id;
    }
    syncMatchAnswer();
  }

  /** 짝짓기에서 오른쪽을 눌렀을 때 — 왼쪽을 고른 상태에서만 쌍이 된다. */
  function pickRight(token) {
    if (state.answered || state.submitting) return;
    const at = state.pairs.findIndex(x => x.token === token);
    if (at >= 0) {
      state.pairs.splice(at, 1);   // 이어진 것을 풀기
    } else if (state.matchLeft) {
      state.pairs.push({ left: state.matchLeft, token });
    }
    state.matchLeft = null;
    syncMatchAnswer();
  }

  /** 만들어진 쌍을 제출 문자열로 — 전부 이었을 때만 제출 버튼이 열린다. */
  function syncMatchAnswer() {
    const p = problems[state.idx];
    state.selected = state.pairs.length === p.choices.length
      ? state.pairs.map(x => `${x.left}-${x.token}`).join("|")
      : "";
    refreshInput();
  }

  /**
   * 입력 영역만 다시 그린다 — 카드 전체를 다시 그리면 채점 결과 영역이 지워진다.
   * 이벤트는 innerHTML로 새로 그린 요소에 다시 걸어 준다.
   */
  function refreshInput() {
    const p = problems[state.idx];
    mountEl.querySelector("#optArea").innerHTML = renderInput(p);
    bindOptions(p);
    const btn = mountEl.querySelector("#submitBtn");
    if (btn) btn.disabled = !state.selected;
  }

  /** 입력 영역의 버튼에 유형별 클릭 동작을 건다(그린 직후마다 호출). */
  function bindOptions(p) {
    mountEl.querySelectorAll("[data-order]").forEach(btn => {
      btn.addEventListener("click", () => toggleOrder(btn.dataset.order));
    });
    mountEl.querySelectorAll("[data-left]").forEach(btn => {
      btn.addEventListener("click", () => pickLeft(btn.dataset.left));
    });
    mountEl.querySelectorAll("[data-token]").forEach(btn => {
      btn.addEventListener("click", () => pickRight(btn.dataset.token));
    });
    mountEl.querySelectorAll("[data-value]").forEach(btn => {
      btn.addEventListener("click", () => selectOption(btn.dataset.value));
    });
  }

  /* ── 제출/채점 ── */

  async function submit() {
    if (state.answered || state.submitting || !state.selected) return;
    const p = problems[state.idx];
    const feedbackEl = mountEl.querySelector("#feedback");
    // 서술형은 두 걸음이다: 모범 답안을 받고(여기), 스스로 매긴 결과를 낸다(gradeEssay).
    // 모범 답안을 이미 받았으면 다시 받지 않는다 — 그 뒤의 Enter는 맞음·틀림 버튼이 받는다.
    if (p.type === "ESSAY") { if (!state.essayModel) revealModelAnswer(p); return; }
    if (opts.exam) { examGo(1); return; }   // 실전에서 Enter는 다음 문제

    state.submitting = true;
    // 버튼을 잠근다. Enter로 거듭 누르는 중복 제출은 state.submitting이 막는다.
    const submitBtn = mountEl.querySelector("#submitBtn");
    if (submitBtn) submitBtn.disabled = true;

    try {
      /* 로그인하지 않았으면 <기록을 남기지 않는> 채점 경로로 간다 — 2026-09-08.
       *
       * 전에는 여기서 "채점하려면 로그인이 필요합니다"로 막았다. 그런데 첫 화면 버튼이
       * <가입 없이 풀어보기>라고 적혀 있어서, 눌러 들어온 사람이 문제를 다 읽고 답을 고른
       * 다음에야 못 푼다는 것을 알게 됐다. 화면이 한 약속을 서버가 아니라 <같은 앱의 다른
       * 화면>이 어기고 있던 셈이다.
       *
       * 두 응답은 모양이 같다(QuizSubmitResponse). 다른 것은 submissionId가 null이라는 것과
       * 이력·복습 사다리·오늘의 퀴즈에 아무것도 안 남는다는 것뿐이라, 아래 코드는 갈리지 않는다.
       * 그 차이는 화면이 <가입하면 무엇이 달라지는지>로 안내한다(showFeedback의 anonNote). */
      const r = isLoggedIn()
        ? await api("/api/quiz/submit", {
            method: "POST",
            body: JSON.stringify({ problemId: pidOf(p), userAnswer: state.selected }),
          })
        : await api(`/api/quiz/${pidOf(p)}/check`, {
            method: "POST",
            body: JSON.stringify({ userAnswer: state.selected }),
          });
      applyResult(p, r);
    } catch (e) {
      // 실패하면 다시 제출할 수 있게 잠금을 되돌린다(answered로 만들지 않음)
      const text = e.status === 401
        ? `로그인이 만료됐어요. <a href="/login.html">다시 로그인</a> 후 제출해 주세요.`
        : escapeHtml(e.message);
      feedbackEl.innerHTML = `<div class="alert error">${text}</div>`;
      if (submitBtn) submitBtn.disabled = false;
    } finally {
      state.submitting = false;
    }
  }

  /** 채점 결과를 점수·복기 목록·화면에 반영한다. 서버가 채점한 것과 스스로 채점한 것이 같은 길로 온다. */
  function applyResult(p, r, quiet = false) {
    state.answered = true;
    if (r.arrival) state.arrivals.push(r.arrival);
    if (r.correct) state.score++;
    else state.misses.push({
      question: p.question,
      code: p.code, codeFocusLine: p.codeFocusLine, codeLanguage: p.codeLanguage,
      myAnswer: displayAnswer(p, state.selected),
      // 내가 고른 그 보기가 왜 틀렸는지(V15). 결과 화면 복기는 보기를 다시 그리지 않으므로
      // 오답 분석 전체가 아니라 <내가 고른 것> 하나만 가져온다 — 오답노트와 같은 판단이다.
      myAnswerRationale: myRationale(r, state.selected),
      correctAnswer: r.correctAnswer ?? "",
      explanation: r.explanation ?? "",
      documentSlug: r.documentSlug ?? null,   // 결과 화면 복기에서도 개념 문서로 갈 수 있게(docs/15)
      pid: pidOf(p),                 // 결과 화면 복기에서 그 문제의 토론방으로 갈 수 있게
    });
    if (!quiet) showFeedback(p, r);
  }

  /* ── 서술형: 모범 답안 보기 → 스스로 채점 ──
   * 서버는 서술형의 정오를 가릴 수 없다. 그래서 답을 적은 사람에게 모범 답안을 보여 주고
   * 맞음·틀림을 스스로 고르게 한다. 고른 결과가 다른 유형의 채점 결과와 똑같이 기록된다. */
  async function revealModelAnswer(p) {
    const feedbackEl = mountEl.querySelector("#feedback");
    const btn = mountEl.querySelector("#submitBtn");
    state.submitting = true;
    if (btn) btn.disabled = true;
    try {
      state.essayModel = await api(`/api/quiz/${pidOf(p)}/model-answer`, {
        method: "POST",
        body: JSON.stringify({ userAnswer: state.selected }),
      });
      // 모범 답안을 본 뒤에 답을 고치면 스스로 채점하는 뜻이 없어진다.
      mountEl.querySelector("#essayInput").disabled = true;
      const m = state.essayModel;
      feedbackEl.innerHTML = `
        <div class="feedback fade-in">
          <span class="verdict">모범 답안</span>
          <div class="explain">${escapeHtml(m.modelAnswer ?? "")}</div>
          ${m.checkpoints.length ? `<div class="explain">들어가야 할 요점<ul>${
            m.checkpoints.map(c => `<li>${escapeHtml(c)}</li>`).join("")}</ul></div>` : ""}
          <div class="explain">내 답이 모범 답안의 뜻을 담았나요?</div>
        </div>`;
      mountEl.querySelector(".player-actions").innerHTML = `
        <button id="essayRight">맞게 썼다</button>
        <button id="essayWrong" class="btn-outline">틀렸거나 빠뜨렸다</button>`;
      mountEl.querySelector("#essayRight").addEventListener("click", () => gradeEssay(p, true));
      mountEl.querySelector("#essayWrong").addEventListener("click", () => gradeEssay(p, false));
    } catch (e) {
      feedbackEl.innerHTML = `<div class="alert error">${escapeHtml(e.message)}</div>`;
      if (btn) btn.disabled = false;
    } finally {
      state.submitting = false;
    }
  }

  async function gradeEssay(p, correct) {
    if (state.answered || state.submitting) return;
    state.submitting = true;
    const buttons = mountEl.querySelectorAll(".player-actions button");
    buttons.forEach(b => { b.disabled = true; });
    try {
      // 비로그인은 남길 계정이 없어 서버에 내지 않는다. 다른 유형의 "기록 없는 채점"과 같은 자리다.
      const r = isLoggedIn()
        ? await api("/api/quiz/submit", {
            method: "POST",
            body: JSON.stringify({ problemId: pidOf(p), userAnswer: state.selected, selfCorrect: correct }),
          })
        : { correct, correctAnswer: null, explanation: state.essayModel.modelAnswer,
            documentSlug: state.essayModel.documentSlug, choices: [] };
      state.essayModel = null;
      applyResult(p, r);
    } catch (e) {
      const text = e.status === 401
        ? `로그인이 만료됐어요. <a href="/login.html">다시 로그인</a> 후 제출해 주세요.`
        : escapeHtml(e.message);
      mountEl.querySelector("#feedback").insertAdjacentHTML("beforeend", `<div class="alert error">${text}</div>`);
      buttons.forEach(b => { b.disabled = false; });
    } finally {
      state.submitting = false;
    }
  }

  /**
   * 내가 낸 답을 사람이 읽는 표기로 — 결과 화면 복기용.
   *
   * 서버도 오답노트에서 같은 일을 하지만(AnswerDisplay), 이 화면은 채점 응답만 들고 있고
   * 거기에는 <내 답>이 글자로 들어 있지 않다. 보기 목록은 이미 손에 있으므로 여기서 바꾼다.
   */
  function displayAnswer(p, value) {
    if (p.type === "MULTIPLE_CHOICE") {
      const c = (p.choices || []).find(c => String(c.id) === String(value));
      return c ? c.text : value;
    }
    if (p.type === "ORDERING") {
      const textOf = id => (p.choices || []).find(c => String(c.id) === id)?.text ?? id;
      return String(value).split("|").map(textOf).join(" → ");
    }
    if (p.type === "MATCHING") {
      const leftOf = id => (p.choices || []).find(c => String(c.id) === id)?.text ?? id;
      const rightOf = t => (p.matchOptions || []).find(o => o.token === t)?.text ?? t;
      return String(value).split("|").map(entry => {
        const at = entry.indexOf("-");
        return at < 0 ? entry : `${leftOf(entry.slice(0, at))} → ${rightOf(entry.slice(at + 1))}`;
      }).join("\n");
    }
    return value;
  }

  /* 비로그인에게만 붙는 한 줄 — 방금 채점은 됐지만 <남지 않았다>는 사실을 말한다.
   *
   * 이 자리에서 "가입하세요"라고만 하면 광고지만, 방금 한 일이 사라진다는 것은 <정보>다.
   * 문구가 랜딩과 같은 말을 하는 것도 일부러다 — 가입해서 얻는 것이 화면마다 다르게
   * 적히면 그중 무엇이 진짜인지 알 수 없다(index.html의 히어로 note). */
  function anonNote() {
    if (isLoggedIn()) return "";
    return `<div class="fb-note">`
      + `가입하면 이 기록이 남고, 틀린 문제는 복습으로 돌아와요. `
      + `<a href="/signup.html">가입하기</a></div>`;
  }

  /* 오답 분석 — 오답 보기마다 왜 틀렸는지를 <이 화면의 번호>와 함께 늘어놓는다(V15).
   *
   * [여기가 번호 문제를 푸는 자리다]
   * 보기는 요청마다 다시 섞여 나오므로(QuizChoiceItem.shuffledFrom) 서버는 학습자 화면의
   * 번호를 알지 못한다. 그래서 해설이 "②번"이라고 적는 것을 저장 단계에서 막아 왔다.
   * 그런데 번호를 아는 쪽은 여기다 — 방금 p.choices의 seq로 배지를 찍었다.
   * 서버는 id로만 말하고(QuizChoiceResult) 번호는 화면이 붙인다. 그러면 아무리 섞여도 맞는다.
   *
   * [옛 문제는 그리지 않는다]
   * 이 컬럼이 생기기 전에 승인된 문제는 오답 설명이 통짜 해설 안에 녹아 있어 rationale이
   * 전부 비어 있다. 그때 빈 제목만 뜨면 "설명이 빠졌나?" 싶은 화면이 되므로 절 자체를 접는다.
   * 두 형식이 공존한다는 판단이 화면까지 이어지는 자리다(V15 주석). */
  /** 내가 고른 보기의 오답 설명 — 없으면 빈 문자열(객관식이 아니거나 옛 문제). */
  function myRationale(r, selected) {
    const mine = (r.choices || []).find(c => String(c.id) === String(selected));
    return mine && !mine.correct ? (mine.rationale ?? "") : "";
  }

  function wrongAnalysis(p, r) {
    if (p.type !== "MULTIPLE_CHOICE") return "";

    // 서버가 준 보기별 결과를 id로 찾을 수 있게 만들어 둔다. String으로 맞추는 이유는
    // data-value가 문자열이고 JSON의 id는 숫자라, === 로 비교하면 영영 안 맞기 때문이다.
    const byId = new Map((r.choices || []).map(c => [String(c.id), c]));

    // 화면에 그린 순서(seq) 그대로 훑는다 — 읽는 사람이 위에서 본 번호와 같은 차례여야 한다.
    const rows = (p.choices || [])
      .map(c => ({ seq: c.seq, result: byId.get(String(c.id)) }))
      .filter(x => x.result && !x.result.correct && x.result.rationale)
      .map(x => {
        const mine = String(x.result.id) === String(state.selected);
        return `<li${mine ? ` class="is-mine"` : ""}><b>${x.seq}번</b>${mine ? `<span class="mine-tag">내 답</span>` : ""}`
          + `<span>${escapeHtml(x.result.rationale)}</span></li>`;
      });

    if (rows.length === 0) return "";
    return `<div class="explain wrong-analysis"><div class="wrong-analysis-title">오답 분석</div><ul>${rows.join("")}</ul></div>`;
  }

  /** 채점 결과를 보기 색 + 피드백 박스로 표시하고, [다음] 버튼으로 바꾼다. */
  function showFeedback(p, r) {
    // 1) 보기 자체에 색: 정답 보기는 초록, 내가 고른 오답은 빨강.
    //    서버는 정답을 "표시용 텍스트(correctAnswer)"로만 주므로(정답 id는 안 내려줌 — 스펙),
    //    객관식은 보기 text와 문자열 비교로 정답 보기를 찾는다.
    //    순서 배열·짝짓기는 <보기 하나>에 정오가 붙지 않는다 — 맞고 틀림이 배열 전체,
    //    연결 전체의 성질이라 어느 버튼을 초록으로 칠할지 정할 수 없다. 그래서 색은 건드리지
    //    않고 누른 흔적(번호)만 남긴 채 잠근다. 정답은 아래 피드백 상자가 통째로 보여 준다.
    const wholeAnswer = p.type === "ORDERING" || p.type === "MATCHING";
    mountEl.querySelectorAll(".opt").forEach(btn => {
      btn.disabled = true;
      if (wholeAnswer) return;
      const val = btn.dataset.value;
      const isMine = String(val) === String(state.selected);
      let isAnswer;
      if (p.type === "OX") {
        isAnswer = val.toUpperCase() === String(r.correctAnswer).toUpperCase();
      } else {
        const c = (p.choices || []).find(c => String(c.id) === val);
        isAnswer = c && c.text === r.correctAnswer;
      }
      // 색 <그리고> 글자. 초록과 빨강이 같은 회색으로 보이는 사람에게 테두리 색은
      // 아무 정보도 아니라, 어느 보기가 답이었는지 알 방법이 없어진다.
      // "내 답"은 틀렸을 때만 붙인다 — 맞았으면 정답 보기가 곧 내 답이라 두 번 말할 필요가 없다.
      if (isAnswer) {
        btn.classList.add("is-correct");
        btn.insertAdjacentHTML("beforeend", `<span class="mark">✓ 정답</span>`);
      } else if (isMine && !r.correct) {
        btn.classList.add("is-wrong");
        btn.insertAdjacentHTML("beforeend", `<span class="mark">✕ 내 답</span>`);
      }
      btn.classList.remove("selected");
    });
    const shortInput = mountEl.querySelector("#shortInput");
    if (shortInput) shortInput.disabled = true;
    const essayInput = mountEl.querySelector("#essayInput");
    if (essayInput) essayInput.disabled = true;

    /* 2) 피드백 박스 — 판정 / 읽을 것 / 할 수 있는 일, 세 칸으로 나눈다.
     * 예전에는 여섯 가지가 한 초록(빨강) 판 위에 세로로 쌓여, 긴 해설까지 색 판 위에서 읽어야 했고
     * 북마크·제보·토론방이 제각각 다른 모양으로 한 줄씩 차지했다.
     * 색은 판정 띠에만 둔다 — "맞았나"는 한눈에, 해설은 흰 바탕에서 읽힌다. */
    const explain = explanationParts(r.explanation);
    mountEl.querySelector("#feedback").innerHTML = `
      <div class="feedback ${r.correct ? "correct" : "wrong"} fade-in">
        <div class="fb-head">
          ${typeof buuSvg === "function" ? buuSvg("APPRENTICE", r.correct ? "happy" : "oops") : ""}
          <div class="fb-verdict">
          <span class="verdict">${p.type === "ESSAY"
            ? (r.correct ? "✓ 맞게 썼다고 기록했어요" : "다시 볼 문제로 기록했어요")
            : (r.correct ? "✓ 정답이에요" : "✕ 아쉬워요, 오답이에요")}</span>
          ${r.correct || !r.correctAnswer ? "" : `<div class="answer-line">정답: <b>${escapeHtml(r.correctAnswer)}</b></div>`}
          </div>
        </div>
        <div class="fb-body">
          ${arrivalNote(r.arrival)}
          ${explain.html ? `<div class="explain">${explain.html}</div>` : ""}
          ${explain.reread && !r.documentSlug ? `<div class="fb-note">다시 읽을 곳: ${escapeHtml(explain.reread)}</div>` : ""}
          ${wrongAnalysis(p, r)}
          ${anonNote()}
          ${opts.reviewMode ? `<div class="fb-note">${
            r.correct ? "복습 간격이 한 단계 늘어났어요. 다음엔 더 나중에 만나요."
                      : "내일 다시 만나요. 오늘 틀린 건 내일이 복습 타이밍이에요."}</div>` : ""}
        </div>
        <!-- 북마크(V33)·토론방은 채점 뒤에만 낸다 — "다시 봐야겠다"는 판단은 해설을 읽은 직후에 서고,
             토론에는 정답 이야기가 나온다. 제보는 맨 끝에 붙여 곁문으로 둔다. -->
        <div class="fb-tools">
          ${docLink(r, explain.reread)}
          ${bookmarkButton("PROBLEM", pidOf(p))}
          ${roomLink(pidOf(p))}
          ${reportBlock(p.id)}
        </div>
      </div>`;

    hydrateBookmarks(mountEl.querySelector("#feedback"));

    // 3) 제출 버튼 → 다음/결과 버튼으로 교체
    const isLast = state.idx === problems.length - 1;
    const actions = mountEl.querySelector(".player-actions");
    actions.innerHTML = `<button id="nextBtn" class="btn-lg">${isLast ? "결과 보기 →" : "다음 문제 →"}</button>`;
    actions.querySelector("#nextBtn").addEventListener("click", next);
    actions.querySelector("#nextBtn").focus();   // Enter로 바로 넘어갈 수 있게 포커스 이동
    shrinkKeyHint(isLast);
  }

  /* ── 진행/종료 ── */

  function next() {
    if (!state.answered) return;
    if (state.idx === problems.length - 1) { finish(); return; }
    state.idx++;
    state.selected = null;
    state.answered = false;
    // 순서·짝짓기 상태도 같이 비운다 — 안 비우면 다음 문제의 보기에 앞 문제의 번호가 붙는다.
    state.order = [];
    state.pairs = [];
    state.matchLeft = null;
    state.essayModel = null;
    render();
    window.scrollTo({ top: 0 });   // 긴 해설을 읽고 내려간 스크롤을 문제 위치로 되돌린다
  }

  function finish() {
    state.finished = true;
    document.removeEventListener("keydown", keyHandler);

    // 점수는 <이번에 푼 것>이 아니라 <세트 전체> 기준으로 낸다 — 2026-09-09.
    //
    // 오늘의 퀴즈에서 실제로 이런 화면이 나왔다: 열 문제 중 아홉을 풀어 둔 사람이 남은
    // 한 문제를 맞히자 "1 / 1 · 완벽해요! 정답률 100%"라고 축하했다. 그날 성적은 4/10이었다.
    // 진행 표시는 이미 세트 기준으로 맞춰 뒀는데(offset·total) 점수만 회차 기준이라,
    // 같은 흐름 안에서 두 숫자가 다른 것을 세고 있었다.
    //
    // opts.total이 없으면(자유 퀴즈·복습) 예전과 똑같다 — 그쪽은 한 회차가 곧 전부다.
    const total = opts.total || problems.length;
    const score = (opts.offsetScore || 0) + state.score;
    const pct = Math.round((score / total) * 100);
    // 이어서 푼 경우에만 이번 회차 몫을 따로 적는다. 늘 적으면 한 번에 다 푼 사람에게는
    // 같은 말이 두 줄로 반복된다.
    const 이어서 = (opts.offset || 0) > 0
      ? ` <span class="meta">(이번에 푼 ${problems.length}문제 중 ${state.score}개 정답)</span>`
      : "";
    // 점수대별 한 줄 코멘트 — 숫자만 던지는 것보다 "다음 행동"을 제안하는 쪽이 학습 사이트답다
    const msg = pct === 100 ? "완벽해요!"
      : pct >= 80 ? "훌륭해요! 조금만 더 다듬으면 완벽"
      : pct >= 50 ? "좋아요, 틀린 문제만 복습하면 금방 올라요"
      : "괜찮아요, 지금 틀린 게 실전에서 안 틀리는 길이에요";

    // 역 도착 화면에는 큰 부우가 이미 나온다. 같은 화면에 둘을 세우지 않는다
    const buu = state.arrivals.length || typeof buuSvg !== "function" ? ""
      : buuSvg("APPRENTICE", pct >= 80 ? "happy" : pct >= 50 ? "hello" : "point");

    const missHtml = state.misses.length === 0 ? "" : `
      <div class="review-list">
        <h2>틀린 문제 복기 (${state.misses.length}개)</h2>
        ${state.misses.map(m => `
          <div class="card">
            <div>${problemNoHtml(m.pid)}</div>
            ${wrongCardHtml(m, { foldExplanation: true })}
            <!-- 틀린 문제를 다시 읽는 이 자리가 "왜 이게 답이지"를 묻고 싶어지는 때다. -->
            <div>${roomLink(m.pid)}</div>
          </div>`).join("")}
        <!-- 로그인한 사람에게만 참인 문장이다 — 2026-09-08.
             비로그인 채점은 아무것도 남기지 않으므로(QuizService.check) 사다리에 올라간 것도,
             내일 만날 것도 없다. 게다가 /review.html은 보호 경로라 눌러도 로그인으로 튕긴다.
             방금 푼 사람에게 <할 수 없는 약속>을 하는 대신, 가입하면 그렇게 된다고 적는다. -->
        ${isLoggedIn()
          ? `<p class="meta">틀린 문제는 <a href="/review.html">복습</a> 사다리에 자동으로 올라갔어요 —
               내일 "오늘의 복습"에서 다시 만나요.</p>`
          : `<p class="meta">지금은 기록이 남지 않았어요. <a href="/signup.html">가입하면</a>
               틀린 문제가 복습 사다리에 올라가 내일 다시 나와요.</p>`}
      </div>`;

    // 다시 풀기를 감출 수 있게 한다(opts.retry === false) — 2026-09-09.
    // 오늘의 퀴즈에는 이 버튼이 어울리지 않는다: 그 세트는 이미 다 푼 것으로 서버에 기록됐고,
    // 다시 풀면 같은 문제의 제출 이력과 복습 사다리만 한 번 더 흔든다. 오늘 몫을 끝낸 사람이
    // 할 일은 다시 푸는 것이 아니라 <복습을 보거나 자유 퀴즈로 더 푸는 것>이다.
    const examHtml = !opts.exam ? "" : `
      <div class="card">
        <h2>분야별 맞힌 수</h2>
        <ul class="exam-domains">${Object.entries(state.examDomains).map(([dm, [ok, n]]) =>
          `<li><span>${escapeHtml(domainLabel(dm))}</span><b>${ok} / ${n}</b></li>`).join("")}</ul>
        ${state.unanswered.length ? `<p class="meta">답하지 않은 문제 ${state.unanswered.length}개는 오답으로 셌어요.
          눌러서 다시 풀어 보세요.</p><ul>${state.unanswered.map(p =>
          `<li><a href="/quiz.html?problemId=${pidOf(p)}">${problemNoHtml(pidOf(p))}${escapeHtml(shortQuestion(p.question))}</a></li>`).join("")}</ul>` : ""}
      </div>`;

    const retryHtml = opts.retry === false ? ""
      : `<button id="retryBtn" class="btn-outline">같은 문제 다시 풀기</button>`;

    mountEl.innerHTML = `
      ${arrivalHtml(state.arrivals)}
      <div class="card score-board fade-in">
        <div class="score-head">
          ${buu}
          <div>
            <div class="big">${score}<small> / ${total}</small></div>
            <div class="msg">${msg}</div>
            <div class="sub">정답률 ${pct}%${이어서}</div>
          </div>
        </div>
        <div class="actions">
          ${retryHtml}
          <button id="exitBtn">${escapeHtml(opts.exitLabel || "새 퀴즈 만들기")}</button>
        </div>
      </div>
      ${examHtml}
      ${missHtml}`;

    // 다시 풀기 = 같은 문제로 플레이어 재시작(상태가 클로저라 통째로 초기화된다).
    // 단, 채점 이력(Submission)은 서버에 또 쌓인다 — 재도전도 학습 이력이므로 의도된 동작.
    mountEl.querySelector("#retryBtn")
      ?.addEventListener("click", () => startPlayer(mountEl, problems, opts));
    mountEl.querySelector("#exitBtn").addEventListener("click", () => {
      if (opts.onExit) opts.onExit();
    });

    drawProblemDiagrams(mountEl);
    announceArrival(mountEl);
    loadReviewBadge();             // 방금 틀린 문제로 복습 개수가 바뀌었을 수 있다 — 배지 갱신
    if (opts.onFinish) opts.onFinish(score, total, state.misses);
    window.scrollTo({ top: 0 });
  }
}

/** 지문을 상황 설명과 마지막 묻는 문장으로 가른다. 자료는 둘 사이에 두고, 묻는 문장만 「질문」 표와 함께 굵게 둔다.
 *  고급 지문은 "상황: …"처럼 이름 붙은 줄로 온다(prompts/problem/system.txt [고급 지문의 꼴]).
 *  줄 이름은 서버 ProblemItemRule.QUESTION_ROW와 같아야 한다. */
const QUESTION_ROW = /^(상황|조건|증상|확인한 것|용어): *(.+)$/;
function questionHtml(question, exhibitHtml) {
  const rows = [], terms = [], rest = [];
  for (const line of String(question ?? "").trim().split(/\s*\n\s*/)) {
    const m = QUESTION_ROW.exec(line);
    if (!m) rest.push(line);
    else if (m[1] === "용어") terms.push(m[2].split(" = "));
    else rows.push(`<div><dt>${m[1]}</dt><dd>${escapeHtml(m[2])}</dd></div>`);
  }
  const sentences = rest.join(" ").split(/(?<=[.?!])\s+/);
  const ask = sentences.pop();
  const situation = sentences.join(" ");
  const termHtml = terms.map(([name, ...mean]) => `<b>${escapeHtml(name)}</b> ${escapeHtml(mean.join(" = "))}`).join("<br>");
  return `<div class="q-text">${rows.length ? `<dl class="q-rows">${rows.join("")}</dl>` : ""}`
    + `${situation ? `<p class="q-situation">${escapeHtml(situation)}</p>` : ""}${exhibitHtml}`
    + `${termHtml ? `<p class="q-terms">${termHtml}</p>` : ""}`
    + `<div class="q-ask"><span class="q-ask-tag">질문</span><p>${escapeHtml(ask)}</p></div></div>`;
}

/* 근거 개념 문서 링크 — 채점 결과 안에만 붙는다(docs/15 3단계).
 *
 * 이 문서는 이 문제의 <출제 근거>다. 풀기 전에 보여주면 답을 알려주는 꼴이라,
 * 해설과 똑같이 "제출이라는 대가를 치른 뒤에만" 나타나야 한다.
 * 서버가 실재하는 문서일 때만 slug를 내려주므로(QuizSubmitResponse) 여기서는 존재 여부를
 * 다시 따지지 않는다 — 규칙이 두 곳에 있으면 언젠가 어긋난다.
 *
 * 새 탭(target=_blank)으로 여는 이유: 퀴즈는 여러 문제를 이어서 푸는 흐름이라, 같은 탭에서
 * 문서로 이동하면 풀던 세트가 통째로 날아간다(점수·진행 상태가 화면 메모리에만 있다). */
/* 안내가 다른 편의 절을 가리키면 그 편을 연다. 개념편 문제는 입문편 절을 가리킬 수 있다(docs/15 출제) */
function rereadSlug(slug, reread) {
  const m = /^(개념편|입문편|심화편) /.exec(reread || "");
  if (!m) return slug;
  return slug.replace(/-(advanced|concept)$/, "") + { 개념편: "-concept", 입문편: "", 심화편: "-advanced" }[m[1]];
}

function docLink(r, reread) {
  if (!r.documentSlug) return "";
  const href = `/document.html?slug=${encodeURIComponent(rereadSlug(r.documentSlug, reread))}`;
  // 해설 끝의 "(…절을 다시 읽어 보라)"를 링크 곁으로 옮겼다. 본문에 두면 바로 아래 링크와 같은 말을 두 번 한다
  const where = reread ? ` <span class="fb-doc-where">${escapeHtml(reread)}</span>` : "";
  return `<a class="fb-doc" href="${href}" target="_blank" rel="noopener">${icon("book")} 개념 문서 읽기${where}</a>`;
}

/**
 * 해설을 규칙 / 따라가기 / 결론 / 다시 읽을 곳으로 가른다(2026-11-28). 배치 해설은 이 형식으로 쓴다
 * (docs: 해설 형식 예시로 따라가기). 형식이 다른 옛 해설은 줄마다 문단으로 그대로 나온다.
 */
const REREAD_LINE = /^\((.+?)\s*[을를]\s*다시 읽어 보라\)$/;
function explanationParts(text) {
  if (!text) return { html: "", reread: null };
  const lines = String(text).replaceAll("\r\n", "\n").split("\n").map(l => l.trim());
  while (lines.length && !lines[lines.length - 1]) lines.pop();
  const m = (lines[lines.length - 1] || "").match(REREAD_LINE);
  if (m) lines.pop();
  // 따라가기 줄 「행동: 결과」는 번호 단계로 묶는다. 콜론 앞 따옴표가 홀수면 따옴표 속 명령의 콜론이라 단계로 보지 않는다
  const STEP_LINE = /^([^:]{2,60}):\s+(.+)$/;
  const stepOf = l => { const m = l.match(STEP_LINE); return m && (m[1].match(/["“”]/g) || []).length % 2 === 0 ? m : null; };
  const arrow = s => escapeHtml(s).replaceAll("→", `<span class="exp-arrow">→</span>`);
  const out = [];
  let steps = [];
  const flush = () => { if (steps.length) out.push(`<ol class="exp-steps">${steps.join("")}</ol>`); steps = []; };
  lines.filter(Boolean).forEach(l => {
    const s = !/^(규칙|그래서)/.test(l) && stepOf(l);
    if (s) { steps.push(`<li><b>${escapeHtml(s[1])}</b><span>${arrow(s[2])}</span></li>`); return; }
    flush();
    if (/^규칙\s*:/.test(l)) {
      out.push(`<div class="exp-rule"><span class="exp-label">규칙</span>${escapeHtml(l.replace(/^규칙\s*:\s*/, ""))}</div>`);
    } else if (/^그래서\s/.test(l)) {
      out.push(`<p class="exp-conclusion"><span class="exp-label">★ 그래서</span>${escapeHtml(l.replace(/^그래서\s+/, ""))}</p>`);
    } else {
      out.push(`<p>${arrow(l)}</p>`);
    }
  });
  flush();
  const html = out.join("");
  return { html, reread: m ? m[1].replace(/^(개념편|입문편|심화편)의\s/, "$1 ") : null };
}

/**
 * 틀린 문제를 다시 읽는 카드: 지문·자료·내 답·정답·해설. 결과 화면 복기와 복습 화면(review.html)이 함께 쓴다.
 * w의 필드 이름은 오답노트 응답(WrongAnswerItem)과 같다.
 */
function wrongCardHtml(w, { foldExplanation = false } = {}) {
  const exp = explanationParts(w.explanation);
  const expHtml = exp.html ? `<div class="explain">${exp.html}</div>` : "";
  return `<div class="wrong-card">
    ${questionHtml(w.question, codeBlockHtml(w.code, w.codeFocusLine, w.codeLanguage))}
    <div class="wc-answer is-mine"><span class="wc-tag">✕ 내 답</span><p>${escapeHtml(w.myAnswer)}</p>${
      w.myAnswerRationale ? `<div class="wc-why"><b>왜 틀렸나</b> ${escapeHtml(w.myAnswerRationale)}</div>` : ""}</div>
    ${w.correctAnswer // 서술형은 한 줄 정답이 없다. 모범 답안은 해설 자리에 나온다
      ? `<div class="wc-answer is-correct"><span class="wc-tag">✓ 정답</span><p>${escapeHtml(w.correctAnswer)}</p></div>` : ""}
    ${foldExplanation && expHtml ? `<details class="wc-exp"><summary>해설 보기</summary>${expHtml}</details>` : expHtml}
    ${exp.reread && !w.documentSlug ? `<div class="fb-note">다시 읽을 곳: ${escapeHtml(exp.reread)}</div>` : ""}
    ${docLink(w, exp.reread)}
  </div>`;
}
