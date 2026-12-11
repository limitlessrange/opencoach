#!/usr/bin/env python3
"""Design v3 final mock: `python3 build.py` writes the HTML pages next to this file (see ../system.md).
SYNTHETIC data only. Mock date zondag 22 november 2026; basketbal za 21 nov 19:30 (1:32, zwaar); HRV 46 (normaal 52-71);
gereedheid 66 -> Rustige dag; rechterkuit stijf matig sinds do 19 nov (dag 4); linkerknie spierpijn licht sinds za 21 nov."""
from pathlib import Path

OUT = Path(__file__).parent
SURF = "var(--surface)"

HRV7 = [61, 58, 63, 57, 60, 58, 46]
SLEEP7 = [7.4, 7.1, 6.8, 7.6, 7.2, 7.0, 6.2]
WEEKS6 = [430, 470, 510, 455, 488, 540]
VO2 = [47, 46, 47, 47, 46, 47, 47, 47, 47, 47, 47, 47]
BB_DAY = [(7, 61), (8, 58), (9, 55), (10, 54), (11, 50), (12, 48), (13, 47), (14, 45), (15, 44), (16, 42), (17, 40),
          (17.5, 37), (18.3, 39), (19, 36), (20, 34), (21, 32), (21.6, 31)]


# ---------------------------------------------------------------- svg helpers
def shape(kind, x, y, r, fill, stroke=SURF, sw=2.0):
    st = f'style="fill:{fill};stroke:{stroke};stroke-width:{sw}"'
    if kind == "ci": return f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r}" {st}/>'
    if kind == "sq": return f'<rect x="{x-r:.1f}" y="{y-r:.1f}" width="{2*r}" height="{2*r}" rx="1.5" {st}/>'
    if kind == "di": return f'<polygon points="{x:.1f},{y-r*1.25:.1f} {x+r*1.25:.1f},{y:.1f} {x:.1f},{y+r*1.25:.1f} {x-r*1.25:.1f},{y:.1f}" {st}/>'
    if kind == "tr": return f'<polygon points="{x:.1f},{y-r*1.2:.1f} {x+r*1.2:.1f},{y+r:.1f} {x-r*1.2:.1f},{y+r:.1f}" {st}/>'
    return ""


def band_rect(w, y_hi, y_lo):
    return (f'<rect x="0" y="{y_hi:.1f}" width="{w}" height="{y_lo-y_hi:.1f}" rx="2" style="fill:var(--band)"/>'
            + "".join(f'<line x1="0" x2="{w}" y1="{y:.1f}" y2="{y:.1f}" style="stroke:var(--edge);stroke-width:var(--edge-w);stroke-dasharray:var(--edge-dash)"/>' for y in (y_hi, y_lo)))


def band_line(vals, lo, hi, vmin, vmax, w, h, kind, label, pending=False, band=True):
    """Mini band chart (v2): band = your normal, line + small solid marks, today = the big shape or the pending mark."""
    n = len(vals); pad = 6
    X = lambda i: pad + i * (w - 2 * pad - 4) / (n - 1 + (1 if pending else 0))
    Y = lambda v: h - 5 - (v - vmin) / (vmax - vmin) * (h - 10)
    s = [f'<svg viewBox="0 0 {w} {h}" width="{w}" height="{h}" role="img" aria-label="{label}">']
    if band: s.append(band_rect(w, Y(hi), Y(lo)))
    s.append(f'<polyline points="{" ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(vals))}" style="fill:none;stroke:var(--m);stroke-width:1.75;stroke-linejoin:round"/>')
    for i, v in enumerate(vals if pending else vals[:-1]):
        s.append(f'<circle cx="{X(i):.1f}" cy="{Y(v):.1f}" r="1.9" style="fill:var(--m)"/>')
    if pending:
        s.append(f'<circle cx="{X(n):.1f}" cy="{h/2:.1f}" r="4.5" style="fill:none;stroke:var(--ink3);stroke-width:1.5;stroke-dasharray:2 2"/>')
    else:
        s.append(shape(kind, X(n - 1), Y(vals[-1]), 4.5, "var(--m)"))
    s.append("</svg>")
    return "".join(s)


def week_bars(vals, lo, hi, vmax, w, h, label, band=True):
    """Presteren: weekly load bars, zero-based, all solid `load` (>= 3:1 on band); this week = ink cap."""
    n = len(vals); gap = w / n; bw = min(14, gap * .55)
    Y = lambda v: h - 2 - v / vmax * (h - 8)
    s = [f'<svg viewBox="0 0 {w} {h}" width="{w}" height="{h}" role="img" aria-label="{label}">']
    if band and hi: s.append(band_rect(w, Y(hi), Y(lo)))
    for i, v in enumerate(vals):
        x = gap * i + (gap - bw) / 2
        if v: s.append(f'<rect x="{x:.1f}" y="{Y(v):.1f}" width="{bw:.1f}" height="{h-2-Y(v):.1f}" rx="1" style="fill:var(--load)"/>')
        if i == n - 1 and v: s.append(f'<rect x="{x-1.5:.1f}" y="{Y(v)-3:.1f}" width="{bw+3:.1f}" height="2.5" rx="1" style="fill:var(--ink)"/>')
    s.append(f'<line x1="0" x2="{w}" y1="{h-1.5}" y2="{h-1.5}" style="stroke:var(--ink3);stroke-width:1"/>')
    s.append("</svg>")
    return "".join(s)


def sleep_bars(vals, need, w, h, label, pending=False):
    n = len(vals) + (1 if pending else 0); gap = w / n; bw = min(12, gap * .55); vmax = 9
    Y = lambda v: h - 2 - v / vmax * (h - 6)
    s = [f'<svg viewBox="0 0 {w} {h}" width="{w}" height="{h}" role="img" aria-label="{label}">']
    for i, v in enumerate(vals):
        x = gap * i + (gap - bw) / 2
        s.append(f'<rect x="{x:.1f}" y="{Y(v):.1f}" width="{bw:.1f}" height="{h-2-Y(v):.1f}" rx="1.5" style="fill:var(--sleep)"/>')
    if pending:
        x = gap * (n - 1) + (gap - bw) / 2
        s.append(f'<rect x="{x:.1f}" y="{Y(need):.1f}" width="{bw:.1f}" height="{h-2-Y(need):.1f}" rx="1.5" style="fill:none;stroke:var(--ink3);stroke-width:1.25;stroke-dasharray:2 2"/>')
    else:
        x = gap * (n - 1) + (gap - bw) / 2
        s.append(f'<rect x="{x-1.5:.1f}" y="{Y(vals[-1])-3:.1f}" width="{bw+3:.1f}" height="2.5" rx="1" style="fill:var(--ink)"/>')
    s.append(f'<line x1="0" x2="{w}" y1="{Y(need):.1f}" y2="{Y(need):.1f}" style="stroke:var(--ink);stroke-width:1.25;stroke-dasharray:4 3"/>')
    s.append(f'<line x1="0" x2="{w}" y1="{h-1.5}" y2="{h-1.5}" style="stroke:var(--ink3);stroke-width:1"/>')
    s.append("</svg>")
    return "".join(s)


def bb_day(w, h, label, mark_yoga=True):
    """Evening Slaap & stress: Body Battery through today (zero-based 0-100), yoga block marked, 'nu' = the big triangle."""
    t0, t1 = 7, 23
    X = lambda t: 4 + (t - t0) / (t1 - t0) * (w - 8)
    Y = lambda v: h - 12 - v / 100 * (h - 18)
    s = [f'<svg viewBox="0 0 {w} {h}" width="{w}" height="{h}" role="img" aria-label="{label}">']
    if mark_yoga:
        s.append(f'<rect x="{X(17.2):.1f}" y="2" width="{X(18)-X(17.2):.1f}" height="{h-14}" rx="1.5" style="fill:var(--band)"/>')
    s.append(f'<polyline points="{" ".join(f"{X(t):.1f},{Y(v):.1f}" for t, v in BB_DAY)}" style="fill:none;stroke:var(--bb);stroke-width:1.75;stroke-linejoin:round"/>')
    s.append(shape("tr", X(BB_DAY[-1][0]), Y(BB_DAY[-1][1]), 4.2, "var(--bb)"))
    s.append(f'<line x1="0" x2="{w}" y1="{Y(0):.1f}" y2="{Y(0):.1f}" style="stroke:var(--ink3);stroke-width:1"/>')
    if w > 120:
        for t, lab in ((7, "07:00"), (12, "12:00"), (17.6, "yoga")):
            s.append(f'<text x="{X(t):.1f}" y="{h-1}" text-anchor="{"start" if t == 7 else "middle"}" style="fill:var(--ink2);font-size:11px">{lab}</text>')
    s.append("</svg>")
    return "".join(s)


def stair(level, label, size=1.0):
    """Day call glyph: ONE connected staircase on a baseline (not separate bars), filled up to today's step.
    level 0 = no call yet (outline only). Always shown with the call word beside it."""
    w, h = 34 * size, 18 * size
    def prof(k):
        p = "M0,17 V13"; x = 0
        for i in range(k):
            x = (i + 1) * 8.5
            p += f" H{x}" + (f" V{13 - 4 * (i + 1)}" if i < k - 1 else "")
        return p + " V17 Z"
    s = [f'<svg class="stair" viewBox="0 0 34 18.5" width="{w:.0f}" height="{h:.0f}" role="img" aria-label="{label}">']
    s.append(f'<path d="{prof(4)}" style="fill:var(--band);stroke:var(--edge);stroke-width:1;stroke-linejoin:round"/>')
    if level: s.append(f'<path d="{prof(level)}" style="fill:var(--ink)"/>')
    s.append('<line x1="0" x2="34" y1="17.75" y2="17.75" style="stroke:var(--ink);stroke-width:1.5"/>')
    s.append("</svg>")
    return "".join(s)


SEVY = {"ernstig": 0, "matig": 1, "licht": 2, "weg": 3}


def sev_svg(kind, x, y, r=5, pending=False):
    if pending:
        return f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r}" style="fill:var(--surface);stroke:var(--ink3);stroke-width:1.5;stroke-dasharray:2 2"/>'
    if kind == "licht": return f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r-1}" style="fill:var(--surface);stroke:var(--ink);stroke-width:2"/>'
    if kind == "ernstig": return f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r}" style="fill:var(--ink)"/>'
    return (f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r-1}" style="fill:var(--surface);stroke:var(--ink);stroke-width:2"/>'
            f'<path d="M{x:.1f},{y-r+1:.1f} A{r-1},{r-1} 0 0 0 {x:.1f},{y+r-1:.1f} Z" style="fill:var(--ink)"/>')


def heal_mini(days, usual, w=84, h=22, label="", labels=None):
    """Healing mini strip: one cell per day since onset (severity mark), today pending, 'meestal weg' band = your usual end."""
    n = usual[1] + 1; cw = w / n
    H = h + (16 if labels else 0)
    s = [f'<svg viewBox="0 0 {w} {H}" width="{w}" height="{H}" role="img" aria-label="{label}">']
    s.append(f'<rect x="{cw*(usual[0]-1):.1f}" y="2" width="{cw*(usual[1]-usual[0]+1):.1f}" height="{h-4}" rx="2" style="fill:var(--band)"/>')
    s.append(f'<line x1="{cw*(usual[0]-1):.1f}" x2="{cw*(usual[0]-1):.1f}" y1="1" y2="{h-1}" style="stroke:var(--edge);stroke-width:var(--edge-w);stroke-dasharray:var(--edge-dash)"/>')
    s.append(f'<line x1="2" x2="{w-2}" y1="{h/2:.1f}" y2="{h/2:.1f}" style="stroke:var(--hair);stroke-width:1"/>')
    for i, d in enumerate(days):
        s.append(sev_svg(d, cw * i + cw / 2, h / 2, 5, pending=(d == "?")))
    if labels:
        for i, t in enumerate(labels):
            s.append(f'<text x="{cw*i+cw/2:.1f}" y="{h+12}" text-anchor="middle" style="fill:var(--ink{"" if t == "zo" else "2"});font-size:11px;font-weight:{700 if t == "zo" else 500}">{t}</text>')
        s.append(f'<text x="{cw*(usual[0]-1)+cw*(usual[1]-usual[0]+1)/2:.1f}" y="{h/2+4:.1f}" text-anchor="middle" style="fill:var(--ink);font-size:11px;font-weight:600">meestal weg</text>')
    s.append("</svg>")
    return "".join(s)


def effect_strip(label):
    w, h = 320, 66; cx = w / 2; sc = 10.5
    X = lambda v: cx + v * sc
    dots = [7.1, 4.2, 9.0, 5.5, -1.2, 6.4, 3.1, 8.2, 5.9]; mean = sum(dots) / len(dots)
    s = [f'<svg viewBox="0 0 {w} {h}" role="img" aria-label="{label}" class="m-hrv">']
    mt = f"{mean:.1f}".replace(".", ",")
    s.append(f'<text x="{X(mean):.1f}" y="10" text-anchor="middle" class="num" style="fill:var(--ink);font-size:11px;font-weight:700">gem. +{mt} ms</text>')
    s.append('<g transform="translate(0 12)">')
    s.append(f'<rect x="{X(-2.5):.1f}" y="6" width="{5*sc:.1f}" height="26" rx="2" style="fill:var(--band)"/>')
    s.append(f'<line x1="{cx}" x2="{cx}" y1="4" y2="34" style="stroke:var(--edge);stroke-dasharray:3 3"/>')
    for v, y in zip(dots, [14, 24, 19, 12, 19, 26, 19, 13, 21]):
        s.append(shape("ci", X(v), y, 3.6, "var(--m)", sw=1.2))
    s.append(f'<line x1="{X(mean):.1f}" x2="{X(mean):.1f}" y1="4" y2="34" style="stroke:var(--ink);stroke-width:3"/></g>')
    for x, a, t in ((4, "start", "← lager"), (cx, "middle", "geen verschil"), (w - 4, "end", "hoger →")):
        s.append(f'<text x="{x}" y="62" text-anchor="{a}" style="fill:var(--ink2);font-size:11px;font-weight:600">{t}</text>')
    s.append("</svg>")
    return "".join(s)


def band_strip(v, lo, hi, vmin, vmax, kind, label, w=320, h=22):
    X = lambda x: (x - vmin) / (vmax - vmin) * w
    s = [f'<svg viewBox="0 0 {w} {h}" class="chart" role="img" aria-label="{label}">',
         f'<rect x="0" y="9" width="{w}" height="4" rx="2" style="fill:var(--surface2)"/>',
         f'<rect x="{X(lo):.1f}" y="4" width="{X(hi)-X(lo):.1f}" height="14" rx="2" style="fill:var(--band)"/>']
    for e in (lo, hi):
        s.append(f'<line x1="{X(e):.1f}" x2="{X(e):.1f}" y1="3" y2="19" style="stroke:var(--edge);stroke-width:1.25"/>')
    s.append(shape(kind, X(v), 11, 5.5, "var(--m)"))
    s.append("</svg>")
    return "".join(s)


def daily_loads(n=84):
    out = []
    for d in range(n):
        wd, wk = d % 7, d // 7; v = 0
        if wd == 0: v = 38 + (wk * 7) % 9
        if wd == 2: v = 160 + (wk * 23) % 45
        if wd == 3: v = 34 + (wk * 5) % 10
        if wd == 5: v = 190 + (wk * 31) % 60
        if wd == 1 and wk % 3 == 1: v = 55
        out.append(v)
    out[-1] = 0; out[-2] = 264; out[-4] = 38; out[-5] = 196; out[-7] = 42; out[-6] = 0
    return out


def load_chart():
    """Belasting, ONE unit (per week): daily bars, the rolling 7-day sum (ink, solid) and the 28-day average week
    (ink2, dashed), labelled in place. No ratio, no danger zone."""
    d = daily_loads(84)
    acute = [sum(d[max(0, i-6):i+1]) for i in range(84)]
    chron = [sum(d[max(0, i-27):i+1]) / 4 for i in range(84)]
    d, acute, chron = d[28:], acute[28:], chron[28:]
    w, h, top, bot, right = 340, 176, 14, 22, 70
    n = len(d); gap = (w - right) / n; vmax = 720
    Y = lambda v: h - bot - v / vmax * (h - bot - top)
    X = lambda i: gap * i + gap / 2
    s = [f'<svg viewBox="0 0 {w} {h}" class="chart" role="img" aria-label="Belasting, 8 weken. Laatste 7 dagen 540, je gemiddelde week over 4 weken 492. Twee lijnen, geen ratio.">']
    for t in (0, 300, 600):
        s.append(f'<line x1="0" x2="{w-right}" y1="{Y(t):.1f}" y2="{Y(t):.1f}" style="stroke:var(--hair);stroke-width:1"/>')
        if t: s.append(f'<text x="0" y="{Y(t)-4:.1f}" class="num" style="fill:var(--ink3);font-size:11px">{t}</text>')
    for i, v in enumerate(d):
        if v: s.append(f'<rect x="{X(i)-1.6:.1f}" y="{Y(v):.1f}" width="3.2" height="{Y(0)-Y(v):.1f}" rx=".8" style="fill:var(--load)"/>')
    s.append(f'<polyline points="{" ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(chron))}" style="fill:none;stroke:var(--ink2);stroke-width:1.75;stroke-dasharray:5 3"/>')
    s.append(f'<polyline points="{" ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(acute))}" style="fill:none;stroke:var(--ink);stroke-width:2.25;stroke-linejoin:round"/>')
    s.append(f'<circle cx="{X(n-1):.1f}" cy="{Y(acute[-1]):.1f}" r="4" style="fill:var(--ink);stroke:var(--surface);stroke-width:2"/>')
    s.append(f'<text x="{w-right+8}" y="{Y(acute[-1])-2:.1f}" style="fill:var(--ink);font-size:11px;font-weight:700">7 dagen</text>')
    s.append(f'<text x="{w-right+8}" y="{Y(acute[-1])+11:.1f}" class="num" style="fill:var(--ink);font-size:13px;font-weight:700">540</text>')
    s.append(f'<text x="{w-right+8}" y="{Y(chron[-1])+20:.1f}" style="fill:var(--ink2);font-size:11px;font-weight:600">gem. week</text>')
    s.append(f'<text x="{w-right+8}" y="{Y(chron[-1])+33:.1f}" class="num" style="fill:var(--ink2);font-size:13px;font-weight:650">492</text>')
    for i, lab in ((0, "28 sep"), (28, "26 okt"), (n - 1, "22 nov")):
        s.append(f'<text x="{X(i):.1f}" y="{h-6}" text-anchor="{"start" if i == 0 else "middle" if i < n-1 else "end"}" style="fill:var(--ink3);font-size:11px">{lab}</text>')
    s.append("</svg>")
    return "".join(s)


def vo2_chart():
    w, h, right = 340, 96, 40; n = len(VO2); vmin, vmax = 43, 51
    X = lambda i: 6 + i * (w - right - 12) / (n - 1)
    Y = lambda v: h - 20 - (v - vmin) / (vmax - vmin) * (h - 30)
    s = ['<svg viewBox="0 0 340 96" class="chart" role="img" aria-label="VO2 max per week, 12 weken: 47, gelijk sinds augustus.">']
    for t in (44, 47, 50):
        s.append(f'<line x1="0" x2="{w-right}" y1="{Y(t):.1f}" y2="{Y(t):.1f}" style="stroke:var(--hair)"/>')
        s.append(f'<text x="{w-right+6}" y="{Y(t)+4:.1f}" class="num" style="fill:var(--ink3);font-size:11px">{t}</text>')
    s.append(f'<polyline points="{" ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(VO2))}" style="fill:none;stroke:var(--ink);stroke-width:2"/>')
    for i, v in enumerate(VO2[:-1]):
        s.append(f'<circle cx="{X(i):.1f}" cy="{Y(v):.1f}" r="2.2" style="fill:var(--ink)"/>')
    s.append(f'<circle cx="{X(n-1):.1f}" cy="{Y(VO2[-1]):.1f}" r="5" style="fill:var(--ink);stroke:var(--surface);stroke-width:2"/>')
    for i, lab in ((0, "31 aug"), (n - 1, "deze week")):
        s.append(f'<text x="{X(i):.1f}" y="{h-4}" text-anchor="{"start" if i == 0 else "end"}" style="fill:var(--ink3);font-size:11px">{lab}</text>')
    s.append("</svg>")
    return "".join(s)


def slope_mini(a, b, vmin, vmax, kind, metric):
    """One slope: 4 weeks ago (hollow) -> now (metric shape)."""
    w, h = 64, 22
    Y = lambda v: h - 5 - (v - vmin) / (vmax - vmin) * (h - 10)
    return (f'<svg viewBox="0 0 {w} {h}" width="{w}" height="{h}" aria-hidden="true" class="m-{metric}">'
            f'<line x1="6" x2="{w-7}" y1="{Y(a):.1f}" y2="{Y(b):.1f}" style="stroke:var(--ink3);stroke-width:1.5"/>'
            f'<circle cx="6" cy="{Y(a):.1f}" r="3.5" style="fill:var(--surface);stroke:var(--ink2);stroke-width:1.5"/>'
            + (shape(kind, w - 7, Y(b), 4.2, "var(--m)") if kind else sev_svg("matig", w - 7, Y(b), 5)) + "</svg>")


def heal_curve():
    """Healing detail: severity x days since onset; this episode bold (marks per report), earlier episodes thin,
    your usual end ('meestal weg') as the band; today = the dashed pending mark."""
    w, h, l, r, t, b = 340, 178, 52, 10, 10, 34
    n = 9; cw = (w - l - r) / (n - 1)
    X = lambda d: l + (d - 1) * cw
    Y = lambda k: t + SEVY[k] * (h - t - b) / 3
    s = ['<svg viewBox="0 0 340 178" class="chart" role="img" aria-label="Rechterkuit, ernst per dag sinds het begin. Deze keer dag 1 tot 3 matig, vandaag nog niet ingevuld. Eerdere 3 keren: weg na 5, 6 en 5 dagen. Bij jou meestal weg na 5 tot 6 dagen.">']
    s.append(f'<rect x="{X(5)-cw/2:.1f}" y="{t-4}" width="{cw*2:.1f}" height="{h-t-b+8}" rx="2" style="fill:var(--band)"/>')
    for xx in (X(5) - cw / 2, X(6) + cw / 2):
        s.append(f'<line x1="{xx:.1f}" x2="{xx:.1f}" y1="{t-4}" y2="{h-b+4}" style="stroke:var(--edge);stroke-width:var(--edge-w);stroke-dasharray:var(--edge-dash)"/>')
    s.append(f'<text x="{X(5.5):.1f}" y="{t+8}" text-anchor="middle" style="fill:var(--ink);font-size:11px;font-weight:650">meestal weg</text>')
    for k in SEVY:
        s.append(f'<line x1="{l-6}" x2="{w-r}" y1="{Y(k):.1f}" y2="{Y(k):.1f}" style="stroke:var(--hair)"/>')
        s.append(f'<text x="0" y="{Y(k)+4:.1f}" style="fill:var(--ink2);font-size:12px">{k}</text>')
    past = [["matig", "matig", "licht", "licht", "weg"], ["matig", "matig", "matig", "licht", "licht", "weg"],
            ["ernstig", "matig", "licht", "licht", "weg"]]
    for ep in past:
        s.append(f'<polyline points="{" ".join(f"{X(i+1):.1f},{Y(k)+0.0:.1f}" for i, k in enumerate(ep))}" style="fill:none;stroke:var(--ink3);stroke-width:1.25;stroke-linejoin:round"/>')
    cur = ["matig", "matig", "matig"]
    s.append(f'<polyline points="{" ".join(f"{X(i+1):.1f},{Y(k):.1f}" for i, k in enumerate(cur))}" style="fill:none;stroke:var(--ink);stroke-width:3;stroke-linejoin:round"/>')
    for i, k in enumerate(cur):
        s.append(sev_svg(k, X(i + 1), Y(k), 6))
    s.append(sev_svg("?", X(4), Y("matig"), 7, pending=True))
    s.append(f'<text x="{X(4):.1f}" y="{Y("matig")-12:.1f}" text-anchor="middle" style="fill:var(--ink);font-size:11px;font-weight:700">vandaag?</text>')
    for d in range(1, n + 1):
        s.append(f'<text x="{X(d):.1f}" y="{h-b+18}" text-anchor="middle" class="num" style="fill:var(--ink{"" if d == 4 else "2"});font-size:12px;font-weight:{700 if d == 4 else 400}">{d}</text>')
    s.append(f'<text x="{w-r}" y="{h-2}" text-anchor="end" style="fill:var(--ink2);font-size:11px">dagen sinds het begin →</text>')
    s.append("</svg>")
    return "".join(s)


# ---------------------------------------------------------------- chrome
CAIRN_FILL = ('<path d="M3.5 20.25C2.2 20.25 2 17.95 3.2 16.75 4.6 15.45 8.6 15.15 12.5 15.25 16.6 15.35 20.2 15.75 21.2 17.15 22 18.35 21.4 20.25 20 20.25Z"/><path d="M6 14.35C4.7 14.35 4.5 12.35 5.5 11.35 6.6 10.25 9 9.95 11.2 10.05 13.6 10.15 15.9 10.55 16.4 11.75 16.9 13.15 16.3 14.35 15.1 14.35Z"/><path d="M9.6 9.15C8.5 9.15 8.4 7.75 9.3 6.95 10.4 6.05 12.6 5.65 14.6 5.85 16.3 6.05 17.5 6.65 17.4 7.75 17.3 8.75 16.6 9.15 15.6 9.15Z"/>')
ICON = {
    "verloop": '<path d="M4 19V5M4 19h16"/><path d="M7 15l4-4 3 2 5-6"/>',
    "trainingen": '<path d="M3 12h4l2.2-5 4.6 10 2.2-5H21"/>',
    "watwerkt": '<circle cx="6.5" cy="7.5" r="2.75"/><circle cx="17.5" cy="16.5" r="2.75"/><path d="M8.6 9.4l6.8 5.2M14 5h5v5"/>',
    "dagboek": '<path d="M6 3.5h11a1.5 1.5 0 0 1 1.5 1.5v15.5H7.5A1.5 1.5 0 0 1 6 19z"/><path d="M6 17h12.5M10 7.5h5M10 11h3"/>',
    "set": '<path d="M4 7h9M17 7h3M4 17h3M11 17h9"/><circle cx="15" cy="7" r="2"/><circle cx="9" cy="17" r="2"/>',
}
TABS = [("vandaag", "Vandaag", "today.html"), ("verloop", "Verloop", "verloop.html"), ("trainingen", "Trainingen", "#"),
        ("watwerkt", "Wat werkt", "#"), ("dagboek", "Dagboek", "#")]


def ic(k, selected=False):
    if k == "vandaag":  # the static cairn mark: outline when not selected, filled when selected (template icon)
        style = 'fill="currentColor"' if selected else 'fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"'
        return f'<svg viewBox="0 0 24 24" {style} aria-hidden="true">{CAIRN_FILL}</svg>'
    return f'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">{ICON[k]}</svg>'


FOLD_JS = """<script>if(location.search.includes('fold')&&innerWidth<700){const f=document.createElement('div');f.className='fold';
f.style.top='762px';f.innerHTML='<span>vouw iPhone 393×852 − tabbalk</span>';document.body.appendChild(f);document.body.style.position='relative';}
document.querySelectorAll('[data-expand]').forEach(b=>b.addEventListener('click',()=>{const p=document.getElementById(b.dataset.expand);
const o=p.hidden;p.hidden=!o;b.setAttribute('aria-expanded',String(o));b.textContent=o?'Later':'Antwoorden';}));</script>"""


def page(fname, title, body, current="vandaag", clock="9:41", sync="Gesynchroniseerd om 07:12"):
    side = "".join(f'<a href="{h}"{" aria-current=page" if k == current else ""}>{ic(k, k == current)}<span>{lab}</span></a>' for k, lab, h in TABS)
    tabs = "".join(f'<li><a href="{h}"{" aria-current=page" if k == current else ""}>{ic(k, k == current)}<span>{lab}</span></a></li>' for k, lab, h in TABS)
    html = f"""<!doctype html>
<html lang="nl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>{title} · design v3</title>
<link rel="preconnect" href="https://fonts.googleapis.com"><link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link href="https://fonts.googleapis.com/css2?family=Archivo:wdth,wght@62..125,100..900&display=swap" rel="stylesheet">
<link rel="icon" href="cairn.svg"><link rel="stylesheet" href="v3.css"></head>
<body><div class="shell">
<nav class="side" aria-label="Hoofdmenu"><div class="brand"><svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">{CAIRN_FILL}</svg><span>GarminCoach</span></div>
{side}<div class="sp"></div><a href="#">{ic("set")}<span>Instellingen</span></a><div class="sync">{sync}</div></nav>
<div><div class="status" aria-hidden="true"><span class="num">{clock}</span><span class="r"><span class="wifi"></span><span class="bat"></span></span></div>
<main class="app">
{body}
</main></div></div>
<nav class="tabbar" aria-label="Hoofdmenu"><ul>{tabs}</ul></nav>
{FOLD_JS}
</body></html>
"""
    import re
    html = re.sub(r"(\d) u (\d)", "\\1&nbsp;u&nbsp;\\2", html)          # durations never break (copy rule)
    html = re.sub(r"(dag|nacht|stap) (\d)", "\\1&nbsp;\\2", html)
    html = re.sub(r"(\d) (ms|bpm|dagen|nachten|keer)\b", "\\1&nbsp;\\2", html)
    (OUT / fname).write_text(html)


def top(date, extra=""):
    return f'<header class="top"><p class="date">{date}{extra}</p><a class="iconbtn set" href="#" aria-label="Instellingen">{ic("set")}</a></header>'


M = lambda c, k: f'<span class="mk {k} m-{c}" aria-hidden="true"></span>'
SEV = lambda k: f'<span class="sev{"" if k == "licht" else " half" if k == "matig" else " full"}" aria-hidden="true"></span>'


def answer(metric, kind, dom, word, line, trend_s, trend_w, cap, spoken, href="#", wait=False, heal=""):
    return f"""<a class="answer m-{metric}" href="{href}" aria-label="{spoken}">
<p class="dom">{M(metric, kind)}{dom}</p>
<p class="word{" wait" if wait else ""}">{word}</p>
<div class="trend" aria-hidden="true"><span class="t-s">{trend_s}</span><span class="t-w">{trend_w}</span><small>{cap}</small></div>
<p class="line">{line}</p>{heal}
<span class="chev" aria-hidden="true">›</span></a>"""


def spot(sev, part, kind, day, word, rest, mini_days, usual=(5, 6)):
    lab = f"{part}, {kind}, dag {day}"
    return (f'<div class="spot">{SEV(sev)}<p class="t"><b>{part}</b> <span class="rest">{kind} </span>· dag {day} · <span class="hw">{word}</span><span class="rest"><br>{rest}</span></p>'
            f'{"<span class=rest>" + heal_mini(mini_days, usual, w=196, h=24, label=lab, labels=["do", "vr", "za", "zo"]) + "</span>" if mini_days else ""}</div>')


def heal_block(spots, more=""):
    return f'<div class="heal">{"".join(spots)}{f"<p class=more>{more}</p>" if more else ""}</div>'


CALF = spot("matig", "Rechterkuit", "stijf", 4, "Op schema", "Gisteren iets beter. Bij jou meestal weg na 5–6 dagen.",
            ["matig", "matig", "matig", "?"])
KNEE = spot("licht", "Linkerknie", "spierpijn", 2, "Herstelt", "Licht, en gisteren al beter. De 1e keer dat we dit volgen.", None)


def qstrip(n, asks, expanded=False, note="telt mee in je advies", sid="qs"):
    head = (f'<div class="qs-head"><p class="t"><b>{n} vragen voor je</b><span>{asks}</span></p>'
            f'<button class="btn{" ghost" if expanded else ""}" data-expand="{sid}" aria-expanded="{str(expanded).lower()}" aria-controls="{sid}">{"Later" if expanded else "Antwoorden"}</button></div>')
    body = f"""<div class="qs-body" id="{sid}"{"" if expanded else " hidden"}>
<p class="q">Hoeveel energie heb je?</p>
<div class="seg energy" role="group" aria-label="Energie"><button>Leeg</button><button>Moe</button><button aria-pressed="true">Oké</button><button>Fris</button><button>Vol</button></div>
<p class="q">{SEV("matig")}Rechterkuit, stijf <span>· vergeleken met gisteren</span></p>
<div class="seg" role="group" aria-label="Rechterkuit, vergeleken met gisteren"><button>Beter</button><button aria-pressed="true">Zelfde</button><button>Slechter</button><button>Weg</button></div>
<div class="foot"><p>{note[0].upper() + note[1:]}.</p><button class="btn">Opslaan</button></div></div>"""
    return f'<section class="block" aria-label="Vragen voor je"><div class="panel">{head}{body}</div></section>'


ASK_MORNING = f'<span>Hoe voel je je?</span><span>{SEV("matig")} Je kuit: beter?</span>'

WW = f"""<section class="block" aria-labelledby="ww-h">
<div class="sechead"><h2 id="ww-h">Bij jou gezien</h2><a href="#">Wat werkt ›</a></div>
<div class="panel ww"><p class="kind">Training · yoga na 19:00</p>
<p class="h">Na yoga in de avond is je {M("hrv","ci")} HRV de ochtend erna meestal hoger.</p>
{effect_strip("Effect van avondyoga op HRV de ochtend erna: 9 keer, 8 van 9 hoger, gemiddeld plus 5,4 milliseconden.")}
<p class="meta">duidelijk · goed teken · 9 keer, 8 van 9 hoger · een verband, geen bewijs</p></div>
</section>"""

DOOR = """<a class="panel linkrow block" href="cijfers.html"><span><b>Alle cijfers en de methode</b><span>Gereedheid 66, HRV, rusthartslag, Body Battery, belasting, VO2 max, slaap, stress</span></span><i aria-hidden="true">›</i></a>"""


def answers_block(rows, note="", fits=""):
    after = fits.replace('class="fits fits-in"', 'class="fits fits-after"') if fits else ""
    return f"""<section aria-labelledby="ans-h"><div class="sechead ans"><h2 id="ans-h">Hoe het met je gaat</h2><span>{note}</span></div>
<div class="panel answers">{rows}</div>{after}</section>"""


def verdict(day_html, score_html, h1, act, because, extra, spoken):
    return f"""<section class="verdict" aria-labelledby="v-h">
<p class="vh" id="v-spoken">{spoken}</p>
<div class="eyebrow">{day_html}{score_html}</div>
<h1 id="v-h" aria-describedby="v-spoken">{h1} <span class="act">{act}</span></h1>
<p class="because">{because}</p>{extra}
</section>"""


DAY_EASY = f'<span class="day">{stair(2, "Advies: Rustige dag, stap 2 van 4")}Rustige dag</span>'
SCORE66 = '<a class="score" href="cijfers.html">Gereedheid <b class="num">66</b> ›</a>'
FITS = '<dl class="fits fits-in"><dt>Past</dt><dd>Yoga, een wandeling</dd><dt>Liever niet</dt><dd>Basketbal, zolang je rechterkuit stijf is</dd></dl>'

A_PERF = lambda line="<b>4 trainingen</b>, iets meer dan je normale week. Je conditie blijft gelijk.": answer(
    "load", "ba", "Presteren", "Je bouwt op", line,
    week_bars(WEEKS6, 400, 560, 640, 96, 40, "Belasting per week, 6 weken; deze week 540, je normale week 400 tot 560"),
    week_bars(WEEKS6, 400, 560, 640, 300, 64, "Belasting per week, 6 weken; deze week 540, je normale week 400 tot 560"),
    "6 weken", "Presteren: je bouwt op. 4 trainingen deze week, iets meer dan je normale week.",
    heal='<p class="wide-extra">Deze week tot nu toe: <b>4 trainingen</b> en 2 rustdagen. Rustdagen tellen mee.</p>')
A_REC = lambda spots=(CALF, KNEE), more="": answer(
    "hrv", "ci", "Herstel", "Nog bezig",
    "<b>HRV 46 ms</b> <i>(hoe soepel je hart varieert in je slaap)</i>: onder je normaal.",
    band_line(HRV7, 52, 71, 38, 76, 96, 40, "ci", "HRV, 7 nachten; vannacht 46, normaal 52 tot 71"),
    band_line(HRV7, 52, 71, 38, 76, 300, 64, "ci", "HRV, 7 nachten; vannacht 46, normaal 52 tot 71"),
    "7 nachten", "Herstel: nog bezig. HRV 46 milliseconden, onder je normaal. Rechterkuit stijf, dag 4, op schema.",
    href="heal.html", heal=heal_block(list(spots), more))
A_SLEEP = answer(
    "sleep", "sq", "Slaap &amp; stress", "Korte nacht",
    "<b>6 u 12</b>, 1 u 18 korter dan je lijf vroeg. Stress tot nu toe laag.",
    sleep_bars(SLEEP7, 7.5, 96, 40, "Slaap, 7 nachten; vannacht 6 uur 12, nodig 7 uur 30"),
    sleep_bars(SLEEP7, 7.5, 300, 64, "Slaap, 7 nachten; vannacht 6 uur 12, nodig 7 uur 30"),
    "- - nodig", "Slaap en stress: korte nacht. 6 uur 12, 1 uur 18 korter dan nodig.",
    heal='<p class="wide-extra">Laatste 7 nachten samen <b>3 u 40</b> korter dan nodig. Vannacht nodig: 7 u 50.</p>')

SPOKEN_MORNING = ("Rustige dag, stap 2 van 4. Je lijf is nog bezig met zaterdag: beweeg vandaag licht. Presteren: je bouwt op. "
                  "Herstel: nog bezig. Slaap en stress: korte nacht.")


def today_morning():
    v = verdict(DAY_EASY, SCORE66, "Je lijf is nog bezig met zaterdag.", "Beweeg vandaag licht.",
                f'Vooral door {M("hrv","ci")}<b>HRV onder je normaal</b> en {M("load","ba")}<b>zwaar basketbal</b> zaterdag.', FITS, SPOKEN_MORNING)
    body = (top("Zondag 22 november", " <span>· bijgewerkt 07:12</span>") + v + answers_block(A_PERF() + A_REC() + A_SLEEP, fits=FITS)
            + f'<div class="lower three"><div class="la">{qstrip(2, ASK_MORNING)}</div><div class="lw">{WW}</div><div class="ld">{DOOR}</div></div>')
    page("today.html", "Vandaag, ochtend", body)


def today_evening():
    v = verdict(DAY_EASY, SCORE66, "Je hield het licht, zoals je lijf vroeg.", "Ga rond 22:45 slapen.",
                f'{M("bb","tr")}<b>Body Battery 31</b> (je energievoorraad, 0–100): je lijf is toe aan slaap.',
                '<dl class="fits"><dt>Vannacht</dt><dd>Je horloge zegt: <b>7 u 50</b> slaap nodig</dd><dt>Morgen</dt><dd>Je advies komt met je nacht, meestal rond 07:30</dd></dl>',
                "Avond. Rustige dag. Je hield het licht, zoals je lijf vroeg: ga rond 22:45 slapen.")
    perf = A_PERF("Vandaag: " + M("load", "ba") + " <b>yoga 0:45</b>, licht. 5 trainingen deze week, iets meer dan normaal.")
    rec = A_REC((spot("matig", "Rechterkuit", "stijf", 4, "Op schema", "Vanochtend: zelfde. Bij jou meestal weg na 5–6 dagen.",
                      ["matig", "matig", "matig", "matig"]), KNEE))
    sleep = answer("sleep", "sq", "Slaap &amp; stress", "Korte nacht",
                   "Stress vandaag laag. <b>Body Battery</b> zakte van 61 naar 31. Slapen rond 22:45.",
                   bb_day(96, 40, "Body Battery vandaag van 61 naar 31"), bb_day(300, 64, "Body Battery vandaag van 61 om 07:00 naar 31 nu; yoga om 17:10"),
                   "▲ vandaag", "Slaap en stress: kalm geweest. Stress vandaag laag, Body Battery van 61 naar 31.")
    done = (f'<section class="block" aria-label="Vragen voor je"><div class="panel"><p class="qs-done"><span class="ok" aria-hidden="true">✓</span>'
            f'<span><b>Meegenomen:</b> je voelde je oké, je kuit zelfde. Je advies bleef Rustige dag.</span><a href="#">Wijzig</a></p>'
            f'<a class="extra" href="#"><span><b>Iets dat je dag kleurde?</b> Sauna, alcohol, laat gegeten …</span><b aria-hidden="true">›</b></a></div></section>')
    body = (top("Zondag 22 november", " <span>· bijgewerkt 21:38</span>") + v + answers_block(perf + rec + sleep)
            + f'<div class="lower"><div class="col">{done}</div><div class="col">{DOOR}</div></div>')
    page("today-evening.html", "Vandaag, avond", body, clock="21:40", sync="Gesynchroniseerd om 21:38")


def today_wait():
    v = verdict(f'<span class="day wait">{stair(0, "Advies volgt zodra je nacht binnen is")}Advies volgt</span>',
                '<span class="score">Gereedheid <b>volgt</b></span>',
                "Je nacht is nog niet binnen.", "Begin rustig: zaterdag was zwaar.",
                'Je nacht komt hier meestal binnen rond <b>07:30</b>.',
                f'<p class="fetch"><button class="btn">Nu ophalen</button><span>Staat hij nog niet in Garmin Connect? Open die app even.</span></p><dl class="fits"><dt>Al bekend</dt><dd>{M("load","ba")} zwaar basketbal zaterdag · {SEV("matig")} rechterkuit dag 4</dd></dl>',
                "Advies volgt. Je nacht is nog niet binnen: begin rustig, zaterdag was zwaar. Meestal binnen rond 07:30. Knop: nu ophalen.")
    rec = answer("hrv", "ci", "Herstel", "Komt met je nacht", "HRV en rusthartslag van vannacht staan nog op je horloge.",
                 band_line(HRV7[:-1], 52, 71, 38, 76, 96, 40, "ci", "HRV, 6 nachten; vannacht nog niet binnen", pending=True),
                 band_line(HRV7[:-1], 52, 71, 38, 76, 300, 64, "ci", "HRV, 6 nachten; vannacht nog niet binnen", pending=True),
                 "vannacht volgt", "Herstel: komt met je nacht. Rechterkuit stijf, dag 4.", wait=True, href="heal.html",
                 heal=heal_block([CALF, KNEE]))
    sleep = answer("sleep", "sq", "Slaap &amp; stress", "Komt met je nacht", "Je slaap van vannacht staat nog op je horloge.",
                   sleep_bars(SLEEP7[:-1], 7.5, 96, 40, "Slaap, 6 nachten; vannacht nog niet binnen", pending=True),
                   sleep_bars(SLEEP7[:-1], 7.5, 300, 64, "Slaap, 6 nachten; vannacht nog niet binnen", pending=True),
                   "vannacht volgt", "Slaap en stress: komt met je nacht.", wait=True)
    body = (top("Zondag 22 november", " <span>· laatste sync gisteren 23:05</span>") + v + answers_block(A_PERF() + rec + sleep)
            + f'<div class="lower"><div class="col">{qstrip(2, ASK_MORNING, expanded=True, note="je antwoord geeft een voorlopig advies")}</div>'
              f'<div class="col">{DOOR.replace("Gereedheid 66, ", "Gereedheid volgt, ")}</div></div>')
    page("today-wait.html", "Vandaag, nacht nog niet binnen", body, clock="6:48", sync="Laatste sync gisteren 23:05")


def today_new():
    learn = f"""<ul class="learnrows" aria-label="Wat we al kennen">
<li><span class="lab">{M("sleep","sq")}Slaap</span><span class="bar"><i style="width:100%"></i></span><span class="cnt">werkt al</span></li>
<li><span class="lab">{M("hrv","ci")}Herstel</span><span class="bar"><i style="width:{5/14*100:.0f}%"></i></span><span class="cnt num">5 van 14 nachten</span></li>
<li><span class="lab">{M("load","ba")}Presteren</span><span class="bar"><i style="width:{5/28*100:.0f}%"></i></span><span class="cnt num">5 van 28 dagen</span></li></ul>"""
    v = verdict(f'<span class="day wait">{stair(0, "Nog geen advies: we leren je normaal kennen")}We leren je kennen</span>', "",
                "Je normaal is nog niet bekend.", "Doe vandaag wat goed voelt.",
                "Je cijfers zie je al, nog zonder oordeel. Slaap werkt meteen: je horloge weet hoeveel je nodig hebt.", learn,
                "We leren je kennen. Je normaal is nog niet bekend: doe vandaag wat goed voelt. Herstel over 9 nachten, presteren over 23 dagen.")
    rows = (answer("load", "ba", "Presteren", "2 trainingen",
                   "Basketbal en yoga. <b>Belasting</b> <i>(hoe zwaar je trainingen samen waren)</i>: over 23 dagen kennen we je normale week.",
                   week_bars([0, 0, 0, 0, 120, 236], 0, 0, 640, 96, 40, "Belasting per week, 2 weken, nog zonder normaal", band=False),
                   week_bars([0, 0, 0, 0, 120, 236], 0, 0, 640, 300, 64, "Belasting per week, 2 weken, nog zonder normaal", band=False),
                   "nog geen normaal", "Presteren: 2 trainingen. Normale week over 23 dagen.")
            + answer("hrv", "ci", "Herstel", "HRV 49 ms",
                     "<i>Hoe soepel je hart varieert in je slaap.</i> Nog <b>9 nachten</b> tot we weten wat normaal is voor jou.",
                     band_line([55, 51, 53, 47, 49], 0, 0, 38, 70, 96, 40, "ci", "HRV, 5 nachten, zonder normaal", band=False),
                     band_line([55, 51, 53, 47, 49], 0, 0, 38, 70, 300, 64, "ci", "HRV, 5 nachten, zonder normaal", band=False),
                     "5 nachten", "Herstel: HRV 49 milliseconden. Over 9 nachten weten we je normaal.")
            + answer("sleep", "sq", "Slaap &amp; stress", "Goed geslapen",
                     "<b>7 u 25</b>, bijna wat je lijf vroeg (7 u 30). Stress tot nu toe laag.",
                     sleep_bars([7.6, 6.9, 7.3, 6.6, 7.4], 7.5, 96, 40, "Slaap, 5 nachten"), sleep_bars([7.6, 6.9, 7.3, 6.6, 7.4], 7.5, 300, 64, "Slaap, 5 nachten"),
                     "- - nodig", "Slaap en stress: goed geslapen. 7 uur 25."))
    one = (f'<section class="block" aria-label="Vraag voor je"><div class="panel"><div class="qs-head"><p class="t"><b>1 vraag voor je</b>'
           f'<span>Hoe voel je je? Ergens pijn of stijf? Tik het aan in Dagboek › Lichaam.</span></p><button class="btn">Antwoorden</button></div></div></section>')
    body = (top("Zondag 22 november", " <span>· bijgewerkt 07:12</span>") + v + answers_block(rows, "nog zonder normaal")
            + f'<div class="lower"><div class="col">{one}</div><div class="col">{DOOR.replace("Gereedheid 66, ", "")}</div></div>')
    page("today-new.html", "Vandaag, we leren je kennen", body)


def mini_state(label, sub, verdict_html, rows, after="", spoken=""):
    return (f'<section class="st"><p class="lab">{label}<span>{sub}</span></p><div class="frame">{verdict_html}'
            f'{answers_block(rows) if rows else ""}{after}</div><p class="spoken"><b>Gesproken:</b> {spoken}</p></section>')


def states():
    cards = []
    cards.append(mini_state("Na een training", "zo 14:30", verdict(DAY_EASY, SCORE66, "Je lijf is nog bezig met zaterdag.",
        "Je bewoog licht, zoals gevraagd. Rust nu verder.", f'Vandaag {M("load","ba")}<b>yoga 0:45</b>, licht.', "", ""),
        A_PERF("Vandaag: " + M("load", "ba") + " <b>yoga 0:45</b>, licht. 5 trainingen deze week."),
        spoken="Rustige dag, stap 2 van 4. Je lijf is nog bezig met zaterdag. Je bewoog licht, zoals gevraagd: rust nu verder."))
    cards.append(mini_state("Rustdag", "advies stap 1", verdict(f'<span class="day">{stair(1, "Advies: Rustdag, stap 1 van 4")}Rustdag</span>',
        '<a class="score" href="#">Gereedheid <b class="num">41</b> ›</a>', "Je herstel loopt achter.", "Rust is vandaag je training.",
        f'{M("hrv","ci")}<b>HRV</b>, {M("rhr","di")}<b>rusthartslag</b> en {M("bb","tr")}<b>Body Battery</b> liggen alle drie buiten je normaal.',
        '<dl class="fits"><dt>Liever niet</dt><dd>Basketbal, en alles wat zwaar voelt</dd></dl>'
        '<p class="note">Rust telt mee: daar word je sterker van. Geen reeks om vol te houden.</p>', ""),
        answer("hrv", "ci", "Herstel", "Achter", "<b>HRV 41 ms</b>, rusthartslag 58 en Body Battery 34: alle drie buiten je normaal.",
               band_line([60, 57, 55, 52, 50, 47, 41], 52, 71, 36, 76, 96, 40, "ci", "HRV 7 nachten, vannacht 41"),
               band_line([60, 57, 55, 52, 50, 47, 41], 52, 71, 36, 76, 300, 64, "ci", "HRV 7 nachten, vannacht 41"), "7 nachten",
               "Herstel: achter."),
        spoken="Rustdag, stap 1 van 4. Je herstel loopt achter: rust is vandaag je training."))
    cards.append(mini_state("Geen trainingen in 28 dagen", "Presteren", "",
        answer("load", "ba", "Presteren", "Nog geen trainingen",
               "In 4 weken zag je horloge geen training. Telt mee: alles wat je horloge opneemt, ook wandelen en yoga.",
               week_bars([0, 0, 0, 0, 0, 0], 0, 0, 640, 96, 40, "Geen belasting in 6 weken", band=False),
               week_bars([0, 0, 0, 0, 0, 0], 0, 0, 640, 300, 64, "Geen belasting in 6 weken", band=False), "6 weken", "Presteren: nog geen trainingen."),
        spoken="Presteren: nog geen trainingen in 4 weken. Alles wat je horloge opneemt telt mee."))
    cards.append(mini_state("Gevoel en cijfers verschillen", "jij: Fris · cijfers: Rustige dag",
        verdict(DAY_EASY, SCORE66, "Je lijf is nog bezig met zaterdag.", "Beweeg vandaag licht.",
                f'Vooral door {M("hrv","ci")}<b>HRV onder je normaal</b>.',
                '<p class="note"><b>Jij voelt je fris</b>, je cijfers zeggen rustig aan. Allebei tellen: train gerust, maar niet voluit.</p>', ""), "",
        spoken="Rustige dag. Jij voelt je fris, je cijfers zeggen rustig aan. Train gerust, maar niet voluit."))
    cards.append(mini_state("Andersom: jij leeg, cijfers goed", "advies zakt naar stap 2",
        verdict(DAY_EASY, '<a class="score" href="#">Gereedheid <b class="num">82</b> ›</a>', "Je voelt je leeg.", "Beweeg vandaag licht.",
                "Je cijfers zien er goed uit, maar je gevoel telt mee. Daarom een stap lager.", "", ""), "",
        spoken="Rustige dag. Je voelt je leeg: beweeg vandaag licht. Je cijfers zien er goed uit, maar je gevoel telt mee."))
    three = A_REC((CALF, KNEE), "en 1 andere: rechterschouder ›")
    cards.append(mini_state("Drie plekken", "max 2 + en N andere", "", three,
        qstrip(3, f'<span>Hoe voel je je?</span><span>{SEV("matig")} Kuit, {SEV("licht")} knie: beter?</span><span>+1 plek</span>', sid="qs3"),
        spoken="Herstel: nog bezig. Rechterkuit stijf, dag 4, op schema. Linkerknie, herstelt. En 1 andere plek."))
    stairs = "".join(f'<span>{stair(l, f"stap {l} van 4", sz)}{w}</span>' for l, w, sz in
                     ((1, "Rustdag", 1), (2, "Rustige dag", 1), (3, "Gewone dag", 1), (4, "Goed om te gaan", 1), (0, "Advies volgt", 1),
                      (2, "XS 24 pt", .7), (2, "XS 17 pt", .5)))
    cards.append(f'<section class="st"><p class="lab">Trap bij elke stap, ook klein<span>altijd met het woord</span></p><div class="panel stairs">{stairs}</div>'
                 '<p class="spoken"><b>Gesproken:</b> “Advies: Rustige dag, stap 2 van 4”</p></section>')
    cards.append(f'<section class="st"><p class="lab">Grijswaarden-check<span>zonder kleur nog leesbaar</span></p><div class="frame gray">'
                 + verdict(DAY_EASY, SCORE66, "Je lijf is nog bezig met zaterdag.", "Beweeg vandaag licht.",
                           f'Vooral door {M("hrv","ci")}<b>HRV onder je normaal</b> en {M("load","ba")}<b>zwaar basketbal</b> zaterdag.', "", "")
                 + answers_block(A_PERF() + A_SLEEP) + '</div><p class="spoken">Woord, vorm en positie dragen de betekenis; kleur is het derde signaal.</p></section>')
    body = (top("Toestanden van Vandaag", " <span>· synthetisch</span>")
            + '<header class="lede"><h1>Elke toestand, <span class="soft">dezelfde plekken.</span></h1>'
              '<p class="sub">Alleen de woorden veranderen. Er schuift nooit iets.</p></header>'
            + f'<div class="states">{"".join(cards)}</div>')
    page("states.html", "Toestanden", body)


def verloop():
    rows = [("Rusthartslag", "bpm", "rhr", "di", 54, 52, 48, 58, "lager"), ("HRV", "ms", "hrv", "ci", 56, 58, 50, 64, "gelijk"),
            ("VO2&nbsp;max", "Garmin", "ink", "ci", 47, 47, 44, 50, "gelijk"), ("Slaap", "per nacht", "sleep", "sq", 7.23, 7.03, 6.5, 7.8, "gelijk"),
            ("Pijndagen", "per 4 weken", None, None, 9, 6, 3, 12, "minder")]
    sl = ['<div class="slope" role="table" aria-label="Jij nu en 4 weken geleden">',
          '<span class="h" role="columnheader"></span><span class="h v" role="columnheader">26 okt</span><span class="h" role="columnheader"></span><span class="h" role="columnheader">nu</span><span class="h" role="columnheader"></span>']
    for lab, unit, m, k, a, b, lo, hi, word in rows:
        fa = f"{int(a)}:{round((a % 1) * 60):02d}" if m == "sleep" else str(a)
        fb = f"{int(b)}:{round((b % 1) * 60):02d}" if m == "sleep" else str(b)
        mark = M(m, k) if m and m != "ink" else (SEV("matig") if not m else '<span class="mk ci m-ink" aria-hidden="true"></span>')
        sl.append(f'<span class="lab">{mark}<span>{lab}<small>{unit}</small></span></span><span class="v num">{fa}</span>'
                  f'<span>{slope_mini(a, b, lo, hi, k, m or "ink")}</span><span class="v now num">{fb}</span><span class="wd">{word}</span>')
    sl.append("</div>")
    slope = (f'<section aria-labelledby="sl-h"><div class="sechead"><h2 id="sl-h">Jij nu, en 4 weken geleden</h2><span>7 dagen gemiddeld</span></div>'
             f'<div class="panel card"><p class="take">Je rusthartslag is lager dan eind oktober, en je had minder pijndagen. De rest is gelijk.</p>'
             f'<div style="margin-top:8px">{"".join(sl)}</div>'
             f'<div class="wzj"><b>Wat zie je?</b>Links het gemiddelde van 26 okt – 1 nov, rechts van de laatste 7 dagen. Jij tegenover jezelf, nooit tegenover anderen.</div></div></section>')
    weeks = [("Deze week", "16 – 22 nov", "Je bouwt op", "3 van 6 ochtenden hersteld", "2 korte nachten"),
             ("Vorige week", "9 – 15 nov", "Je houdt vast", "6 van 7 ochtenden hersteld", "1 korte nacht"),
             ("Week 45", "2 – 8 nov", "Je bouwt op", "5 van 7 ochtenden hersteld", "geen korte nacht"),
             ("Week 44", "26 okt – 1 nov", "Rustiger dan normaal", "7 van 7 ochtenden hersteld", "2 korte nachten")]
    wl = "".join(f'<li><a href="#"><span class="wk">{a} <span>· {b}</span></span><span class="w3"><span>{M("load","ba")}<b>{c}</b></span>'
                 f'<span>{M("hrv","ci")}{d}</span><span>{M("sleep","sq")}{e}</span></span><span class="chev" aria-hidden="true">›</span></a></li>' for a, b, c, d, e in weeks)
    days = [("zo 22", "vandaag", 66), ("za 21", "basketbal", 71), ("vr 20", "rust", 70), ("do 19", "yoga", 79),
            ("wo 18", "basketbal", 73), ("di 17", "rust", 68), ("ma 16", "yoga", 81)]
    dl = "".join(f'<li><a href="#"><span class="d">{d}</span><span class="c">{(M("load", "ba") + " ") if sp not in ("rust", "vandaag") else ""}{sp}</span>'
                 f'<span class="r num">{r}</span><span class="chev" aria-hidden="true">›</span></a></li>' for d, sp, r in days)
    body = (top("Verloop", " <span>· week 47</span>")
            + '<header class="lede"><h1>Deze week: <b>je bouwt op</b>, <span class="soft">herstel nog bezig, 2 korte nachten.</span></h1></header>'
            + f'<div class="cols"><div class="col">{slope}</div><div class="col">'
              f'<section aria-labelledby="wk-h" class="block"><div class="sechead"><h2 id="wk-h">Per week</h2><span>dezelfde drie antwoorden</span></div><ul class="panel weeks">{wl}</ul></section>'
              f'<section aria-labelledby="d-h" class="block"><div class="sechead"><h2 id="d-h">Per dag</h2><span>training · gereedheid</span></div><ul class="panel days">{dl}</ul></section></div></div>')
    page("verloop.html", "Verloop", body, current="verloop")


def heal():
    reports = [("do 19 nov", "matig", "Stijf, matig", "de dag na basketbal (wo)"), ("vr 20 nov", "matig", "Zelfde", "rust"),
               ("za 21 nov", "matig", "Iets beter", "basketbal 1:32, zwaar"), ("zo 22 nov", "?", "Nog niet ingevuld", "vandaag")]
    rl = "".join(f'<li><span class="d num">{d}</span>{SEV(s) if s != "?" else "<span class=pend aria-hidden=true></span>"}<span><b>{a}</b><span class="s">{b}</span></span></li>' for d, s, a, b in reports)
    left = f"""<section><div class="panel card"><p class="take">Je volgt dezelfde lijn als de 3 keer hiervoor.</p>
{heal_curve()}
<div class="wzj"><b>Wat zie je?</b>De dikke lijn met rondjes is deze keer; de dunne lijnen zijn je 3 eerdere keren. Het grijze vlak is wanneer het bij jou meestal over was.</div></div></section>
<section class="block"><div class="panel"><div class="qs-body" style="border-top:0">
<p class="q">{SEV("matig")}Hoe is je kuit vandaag? <span>vergeleken met gisteren</span></p>
<div class="seg" role="group" aria-label="Rechterkuit vandaag"><button>Beter</button><button>Zelfde</button><button>Slechter</button><button>Weg</button></div>
<div class="foot"><p>Dezelfde vraag als op Vandaag; één antwoord telt.</p><button class="btn">Opslaan</button></div></div></div></section>"""
    right = f"""<section class="block"><div class="sechead"><h2>Wat bij jou samenvalt</h2><span>uit je lichaamslog</span></div>
<div class="panel card assoc"><p>Na een yogadag meld je vaker ‘beter’.<small>4 van 5 keer · een verband, geen bewijs</small></p>
<p>De dag na basketbal is hij vaker stijf.<small>3 van 4 keer · een verband, geen bewijs</small></p>
<p class="physio">Wordt het erger, of is het na 7 dagen niet weg? Vraag dan een fysiotherapeut of je huisarts.</p></div></section>
<section class="block"><div class="sechead"><h2>Wat je meldde</h2><span>met je training van die dag</span></div><ul class="panel reports">{rl}</ul></section>
<section class="block"><div class="sechead"><h2>Eerdere keren</h2><span>3 keer · daarom ‘meestal’</span></div><ul class="panel eps">
<li><b>12 – 16 augustus</b><span>5 dagen</span></li><li><b>9 – 14 september</b><span>6 dagen</span></li><li><b>14 – 18 oktober</b><span>5 dagen</span></li></ul></section>"""
    body = ('<a class="back" href="today.html">‹ Vandaag</a>'
            f'<header class="lede"><p class="eyebrow2">{SEV("matig")}Rechterkuit · stijf · sinds donderdag 19 nov · <span class="w">Op schema</span></p>'
            '<h1>Dag 4. <span class="soft">Bij jou meestal weg na 5 tot 6 dagen.</span></h1>'
            '<p class="sub">Gisteren meldde je <b>iets beter</b>. Het basketbal van zaterdag hield hem op matig; hij wordt niet erger.</p></header>'
            f'<div class="cols"><div class="col">{left}</div><div class="col">{right}</div></div>')
    page("heal.html", "Rechterkuit", body)


def cijfers():
    def row(c, k, lab, val, unit, strip, left, src):
        return (f'<div class="row m-{c}"><p class="lab">{M(c, k)}{lab}</p><p class="val num">{val}<small>{unit}</small></p>'
                f'<div class="strip">{strip}</div><p class="nt"><span>{left}</span><span class="src">{src}</span></p></div>')
    slots = [("sleep", "sq", 30, 19.2), ("hrv", "ci", 25, 16.4), ("rhr", "di", 20, 12.4), ("bb", "tr", 15, 7.8), ("load", "ba", 10, 10)]
    sb = ['<svg viewBox="0 0 329 44" class="chart" role="img" aria-label="66 = slaap 19,2 + HRV 16,4 + rusthartslag 12,4 + Body Battery 7,8 + belasting 10">']
    x = 0
    for c, k, mx, pts in slots:
        wd = 321 * mx / 100
        sb.append(f'<rect x="{x:.1f}" y="2" width="{wd:.1f}" height="18" rx="2" style="fill:var(--band);stroke:var(--hair)"/>')
        sb.append(f'<rect x="{x:.1f}" y="2" width="{wd*pts/mx:.1f}" height="18" rx="2" style="fill:var(--{c})"/>')
        sb.append(shape(k, x + 6, 34, 4, f"var(--{c})", sw=0))
        sb.append(f'<text x="{x+14:.1f}" y="38" class="num" style="fill:var(--ink);font-size:11px;font-weight:650">{str(pts).replace(".", ",")}</text>')
        x += wd + 2
    sb.append("</svg>")
    left = f"""<section><div class="sechead"><h2>Gereedheid</h2><span>onze score, niet die van Garmin</span></div>
<div class="panel sum"><div class="big"><b class="num">66</b><span>van 100</span></div>
<div class="thr" aria-label="66 valt in 50 tot 74: Gewone dag"><div>onder 50 · Rustige dag</div><div class="on"><span class="dot" style="left:{(66-50)/25*100:.0f}%"></span>50–74 · Gewone dag</div><div>75+ · Goed om te gaan</div></div>
<p class="cap">66 geeft <b>Gewone dag</b>. Twee signalen buiten je normaal ({M("hrv","ci")} HRV, {M("rhr","di")} rusthartslag) maken het <b>Rustige dag</b>.</p>
<div style="margin-top:14px">{"".join(sb)}</div>
<p class="w">66 = slaap 19,2 + HRV 16,4 + rusthartslag 12,4 + Body Battery 7,8 + belasting 10 (65,8, afgerond)</p></div></section>
<section class="grp"><div class="sechead"><h2>{M("hrv","ci")} Herstel · Nog bezig</h2><span>tegen je normaal, 28 dagen</span></div><div class="panel">
{row("hrv","ci","HRV","46","ms",band_strip(46,52,71,36,82,"ci","HRV 46, normaal 52 tot 71"),"onder normaal · 52–71","Garmin")}
{row("rhr","di","Rusthartslag","55","bpm",band_strip(55,49,54,42,64,"di","Rusthartslag 55, normaal 49 tot 54"),"iets boven normaal · 49–54","Garmin")}
{row("bb","tr","Body Battery bij wakker","61","",band_strip(61,58,84,20,100,"tr","Body Battery 61, normaal 58 tot 84"),"binnen normaal · 58–84","Garmin")}
<div class="row"><p class="lab">{SEV("matig")}Rechterkuit, stijf, matig</p><p class="val num">dag 4</p><p class="nt"><span>Op schema · bij jou meestal 5–6 dagen (3 keer eerder)</span><span class="src">jouw log</span></p></div>
</div></section>
<section class="grp"><div class="sechead"><h2>{M("sleep","sq")} Slaap &amp; stress · Korte nacht</h2></div><div class="panel">
{row("sleep","sq","Slaap","6:12","u",band_strip(6.2,6.8,7.9,5,9.5,"sq","Slaap 6 uur 12, normaal 6:48 tot 7:54"),"nodig volgens Garmin 7:30 (83 %) · 7 nachten −3 u 40","Garmin")}
{row("sleep","sq","Slaapscore","64","",band_strip(64,70,86,40,100,"sq","Slaapscore 64, normaal 70 tot 86"),"onder normaal · 70–86","Garmin")}
<div class="row"><p class="lab">Stress tot nu toe</p><p class="val num">24<small>laag</small></p><p class="nt"><span>gemiddeld sinds 07:00 · normaal 26–38</span><span class="src">Garmin</span></p></div>
</div></section>"""
    right = f"""<section class="grp"><div class="sechead"><h2>{M("load","ba")} Presteren · Je bouwt op</h2><span>7 d · 4 w · 3 m · 1 j</span></div>
<div class="panel card"><p class="take">Je laatste 7 dagen liggen iets boven je gemiddelde week.</p>{load_chart()}
<dl class="kv"><dt>{M("load","ba")}Belasting 7 dagen</dt><dd class="num">540</dd><dt>Gemiddelde week, 4 weken</dt><dd class="num">492</dd><dt>Je normale week (8 weken)</dt><dd class="num">400–560</dd><dt>Intensiteitsminuten</dt><dd class="num">95 van 150</dd><dt>Trainingen zonder belasting-cijfer</dt><dd class="num">1</dd></dl>
<div class="wzj"><b>Wat zie je?</b>Staafjes zijn trainingen. De dikke lijn telt steeds de laatste 7 dagen op, de stippellijn is je gemiddelde week over 4 weken. Twee lijnen, geen ratio: een ratio voorspelt blessures niet.</div></div>
<div class="panel card" style="margin-top:16px"><p class="take">VO2 max 47: gelijk sinds augustus.</p>
<p class="sub2">Hoe goed je lijf zuurstof gebruikt. Bij basketbal en yoga beweegt hij langzaam; pas 1 punt in 12 weken telt.</p>
<div style="margin-top:10px">{vo2_chart()}</div><dl class="kv"><dt>Fitheidsleeftijd</dt><dd class="num">31 <span style="font-weight:400;color:var(--ink2)">(je bent 34)</span></dd></dl></div></section>
<section class="grp"><div class="sechead"><h2>Methode</h2></div><ol class="panel method">
<li><b>Jouw normaal</b> = je gemiddelde over 28 dagen ± de spreiding. Herstel vanaf 14 nachten, je normale week vanaf 28 dagen. Slaap vanaf de eerste nacht (Garmin's slaapbehoefte).</li>
<li><b>Herstel</b>: <i>Hersteld</i> = HRV, rusthartslag en Body Battery binnen of beter dan normaal; <i>Nog bezig</i> = één of twee erbuiten; <i>Achter</i> = alle drie, of één heel ver.</li>
<li><b>Presteren</b>: je 7 dagen tegen je normale week (middelste helft van je laatste 8 weken). Meer is niet beter: ‘veel meer dan normaal’ staat altijd naast je advies.</li>
<li><b>Lichaam</b> = wat jij logt. ‘Meestal’ is jouw eigen mediaan, pas vanaf 3 eerdere keren.</li>
<li>Vaste regels, geen AI. Verbanden, geen diagnose. Twijfel je over pijn, vraag een fysio of huisarts.</li></ol></section>"""
    body = ('<a class="back" href="today.html">‹ Vandaag</a><header class="lede"><h1>Alle cijfers <span class="soft">en de methode</span></h1>'
            '<p class="sub">Zondag 22 november, vannacht. Elk getal met je normaal en waar het vandaan komt.</p></header>'
            f'<div class="cols"><div class="col">{left}</div><div class="col">{right}</div></div>')
    page("cijfers.html", "Alle cijfers", body)


if __name__ == "__main__":
    today_morning(); today_evening(); today_wait(); today_new(); states(); verloop(); heal(); cijfers()
    print("ok")
