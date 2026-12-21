// GarminCoach v5 mock charts (synthetic). Same grammar as v4 final/charts.js; v5 change: "je normaal" is the metric's own
// tint with dashed edges in the metric hue (was neutral grey), and "now" is a ring in --now (ink; coral in B Track).
const NS = 'http://www.w3.org/2000/svg';
const el = (n, a = {}, p) => { const e = document.createElementNS(NS, n); for (const k in a) e.setAttribute(k, a[k]); if (p) p.appendChild(e); return e; };
function frame(host, h, label) {
  const w = Math.min(host.clientWidth || 120, 640);
  const svg = el('svg', { width: w, height: h, viewBox: `0 0 ${w} ${h}`, role: 'img', 'aria-label': label });
  host.prepend(svg); return { svg, w };
}
const band = (svg, w, y1, y2, m) => {
  el('rect', { x: 0, y: y1, width: w, height: y2 - y1, fill: `var(--${m}-tint)`, rx: 3 }, svg);
  for (const y of [y1, y2]) el('line', { x1: 0, x2: w, y1: y, y2: y, stroke: `var(--${m})`, 'stroke-width': 1, 'stroke-dasharray': '3 3', opacity: 1 }, svg);
};
const nowDot = (svg, x, y, m, r = 5) => {
  el('circle', { cx: x, cy: y, r: r + 2.5, fill: 'var(--surface)' }, svg);
  el('circle', { cx: x, cy: y, r, fill: `var(--${m})`, stroke: 'var(--now)', 'stroke-width': 2 }, svg);
};
function dom(vals, lo, hi) { const a = Math.min(lo, ...vals), b = Math.max(hi, ...vals), p = (b - a) * 0.14; return [a - p, b + p]; }

const GC = {
  bandLine(host, o) {
    const m = o.metric || 'hrv', h = o.h, { svg, w } = frame(host, h, o.label);
    const gut = o.endLabel ? 50 : 8, [a, b] = dom(o.data, o.band.low, o.band.high), y = (v) => h - ((v - a) / (b - a)) * h;
    const x = (i) => 2 + i * ((w - gut - 4) / (o.data.length - 1));
    band(svg, w - gut + 6, y(o.band.high), y(o.band.low), m);
    el('polyline', { points: o.data.map((v, i) => `${x(i)},${y(v)}`).join(' '), fill: 'none', stroke: `var(--${m})`, 'stroke-width': o.h > 60 ? 2.25 : 2, 'stroke-linejoin': 'round', 'stroke-linecap': 'round' }, svg);
    const n = o.data.length - 1; nowDot(svg, x(n), y(o.data[n]), m, o.h > 60 ? 5.5 : 4.5);
    if (o.endLabel) { const s = document.createElement('span'); s.className = 'endlab'; s.style.top = y(o.data[n]) + 'px'; s.textContent = o.endLabel; host.appendChild(s); }
  },
  weekBars(host, o) {
    const h = o.h, { svg, w } = frame(host, h, o.label), data = o.data;
    const max = Math.max(o.normal.high, ...data) * 1.12, y = (v) => h - (v / max) * h;
    const n = data.length, bw = Math.min(o.wide ? 16 : 9, (w / n) * 0.55), step = (w - bw) / (n - 1);
    band(svg, w, y(o.normal.high), y(o.normal.low), 'load');
    data.forEach((v, i) => {
      el('rect', { x: i * step, y: y(v), width: bw, height: h - y(v), rx: 1.5, fill: i === n - 1 ? 'var(--load)' : 'var(--load)', opacity: 1 }, svg);
      if (i === n - 1) el('rect', { x: i * step - 2, y: y(v) - 4, width: bw + 4, height: 2.5, fill: 'var(--now)' }, svg);
    });
    el('line', { x1: 0, x2: w, y1: h - .5, y2: h - .5, stroke: 'var(--ink3)', 'stroke-width': 1 }, svg);
  },
  shortBars(host, o) {
    const h = o.h, { svg, w } = frame(host, h, o.label), n = o.diff.length, mid = 6;
    const lo = Math.min(...o.diff), y = (v) => mid + (Math.max(0, -v) / -lo) * (h - mid - 2), bw = Math.min(o.wide ? 16 : 9, (w / n) * .55), step = (w - bw) / (n - 1);
    o.diff.forEach((v, i) => {
      if (v < 0) el('rect', { x: i * step, y: mid, width: bw, height: y(v) - mid, rx: 1.5, fill: 'var(--sleep)' }, svg);
      else el('rect', { x: i * step, y: mid - 4, width: bw, height: 4, rx: 1, fill: 'var(--sleep-tint)', stroke: 'var(--sleep)', 'stroke-width': 1 }, svg);
    });
    el('line', { x1: 0, x2: w, y1: mid, y2: mid, stroke: 'var(--ink)', 'stroke-width': 1.5 }, svg);
  },
  weight(host, o) {
    const h = o.h, { svg, w } = frame(host, h, o.label), [a, b] = [o.goal - .6, Math.max(...o.data) + .3], y = (v) => h - ((v - a) / (b - a)) * h;
    const x = (i) => 4 + i * ((w - 12) / (o.data.length - 1));
    el('line', { x1: 0, x2: w, y1: y(o.goal), y2: y(o.goal), stroke: 'var(--ink3)', 'stroke-width': 1.5, 'stroke-dasharray': '4 3' }, svg);
    el('polyline', { points: o.data.map((v, i) => `${x(i)},${y(v)}`).join(' '), fill: 'none', stroke: 'var(--weight)', 'stroke-width': 2, 'stroke-linejoin': 'round' }, svg);
    const n = o.data.length - 1; nowDot(svg, x(n), y(o.data[n]), 'weight', 4.5);
  },
  effect(host, o) {
    const h = 44, { svg, w } = frame(host, h, o.label), x = (v) => ((v - o.min) / (o.max - o.min)) * w;
    el('rect', { x: x(o.band[0]), y: 4, width: x(o.band[1]) - x(o.band[0]), height: h - 8, fill: 'var(--surface2)', rx: 4 }, svg);
    el('line', { x1: 0, x2: w, y1: h / 2, y2: h / 2, stroke: 'var(--hair)', 'stroke-width': 1 }, svg);
    o.other.forEach((v, i) => el('circle', { cx: x(v), cy: h / 2 + (i % 2 ? 7 : -7), r: 3.5, fill: 'none', stroke: 'var(--ink3)', 'stroke-width': 1.3 }, svg));
    o.pts.forEach((v, i) => el('path', { d: `M${x(v)} ${h / 2 + (i % 2 ? 8 : -6) - 5}l4.5 8h-9z`, fill: 'var(--bb)' }, svg));
    el('line', { x1: x(o.mean), x2: x(o.mean), y1: 0, y2: h, stroke: 'var(--bb)', 'stroke-width': 2.5 }, svg);
  },
};
