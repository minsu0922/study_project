/* 노선도 자동 배치와 그리기 — 기술 지도(map.js)와 관리자 「노선도」 미리보기가 같이 쓴다.
 * 좌표를 손으로 정하지 않는다. 같은 데이터면 늘 같은 그림이 나온다.
 * escapeHtml(api.js)에 기댄다. */

const LineMap = (() => {
  const ROW_H = 74;       // 노선 사이. 두 줄 이름이 위아래로 들어가는 높이
  const X0 = 160;         // 환승역과 역 이름이 놓일 수 있는 왼쪽 끝. 노선 이름표(150)와 띄운 값
  const Y0 = 40;
  const PLATE_W = 150;
  const BEND = ROW_H / 2 - 13;   // 꺾여 만날 때 노선이 옮겨 가는 높이

  /**
   * @param domains [{code, topics:[{id}]}]
   * @param links   [[주제 id, 주제 id]]
   * @returns {{order: string[], groups: {ids: number[], lo: number, hi: number}[]}} 노선 차례와, 놓을 순서대로의 환승역
   */
  function layout(domains, links) {
    const codeOf = new Map();
    domains.forEach(d => d.topics.forEach(t => codeOf.set(t.id, d.code)));
    const pairs = links.filter(([a, b]) => codeOf.has(a) && codeOf.has(b) && codeOf.get(a) !== codeOf.get(b));

    // 이어진 주제를 한 덩어리로 묶는다. 셋이 이어지면 환승역 하나다
    const parent = new Map();
    pairs.flat().forEach(id => parent.set(id, id));
    const root = id => {
      while (parent.get(id) !== id) id = parent.get(id);
      return id;
    };
    pairs.forEach(([a, b]) => parent.set(root(a), root(b)));
    const byRoot = new Map();
    [...parent.keys()].sort((a, b) => a - b).forEach(id => {
      const r = root(id);
      if (!byRoot.has(r)) byRoot.set(r, []);
      byRoot.get(r).push(id);
    });
    const groups = [...byRoot.values()];

    // 환승 거리(노선 간격의 제곱 합)가 줄어드는 동안 노선 차례를 바꾼다
    const span = (g, order) => {
      const rows = g.map(id => order.indexOf(codeOf.get(id)));
      return [Math.min(...rows), Math.max(...rows)];
    };
    const cost = order => groups.reduce((sum, g) => {
      const [lo, hi] = span(g, order);
      return sum + (hi - lo) * (hi - lo);
    }, 0);
    let order = domains.map(d => d.code);
    let best = cost(order);
    for (let moved = true; moved;) {
      moved = false;
      for (let a = 0; a < order.length; a++) {
        for (let b = 0; b < order.length; b++) {
          if (a === b) continue;
          for (const insert of [false, true]) {
            const next = [...order];
            if (insert) next.splice(b, 0, next.splice(a, 1)[0]);
            else [next[a], next[b]] = [next[b], next[a]];
            const c = cost(next);
            if (c < best) { best = c; order = next; moved = true; }
          }
        }
      }
    }

    // 넓게 걸친 덩어리부터 놓아야 좁은 것이 그 사이를 메운다
    const placed = groups.map(ids => {
      const [lo, hi] = span(ids, order);
      return { ids, lo, hi };
    }).sort((x, y) => (y.hi - y.lo) - (x.hi - x.lo) || x.lo - y.lo || x.ids[0] - y.ids[0]);
    return { order, groups: placed };
  }

  /** 그린 이름의 어림 폭. 실제로 재려면 화면에 그려야 해서 글자 종류로 어림한다 */
  function textWidth(name, max) {
    const parts = twoLines(name).split("<br>");
    const w = Math.max(...parts.map(part => [...part].reduce((sum, ch) => sum + (ch.charCodeAt(0) > 0x1100 ? 12.6 : 8.4), 0)));
    return Math.min(max, w + 6);
  }

  const isBend = g => g.hi - g.lo === 1 && g.ids.length === 2;

  /**
   * 환승역의 가로 자리. 노선(줄)마다 쓴 구간을 적어 두고 왼쪽부터 처음 들어가는 자리에 놓는다.
   * 통로 환승역은 이름이 오른쪽에, 꺾여 만나는 환승역은 이름이 위아래 가운데에 놓여 필요한 폭이 다르다.
   */
  function pack(groups, order, topic, rowOf) {
    const taken = order.map(() => []);
    return groups.map(g => {
      const need = new Map();   // 줄 → [왼쪽, 오른쪽]
      let flat = 0;
      if (isBend(g)) {
        // 꺾인 선이 이름 옆을 다 지난 뒤에 제 줄로 돌아가게 바닥 길이를 이름 폭에 맞춘다
        flat = Math.max(20, ...g.ids.map(id => textWidth(topic.get(id).shortName, 116) / 2 - 8));
        for (let r = g.lo; r <= g.hi; r++) need.set(r, [flat + BEND + 3, flat + BEND + 3]);
      } else {
        for (let r = g.lo; r <= g.hi; r++) need.set(r, [18, 18]);
        g.ids.forEach(id => {
          const r = rowOf(id);
          const right = Math.max(need.get(r)[1], 15 + textWidth(topic.get(id).shortName, 84) + 6);
          need.set(r, [18, right]);
        });
      }
      const left = Math.max(...[...need.values()].map(v => v[0]));
      for (let x = X0 + left; ; x += 2) {
        let free = true;
        for (const [r, [l, rr]] of need) {
          if (taken[r].some(([a, b]) => x - l < b && x + rr > a)) { free = false; break; }
        }
        if (!free) continue;
        for (const [r, [l, rr]] of need) taken[r].push([x - l, x + rr]);
        return { ...g, x, flat, right: x + Math.max(...[...need.values()].map(v => v[1])) };
      }
    });
  }

  const color = d => `var(--line-${d.colorNo})`;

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

  function icon(state, size = 20, c) {
    return `<svg class="lm-mark" width="${size}" height="${size}" viewBox="0 0 22 22" aria-hidden="true">${mark(state, 11, 11, c)}</svg>`;
  }

  /** 띄어쓰기에서 두 줄로 나눈다. 두 줄 길이가 가장 고른 자리를 고른다 */
  function twoLines(name) {
    const words = name.split(" ");
    if (words.length < 2 || name.length < 5) return escapeHtml(name);
    let best = null;
    for (let k = 1; k < words.length; k++) {
      const a = words.slice(0, k).join(" "), b = words.slice(k).join(" ");
      const m = Math.max(a.length, b.length);
      if (!best || m <= best[0]) best = [m, `${escapeHtml(a)}<br>${escapeHtml(b)}`];
    }
    return best[1];
  }

  /**
   * 전체 노선도. 노선과 환승역만 그려 주제가 늘어도 높이가 그대로다.
   *
   * @param opt.state    주제 → 상태
   * @param opt.stateName 상태 → 화면 글자
   * @param opt.sub      분야 → 이름표 아래 작은 글자
   * @param opt.line     고른 분야 코드
   * @param opt.selected 강조할 주제 id 모음(Set)
   */
  function html(domains, links, opt) {
    const { order, groups: unplaced } = layout(domains, links);
    const topic = new Map(), domainOf = new Map(), byCode = new Map();
    domains.forEach(d => {
      byCode.set(d.code, d);
      d.topics.forEach(t => { topic.set(t.id, t); domainOf.set(t.id, d); });
    });
    const groups = pack(unplaced, order, topic, id => order.indexOf(domainOf.get(id).code));
    const width = Math.ceil(Math.max(X0 + 60, ...groups.map(g => g.right + 14)));
    const height = Y0 * 2 + (order.length - 1) * ROW_H;

    const rows = order.map(() => []), pos = new Map();
    let walk = "", caps = "", lines = "", marks = "", labels = "";
    groups.forEach(g => {
      const gx = g.x, bend = isBend(g);
      g.ids.forEach(id => {
        const d = domainOf.get(id), t = topic.get(id), r = order.indexOf(d.code), up = r === g.lo;
        const y = Y0 + r * ROW_H + (bend ? (up ? 1 : -1) * BEND : 0);
        pos.set(id, { x: gx, y, flat: g.flat });
        rows[r].push(pos.get(id));
        const s = opt.state(t);
        const on = opt.selected && opt.selected.has(id);
        const cls = bend ? (up ? "lm-above" : "lm-below") : "lm-side";
        const left = bend ? gx : gx + 15, top = bend ? (up ? y - 15 : y + 15) : y - 6;
        labels += `<button type="button" class="lm-s ${cls}${s === "none" ? " is-none" : ""}${on ? " is-on" : ""}" data-topic="${id}"
          style="left:${left}px;top:${top}px" title="${escapeHtml(t.shortName)}"
          aria-label="${escapeHtml(`${t.shortName}, ${d.label}, ${opt.stateName(s)}`)}"><span>${twoLines(t.shortName)}</span></button>`;
        marks += mark(s, gx, y, color(d));
      });
      const ys = g.ids.map(id => pos.get(id).y), a = Math.min(...ys), b = Math.max(...ys);
      if (bend) {
        caps += `<rect x="${gx - 13}" y="${a - 13}" width="26" height="${b - a + 26}" rx="13" style="fill:var(--card);stroke:var(--text)" stroke-width="2.6"/>`;
      } else {
        walk += `<path d="M${gx} ${a}V${b}" style="stroke:var(--text)" stroke-width="7"/><path d="M${gx} ${a}V${b}" style="stroke:var(--card)" stroke-width="2.4"/>`;
        ys.forEach(y => { caps += `<circle cx="${gx}" cy="${y}" r="13" style="fill:var(--card);stroke:var(--text)" stroke-width="2.6"/>`; });
      }
    });

    order.forEach((code, r) => {
      const y = Y0 + r * ROW_H, d = byCode.get(code), active = code === opt.line;
      const stops = rows[r].sort((a, b) => a.x - b.x);
      let path = `M${PLATE_W} ${y}`;
      stops.forEach(q => {
        if (q.y === y) { path += `H${q.x}`; return; }
        path += `H${q.x - BEND - q.flat}L${q.x - q.flat} ${q.y}H${q.x + q.flat}L${q.x + BEND + q.flat} ${y}`;
      });
      const last = stops[stops.length - 1];
      path += `H${last ? last.x + (last.y === y ? 30 : last.flat + BEND + 10) : X0 + 20}`;
      lines += `<path d="${path}" fill="none" style="stroke:var(--card)" stroke-width="${active ? 17 : 13}" stroke-linejoin="round"/>`
        + `<path d="${path}" fill="none" style="stroke:${color(d)}" stroke-width="${active ? 11 : 7}" stroke-linejoin="round"/>`;
      labels += `<button type="button" class="lm-plate" data-line="${escapeHtml(code)}" aria-pressed="${active}"
        style="top:${y}px;background:${color(d)}"><span>${escapeHtml(d.label)}</span><small>${escapeHtml(opt.sub ? opt.sub(d) : `${d.topics.length}역`)}</small></button>`;
    });
    return `<div class="lm" style="width:${width}px;height:${height}px">
      <svg width="${width}" height="${height}" aria-hidden="true">${walk}${lines}${caps}${marks}</svg>${labels}</div>`;
  }

  /** 옆으로 밀어도 노선 이름표가 왼쪽에 남게 한다. 그림을 다시 그려도 한 번만 걸면 된다 */
  function pinPlates(scroller) {
    scroller.addEventListener("scroll", () => scroller.style.setProperty("--lm-x", `${scroller.scrollLeft}px`));
  }

  return { layout, html, icon, color, pinPlates };
})();
