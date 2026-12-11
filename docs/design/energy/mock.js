// Energie mocks: shared helpers (icons, shell, chart). Synthetic data only; no network, no storage.
// ?large=1 sets html[data-display="large"] (ADR 0034 §1.5) before the first paint (the inline line in each <head>).
const Q = new URLSearchParams(location.search);
const LARGE = Q.get('large') === '1';
const INSIGHTS = Q.get('insights') === '1';

const P = {
  chevR: '<path d="M9 5l7 7-7 7"/>', chevL: '<path d="M15 5l-7 7 7 7"/>', plus: '<path d="M12 5v14M5 12h14"/>', minus: '<path d="M5 12h14"/>',
  check: '<path d="M5 12.5l4.5 4.5L19 7"/>',
  gear: '<circle cx="12" cy="12" r="3"/><circle cx="12" cy="12" r="6.5"/><path d="M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1"/>',
  energy: '<path d="M3 7c3 0 4.5 10 8.5 10S16 9 18 9"/><circle cx="20.5" cy="9" r="1.6"/>',
  cairn: '<path d="M3.5 20.25C2.2 20.25 2 17.95 3.2 16.75 4.6 15.45 8.6 15.15 12.5 15.25 16.6 15.35 20.2 15.75 21.2 17.15 22 18.35 21.4 20.25 20 20.25Z"/><path d="M6 14.35C4.7 14.35 4.5 12.35 5.5 11.35 6.6 10.25 9 9.950 11.2 10.05 13.6 10.15 15.9 10.55 16.4 11.75 16.9 13.15 16.3 14.35 15.1 14.35Z"/><path d="M9.6 9.15C8.5 9.15 8.4 7.75 9.3 6.95 10.4 6.05 12.6 5.65 14.6 5.85 16.3 6.050 17.5 6.65 17.4 7.75 17.3 8.75 16.6 9.15 15.6 9.15Z"/>',
  coach: '<path d="M4 5h16v11H9.5L5 20v-4H4z"/>',
  verloop: '<path d="M4 4v16h16"/><path d="M7.5 15l4-4.5 3 3L20 7"/>',
  // fixed categories (ADR 0034 §4.3)
  VISIT: '<circle cx="9" cy="8" r="3"/><path d="M3.5 19c.5-3.5 2.7-5.5 5.5-5.5s5 2 5.5 5.5"/><circle cx="17" cy="9" r="2.4"/><path d="M16.2 13.7c2.5.1 4 1.9 4.4 5.3"/>',
  GROCERIES: '<path d="M5 8.5h14l-1.2 11.5H6.2z"/><path d="M9 11V7.5a3 3 0 0 1 6 0V11"/>',
  THERAPY: '<path d="M12 19.5s-7-4.3-7-9.6A3.9 3.9 0 0 1 12 7.6a3.9 3.9 0 0 1 7 2.3c0 5.3-7 9.6-7 9.6z"/>',
  NAP: '<path d="M12.5 5.5a7 7 0 1 0 6.5 9.5 5.6 5.6 0 0 1-6.5-9.5z"/><path d="M16 3h4l-4 4.5h4"/>',
  REST: '<path d="M5.5 11V8.5a3 3 0 0 1 3-3h7a3 3 0 0 1 3 3V11"/><path d="M3 12.5a2 2 0 0 1 4 0V14h10v-1.5a2 2 0 0 1 4 0V18H3z"/><path d="M5.5 18v2M18.5 18v2"/>',
  SCREEN: '<rect x="3" y="4.5" width="18" height="12" rx="2"/><path d="M9 20h6M12 16.5V20"/>',
  // own-category icons (ADR 0034 §4.4)
  WALK: '<path d="M8 3.5c1.6 0 2.4 2 2.4 4.4S9.5 11.8 8 11.8 5.6 10.4 5.6 8 6.4 3.5 8 3.5z"/><path d="M6 14.2h4v1.8a2 2 0 0 1-4 0z"/><path d="M16 7.5c1.6 0 2.4 2 2.4 4.4s-.9 3.9-2.4 3.9-2.4-1.4-2.4-3.8.8-4.5 2.4-4.5z"/><path d="M14 18.2h4v.3a2 2 0 0 1-4 0z"/>',
  HOUSE: '<path d="M4 11l8-6.5 8 6.5"/><path d="M6 9.5V20h12V9.5"/><path d="M10 20v-5h4v5"/>',
  CAR: '<path d="M3.5 16v-3.5l2-5h13l2 5V16z"/><path d="M3.5 12.5h17"/><circle cx="7.5" cy="16.5" r="1.8"/><circle cx="16.5" cy="16.5" r="1.8"/>',
  PEOPLE: '<circle cx="12" cy="7.5" r="2.6"/><circle cx="5.5" cy="9.5" r="2"/><circle cx="18.5" cy="9.5" r="2"/><path d="M7.5 19c.4-3.4 2.2-5.2 4.5-5.2s4.1 1.8 4.5 5.2"/><path d="M2.5 18c.3-2.3 1.4-3.6 3-3.8M21.5 18c-.3-2.3-1.4-3.6-3-3.8"/>',
  PHONE: '<rect x="7" y="2.5" width="10" height="19" rx="2.2"/><path d="M11 18.5h2"/>',
  BOOK: '<path d="M4 5.5c2.7-1 5.3-1 8 1 2.7-2 5.3-2 8-1V19c-2.7-1-5.3-1-8 1-2.7-2-5.3-2-8-1z"/><path d="M12 6.5V20"/>',
  MUSIC: '<path d="M9 18V6l10-2v12"/><circle cx="6.5" cy="18" r="2.5"/><circle cx="16.5" cy="16" r="2.5"/>',
  PLANT: '<path d="M12 21v-9"/><path d="M12 12C12 7.5 9 5 4.5 5 4.5 9.5 7.5 12 12 12z"/><path d="M12 14.5c0-4 2.5-6.5 7-6.5 0 4-2.5 6.5-7 6.5z"/>',
  FOOD: '<path d="M7 3v8M5 3v5a2 2 0 0 0 4 0V3M7 11v10"/><path d="M17 21V3c-2 1.5-3 4-3 7v3h3"/>',
  SPORT: '<circle cx="12" cy="12" r="8.5"/><path d="M12 3.5v17M3.5 12h17"/><path d="M6 6.2c2.7 2.3 2.7 9.3 0 11.6M18 6.2c-2.7 2.3-2.7 9.3 0 11.6"/>',
  CALENDAR: '<rect x="3.5" y="5" width="17" height="15" rx="2"/><path d="M3.5 10h17M8 3v4M16 3v4"/>',
  STAR: '<path d="M12 3.5l2.6 5.3 5.9.9-4.3 4.1 1 5.8L12 16.9l-5.2 2.7 1-5.8L3.5 9.7l5.9-.9z"/>',
};
const icon = (name, cls = 'i') => `<svg class="${cls}" viewBox="0 0 24 24" aria-hidden="true" focusable="false">${P[name]}</svg>`;

const CAT = { VISIT: 'Bezoek', GROCERIES: 'Boodschappen', THERAPY: 'Therapie', NAP: 'Dutje', REST: 'Rust', SCREEN: 'Schermtijd' };
const OWN = [{ id: 3, name: 'Wandelen', icon: 'WALK' }, { id: 4, name: 'Kleinkinderen', icon: 'PEOPLE' }];

/** The shell: a typical Energie user's tabs (Energie is the start screen, Eten and Week are off): Energie · Vandaag · Coach · Verloop. */
function shell(content, current = 'energy') {
  const tabs = [['energy', 'Energie', 'energy'], ['today', 'Vandaag', 'cairn'], ['coach', 'Coach', 'coach'], ['days', 'Verloop', 'verloop']];
  return `<div class="sh"><div class="sh-content">${content}</div>
  <nav class="sh-nav" aria-label="Hoofdmenu"><p class="sh-brand">GarminCoach</p><ul class="sh-tabs">${tabs
    .map(([k, l, i]) => `<li><a href="#"${k === current ? ' aria-current="page"' : ''}>${icon(i)}${l}</a></li>`).join('')}</ul>
  <a class="sh-navset" href="#"${current === 'settings' ? ' aria-current="page"' : ''}>${icon('gear')}Instellingen</a></nav></div>`;
}

const setBtn = (label = 'Instellingen') => `<a class="sh-setbtn" href="#" aria-label="${label}">${icon('gear')}</a>`;
const back = (label) => `<a class="en-back" href="#">${icon('chevL')}${label}</a>`;
const caption = (t) => `<p class="mock-cap">Mock: ${t}</p>`;

/** Time "HH:mm" -> minutes. */
const mins = (t) => { const [h, m] = t.split(':').map(Number); return h * 60 + m; };

/**
 * The day chart (proposal §3.2): one Body Battery line (bb, 3 px), the limit as one dashed ink2 line with an HTML label,
 * 06:00 / 12:00 / 18:00 as HTML labels, the moments as 36 px markers on the line (raised in lanes with a stem when they
 * would touch), "now" as an ink dot. y = 0..100 fixed, no grid, no y numbers. The SVG carries only lines (non-scaling
 * strokes); every text and marker is HTML, so nothing scales with the viewBox.
 */
function chart(el, { points, limit, moments, nowDot = true }) {
  const x = (t) => (mins(t) / 1440) * 100;
  const d = points.map(([t, v], i) => `${i ? 'L' : 'M'}${x(t).toFixed(2)},${100 - v}`).join(' ');
  el.innerHTML = `<svg class="plot" viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
    <line class="base" x1="0" y1="100" x2="100" y2="100"/>
    <line class="limit" x1="0" y1="${100 - limit}" x2="100" y2="${100 - limit}"/>
    <path class="line" d="${d}"/></svg>`;
  el.insertAdjacentHTML('beforebegin', `<p class="en-limitkey"><svg viewBox="0 0 30 4" aria-hidden="true"><line x1="0" y1="2" x2="30" y2="2"/></svg>Jouw grens ${limit}</p>`);
  const levelAt = (m) => {
    for (let i = 1; i < points.length; i++) {
      const a = mins(points[i - 1][0]), b = mins(points[i][0]);
      if (m >= a && m <= b) return points[i - 1][1] + ((points[i][1] - points[i - 1][1]) * (m - a)) / Math.max(1, b - a);
    }
    return points[points.length - 1][1];
  };
  const place = () => {
    el.querySelectorAll('.en-marker, .en-stem, .en-nowdot').forEach((n) => n.remove());
    const W = el.clientWidth, H = el.clientHeight;
    const placed = [];
    for (const m of moments) {
      const px = (mins(m.at) / 1440) * W, py = ((100 - levelAt(mins(m.at))) / 100) * H;
      let lane = 0;
      while (placed.some((p) => Math.abs(p.px - px) < 40 && p.lane === lane)) lane++;
      placed.push({ px, lane });
      const my = py - lane * 46;
      if (lane) {
        const s = document.createElement('span');
        s.className = 'en-stem';
        s.style.cssText = `position:absolute;left:${px - 0.75}px;top:${my}px;width:1.5px;height:${py - my}px;background:var(--ink2)`;
        el.appendChild(s);
      }
      const b = document.createElement('button');
      b.className = 'en-marker';
      b.type = 'button';
      b.style.left = `${px}px`;
      b.style.top = `${my}px`;
      b.setAttribute('aria-label', `${m.name} om ${m.at}. Aanpassen`);
      b.innerHTML = icon(m.icon);
      el.appendChild(b);
    }
    if (nowDot && points.length) {
      const [t, v] = points[points.length - 1];
      const n = document.createElement('span');
      n.className = 'en-nowdot';
      n.style.left = `${(mins(t) / 1440) * W}px`;
      n.style.top = `${((100 - v) / 100) * H}px`;
      el.appendChild(n);
    }
  };
  place();
  addEventListener('resize', place);
  document.fonts?.ready.then(place);
}

const axis = () => `<div class="en-axis" aria-hidden="true"><span style="left:25%">06:00</span><span style="left:50%">12:00</span><span style="left:75%">18:00</span></div>`;
