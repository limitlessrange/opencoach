// Concept C "Steenmannetje": one renderer for the state object, used at every size. Mock only, synthetic data.
// stones are listed bottom -> top: slaap & stress, herstel, presteren (fixed order, fixed hue = identity).
// state: full | mid | low | missing | learn (p = 0..1 learned)   spot: null | 'licht' | 'matig' | 'ernstig'
(function () {
  const TIER = [
    { key: 'sleep', hue: 'var(--sleep)', w: 150, h: 60, skew: 3 },
    { key: 'rec', hue: 'var(--hrv)', w: 128, h: 54, skew: -4 },
    { key: 'perf', hue: 'var(--load)', w: 106, h: 48, skew: 2 },
  ];
  const FACTOR = { full: 1, mid: 0.7, low: 0.46, missing: 0.7, learn: 0.7 };
  const GAP = 8, BASE = 190, CX = 80, VBW = 160, VBH = 196;

  function path(w, h, s) {
    const l = -w / 2, r = w / 2, t = -h, q = h * 0.5;
    return `M${l + q * 0.9},0 L${r - q * 0.9},0 C${r + q * 0.15},0 ${r + q * 0.12},${t * 0.6} ${r - q * 0.5 + s},${t * 0.95} ` +
      `C${r * 0.45 + s},${t * 1.07} ${l * 0.45 + s},${t * 1.06} ${l + q * 0.5 + s},${t * 0.93} ` +
      `C${l - q * 0.12},${t * 0.6} ${l - q * 0.15},0 ${l + q * 0.9},0Z`;
  }

  // returns {svg, centers:[y of each stone centre in viewBox units, bottom->top], right:[x right edge]}
  function build(stones, o = {}) {
    let y = BASE, prevW = null, prevKnown = true, dx = 0, sign = 1, uid = Math.random().toString(36).slice(2, 7);
    let out = '', centers = [], rights = [];
    const sw = o.small ? 1.4 : 2;
    stones.forEach((st, i) => {
      const T = TIER[i], f = FACTOR[st.state] ?? 0.7, w = T.w * f, h = T.h * (st.state === 'low' ? 0.84 : 1);
      let rot = 0;
      if (prevW !== null && prevKnown && st.state !== 'missing' && st.state !== 'learn' && w > prevW + 6) { dx += sign * Math.min(12, (w - prevW) * 0.35); rot = sign * 4; sign = -sign; }
      const cx = CX + dx, d = path(w, h, T.skew);
      const fade = o.focus != null && o.focus !== i ? ' opacity=".28"' : '';
      let g = `<g transform="translate(${cx},${y}) rotate(${rot})"${fade}>`;
      if (st.spot) {
        // a chip out of the stone: something is healing. Severity itself is shown as the v2 SeverityMark in the label.
        const id = `n${uid}${i}`, x = w * 0.2, dpt = o.small ? 22 : 15, hw = o.small ? 14 : 9;
        g += `<mask id="${id}" maskUnits="userSpaceOnUse" x="${-w}" y="${-h * 2}" width="${w * 2}" height="${h * 3}"><rect x="${-w}" y="${-h * 2}" width="${w * 2}" height="${h * 3}" fill="#fff"/><polygon points="${x - hw},${-h - 8} ${x + hw},${-h - 8} ${x + 1},${-h + dpt}" fill="#000"/></mask><g mask="url(#${id})">`;
      }
      if (st.state === 'full') g += `<path d="${d}" fill="${T.hue}"/>`;
      else if (st.state === 'mid') g += `<path d="${d}" fill="color-mix(in srgb, ${T.hue} 32%, var(--surface))" stroke="${T.hue}" stroke-width="${sw}" vector-effect="non-scaling-stroke"/>`;
      else if (st.state === 'low') g += `<path d="${d}" fill="var(--surface)" stroke="${T.hue}" stroke-width="${sw}" vector-effect="non-scaling-stroke"/>`;
      else if (st.state === 'missing') g += `<path d="${d}" fill="none" stroke="var(--ink3)" stroke-width="${sw * 0.8}" stroke-dasharray="5 4" vector-effect="non-scaling-stroke"/>`;
      else if (st.state === 'learn') {
        const id = `c${uid}${i}`;
        g += `<clipPath id="${id}"><rect x="${-w / 2 - 4}" y="${-h - 4}" width="${(w + 8) * st.p}" height="${h + 8}"/></clipPath>` +
          `<path d="${d}" fill="color-mix(in srgb, ${T.hue} 45%, var(--surface))" clip-path="url(#${id})"/>` +
          `<path d="${d}" fill="none" stroke="${T.hue}" stroke-width="${sw * 0.8}" stroke-dasharray="2 3" vector-effect="non-scaling-stroke"/>`;
      }
      if (st.spot) g += '</g>';
      g += '</g>';
      out += g;
      centers.push(y - h / 2); rights.push(cx + w / 2);
      y -= h + GAP; prevW = w; prevKnown = st.state !== 'missing' && st.state !== 'learn';
    });
    const ground = o.small ? '' : `<line x1="6" x2="${VBW - 6}" y1="${BASE + 1.5}" y2="${BASE + 1.5}" stroke="var(--edge)" stroke-width="1.5" vector-effect="non-scaling-stroke" stroke-linecap="round"/>`;
    return { inner: ground + out, centers, rights };
  }

  function svg(stones, o = {}) {
    const b = build(stones, o);
    const vb = o.small ? `0 ${o.tight ? 2 : 0} ${VBW} ${VBH - 4}` : `0 0 ${VBW} ${VBH}`;
    return `<svg viewBox="${vb}" role="img" aria-label="${o.label || ''}" class="cairn${o.small ? ' sm' : ''}">${b.inner}</svg>`;
  }

  // hero: cairn + direct labels at each stone's centre; labels never overlap (pushed apart, leader gets an elbow)
  function hero(el, stones, labels, o = {}) {
    const wide = window.innerWidth >= 1100;
    const scale = (wide && o.scaleWide) || o.scale || 1, gapX = (wide && o.gapXWide) || o.gapX || 14;
    const b = build(stones, o);
    const W = VBW * scale, H = VBH * scale;
    const lab = labels.map((L, i) => `<div class="cl" data-i="${i}">${L}</div>`).reverse().join('');
    el.innerHTML = `<div class="hero-cairn" style="--cw:${W}px;--ch:${H}px;--gx:${gapX}px">` +
      `<svg viewBox="0 0 ${VBW} ${VBH}" width="${W}" height="${H}" role="img" aria-label="${o.label || ''}" class="cairn">${b.inner}</svg>` +
      `<svg class="lead" aria-hidden="true" width="${W + gapX + 6}" height="${H}"></svg>` +
      `<div class="cl-col">${lab}</div></div>`;
    const box = el.querySelector('.hero-cairn'), lead = el.querySelector('.lead');
    const lay = () => {
    lead.innerHTML = ''; box.style.height = '';
    const items = [...el.querySelectorAll('.cl')].map((n) => ({ n, i: +n.dataset.i, h: n.offsetHeight, c: b.centers[+n.dataset.i] * scale }))
      .sort((p, q) => p.c - q.c);
    let prev = -Infinity;
    items.forEach((it) => { it.top = Math.max(it.c - it.h / 2, prev + 8); prev = it.top + it.h; });
    const over = prev - H; if (over > 0) { const shift = Math.min(over, items[0].top); items.forEach((it) => (it.top -= shift)); }
    let bottom = 0;
    items.forEach((it) => {
      it.n.style.top = it.top + 'px'; it.n.style.transform = 'none'; bottom = Math.max(bottom, it.top + it.h);
      const ly = it.top + Math.min(it.h / 2, 28), x1 = b.rights[it.i] * scale + 6, x2 = W + gapX;
      const mid = x1 + (x2 - x1) * 0.55;
      lead.insertAdjacentHTML('beforeend', `<polyline points="${x1},${it.c} ${mid},${it.c} ${x2 - 4},${ly} ${x2},${ly}" fill="none" stroke="var(--edge)" stroke-width="1" stroke-dasharray="1.5 3"/>`);
    });
    if (bottom > H) { box.style.height = bottom + 'px'; lead.setAttribute('height', bottom); }
    };
    lay(); if (document.fonts) document.fonts.ready.then(lay);
  }

  window.Cairn = { svg, hero };
  // declarative: <span data-cairn="full,mid*,mid" data-small> ; * = sore spot (matig), ? = missing, ~0.4 = learn
  window.addEventListener('DOMContentLoaded', () => {
    document.querySelectorAll('[data-cairn]').forEach((n) => {
      const stones = n.dataset.cairn.split(',').map((t) => {
        if (t.startsWith('~')) return { state: 'learn', p: +t.slice(1) };
        if (t === '?') return { state: 'missing' };
        return { state: t.replace('*', ''), spot: t.includes('*') ? 'matig' : null };
      });
      n.innerHTML = svg(stones, { small: n.hasAttribute('data-small'), label: n.dataset.label, focus: n.dataset.focus != null ? +n.dataset.focus : null });
    });
    document.querySelectorAll('[data-hero]').forEach((n) => {
      const cfg = JSON.parse(n.dataset.hero);
      hero(n, cfg.stones, [...n.querySelectorAll('template')].map((t) => t.innerHTML), cfg);
    });
  });
})();
