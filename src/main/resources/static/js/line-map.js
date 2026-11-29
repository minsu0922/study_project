/* 노선도 자동 배치와 그리기 — 기술 지도(map.js)와 관리자 「노선도」 미리보기가 같이 쓴다.
 * 좌표를 손으로 정하지 않는다. 같은 데이터면 늘 같은 그림이 나온다.
 * escapeHtml(api.js)에 기댄다. */

const LineMap = (() => {
  const ROW_H = 74;       // 노선 사이. 두 줄 이름이 위아래로 들어가는 높이
  const X0 = 160;         // 환승역과 역 이름이 놓일 수 있는 왼쪽 끝. 노선 이름표(150)와 띄운 값
  const Y0 = 44;
  const DOT_STEP = 24;           // 환승이 아닌 역(점) 사이. 누르는 칸이 24px이라 더 좁히면 겹친다
  const PLATE_W = 150;
  const COL_STEP = 130;          // 한 환승 묶음 안에서 옆 칸까지. 앞 칸의 역 이름을 지난 자리다
  const BEND = ROW_H / 2 - 13;   // 꺾여 만날 때 노선이 옮겨 가는 높이

  /**
   * @param domains [{code, topics:[{id}]}]
   * @param links   [[주제 id, 주제 id]]
   * @returns {{order: string[], groups: {ids: number[], links: number[][], lo: number, hi: number}[]}} 노선 차례와, 놓을 순서대로의 환승역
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
      return { ids, links: pairs.filter(([a]) => ids.includes(a)), lo, hi };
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
   * 통로 환승역 묶음의 모양. 보통은 세로 한 줄이다. 같은 노선의 역이 둘 이상이면 둘째부터 옆 칸에 놓고,
   * 그 역과 이어진 역을 옆으로 늘려 닿게 한다. 한 칸에 겹쳐 놓으면 두 역이 같은 점이 된다.
   */
  function walkShape(g, topic, rowOf) {
    const cell = new Set(), cols = new Map(), verts = [];
    let last = 0;   // 지금까지 쓴 맨 끝 칸
    const key = (row, k) => `${row}:${k}`;
    const next = id => g.links.filter(p => p.includes(id)).map(p => (p[0] === id ? p[1] : p[0])).sort((a, b) => rowOf(a) - rowOf(b) || a - b);
    const start = [...g.ids].sort((a, b) => rowOf(a) - rowOf(b) || a - b)[0];
    cols.set(start, [0, 0]);
    cell.add(key(rowOf(start), 0));
    const queue = [start];
    while (queue.length) {
      const id = queue.shift();
      for (const other of next(id)) {
        if (cols.has(other)) continue;
        const from = cols.get(id);
        // 부모 역을 옆으로 늘려 닿을 수 있고, 이 역의 줄이 비어 있는 첫 칸
        let k = -1;
        for (let c = from[0]; c <= last + 1; c++) {
          if (c > from[1] && cell.has(key(rowOf(id), c))) break;   // 옆이 다른 역이라 더 못 늘린다
          if (!cell.has(key(rowOf(other), c))) { k = c; break; }
        }
        if (k < 0) {
          // 닿을 칸이 없으면 통로 없이 맨 끝 칸에 놓는다. 갈아타기 단추는 역 목록에 그대로 있다
          last++;
          cols.set(other, [last, last]);
          cell.add(key(rowOf(other), last));
          queue.push(other);
          continue;
        }
        last = Math.max(last, k);
        for (let c = from[1] + 1; c <= k; c++) cell.add(key(rowOf(id), c));
        from[1] = Math.max(from[1], k);
        cols.set(other, [k, k]);
        cell.add(key(rowOf(other), k));
        verts.push({ k, a: Math.min(rowOf(id), rowOf(other)), b: Math.max(rowOf(id), rowOf(other)) });
        queue.push(other);
      }
    }
    const segs = [];   // [줄, 왼쪽, 오른쪽]
    verts.forEach(v => {
      for (let row = v.a; row <= v.b; row++) segs.push([row, v.k * COL_STEP - 18, v.k * COL_STEP + 18]);
    });
    g.ids.forEach(id => {
      const [k0, k1] = cols.get(id);
      segs.push([rowOf(id), k0 * COL_STEP - 18, k1 * COL_STEP + 15 + textWidth(topic.get(id).shortName, 104) + 6]);
    });
    return { cols, verts, segs };
  }

  /**
   * 환승역의 가로 자리. 노선(줄)마다 쓴 구간을 적어 두고 왼쪽부터 처음 들어가는 자리에 놓는다.
   * 통로 환승역은 이름이 오른쪽에, 꺾여 만나는 환승역은 이름이 위아래 가운데에 놓여 필요한 폭이 다르다.
   */
  function pack(groups, order, topic, rowOf) {
    const taken = order.map(() => []);
    return groups.map(g => {
      let flat = 0, shape = null, segs;
      if (isBend(g)) {
        // 꺾인 선이 이름 옆을 다 지난 뒤에 제 줄로 돌아가게 바닥 길이를 이름 폭에 맞춘다
        flat = Math.max(20, ...g.ids.map(id => textWidth(topic.get(id).shortName, 116) / 2 - 8));
        segs = [g.lo, g.hi].map(row => [row, -flat - BEND - 3, flat + BEND + 3]);
      } else {
        shape = walkShape(g, topic, rowOf);
        segs = shape.segs;
      }
      for (let x = X0 - Math.min(...segs.map(v => v[1])); ; x += 2) {
        if (segs.some(([row, l, rr]) => taken[row].some(([a, b]) => x + l < b && x + rr > a))) continue;
        segs.forEach(([row, l, rr]) => taken[row].push([x + l, x + rr]));
        return { ...g, x, flat, shape, right: x + Math.max(...segs.map(v => v[2])) };
      }
    });
  }

  /**
   * 환승이 아닌 역을 노선의 빈자리에 왼쪽부터 대기열 순서로 놓는다. 자리가 남으면 고르게 벌리고,
   * 모자라면 노선을 오른쪽으로 늘린다.
   *
   * @param blocked 이 줄에서 못 쓰는 구간 [[왼쪽, 오른쪽]]
   * @param end     지금 노선이 끝나는 자리
   * @returns {number[]} 점의 x
   */
  function dotXs(count, blocked, end) {
    const slots = [];
    let x = X0 + 10;
    const step = () => {
      for (let hit = true; hit;) {
        hit = false;
        for (const [a, b] of blocked) if (x > a && x < b) { x = b; hit = true; }
      }
      slots.push(x);
      x += DOT_STEP;
    };
    while (slots.length < count || x <= end) step();
    // 줄 끝을 넘은 자리는 모자랄 때만 쓴다
    const inside = slots.filter(v => v <= end).length;
    const room = Math.max(count, inside);
    return Array.from({ length: count }, (_, i) => slots[Math.floor((i + .5) * room / count)]);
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
   * 전체 노선도. 환승역은 이름까지, 나머지 역은 이름 없는 점으로 그린다. 주제가 늘어도 높이는 그대로다.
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
    const height = Y0 * 2 + (order.length - 1) * ROW_H;

    let width = Math.max(X0 + 60, ...groups.map(g => g.right + 14));
    const rows = order.map(() => []), blocked = order.map(() => []), pos = new Map();
    let walk = "", caps = "", lines = "", marks = "", labels = "";
    groups.forEach(g => {
      const gx = g.x, bend = isBend(g);
      g.ids.forEach(id => {
        const d = domainOf.get(id), t = topic.get(id), r = order.indexOf(d.code), up = r === g.lo;
        const y = Y0 + r * ROW_H + (bend ? (up ? 1 : -1) * BEND : 0);
        const [k0, k1] = bend ? [0, 0] : g.shape.cols.get(id);
        const x0 = gx + k0 * COL_STEP, x1 = gx + k1 * COL_STEP;
        pos.set(id, { x: x0, end: x1, y, flat: g.flat });
        rows[r].push(pos.get(id));
        const reach = bend ? g.flat + BEND + 10 : 24;
        blocked[r].push([x0 - reach, x1 + reach]);
        const s = opt.state(t);
        const on = opt.selected && opt.selected.has(id);
        const cls = bend ? (up ? "lm-above" : "lm-below") : "lm-side";
        const left = bend ? gx : x1 + 15, top = bend ? (up ? y - 15 : y + 15) : y - 9;
        labels += `<button type="button" class="lm-s ${cls}${s === "none" ? " is-none" : ""}${on ? " is-on" : ""}" data-topic="${id}"
          style="left:${left}px;top:${top}px" title="${escapeHtml(t.shortName)}"
          aria-label="${escapeHtml(`${t.shortName}, ${d.label}, ${opt.stateName(s)}`)}"><span>${twoLines(t.shortName)}</span></button>`;
        marks += mark(s, x0, y, color(d));
        if (!bend) caps += `<rect x="${x0 - 13}" y="${y - 13}" width="${x1 - x0 + 26}" height="26" rx="13" style="fill:var(--card);stroke:var(--text)" stroke-width="2.6"/>`;
      });
      if (bend) {
        const ys = g.ids.map(id => pos.get(id).y), a = Math.min(...ys), b = Math.max(...ys);
        caps += `<rect x="${gx - 13}" y="${a - 13}" width="26" height="${b - a + 26}" rx="13" style="fill:var(--card);stroke:var(--text)" stroke-width="2.6"/>`;
      } else {
        g.shape.verts.forEach(v => {
          for (let r = v.a; r <= v.b; r++) blocked[r].push([gx + v.k * COL_STEP - 16, gx + v.k * COL_STEP + 16]);
          const line = `M${gx + v.k * COL_STEP} ${Y0 + v.a * ROW_H}V${Y0 + v.b * ROW_H}`;
          walk += `<path d="${line}" style="stroke:var(--text)" stroke-width="7"/><path d="${line}" style="stroke:var(--card)" stroke-width="2.4"/>`;
        });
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
      let end = last ? last.end + (last.y === y ? 30 : last.flat + BEND + 10) : X0 + 20;
      const rest = d.topics.filter(t => !pos.has(t.id));
      const xs = dotXs(rest.length, blocked[r], end);
      if (xs.length) end = Math.max(end, xs[xs.length - 1] + 18);
      width = Math.max(width, end + 24);
      rest.forEach((t, i) => {
        const s = opt.state(t), on = opt.selected && opt.selected.has(t.id);
        marks += `<g transform="translate(${xs[i]} ${y}) scale(.82)">${mark(s, 0, 0, color(d))}</g>`;
        // 역 목록에 같은 역이 다 있어 탭 이동에서는 뺀다. 넣으면 노선도를 지나는 데 백 번 눌러야 한다
        labels += `<button type="button" class="lm-dot${on ? " is-on" : ""}" tabindex="-1" data-topic="${t.id}" data-name="${escapeHtml(t.shortName)}"
          style="left:${xs[i]}px;top:${y}px" aria-label="${escapeHtml(`${t.shortName}, ${d.label}, ${opt.stateName(s)}`)}"></button>`;
      });
      path += `H${end}`;
      lines += `<path d="${path}" fill="none" style="stroke:var(--card)" stroke-width="${active ? 17 : 13}" stroke-linejoin="round"/>`
        + `<path d="${path}" fill="none" style="stroke:${color(d)}" stroke-width="${active ? 11 : 7}" stroke-linejoin="round"/>`;
      labels += `<button type="button" class="lm-plate" data-line="${escapeHtml(code)}" aria-pressed="${active}"
        style="top:${y}px;background:${color(d)}"><span>${escapeHtml(d.label)}</span><small>${escapeHtml(opt.sub ? opt.sub(d) : `${d.topics.length}역`)}</small></button>`;
    });
    width = Math.ceil(width);
    return `<div class="lm" style="width:${width}px;height:${height}px">
      <svg width="${width}" height="${height}" aria-hidden="true">${walk}${lines}${caps}${marks}</svg>${labels}</div>`;
  }

  /** 옆으로 밀어도 노선 이름표가 왼쪽에 남게 한다. 그림을 다시 그려도 한 번만 걸면 된다 */
  function pinPlates(scroller) {
    scroller.addEventListener("scroll", () => scroller.style.setProperty("--lm-x", `${scroller.scrollLeft}px`));
  }

  return { layout, html, icon, color, pinPlates };
})();
