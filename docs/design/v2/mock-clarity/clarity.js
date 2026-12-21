// Mockup helper for concept "Clarity": draws the navigation and the charts from data-* attributes.
// Invented numbers only. Text labels are HTML (they never scale with the chart); marks are SVG.
(function () {
  const NS = 'http://www.w3.org/2000/svg';
  const icon = {
    today: '<circle cx="12" cy="12" r="4.2"/><path d="M12 2.8v2.4M12 18.8v2.4M2.8 12h2.4M18.8 12h2.4M5.5 5.5l1.7 1.7M16.8 16.8l1.7 1.7M5.5 18.5l1.7-1.7M16.8 7.2l1.7-1.7"/>',
    days: '<rect x="3.5" y="5" width="17" height="15.5" rx="3"/><path d="M3.5 9.5h17M8 3v4M16 3v4"/><path d="M7.5 13.5h3v3h-3z"/>',
    workouts: '<path d="M2.5 12.5h4l2.2-5.5 4.3 11 2.6-7 1.6 3.5h4.3"/>',
    works: '<circle cx="6" cy="17" r="2.6"/><circle cx="18" cy="7" r="2.6"/><path d="M8 15.2l8-6.4"/><path d="M13.5 7h4.5v4.5" />',
    journal: '<path d="M6 3.5h11a1.5 1.5 0 0 1 1.5 1.5v14a1.5 1.5 0 0 1-1.5 1.5H6z"/><path d="M6 3.5v17M9.5 8h5.5M9.5 11.5h5.5"/>',
    settings: '<path d="M4 7h9M17 7h3M4 17h3M11 17h9"/><circle cx="15" cy="7" r="2.2"/><circle cx="9" cy="17" r="2.2"/>',
  };
  const svgIcon = (k) => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${icon[k]}</svg>`;
  const tabs = [['today', 'Vandaag'], ['days', 'Dagen'], ['workouts', 'Trainingen'], ['works', 'Wat werkt'], ['journal', 'Dagboek']];
  const cur = document.body.dataset.tab;

  document.querySelectorAll('nav.tabbar').forEach((n) => {
    n.setAttribute('aria-label', 'Hoofdmenu');
    n.innerHTML = tabs.map(([k, l]) => `<a href="#"${k === cur ? ' aria-current="page"' : ''}>${svgIcon(k)}<span>${l}</span></a>`).join('');
  });
  document.querySelectorAll('aside.sidebar').forEach((a) => {
    a.innerHTML = `<div class="brand"><i aria-hidden="true"><b style="height:9px"></b><b style="height:20px"></b><b style="height:14px"></b></i><span class="nl">GarminCoach</span></div>
      <nav aria-label="Hoofdmenu">${tabs.map(([k, l]) => `<a href="#" title="${l}"${k === cur ? ' aria-current="page"' : ''}>${svgIcon(k)}<span class="nl">${l}</span></a>`).join('')}</nav>
      <div class="foot"><div class="sync nl">Bijgewerkt om 07:42</div><nav><a href="#" title="Instellingen">${svgIcon('settings')}<span class="nl">Instellingen</span></a></nav></div>`;
  });
  document.querySelectorAll('[data-icon]').forEach((e) => { e.innerHTML = svgIcon(e.dataset.icon); });

  const el = (tag, attrs, parent) => { const e = document.createElementNS(NS, tag); for (const k in attrs) e.setAttribute(k, attrs[k]); parent && parent.appendChild(e); return e; };
  const pathOf = (pts) => pts.filter(Boolean).map((p, i) => (i ? 'L' : 'M') + p[0].toFixed(2) + ' ' + p[1].toFixed(2)).join(' ');
  const avg7 = (v) => v.map((_, i) => { const s = v.slice(Math.max(0, i - 6), i + 1); return s.reduce((a, b) => a + b, 0) / s.length; });

  function frame(host, h) {
    host.classList.add('chart');
    const plot = document.createElement('div'); plot.className = 'plot'; plot.style.height = h + 'px'; host.appendChild(plot);
    const svg = el('svg', { class: 'marks', viewBox: '0 0 100 100', preserveAspectRatio: 'none', 'aria-hidden': 'true' }, plot);
    return { plot, svg };
  }
  const html = (plot, cls, css, text) => { const d = document.createElement('div'); d.className = cls; Object.assign(d.style, css); if (text != null) d.textContent = text; plot.appendChild(d); return d; };

  // Line chart with "je normaal" band, thin daily line, bold 7-day mean, labelled today.
  document.querySelectorAll('[data-line]').forEach((host) => {
    const c = JSON.parse(host.dataset.line); const n = c.v.length;
    const X = (i) => (i / (n - 1)) * 100, Y = (v) => ((c.max - v) / (c.max - c.min)) * 100;
    const { plot, svg } = frame(host, c.h || 170);
    el('rect', { x: 0, y: Y(c.hi), width: 100, height: Y(c.lo) - Y(c.hi), fill: 'var(--band)' }, svg);
    [c.hi, c.lo].forEach((b) => el('line', { x1: 0, x2: 100, y1: Y(b), y2: Y(b), stroke: 'var(--ink-3)', 'stroke-width': 1, 'stroke-dasharray': '3 3', 'vector-effect': 'non-scaling-stroke' }, svg));
    el('path', { d: pathOf(c.v.map((v, i) => [X(i), Y(v)])), fill: 'none', stroke: 'var(--ink-3)', 'stroke-width': 1.5, 'vector-effect': 'non-scaling-stroke', 'stroke-linejoin': 'round' }, svg);
    if (c.avg !== false) el('path', { d: pathOf(avg7(c.v).map((v, i) => [X(i), Y(v)])), fill: 'none', stroke: `var(${c.color})`, 'stroke-width': 3.5, 'vector-effect': 'non-scaling-stroke', 'stroke-linecap': 'round', 'stroke-linejoin': 'round' }, svg);
    html(plot, 'ylab', { top: Y(c.hi) + '%' }, String(c.hi));
    html(plot, 'ylab', { top: Y(c.lo) + '%' }, String(c.lo));
    if (c.bandLabel) html(plot, 'inl', { left: '0', top: `calc(${Y(c.hi)}% - 11px)`, color: 'var(--ink-2)', background: 'var(--surface)', paddingRight: '4px' }, c.bandLabel);
    (c.marks || []).forEach((m) => { html(plot, 'dot', { left: X(m.i) + '%', top: Y(c.v[m.i]) + '%', width: '8px', height: '8px', background: 'var(--ink-2)' }); if (m.label) html(plot, 'tag above', { left: X(m.i) + '%', top: Y(c.v[m.i]) + '%', fontWeight: 600, transform: 'translate(-50%,-140%)', marginLeft: 0 }, m.label); });
    const t = n - 1;
    html(plot, 'dot', { left: X(t) + '%', top: Y(c.v[t]) + '%' });
    if (c.today) html(plot, 'tag' + (c.todayAbove ? ' above' : ''), { left: X(t) + '%', top: Y(c.v[t]) + '%' }, c.today);
    if (c.x) { const x = document.createElement('div'); x.className = 'xlab'; x.innerHTML = c.x.map((s) => `<span>${s}</span>`).join(''); host.appendChild(x); }
  });

  // Mini chart (Today rows): band + 7 nights + today dot. Same grammar as the full chart.
  document.querySelectorAll('[data-spark]').forEach((host) => {
    const c = JSON.parse(host.dataset.spark); const n = c.v.length;
    host.classList.add('mini');
    const pad = 6, X = (i) => pad + (i / (n - 1)) * (100 - 2 * pad), Y = (v) => ((c.max - v) / (c.max - c.min)) * 100;
    const { plot, svg } = frame(host, 44);
    el('rect', { x: 0, y: Y(c.hi), width: 100, height: Y(c.lo) - Y(c.hi), fill: 'var(--band)' }, svg);
    el('path', { d: pathOf(c.v.map((v, i) => [X(i), Y(v)])), fill: 'none', stroke: `var(${c.color})`, 'stroke-width': 2.5, 'vector-effect': 'non-scaling-stroke', 'stroke-linejoin': 'round', 'stroke-linecap': 'round' }, svg);
    html(plot, 'dot', { left: X(n - 1) + '%', top: Y(c.v[n - 1]) + '%' });
  });

  // Workout heart-rate chart with zone bands labelled on the right edge.
  document.querySelectorAll('[data-hr]').forEach((host) => {
    const c = JSON.parse(host.dataset.hr);
    let s = 7; const rnd = () => ((s = (s * 16807) % 2147483647) / 2147483647);
    const v = []; for (let m = 0; m <= 92; m += 0.5) {
      let b;
      if (m < 10) b = 95 + m * 4.5; else if (m > 86) b = 160 - (m - 86) * 9;
      else { const q = (m - 10) % 9; b = q < 3.2 ? 172 + rnd() * 12 : q < 5 ? 150 + rnd() * 8 : 136 + rnd() * 14; if (m > 44 && m < 50) b = 122 + rnd() * 6; }
      v.push(Math.round(b + (rnd() - 0.5) * 6));
    }
    const n = v.length, X = (i) => (i / (n - 1)) * 100, Y = (x) => ((c.max - x) / (c.max - c.min)) * 100;
    const { plot, svg } = frame(host, c.h || 200);
    c.zones.forEach(([lo, hi, name], k) => {
      if (k % 2 === 0) el('rect', { x: 0, y: Y(hi), width: 100, height: Y(lo) - Y(hi), fill: 'var(--band)' }, svg);
      html(plot, 'ylab', { top: ((Y(hi) + Y(lo)) / 2) + '%' }, name);
    });
    el('line', { x1: 0, x2: 100, y1: Y(c.avgHr), y2: Y(c.avgHr), stroke: 'var(--ink-2)', 'stroke-width': 1.2, 'stroke-dasharray': '5 4', 'vector-effect': 'non-scaling-stroke' }, svg);
    el('path', { d: pathOf(v.map((x, i) => [X(i), Y(x)])), fill: 'none', stroke: 'var(--rhr)', 'stroke-width': 1.8, 'vector-effect': 'non-scaling-stroke', 'stroke-linejoin': 'round' }, svg);
    html(plot, 'inl', { left: '4px', top: (Y(c.avgHr) - 7) + '%', color: 'var(--ink-2)', background: 'var(--surface)', padding: '0 3px', borderRadius: '3px' }, `gem. ${c.avgHr}`);
    let pk = 0; v.forEach((x, i) => { if (x > v[pk]) pk = i; });
    html(plot, 'dot', { left: X(pk) + '%', top: Y(v[pk]) + '%', width: '9px', height: '9px' });
    html(plot, 'tag above', { left: X(pk) + '%', top: Y(v[pk]) + '%', transform: 'translate(-50%,-150%)', marginLeft: 0 }, `max ${v[pk]}`);
    html(plot, 'inl', { left: '46%', top: '94%', color: 'var(--ink-2)', transform: 'translate(-50%,-50%)' }, 'rustpauze');
    const x = document.createElement('div'); x.className = 'xlab'; x.innerHTML = c.x.map((t) => `<span>${t}</span>`).join(''); host.appendChild(x);
  });

  // Effect strip: each session as a dot vs your usual (0), band = your normal day-to-day spread, diamond = mean.
  document.querySelectorAll('[data-strip]').forEach((host) => {
    const c = JSON.parse(host.dataset.strip); host.classList.add('strip');
    const P = (x) => ((x - c.min) / (c.max - c.min)) * 100;
    host.innerHTML = `<div class="bnd" style="left:${P(-c.margin)}%;width:${P(c.margin) - P(-c.margin)}%"></div><div class="axis"></div>
      <div class="zero" style="left:${P(0)}%"></div>` +
      c.d.map((x, i) => `<span class="d" style="left:${P(x)}%;top:${34 + ((i % 3) - 1) * 7}px"></span>`).join('') +
      `<span class="mean" style="left:${P(c.mean)}%;--c:var(${c.color})"></span>` +
      `<span class="lab" style="left:${P(0)}%">je normaal</span>` +
      `<span class="lab" style="left:${Math.min(92, Math.max(8, P(c.mean)))}%;top:0;color:var(--ink);font-weight:700">${c.meanLabel}</span>`;
    host.setAttribute('aria-hidden', 'true');
  });
})();
