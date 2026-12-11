// GarminCoach v4 final mock: chart grammar (system.md §6). Synthetic data only. Deterministic, no animation.
const NS = 'http://www.w3.org/2000/svg';
const el = (n, a = {}, p) => { const e = document.createElementNS(NS, n); for (const k in a) e.setAttribute(k, a[k]); if (p) p.appendChild(e); return e; };
const wide = () => window.matchMedia('(min-width: 900px)').matches;
const tok = (canvas) => canvas ? { band: 'var(--band-bg)', edge: 'var(--edge-bg)' } : { band: 'var(--band)', edge: 'var(--edge)' };
function frame(host, h, label) {
  const w = Math.min(host.clientWidth || 120, host.dataset.max ? +host.dataset.max : 360);
  const svg = el('svg', { width: w, height: h, viewBox: `0 0 ${w} ${h}`, role: 'img', 'aria-label': label });
  svg.style.overflow = 'visible'; svg.style.display = 'block';
  host.prepend(svg); return { svg, w };
}
const dashed = (t, a) => Object.assign(a, { stroke: t.edge, 'stroke-width': 1, 'stroke-dasharray': '3 2' });
function domain(vals, lo, hi) { const a = Math.min(lo, ...vals), b = Math.max(hi, ...vals), p = (b - a) * 0.12; return [a - p, b + p]; }

// Presteren: weekly load bars on the normal-week band; zero-based; ink cap = this week; <= 8 pt phone, <= 14 pt wide.
function weekBars(host, o) {
  const t = tok(o.canvas), data = wide() ? o.data : o.data.slice(-6), h = o.h;
  const { svg, w } = frame(host, h, o.label);
  const max = Math.max(o.normal.high, ...data) * 1.12, y = (v) => h - (v / max) * h;
  const n = data.length, bw = Math.min(wide() ? 14 : 8, (w / n) / 2), step = (w - bw) / (n - 1);
  el('rect', { x: 0, y: y(o.normal.high), width: w, height: y(o.normal.low) - y(o.normal.high), fill: t.band }, svg);
  el('line', dashed(t, { x1: 0, x2: w, y1: y(o.normal.high), y2: y(o.normal.high) }), svg);
  el('line', dashed(t, { x1: 0, x2: w, y1: y(o.normal.low), y2: y(o.normal.low) }), svg);
  data.forEach((v, i) => {
    const x = i * step;
    el('rect', { x, y: y(v), width: bw, height: h - y(v), fill: 'var(--load)' }, svg);
    if (i === n - 1) el('rect', { x: x - 2, y: y(v) - 3, width: bw + 4, height: 2.5, fill: 'var(--ink)' }, svg);
  });
  el('line', { x1: 0, x2: w, y1: h - .5, y2: h - .5, stroke: 'var(--ink3)', 'stroke-width': 1 }, svg);
}
// Herstel: 7-night HRV line on the band; no per-night dots; today = big shape with surface ring + ink outline.
function bandLine(host, o) {
  const t = tok(o.canvas), h = o.h, { svg, w } = frame(host, h, o.label);
  const [a, b] = domain(o.data, o.band.low, o.band.high), y = (v) => h - ((v - a) / (b - a)) * h;
  const pad = 6, gut = o.endLabel ? 46 : 0, x = (i) => pad + i * ((w - 2 * pad - gut) / (o.data.length - 1));
  const bw2 = w - gut;
  el('rect', { x: 0, y: y(o.band.high), width: bw2, height: y(o.band.low) - y(o.band.high), fill: t.band }, svg);
  el('line', dashed(t, { x1: 0, x2: bw2, y1: y(o.band.high), y2: y(o.band.high) }), svg);
  el('line', dashed(t, { x1: 0, x2: bw2, y1: y(o.band.low), y2: y(o.band.low) }), svg);
  el('polyline', { points: o.data.map((v, i) => `${x(i)},${y(v)}`).join(' '), fill: 'none', stroke: `var(--${o.metric || 'hrv'})`, 'stroke-width': 2, 'stroke-linejoin': 'round', 'stroke-linecap': 'round' }, svg);
  const n = o.data.length - 1, cx = x(n), cy = y(o.data[n]);
  const shape = o.shape || 'ci';
  if (shape === 'ci') { el('circle', { cx, cy, r: 7, fill: o.canvas ? 'var(--bg)' : 'var(--surface)' }, svg); el('circle', { cx, cy, r: 5, fill: `var(--${o.metric || 'hrv'})`, stroke: 'var(--ink)', 'stroke-width': 1.5 }, svg); }
  if (shape === 'di') { el('rect', { x: cx - 5, y: cy - 5, width: 10, height: 10, transform: `rotate(45 ${cx} ${cy})`, fill: `var(--${o.metric})`, stroke: 'var(--ink)', 'stroke-width': 1.5 }, svg); }
  if (shape === 'tr') { el('path', { d: `M${cx} ${cy - 6} L${cx + 6} ${cy + 5} L${cx - 6} ${cy + 5} Z`, fill: `var(--${o.metric})`, stroke: 'var(--ink)', 'stroke-width': 1.5 }, svg); }
  if (o.endLabel) { const tx = el('text', { x: cx + 10, y: cy + 4.5, style: 'font:640 13px Archivo,system-ui;fill:var(--ink)' }, svg); tx.textContent = o.endLabel; }
  if (o.bandLabel) { const tx = el('text', { x: 4, y: y(o.band.high) + 13, style: 'font:560 12px Archivo,system-ui;fill:var(--ink3)' }, svg); tx.textContent = o.bandLabel; }
}
// Slaap: bars diverging from each night's need (ink rule = nodig); down = short. Span >= 120 min down / 30 up.
function shortBars(host, o) {
  const h = o.h, { svg, w } = frame(host, h, o.label);
  const down = Math.max(120, ...o.diff.map((d) => -d)), up = Math.max(30, ...o.diff), zero = (up / (up + down)) * h, s = h / (up + down);
  const n = o.diff.length, bw = Math.min(wide() ? 14 : 8, (w / n) / 2), step = (w - bw) / (n - 1);
  o.diff.forEach((d, i) => {
    const x = i * step, hh = Math.max(Math.abs(d) * s, 1.5);
    el('rect', { x, y: d < 0 ? zero : zero - hh, width: bw, height: hh, fill: 'var(--sleep)' }, svg);
    if (i === n - 1) el('rect', { x: x - 2, y: d < 0 ? zero + hh : zero - hh - 2.5, width: bw + 4, height: 2.5, fill: 'var(--ink)' }, svg);
  });
  el('line', { x1: 0, x2: w, y1: zero, y2: zero, stroke: 'var(--ink)', 'stroke-width': 1.5 }, svg);
}
// Healing day rail (wide row 3 only; usual != null and >= 2 days).
function dayRail(host, o) {
  const cw = 16, n = o.max, w = cw * n, h = 34, svg = el('svg', { width: w, height: h + 14, viewBox: `0 0 ${w} ${h + 14}`, role: 'img', 'aria-label': o.label });
  svg.style.overflow = 'visible'; host.appendChild(svg);
  el('rect', { x: cw * (o.usual.low - 1), y: 12, width: cw * (o.usual.high - o.usual.low + 1), height: 20, fill: 'var(--band)' }, svg);
  el('line', { x1: cw * (o.usual.low - 1), x2: cw * (o.usual.low - 1), y1: 10, y2: 33, stroke: 'var(--edge)', 'stroke-dasharray': '3 2' }, svg);
  const lt = el('text', { x: cw * o.usual.high, y: 8, 'text-anchor': 'end', style: 'font:560 11px Archivo,system-ui;fill:var(--ink3)' }, svg); lt.textContent = 'meestal weg';
  el('line', { x1: 0, x2: w, y1: 22, y2: 22, stroke: 'var(--hair)' }, svg);
  o.days.forEach((k, i) => {
    const cx = cw * i + cw / 2, cy = 22;
    if (k === 'pending') el('circle', { cx, cy, r: 5.5, fill: 'var(--surface)', stroke: 'var(--ink)', 'stroke-width': 1.5, 'stroke-dasharray': '2 2' }, svg);
    else {
      el('circle', { cx, cy, r: 5.5, fill: k === 'ernstig' ? 'var(--ink)' : 'var(--surface)', stroke: 'var(--ink)', 'stroke-width': 1.6 }, svg);
      if (k === 'matig') el('path', { d: `M${cx} ${cy - 5.5} A5.5 5.5 0 0 0 ${cx} ${cy + 5.5} Z`, fill: 'var(--ink)' }, svg);
    }
  });
  const td = el('text', { x: cw * (o.days.length - 1) + cw / 2, y: h + 12, 'text-anchor': 'middle', style: 'font:640 11px Archivo,system-ui;fill:var(--ink)' }, svg); td.textContent = `dag ${o.days.length}`;
}
// Effect strip on the canvas: band-bg "geen duidelijk verschil" labelled above, ▲ marks, ink mean rule.
function effectStrip(host, o) {
  const h = 58, { svg, w } = frame(host, h, o.label), x = (v) => ((v - o.min) / (o.max - o.min)) * w;
  el('rect', { x: x(o.band[0]), y: 16, width: x(o.band[1]) - x(o.band[0]), height: 30, fill: 'var(--band-bg)' }, svg);
  const bl = el('text', { x: x(o.band[0]), y: 11, style: 'font:560 11px Archivo,system-ui;fill:var(--ink3)' }, svg); bl.textContent = 'je normaal';
  el('line', { x1: 0, x2: w, y1: 31, y2: 31, stroke: 'var(--edge-bg)' }, svg);
  o.other.forEach((v) => el('circle', { cx: x(v), cy: 31, r: 3, fill: 'var(--bg)', stroke: 'var(--ink3)', 'stroke-width': 1.2 }, svg));
  o.pts.forEach((v) => el('path', { d: `M${x(v)} 26 L${x(v) + 5} 35 L${x(v) - 5} 35 Z`, fill: 'var(--bb)' }, svg));
  el('rect', { x: x(o.mean) - 1, y: 14, width: 2, height: 34, fill: 'var(--ink)' }, svg);
  const ml = el('text', { x: x(o.mean) + 5, y: 11, style: 'font:640 11px Archivo,system-ui;fill:var(--ink)' }, svg); ml.textContent = o.meanLabel;
}
// Verloop: per-metric band track, hollow = then, shape = now, ink arrow between.
function bandTrack(host, o) {
  const h = 22, { svg, w } = frame(host, h, o.label), x = (v) => 6 + ((v - o.min) / (o.max - o.min)) * (w - 12), cy = 11;
  if (o.band) { el('rect', { x: x(o.band[0]), y: 3, width: x(o.band[1]) - x(o.band[0]), height: 16, fill: 'var(--band)' }, svg);
    el('line', { x1: x(o.band[0]), x2: x(o.band[0]), y1: 3, y2: 19, stroke: 'var(--edge)', 'stroke-dasharray': '3 2' }, svg);
    el('line', { x1: x(o.band[1]), x2: x(o.band[1]), y1: 3, y2: 19, stroke: 'var(--edge)', 'stroke-dasharray': '3 2' }, svg); }
  el('line', { x1: 0, x2: w, y1: cy, y2: cy, stroke: 'var(--hair)' }, svg);
  const a = x(o.then), b = x(o.now), c = o.color ? `var(--${o.color})` : 'var(--ink)';
  if (Math.abs(b - a) > 10) { const dir = Math.sign(b - a); el('line', { x1: a + dir * 6, x2: b - dir * 9, y1: cy, y2: cy, stroke: 'var(--ink)', 'stroke-width': 1.5 }, svg);
    el('path', { d: `M${b - dir * 8} ${cy - 3.5} L${b - dir * 4} ${cy} L${b - dir * 8} ${cy + 3.5}`, fill: 'none', stroke: 'var(--ink)', 'stroke-width': 1.5 }, svg);
    el('circle', { cx: a, cy, r: 4.5, fill: 'var(--surface)', stroke: 'var(--ink3)', 'stroke-width': 1.5 }, svg); }
  if (o.shape === 'di') el('rect', { x: b - 4.5, y: cy - 4.5, width: 9, height: 9, transform: `rotate(45 ${b} ${cy})`, fill: c }, svg);
  else if (o.shape === 'sq') el('rect', { x: b - 4.5, y: cy - 4.5, width: 9, height: 9, rx: 1.5, fill: c }, svg);
  else if (o.shape === 'sev') { el('circle', { cx: b, cy, r: 5, fill: 'var(--surface)', stroke: 'var(--ink)', 'stroke-width': 1.6 }, svg); el('path', { d: `M${b} ${cy - 5} A5 5 0 0 0 ${b} ${cy + 5} Z`, fill: 'var(--ink)' }, svg); }
  else el('circle', { cx: b, cy, r: 5, fill: c }, svg);
}
// Range-driven detail chart: HRV / RHR / BB over 28 nights, band, end label in ink (canvas-safe).
window.GC = { weekBars, bandLine, shortBars, dayRail, effectStrip, bandTrack };
