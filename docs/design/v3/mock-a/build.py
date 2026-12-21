#!/usr/bin/env python3
"""Concept A mock generator: `python3 build.py` writes the HTML pages next to this file.
SYNTHETIC data only (mock date zondag 22 november 2026, same story as v2: basketbal za 21 nov, HRV 46, readiness 66)."""
import re
from pathlib import Path

OUT = Path(__file__).parent
SURF = "var(--surface)"

# ---------------------------------------------------------------- synthetic data
HRV7 = [61, 58, 63, 57, 60, 58, 46]            # ms, band 52-71
SLEEP7 = [7.4, 7.1, 6.8, 7.6, 7.2, 7.0, 6.2]   # hours, need 7.5
WEEKS6 = [430, 470, 510, 455, 488, 540]        # weekly load, normal 400-560
WEEK = [("ma", "yoga", 42), ("di", None, 0), ("wo", "basketbal", 196), ("do", "yoga", 38),
        ("vr", None, 0), ("za", "basketbal", 264), ("zo", "today", 0)]
VO2 = [46, 46, 46, 47, 46, 47, 47, 47, 47, 47, 47, 47]


def daily_loads(n=84):
    """Deterministic basketball + yoga rhythm: ma yoga, wo basket, do yoga, za basket (+ an extra di session some weeks)."""
    out = []
    for d in range(n):
        wd, wk = d % 7, d // 7
        v = 0
        if wd == 0: v = 38 + (wk * 7) % 9
        if wd == 2: v = 160 + (wk * 23) % 45
        if wd == 3: v = 34 + (wk * 5) % 10
        if wd == 5: v = 190 + (wk * 31) % 60
        if wd == 1 and wk % 3 == 1: v = 55
        out.append(v)
    out[-1] = 0; out[-2] = 264; out[-4] = 38; out[-5] = 196; out[-7] = 42; out[-6] = 0
    return out


# ---------------------------------------------------------------- svg helpers
def shape(kind, x, y, r, fill, stroke=SURF, sw=2.0, extra=""):
    st = f'style="fill:{fill};stroke:{stroke};stroke-width:{sw}" {extra}'
    if kind == "ci": return f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r}" {st}/>'
    if kind == "sq": return f'<rect x="{x-r:.1f}" y="{y-r:.1f}" width="{2*r}" height="{2*r}" rx="1.5" {st}/>'
    if kind == "di": return f'<polygon points="{x:.1f},{y-r*1.25:.1f} {x+r*1.25:.1f},{y:.1f} {x:.1f},{y+r*1.25:.1f} {x-r*1.25:.1f},{y:.1f}" {st}/>'
    if kind == "tr": return f'<polygon points="{x:.1f},{y-r*1.2:.1f} {x+r*1.2:.1f},{y+r:.1f} {x-r*1.2:.1f},{y+r:.1f}" {st}/>'
    return ""


def band_line(vals, lo, hi, vmin, vmax, w, h, kind, label, pending=False, band=True):
    """v2 mini band chart: band = your normal, line + small marks, today = the big shape (or a dashed hollow pending mark)."""
    n = len(vals); pad = 6
    X = lambda i: pad + i * (w - 2 * pad - 4) / (n - 1 + (1 if pending else 0))
    Y = lambda v: h - 4 - (v - vmin) / (vmax - vmin) * (h - 8)
    s = [f'<svg viewBox="0 0 {w} {h}" width="{w}" height="{h}" role="img" aria-label="{label}">']
    if band:
        s.append(f'<rect x="0" y="{Y(hi):.1f}" width="{w}" height="{Y(lo)-Y(hi):.1f}" rx="2" style="fill:var(--band)"/>')
        for v in (lo, hi):
            s.append(f'<line x1="0" x2="{w}" y1="{Y(v):.1f}" y2="{Y(v):.1f}" style="stroke:var(--edge);stroke-width:1;stroke-dasharray:3 3"/>')
    pts = " ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(vals))
    s.append(f'<polyline points="{pts}" style="fill:none;stroke:var(--m);stroke-width:1.75;stroke-linejoin:round"/>')
    for i, v in enumerate(vals[:-1] if not pending else vals):
        s.append(f'<circle cx="{X(i):.1f}" cy="{Y(v):.1f}" r="1.8" style="fill:var(--m);opacity:.6"/>')
    if pending:
        s.append(f'<circle cx="{X(n):.1f}" cy="{h/2:.1f}" r="4.5" style="fill:none;stroke:var(--ink3);stroke-width:1.5;stroke-dasharray:2 2"/>')
    else:
        s.append(shape(kind, X(n - 1), Y(vals[-1]), 4.5, "var(--m)"))
    s.append("</svg>")
    return "".join(s)


def week_bars(vals, lo, hi, vmax, w, h, label, band=True):
    """Presteren: weekly load bars (zero-based), band = your normal week, this week full colour."""
    n = len(vals); gap = w / n; bw = min(14, gap * .55)
    Y = lambda v: h - 2 - v / vmax * (h - 6)
    s = [f'<svg viewBox="0 0 {w} {h}" width="{w}" height="{h}" role="img" aria-label="{label}">']
    if band:
        s.append(f'<rect x="0" y="{Y(hi):.1f}" width="{w}" height="{Y(lo)-Y(hi):.1f}" rx="2" style="fill:var(--band)"/>')
        for v in (lo, hi):
            s.append(f'<line x1="0" x2="{w}" y1="{Y(v):.1f}" y2="{Y(v):.1f}" style="stroke:var(--edge);stroke-width:1;stroke-dasharray:3 3"/>')
    for i, v in enumerate(vals):
        x = gap * i + (gap - bw) / 2
        op = "1" if i == n - 1 else ".5"
        s.append(f'<rect x="{x:.1f}" y="{Y(v):.1f}" width="{bw:.1f}" height="{h-2-Y(v):.1f}" rx="1" style="fill:var(--load);opacity:{op}"/>')
    s.append(f'<line x1="0" x2="{w}" y1="{h-1.5}" y2="{h-1.5}" style="stroke:var(--ink3);stroke-width:1"/>')
    s.append("</svg>")
    return "".join(s)


def sleep_bars(vals, need, w, h, label, pending=False):
    """Slaap: nightly hours as zero-based bars, the need as a dashed ink rule."""
    n = len(vals) + (1 if pending else 0); gap = w / n; bw = min(12, gap * .55); vmax = 9
    Y = lambda v: h - 2 - v / vmax * (h - 6)
    s = [f'<svg viewBox="0 0 {w} {h}" width="{w}" height="{h}" role="img" aria-label="{label}">']
    for i, v in enumerate(vals):
        x = gap * i + (gap - bw) / 2
        op = "1" if (i == len(vals) - 1 and not pending) else ".5"
        s.append(f'<rect x="{x:.1f}" y="{Y(v):.1f}" width="{bw:.1f}" height="{h-2-Y(v):.1f}" rx="1.5" style="fill:var(--sleep);opacity:{op}"/>')
    if pending:
        x = gap * (n - 1) + (gap - bw) / 2
        s.append(f'<rect x="{x:.1f}" y="{Y(need):.1f}" width="{bw:.1f}" height="{h-2-Y(need):.1f}" rx="1.5" style="fill:none;stroke:var(--ink3);stroke-width:1.25;stroke-dasharray:2 2"/>')
    s.append(f'<line x1="0" x2="{w}" y1="{Y(need):.1f}" y2="{Y(need):.1f}" style="stroke:var(--ink);stroke-width:1.25;stroke-dasharray:4 3"/>')
    s.append(f'<line x1="0" x2="{w}" y1="{h-1.5}" y2="{h-1.5}" style="stroke:var(--ink3);stroke-width:1"/>')
    s.append("</svg>")
    return "".join(s)


def stair(level, label):
    """The one glyph for the day call: 4 ascending steps, filled up to today's step (signal-bar reading, not tabs)."""
    s = [f'<svg class="stair" viewBox="0 0 30 18" width="30" height="18" role="img" aria-label="{label}">']
    for i in range(4):
        hgt = 6 + i * 4; x = i * 8
        if i < level:
            s.append(f'<rect x="{x}" y="{18-hgt}" width="6" height="{hgt}" rx="1" style="fill:var(--ink)"/>')
        else:
            s.append(f'<rect x="{x+.5}" y="{18-hgt+.5}" width="5" height="{hgt-1}" rx="1" style="fill:var(--band);stroke:var(--edge);stroke-width:1"/>')
    s.append("</svg>")
    return "".join(s)


def effect_strip(label):
    """v2 EffectStrip, compact: one dot per session, band = no clear difference, ink mean rule + pill."""
    w, h = 320, 66; cx = w / 2; sc = 10.5
    X = lambda v: cx + v * sc
    dots = [7.1, 4.2, 9.0, 5.5, -1.2, 6.4, 3.1, 8.2, 5.9]
    mean = sum(dots) / len(dots)
    s = [f'<svg viewBox="0 0 {w} {h}" role="img" aria-label="{label}" class="m-hrv">']
    s.append(f'<text x="{X(mean):.1f}" y="10" text-anchor="middle" class="num" style="fill:var(--ink);font-size:11px;font-weight:700">gem. +' + f"{mean:.1f}".replace(".", ",") + ' ms</text>')
    s.append('<g transform="translate(0 12)">')
    s.append(f'<rect x="{X(-2.5):.1f}" y="6" width="{5*sc:.1f}" height="26" rx="2" style="fill:var(--band)"/>')
    s.append(f'<line x1="{cx}" x2="{cx}" y1="4" y2="34" style="stroke:var(--edge);stroke-dasharray:3 3"/>')
    ys = [14, 24, 19, 12, 19, 26, 19, 13, 21]
    for v, y in zip(dots, ys):
        s.append(shape("ci", X(v), y, 3.6, "var(--m)", sw=1.2))
    s.append(f'<line x1="{X(mean):.1f}" x2="{X(mean):.1f}" y1="4" y2="34" style="stroke:var(--ink);stroke-width:3"/>')
    s.append("</g>")
    s.append(f'<text x="4" y="62" style="fill:var(--ink2);font-size:11px;font-weight:600">← lager</text>')
    s.append(f'<text x="{cx}" y="62" text-anchor="middle" style="fill:var(--ink2);font-size:11px;font-weight:600">geen verschil</text>')
    s.append(f'<text x="{w-4}" y="62" text-anchor="end" style="fill:var(--ink2);font-size:11px;font-weight:600">hoger →</text>')
    s.append("</svg>")
    return "".join(s)


def band_strip(v, lo, hi, vmin, vmax, kind, label, w=320, h=22):
    X = lambda x: (x - vmin) / (vmax - vmin) * w
    s = [f'<svg viewBox="0 0 {w} {h}" class="chart" role="img" aria-label="{label}">']
    s.append(f'<rect x="0" y="9" width="{w}" height="4" rx="2" style="fill:var(--surface2)"/>')
    s.append(f'<rect x="{X(lo):.1f}" y="4" width="{X(hi)-X(lo):.1f}" height="14" rx="2" style="fill:var(--band)"/>')
    for e in (lo, hi):
        s.append(f'<line x1="{X(e):.1f}" x2="{X(e):.1f}" y1="3" y2="19" style="stroke:var(--edge);stroke-width:1"/>')
    s.append(shape(kind, X(v), 11, 5.5, "var(--m)"))
    s.append("</svg>")
    return "".join(s)


def load_chart():
    """Belasting in ONE unit (per week): weekly bars, rolling 7-day sum (ink) and 28-day sum / 4 (dashed). No ratio."""
    d = daily_loads(84)
    acute = [sum(d[max(0, i-6):i+1]) for i in range(84)]
    chron = [sum(d[max(0, i-27):i+1]) / 4 for i in range(84)]
    d, acute, chron = d[28:], acute[28:], chron[28:]
    weeks = [sum(d[k*7:(k+1)*7]) for k in range(8)]
    w, h, top, bot, right = 340, 170, 16, 22, 70
    n = len(d); gap = (w - right) / n; vmax = 720
    Y = lambda v: h - bot - v / vmax * (h - bot - top)
    X = lambda i: gap * i + gap / 2
    s = [f'<svg viewBox="0 0 {w} {h}" class="chart" role="img" aria-label="Belasting per week, 8 weken. Laatste 7 dagen {acute[-1]:.0f}, gemiddelde week over 4 weken {chron[-1]:.0f}.">']
    for t in (0, 300, 600):
        s.append(f'<line x1="0" x2="{w-right}" y1="{Y(t):.1f}" y2="{Y(t):.1f}" style="stroke:var(--hair);stroke-width:1"/>')
        if t: s.append(f'<text x="0" y="{Y(t)-4:.1f}" class="num" style="fill:var(--ink3);font-size:11px">{t}</text>')
    for k, v in enumerate(weeks):
        x0 = gap * k * 7 + gap * 1
        s.append(f'<rect x="{x0:.1f}" y="{Y(v):.1f}" width="{gap*5:.1f}" height="{Y(0)-Y(v):.1f}" rx="1.5" style="fill:var(--load);opacity:{.6 if k==7 else .25}"/>')
    pc = " ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(chron))
    pa = " ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(acute))
    s.append(f'<polyline points="{pc}" style="fill:none;stroke:var(--ink2);stroke-width:1.75;stroke-dasharray:5 3"/>')
    s.append(f'<polyline points="{pa}" style="fill:none;stroke:var(--ink);stroke-width:2.25;stroke-linejoin:round"/>')
    s.append(f'<circle cx="{X(n-1):.1f}" cy="{Y(acute[-1]):.1f}" r="4" style="fill:var(--ink);stroke:var(--surface);stroke-width:2"/>')
    s.append(f'<text x="{w-right+8}" y="{Y(acute[-1])-2:.1f}" style="fill:var(--ink);font-size:11px;font-weight:700">7 dagen</text>')
    s.append(f'<text x="{w-right+8}" y="{Y(acute[-1])+11:.1f}" class="num" style="fill:var(--ink);font-size:13px;font-weight:700">{acute[-1]:.0f}</text>')
    s.append(f'<text x="{w-right+8}" y="{Y(chron[-1])+18:.1f}" style="fill:var(--ink2);font-size:11px;font-weight:600">4 weken</text>')
    s.append(f'<text x="{w-right+8}" y="{Y(chron[-1])+31:.1f}" class="num" style="fill:var(--ink2);font-size:13px;font-weight:650">{chron[-1]:.0f}/wk</text>')
    for i, lab in ((0, "28 sep"), (28, "26 okt"), (n-1, "22 nov")):
        s.append(f'<text x="{X(i):.1f}" y="{h-6}" text-anchor="{"start" if i==0 else "middle" if i<n-1 else "end"}" style="fill:var(--ink3);font-size:11px">{lab}</text>')
    s.append("</svg>")
    return s, acute[-1], chron[-1]


def vo2_chart():
    w, h, right = 340, 96, 40; n = len(VO2); vmin, vmax = 43, 51
    X = lambda i: 6 + i * (w - right - 12) / (n - 1)
    Y = lambda v: h - 20 - (v - vmin) / (vmax - vmin) * (h - 30)
    s = [f'<svg viewBox="0 0 {w} {h}" class="chart" role="img" aria-label="VO2 max per week, 12 weken: van 46 naar 47, sinds augustus gelijk.">']
    for t in (44, 47, 50):
        s.append(f'<line x1="0" x2="{w-right}" y1="{Y(t):.1f}" y2="{Y(t):.1f}" style="stroke:var(--hair)"/>')
        s.append(f'<text x="{w-right+6}" y="{Y(t)+4:.1f}" class="num" style="fill:var(--ink3);font-size:11px">{t}</text>')
    s.append('<polyline points="' + " ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(VO2)) + '" style="fill:none;stroke:var(--ink);stroke-width:2"/>')
    for i, v in enumerate(VO2[:-1]):
        s.append(f'<circle cx="{X(i):.1f}" cy="{Y(v):.1f}" r="2.2" style="fill:var(--ink);opacity:.55"/>')
    s.append(f'<circle cx="{X(n-1):.1f}" cy="{Y(VO2[-1]):.1f}" r="5" style="fill:var(--ink);stroke:var(--surface);stroke-width:2"/>')
    for i, lab in ((0, "31 aug"), (n-1, "deze week")):
        s.append(f'<text x="{X(i):.1f}" y="{h-4}" text-anchor="{"start" if i==0 else "end"}" style="fill:var(--ink3);font-size:11px">{lab}</text>')
    s.append("</svg>")
    return "".join(s)


def week_strip():
    w, h = 340, 112; col = w / 7; base = 70; vmax = 280
    s = ['<svg viewBox="0 0 340 112" class="chart" role="img" aria-label="Deze week: maandag yoga, dinsdag rust, woensdag basketbal, donderdag yoga, vrijdag rust, zaterdag basketbal, zondag vandaag.">']
    s.append(f'<line x1="0" x2="{w}" y1="{base+.5}" y2="{base+.5}" style="stroke:var(--ink3)"/>')
    for i, (day, sport, load) in enumerate(WEEK):
        cx = col * i + col / 2
        if sport == "today":
            s.append(f'<rect x="{cx-15}" y="6" width="30" height="{base-6}" rx="4" style="fill:none;stroke:var(--ink);stroke-width:1.25;stroke-dasharray:3 3"/>')
            sub = "vandaag"
        elif sport:
            bh = load / vmax * (base - 22)
            s.append(f'<rect x="{cx-7}" y="{base-bh:.1f}" width="14" height="{bh:.1f}" rx="1.5" style="fill:var(--load)"/>')
            s.append(f'<text x="{cx}" y="{base-bh-5:.1f}" text-anchor="middle" class="num" style="fill:var(--ink);font-size:11px;font-weight:650">{load}</text>')
            sub = sport
        else:
            s.append(f'<circle cx="{cx}" cy="{base-9}" r="6" style="fill:none;stroke:var(--ink);stroke-width:1.75"/>')
            sub = "rust"
        s.append(f'<text x="{cx}" y="{base+18}" text-anchor="middle" style="fill:var(--ink);font-size:13px;font-weight:650">{day}</text>')
        s.append(f'<text x="{cx}" y="{base+34}" text-anchor="middle" style="fill:var(--ink2);font-size:11px;font-stretch:84%">{sub}</text>')
    s.append("</svg>")
    return "".join(s)


# ---------------------------------------------------------------- chrome
ICON = {
    "vandaag": '<path d="M3 18h18M7 18a5 5 0 0 1 10 0M12 6V4M5.3 11.3 3.9 9.9M18.7 11.3l1.4-1.4"/>',
    "verloop": '<path d="M4 19V5M4 19h16"/><path d="M7 15l4-4 3 2 5-6"/>',
    "trainingen": '<path d="M3 12h4l2.2-5 4.6 10 2.2-5H21"/>',
    "watwerkt": '<circle cx="6.5" cy="7.5" r="2.75"/><circle cx="17.5" cy="16.5" r="2.75"/><path d="M8.6 9.4l6.8 5.2M14 5h5v5"/>',
    "dagboek": '<path d="M6 3.5h11a1.5 1.5 0 0 1 1.5 1.5v15.5H7.5A1.5 1.5 0 0 1 6 19z"/><path d="M6 17h12.5M10 7.5h5M10 11h3"/>',
    "set": '<path d="M4 7h9M17 7h3M4 17h3M11 17h9"/><circle cx="15" cy="7" r="2"/><circle cx="9" cy="17" r="2"/>',
}
TABS = [("vandaag", "Vandaag", "today.html"), ("verloop", "Verloop", "#"), ("trainingen", "Trainingen", "#"),
        ("watwerkt", "Wat werkt", "#"), ("dagboek", "Dagboek", "#")]


def ic(k):
    return f'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">{ICON[k]}</svg>'


def page(fname, title, body, current="vandaag", clock="9:41", sync="Gesynchroniseerd om 07:12"):
    side = "".join(f'<a href="{h}"{" aria-current=page" if k == current else ""}>{ic(k)}<span>{lab}</span></a>' for k, lab, h in TABS)
    tabs = "".join(f'<li><a href="{h}"{" aria-current=page" if k == current else ""}>{ic(k)}<span>{lab}</span></a></li>' for k, lab, h in TABS)
    html = f"""<!doctype html>
<html lang="nl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>{title} · concept A</title>
<link rel="preconnect" href="https://fonts.googleapis.com"><link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link href="https://fonts.googleapis.com/css2?family=Archivo:wdth,wght@62..125,100..900&display=swap" rel="stylesheet">
<link rel="stylesheet" href="a.css"></head>
<body><div class="shell">
<nav class="side" aria-label="Hoofdmenu"><div class="brand"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 15h4l2-6 3 10 2.5-7 1.5 3H21"/></svg><span>GarminCoach</span></div>
{side}<div class="sp"></div><a href="#">{ic("set")}<span>Instellingen</span></a><div class="sync">{sync}</div></nav>
<div><div class="status" aria-hidden="true"><span class="num">{clock}</span><span class="r"><span class="wifi"></span><span class="bat"></span></span></div>
<main class="app">
{body}
</main></div></div>
<nav class="tabbar" aria-label="Hoofdmenu"><ul>{tabs}</ul></nav>
</body></html>
"""
    (OUT / fname).write_text(html)


def top(date, extra=""):
    return f'<header class="top"><p class="date">{date}{extra}</p><a class="iconbtn set" href="#" aria-label="Instellingen">{ic("set")}</a></header>'


def answer(dom_mark, dom, word, line, trend_s, trend_w, cap, href="#", wait=False, heal=""):
    mc = re.search(r"m-(\w+)", dom_mark).group(0)
    return f"""<a class="answer" href="{href}" aria-label="{dom}: {word}. Open {dom.lower()}">
<p class="dom">{dom_mark}{dom}</p>
<p class="word{" wait" if wait else ""}">{word}</p>
<div class="trend {mc}"><span class="t-s">{trend_s}</span><span class="t-w">{trend_w}</span><small>{cap}</small></div>
<p class="line">{line}</p>{heal}
<span class="chev" aria-hidden="true">›</span></a>"""


M = lambda c, k: f'<span class="mk {k} m-{c}" aria-hidden="true"></span>'

# ---------------------------------------------------------------- Today pieces
CHECKIN = """<section class="block" aria-labelledby="ask-h">
<div class="sechead"><h2 id="ask-h">Twee vragen voor je</h2><span>telt mee</span></div>
<div class="panel"><div class="ask">
<p class="q">Hoeveel energie heb je?</p>
<div class="seg energy" role="group" aria-label="Energie"><button>Leeg</button><button>Moe</button><button aria-pressed="true">Oké</button><button>Fris</button><button>Vol</button></div>
<p class="q"><span class="sev half" aria-hidden="true"></span>Rechterkuit, stijf <span>· dag 4</span></p>
<div class="seg" role="group" aria-label="Rechterkuit"><button>Beter</button><button aria-pressed="true">Zelfde</button><button>Slechter</button><button>Weg</button></div>
<div class="foot"><p>Je antwoord kan je advies een stap bijstellen.</p><button class="btn">Opslaan</button></div>
</div>
<a class="extra" href="#"><span>Nog 1 vraag over gisteren, 15:10 erg ontspannen</span><b aria-hidden="true">›</b></a></div>
</section>"""

WW = f"""<section class="block" aria-labelledby="ww-h">
<div class="sechead"><h2 id="ww-h">Bij jou gezien</h2><a href="#">Wat werkt ›</a></div>
<div class="panel ww"><p class="kind">Training · yoga na 19:00</p>
<p class="h">Na yoga in de avond is je {M("hrv","ci")} HRV de ochtend erna meestal hoger.</p>
{effect_strip("Effect van avondyoga op HRV de ochtend erna: 9 keer, 8 van 9 hoger, gemiddeld plus 5,4 milliseconden.")}
<p class="meta">duidelijk · goed teken · 9 keer, 8 van 9 hoger · een verband, geen bewijs</p></div>
</section>"""

DOOR = """<a class="panel linkrow block" href="cijfers.html"><span><b>Alle cijfers en de methode</b><span>Gereedheid 66, HRV, rusthartslag, Body Battery, belasting, VO2 max, slaap, stress</span></span><i aria-hidden="true">›</i></a>"""


def answers_block(rows, note=""):
    return f"""<section aria-labelledby="ans-h"><div class="sechead"><h2 id="ans-h">Hoe het met je gaat</h2><span>{note}</span></div>
<div class="panel answers">{rows}</div></section>"""


def today_full():
    v = f"""<section class="verdict" aria-labelledby="v-h">
<div class="eyebrow"><span class="day">{stair(2, "Advies: Rustige dag, stap 2 van 4")}Rustige dag</span>
<a class="score" href="cijfers.html">Gereedheid <b class="num">66</b> ›</a></div>
<h1 id="v-h">Nog aan het herstellen. <span class="act">Beweeg vandaag licht.</span></h1>
<p class="because">Vooral door {M("hrv","ci")} <b>HRV onder je normaal</b> en het {M("load","ba")} <b>zware basketbal</b> van zaterdag.</p>
<dl class="fits"><dt>Past</dt><dd>Yoga, een wandeling, rustig fietsen</dd><dt>Liever niet</dt><dd>Springen, zolang je rechterkuit stijf is</dd></dl>
</section>"""
    rows = (
        answer(M("load", "ba"), "Presteren", "Je bouwt op",
               "<b>4 trainingen</b> deze week, iets meer dan je normale week. Je conditie blijft gelijk.",
               week_bars(WEEKS6, 400, 560, 640, 104, 44, "Belasting per week, 6 weken, deze week 540, normaal 400 tot 560"),
               week_bars(WEEKS6, 400, 560, 640, 240, 64, "Belasting per week, 6 weken, deze week 540, normaal 400 tot 560"),
               "6 weken", href="presteren.html")
        + answer(M("hrv", "ci"), "Herstel", "Nog bezig",
                 "<b>HRV 46 ms</b>, onder je normaal (52–71). Je rusthartslag ligt iets hoger.",
                 band_line(HRV7, 52, 71, 40, 76, 104, 44, "ci", "HRV, 7 nachten, vannacht 46, normaal 52 tot 71"),
                 band_line(HRV7, 52, 71, 40, 76, 240, 64, "ci", "HRV, 7 nachten, vannacht 46, normaal 52 tot 71"),
                 "7 nachten",
                 heal='<p class="heal"><span class="sev half" aria-hidden="true"></span><span><b style="color:var(--ink);font-weight:650">Rechterkuit</b> dag 4, gisteren iets beter. Bij jou meestal na 5–6 dagen weg.</span></p>')
        + answer(M("sleep", "sq"), "Slaap &amp; stress", "Korte nacht",
                 "<b>6 u 12</b>, 1 u 18 minder dan je nodig had. Stress tot nu toe laag.",
                 sleep_bars(SLEEP7, 7.5, 104, 44, "Slaap, 7 nachten, vannacht 6 uur 12, nodig 7 uur 30"),
                 sleep_bars(SLEEP7, 7.5, 240, 64, "Slaap, 7 nachten, vannacht 6 uur 12, nodig 7 uur 30"),
                 "7 nachten · - - nodig")
    )
    body = top("Zondag 22 november", " <span>· bijgewerkt 07:12</span>") + v + answers_block(rows) + \
        f'<div class="lower"><div class="col">{CHECKIN}</div><div class="col">{WW}{DOOR}</div></div>'
    page("today.html", "Vandaag", body)


def today_wait():
    v = f"""<section class="verdict" aria-labelledby="v-h">
<div class="eyebrow"><span class="day wait">{stair(0, "Advies volgt zodra je nacht binnen is")}Advies volgt</span>
<a class="score" href="cijfers.html">Gereedheid <b>nog niet</b></a></div>
<h1 id="v-h">Je nacht is nog niet binnen. <span class="act">Begin rustig: zaterdag was zwaar.</span></h1>
<p class="because">Je horloge synct meestal rond <b>07:10</b>. Open Garmin Connect op je telefoon, dan komt hij nu.</p>
<dl class="fits"><dt>Al bekend</dt><dd>{M("load","ba")} Zwaar basketbal zaterdag, <span class="sev half" aria-hidden="true"></span> rechterkuit dag 4</dd></dl>
</section>"""
    rows = (
        answer(M("load", "ba"), "Presteren", "Je bouwt op",
               "<b>4 trainingen</b> deze week, iets meer dan je normale week. Je conditie blijft gelijk.",
               week_bars(WEEKS6, 400, 560, 640, 104, 44, "Belasting per week"),
               week_bars(WEEKS6, 400, 560, 640, 240, 64, "Belasting per week"), "6 weken")
        + answer(M("hrv", "ci"), "Herstel", "Komt met je nacht",
                 "HRV en rusthartslag van vannacht staan nog op je horloge.",
                 band_line(HRV7[:-1], 52, 71, 40, 76, 104, 44, "ci", "HRV, 6 nachten, vannacht nog niet binnen", pending=True),
                 band_line(HRV7[:-1], 52, 71, 40, 76, 240, 64, "ci", "HRV, 6 nachten, vannacht nog niet binnen", pending=True),
                 "vannacht volgt", wait=True,
                 heal='<p class="heal"><span class="sev half" aria-hidden="true"></span><span><b style="color:var(--ink);font-weight:650">Rechterkuit</b> dag 4, gisteren iets beter. Bij jou meestal na 5–6 dagen weg.</span></p>')
        + answer(M("sleep", "sq"), "Slaap &amp; stress", "Komt met je nacht",
                 "Gisteren: stress laag, Body Battery zakte naar 18 om 22:40.",
                 sleep_bars(SLEEP7[:-1], 7.5, 104, 44, "Slaap, 6 nachten, vannacht nog niet binnen", pending=True),
                 sleep_bars(SLEEP7[:-1], 7.5, 240, 64, "Slaap, 6 nachten, vannacht nog niet binnen", pending=True),
                 "vannacht volgt", wait=True)
    )
    ask = CHECKIN.replace("telt mee in je advies", "geeft een voorlopig advies")
    body = top("Zondag 22 november", " <span>· sync gisteren 23:05</span>") + v + answers_block(rows) + \
        f'<div class="lower"><div class="col">{ask}</div><div class="col">{DOOR.replace("Gereedheid 66, ", "Gereedheid volgt, ")}</div></div>'
    page("today-wait.html", "Vandaag, nacht nog niet binnen", body, clock="6:48", sync="Laatste sync gisteren 23:05")


def today_new():
    v = f"""<section class="verdict" aria-labelledby="v-h">
<div class="eyebrow"><span class="day wait">{stair(0, "Nog geen advies: we leren je normaal")}We leren je kennen</span>
<span class="score">nacht <b class="num">5</b> van 28</span></div>
<h1 id="v-h">Je normaal is nog niet bekend. <span class="act">Doe vandaag wat goed voelt.</span></h1>
<p class="because">Over <b>9 nachten</b> kennen we je HRV, over <b>23 nachten</b> alles. Tot dan zie je je cijfers, nog zonder oordeel.</p>
<div class="learn"><span class="bar"><i style="width:18%"></i></span><span class="num">5 van 28 nachten</span></div>
</section>"""
    rows = (
        answer(M("load", "ba"), "Presteren", "2 trainingen",
               "Basketbal en yoga gezien. Na 4 weken zie je hier of je opbouwt.",
               week_bars([0, 0, 0, 0, 120, 236], 0, 0, 640, 104, 44, "Belasting per week, 2 weken", band=False),
               week_bars([0, 0, 0, 0, 120, 236], 0, 0, 640, 240, 64, "Belasting per week, 2 weken", band=False),
               "nog geen normaal")
        + answer(M("hrv", "ci"), "Herstel", "HRV 49 ms",
                 "Hoe soepel je hartslag varieert in je slaap. <b>Nog 9 nachten</b> tot we weten wat normaal is voor jou.",
                 band_line([55, 51, 53, 47, 49], 0, 0, 40, 70, 104, 44, "ci", "HRV, 5 nachten, zonder normaal", band=False),
                 band_line([55, 51, 53, 47, 49], 0, 0, 40, 70, 240, 64, "ci", "HRV, 5 nachten, zonder normaal", band=False),
                 "5 nachten")
        + answer(M("sleep", "sq"), "Slaap &amp; stress", "Bijna genoeg",
                 "<b>7 u 05</b>, Garmin zegt dat je 7 u 30 nodig hebt. Stress tot nu toe laag.",
                 sleep_bars([7.6, 6.9, 7.3, 6.6, 7.1], 7.5, 104, 44, "Slaap, 5 nachten"),
                 sleep_bars([7.6, 6.9, 7.3, 6.6, 7.1], 7.5, 240, 64, "Slaap, 5 nachten"),
                 "5 nachten · - - nodig")
    )
    ask = CHECKIN.replace('<p class="q"><span class="sev half" aria-hidden="true"></span>Rechterkuit, stijf <span>· dag 4</span></p>\n<div class="seg" role="group" aria-label="Rechterkuit"><button>Beter</button><button aria-pressed="true">Zelfde</button><button>Slechter</button><button>Weg</button></div>\n', '<p class="q">Ergens pijn of stijf? <span>Tik op Lichaam in Dagboek</span></p>\n').replace("Twee vragen voor je", "Eén vraag voor je").replace('<a class="extra" href="#"><span>Nog 1 vraag over gisteren, 15:10 erg ontspannen</span><b aria-hidden="true">›</b></a>', "")
    body = top("Zondag 22 november", " <span>· bijgewerkt 07:12</span>") + v + answers_block(rows, "Je cijfers, nog zonder normaal") + \
        f'<div class="lower"><div class="col">{ask}</div><div class="col">{DOOR.replace("Gereedheid 66, ", "")}</div></div>'
    page("today-new.html", "Vandaag, nieuwe gebruiker", body)


def presteren():
    s, a7, c28 = load_chart()
    body = f"""<a class="back" href="today.html">‹ Vandaag</a>
<header class="pagehead"><h1>Presteren</h1><p class="lede"><b>Je bouwt op.</b> Deze week trainde je iets meer dan normaal, en je conditie blijft gelijk.</p></header>
<section><div class="sechead"><h2>Deze week · ma 16 – zo 22 nov</h2></div>
<div class="panel card"><p class="take">2 × basketbal, 2 × yoga en 2 rustdagen.</p>
{week_strip()}
<dl class="kv"><dt>{M("load","ba")} Belasting deze week</dt><dd class="num">540</dd><dt>Je normale week</dt><dd class="num">400–560</dd><dt>Intensiteitsminuten</dt><dd class="num">95 van 150</dd></dl>
<div class="progress" role="img" aria-label="95 van 150 intensiteitsminuten"><i style="width:63%"></i></div>
<p class="sub2">Rustdagen tellen mee: daar word je sterker van. Geen reeks om vol te houden.</p></div></section>
<section class="block"><div class="sechead"><h2>Belasting · 8 weken</h2><span>7 · 4 w · 3 m · 1 j</span></div>
<div class="panel card"><p class="take">Je laatste 7 dagen liggen iets boven je gemiddelde week.</p>
{"".join(s)}
<div class="wzj"><b>Wat zie je?</b>Elke staaf is een week, opgeteld uit de belasting per training (Garmin). De dikke lijn is steeds de laatste 7 dagen, de stippellijn je gemiddelde week over 4 weken. Ligt de dikke lijn iets hoger, dan bouw je op; ver erboven is veel meer dan je gewend bent.</div></div></section>
<section class="block"><div class="sechead"><h2>Conditie · 12 weken</h2></div>
<div class="panel card"><p class="take">VO2 max 47: gelijk sinds augustus.</p>
<p class="sub2">Hoe goed je lijf zuurstof gebruikt. Stijgt die, dan wordt je conditie beter. Bij basketbal en yoga beweegt hij langzaam.</p>
<div style="margin-top:12px">{vo2_chart()}</div>
<dl class="kv"><dt>Fitheidsleeftijd</dt><dd class="num">31 <span style="font-weight:400;color:var(--ink2)">(je bent 34)</span></dd></dl></div></section>
<section class="block"><div class="sechead"><h2>Soort training · 4 weken</h2></div>
<div class="panel card"><p class="take">Vooral basis, met elke week één harde sessie.</p>
<ul class="mix"><li><span>Basis</span><span class="b"><i style="width:62%"></i></span><span class="n num">8</span></li>
<li><span>Tempo</span><span class="b"><i style="width:23%"></i></span><span class="n num">3</span></li>
<li><span>Anaeroob</span><span class="b"><i style="width:31%"></i></span><span class="n num">4</span></li>
<li><span>Herstel</span><span class="b"><i style="width:15%"></i></span><span class="n num">2</span></li></ul>
<p class="sub2">Trainingseffect zoals je horloge het noemt, per sessie.</p></div></section>
{DOOR}"""
    page("presteren.html", "Presteren", body, current="vandaag")


def cijfers():
    def row(c, k, lab, val, unit, strip, left, src):
        return f'<div class="row m-{c}"><p class="lab">{M(c,k)}{lab}</p><p class="val num">{val}<small>{unit}</small></p><div class="strip">{strip}</div><p class="note"><span>{left}</span><span class="src">{src}</span></p></div>'
    slots = [("sleep", "sq", 30, 19.2), ("hrv", "ci", 25, 16.4), ("rhr", "di", 20, 12.4), ("bb", "tr", 15, 7.8), ("load", "ba", 10, 10)]
    sb = ['<svg viewBox="0 0 329 44" class="chart" role="img" aria-label="66 = slaap 19,2 + HRV 16,4 + rusthartslag 12,4 + Body Battery 7,8 + belasting 10">']
    x = 0; tot = 100; usable = 329 - 8
    for c, k, mx, pts in slots:
        wd = usable * mx / tot
        sb.append(f'<rect x="{x:.1f}" y="2" width="{wd:.1f}" height="18" rx="2" style="fill:var(--band);stroke:var(--hair)"/>')
        sb.append(f'<rect x="{x:.1f}" y="2" width="{wd*pts/mx:.1f}" height="18" rx="2" style="fill:var(--{c})"/>')
        sb.append(shape(k, x + 6, 34, 4, f"var(--{c})", sw=0))
        sb.append(f'<text x="{x+14:.1f}" y="38" class="num" style="fill:var(--ink);font-size:11px;font-weight:650">{str(pts).replace(".", ",")}</text>')
        x += wd + 2
    sb.append("</svg>")
    body = f"""<a class="back" href="today.html">‹ Vandaag</a>
<header class="pagehead"><h1>Alle cijfers</h1><p class="sub2">en de methode · zondag 22 november, vannacht</p></header>
<section class="grp"><div class="sechead"><h2>Gereedheid</h2><span>onze score, niet die van Garmin</span></div>
<div class="panel sum"><div class="big"><b class="num">66</b><span>van 100 · Matig · Rustige dag</span></div>
<div style="margin-top:14px">{"".join(sb)}</div>
<p class="w">66 = slaap 19,2 + HRV 16,4 + rusthartslag 12,4 + Body Battery 7,8 + belasting 10 (65,8, afgerond)</p></div></section>
<section class="grp"><div class="sechead"><h2>{M("hrv","ci")} Herstel</h2><span>tegen je normaal, 28 dagen</span></div><div class="panel">
{row("hrv","ci","HRV","46","ms",band_strip(46,52,71,36,82,"ci","HRV 46, normaal 52 tot 71"),"onder normaal · 52–71","Garmin")}
{row("rhr","di","Rusthartslag","55","bpm",band_strip(55,49,54,42,64,"di","Rusthartslag 55, normaal 49 tot 54"),"iets boven normaal · 49–54","Garmin")}
{row("bb","tr","Body Battery bij wakker","52","",band_strip(52,60,85,20,100,"tr","Body Battery 52, normaal 60 tot 85"),"onder normaal · 60–85","Garmin")}
<div class="row"><p class="lab"><span class="sev half" aria-hidden="true"></span>Rechterkuit, stijf, matig</p><p class="val num">dag 4</p><p class="note"><span>gisteren beter · jouw mediaan 5,5 dagen (3 keer eerder)</span><span class="src">jouw log</span></p></div>
<div class="row"><p class="lab"><span class="sev" aria-hidden="true"></span>Linkerknie, spierpijn, licht</p><p class="val num">dag 2</p><p class="note"><span>beter · eerste keer</span><span class="src">jouw log</span></p></div>
</div></section>
<section class="grp"><div class="sechead"><h2>{M("sleep","sq")} Slaap &amp; stress</h2></div><div class="panel">
{row("sleep","sq","Slaap","6:12","u",band_strip(6.2,6.8,7.9,5,9.5,"sq","Slaap 6 uur 12, normaal 6:48 tot 7:54"),"nodig volgens Garmin 7:30 · 7 nachten −3 u 40","Garmin")}
{row("sleep","sq","Slaapscore","64","",band_strip(64,70,86,40,100,"sq","Slaapscore 64, normaal 70 tot 86"),"onder normaal · 70–86","Garmin")}
<div class="row"><p class="lab">Stress tot nu toe</p><p class="val num">24<small>laag</small></p><p class="note"><span>gemiddeld sinds 07:00 · normaal 26–38</span><span class="src">Garmin</span></p></div>
</div></section>
<section class="grp"><div class="sechead"><h2>{M("load","ba")} Presteren</h2></div><div class="panel">
<div class="row"><p class="lab">{M("load","ba")}Belasting 7 dagen</p><p class="val num">540</p><p class="note"><span>4 weken gemiddeld per week 492 · twee lijnen, geen ratio</span><span class="src">onze berekening</span></p></div>
<div class="row"><p class="lab">VO2 max</p><p class="val num">47</p><p class="note"><span>12 weken +1 · fitheidsleeftijd 31</span><span class="src">Garmin</span></p></div>
<div class="row"><p class="lab">Intensiteitsminuten</p><p class="val num">95<small>van 150</small></p><p class="note"><span>deze week, ma–zo</span><span class="src">Garmin</span></p></div>
</div></section>
<section class="grp"><div class="sechead"><h2>Methode</h2></div><ol class="panel method">
<li><b>Jouw normaal</b> = je gemiddelde over 28 dagen ± de spreiding. Pas na 14 nachten (HRV) en 28 nachten (alles).</li>
<li><b>Woorden</b> als "nog bezig" en "je bouwt op" komen uit vaste regels op deze cijfers, niet uit AI.</li>
<li><b>Belasting</b> = de som van Garmin's trainingsbelasting per training. We tonen 7 en 28 dagen als twee lijnen; een ratio voorspelt blessures niet.</li>
<li><b>Lichaam</b> = wat jij logt. "Meestal na 5–6 dagen" is jouw eigen mediaan, vanaf 3 keer.</li>
<li>Verbanden, geen diagnose. Twijfel je over pijn, vraag een fysio of huisarts.</li></ol></section>"""
    page("cijfers.html", "Alle cijfers", body)


if __name__ == "__main__":
    today_full(); today_wait(); today_new(); presteren(); cijfers()
    print("ok")
