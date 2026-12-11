#!/usr/bin/env python3
"""GarminCoach design system v2 (final): static mockups with INVENTED data only.
Run: python3 docs/design/v2/final/build.py  -> docs/design/v2/final/*.html
Mock date: zondag 22 november 2026. One last workout: Basketbal, zaterdag 21 nov, 19:30-21:02. Readiness 66."""
import json, math, os, random

OUT = os.path.dirname(os.path.abspath(__file__))
BODY = json.load(open(os.path.join(OUT, "src", "body.json")))


def nl(x, d=1, sign=False):
    s = f"{x:+.{d}f}" if sign else f"{x:.{d}f}"
    return s.replace(".", ",").replace("-", "−")


def sc(v, d0, d1, r0, r1):
    return r0 + (v - d0) * (r1 - r0) / (d1 - d0)


# ------------------------------------------------------------------ icons (own 1.75 px line drawings)
I = {
    "today": '<path d="M3 18h18M7 18a5 5 0 0 1 10 0M12 6V4M5.3 11.3 3.9 9.9M18.7 11.3l1.4-1.4"/>',
    "days": '<rect x="4" y="5" width="16" height="15" rx="2.5"/><path d="M4 10h16M9 3v4M15 3v4"/>',
    "workouts": '<path d="M3 12h4l2.2-5 4.6 10 2.2-5H21"/>',
    "works": '<circle cx="6.5" cy="7.5" r="2.75"/><circle cx="17.5" cy="16.5" r="2.75"/><path d="M8.6 9.4l6.8 5.2M14 5h5v5"/>',
    "journal": '<path d="M6 3.5h11a1.5 1.5 0 0 1 1.5 1.5v15.5H7.5A1.5 1.5 0 0 1 6 19z"/><path d="M6 17h12.5M10 7.5h5M10 11h3"/>',
    "settings": '<path d="M4 7h9M17 7h3M4 17h3M11 17h9"/><circle cx="15" cy="7" r="2"/><circle cx="9" cy="17" r="2"/>',
    "mark": '<path d="M3 15h4l2-6 3 10 2.5-7 1.5 3H21"/>',
    "body": '<circle cx="12" cy="4.6" r="2.2"/><path d="M7 9h10M12 9v6.2M12 15.2l-2.8 5.6M12 15.2l2.8 5.6M8 9l-1 5.5M16 9l1 5.5"/>',
    "ext": '<path d="M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5"/>',
}


def icon(k, sw=1.75, cls=""):
    c = f' class="{cls}"' if cls else ""
    return f'<svg{c} viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">{I[k]}</svg>'


BODYGLYPH = icon("body", 2, "bodyglyph")

TABS = [("today", "Vandaag", "today.html"), ("days", "Dagen", "day.html"), ("workouts", "Trainingen", "workout.html"),
        ("works", "Wat werkt", "whatworks.html"), ("journal", "Dagboek", "journal.html")]

# metric identity: class, shape, name
MET = {"sleep": ("m-sleep", "sq", "Slaap"), "hrv": ("m-hrv", "ci", "HRV"), "rhr": ("m-rhr", "di", "Rusthartslag"),
       "bb": ("m-bb", "tr", "Body Battery"), "load": ("m-load", "ba", "Belasting")}


def mk(metric):
    c, s, _ = MET[metric]
    return f'<i class="mk {s} {c}" aria-hidden="true"></i>'


def lab(metric, name=None):
    return f'<span class="lbl">{mk(metric)}{name or MET[metric][2]}</span>'


SEV = {"mild": ('<i class="sev" aria-hidden="true"></i>', "licht"), "mod": ('<i class="sev half" aria-hidden="true"></i>', "matig"),
       "bad": ('<i class="sev full" aria-hidden="true"></i>', "ernstig")}

DEFS = '''<svg width="0" height="0" style="position:absolute" aria-hidden="true"><defs>
<pattern id="hatch" width="5" height="5" patternUnits="userSpaceOnUse" patternTransform="rotate(45)"><rect width="5" height="5" style="fill:var(--surface)"/><rect width="2.4" height="5" style="fill:var(--ink)"/></pattern>
<filter id="cvd-d" color-interpolation-filters="linearRGB"><feColorMatrix type="matrix" values="0.367322 0.860646 -0.227968 0 0 0.280085 0.672501 0.047413 0 0 -0.011820 0.042940 0.968881 0 0 0 0 0 1 0"/></filter>
</defs></svg>'''


def shell(title, active, body, desc, split=None, html_cls=""):
    tabs = "".join(f'<li><a href="{h}"{" aria-current=\"page\"" if k == active else ""}>{icon(k)}<span>{l}</span></a></li>' for k, l, h in TABS)
    side = "".join(f'<a href="{h}" aria-label="{l}"{" aria-current=\"page\"" if k == active else ""}>{icon(k)}<span>{l}</span></a>' for k, l, h in TABS)
    set_cur = ' aria-current="page"' if active == "settings" else ""
    hc = f' class="{html_cls}"' if html_cls else ""
    return f'''<!doctype html>
<html lang="nl"{hc}>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{title}</title>
<meta name="description" content="{desc}">
<link rel="preconnect" href="https://fonts.googleapis.com"><link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link href="https://fonts.googleapis.com/css2?family=Archivo:wdth,wght@62..125,100..900&display=swap" rel="stylesheet">
<link rel="stylesheet" href="gc.css">
</head>
<body>
{DEFS}
<script>if (location.search.indexOf("cvd") > -1) document.body.style.filter = "url(#cvd-d)";</script>
<div class="shell{" split" if split else ""}">
  <nav class="side" aria-label="Hoofdmenu">
    <div class="brand">{icon("mark", 2.2)}<span>GarminCoach</span></div>
    {side}
    <div class="sp"></div>
    <a href="settings.html" aria-label="Instellingen"{set_cur}>{icon("settings")}<span>Instellingen</span></a>
    <div class="sync">Gesynchroniseerd om 07:12</div>
  </nav>
  {split or ""}
  <div>
    <div class="status" aria-hidden="true"><span class="num">9:41</span><span class="r"><span class="wifi"></span><span class="bat"></span></span></div>
    <main class="app">
{body}
    </main>
  </div>
</div>
<nav class="tabbar" aria-label="Hoofdmenu"><ul>{tabs}</ul></nav>
</body>
</html>
'''


def nav(title, sub, right="", back=None):
    b = f'<a class="back" href="#">‹ {back}</a>' if back else ""
    return f'<header class="nav"><div>{b}<h1>{title}</h1><p class="sub">{sub}</p></div>{right}</header>'


SETBTN = f'<a class="iconbtn set" href="settings.html" aria-label="Instellingen">{icon("settings")}</a>'


def sec(title, inner, link=None, hid=None):
    a = f'<a href="#">{link}</a>' if link else ""
    return f'<section class="sec"><div class="sec-h"><h2>{title}</h2>{a}</div>{inner}</section>'


def see(text, keys=""):
    k = f'<span class="keys">{keys}</span>' if keys else ""
    return f'<div class="see"><b>Wat zie je?</b>{text}{k}</div>'


# ------------------------------------------------------------------ SVG marks + charts
def svgmark(shape, x, y, r, cls="mark", extra=""):
    if shape == "ci":
        return f'<circle class="{cls}" cx="{x:.1f}" cy="{y:.1f}" r="{r:.1f}"{extra}/>'
    if shape == "sq":
        a = r * .88
        return f'<rect class="{cls}" x="{x-a:.1f}" y="{y-a:.1f}" width="{2*a:.1f}" height="{2*a:.1f}" rx="1"{extra}/>'
    if shape == "di":
        a = r * 1.18
        return f'<polygon class="{cls}" points="{x:.1f},{y-a:.1f} {x+a:.1f},{y:.1f} {x:.1f},{y+a:.1f} {x-a:.1f},{y:.1f}"{extra}/>'
    if shape == "tr":
        a = r * 1.2
        return f'<polygon class="{cls}" points="{x:.1f},{y-a:.1f} {x+a*1.0:.1f},{y+a*.75:.1f} {x-a*1.0:.1f},{y+a*.75:.1f}"{extra}/>'
    if shape == "ba":
        return f'<rect class="{cls}" x="{x-r*.5:.1f}" y="{y-r*1.15:.1f}" width="{r:.1f}" height="{r*2.3:.1f}" rx="1"{extra}/>'


def pill(x, y, text, anchor="end"):
    w = len(text) * 6.7 + 16
    x0 = x - w if anchor == "end" else (x - w / 2 if anchor == "middle" else x)
    return (f'<rect class="pill" x="{x0:.1f}" y="{y-15:.1f}" width="{w:.1f}" height="21" rx="10.5"/>'
            f'<text class="pilltxt" x="{x0+w/2:.1f}" y="{y:.1f}" text-anchor="middle">{text}</text>')


def band_chart(vals, lo, hi, ymin, ymax, yticks, xlabels, metric, pill_txt, band_lab, W=340, H=180, aria=""):
    c, shape, _ = MET[metric]
    L, R, T, B = 2, 30, 36, 20
    pw, ph = W - L - R, H - T - B
    n = len(vals)
    X = lambda i: L + (i + .5) * pw / n
    Y = lambda v: T + sc(v, ymin, ymax, ph, 0)
    s = [f'<svg class="chart {c}" viewBox="0 0 {W} {H}" role="img" aria-label="{aria}">']
    for t in yticks:
        s.append(f'<line class="grid" x1="{L}" x2="{L+pw}" y1="{Y(t):.1f}" y2="{Y(t):.1f}"/><text class="ax" x="{W-2}" y="{Y(t)+4:.1f}" text-anchor="end">{t}</text>')
    s.append(f'<rect class="bandr" x="{L}" y="{Y(hi):.1f}" width="{pw}" height="{Y(lo)-Y(hi):.1f}"/>')
    s.append(f'<line class="edge" x1="{L}" x2="{L+pw}" y1="{Y(hi):.1f}" y2="{Y(hi):.1f}"/><line class="edge" x1="{L}" x2="{L+pw}" y1="{Y(lo):.1f}" y2="{Y(lo):.1f}"/>')
    s.append(f'<text class="axs" x="{L+6}" y="{Y(hi)+14:.1f}">{band_lab}</text>')
    for i, v in enumerate(vals[:-1]):
        s.append(svgmark(shape, X(i), Y(v), 2.6, "dot"))
    a = [sum(vals[max(0, i - 6):i + 1]) / len(vals[max(0, i - 6):i + 1]) for i in range(n)]
    s.append('<polyline class="line" points="' + " ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(a)) + '"/>')
    tx, ty = X(n - 1), Y(vals[-1])
    s.append(f'<line class="leader" x1="{tx:.1f}" x2="{tx:.1f}" y1="{T-12}" y2="{ty-8:.1f}"/>')
    s.append(pill(tx + 4, T - 16, pill_txt))
    s.append(svgmark(shape, tx, ty, 6))
    for i, l in xlabels:
        anchor = "end" if i == n - 1 else "middle"
        s.append(f'<text class="ax" x="{X(i)+(6 if i == n-1 else 0):.1f}" y="{H-4}" text-anchor="{anchor}">{l}</text>')
    s.append('</svg>')
    return "".join(s)


def spark(vals, lo, hi, ymin, ymax, metric, W=132, H=34, cls=""):
    c, shape, _ = MET[metric]
    n = len(vals)
    X = lambda i: 5 + i * (W - 12) / (n - 1)
    Y = lambda v: 5 + sc(v, ymin, ymax, H - 10, 0)
    return (f'<svg class="chart {c} {cls}" viewBox="0 0 {W} {H}" aria-hidden="true">'
            f'<rect class="bandr" x="0" y="{Y(hi):.1f}" width="{W}" height="{Y(lo)-Y(hi):.1f}" rx="2"/>'
            f'<line class="edge" x1="0" x2="{W}" y1="{Y(hi):.1f}" y2="{Y(hi):.1f}"/><line class="edge" x1="0" x2="{W}" y1="{Y(lo):.1f}" y2="{Y(lo):.1f}"/>'
            '<polyline class="thin" points="' + " ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(vals)) + '"/>'
            + svgmark(shape, X(n - 1), Y(vals[-1]), 4.2) + '</svg>')


def strip(value, lo, hi, smin, smax, metric, W=200, H=20):
    c, shape, _ = MET[metric]
    X = lambda v: sc(max(smin, min(smax, v)), smin, smax, 7, W - 7)
    return (f'<svg class="chart {c}" viewBox="0 0 {W} {H}" aria-hidden="true">'
            f'<line class="grid" x1="0" x2="{W}" y1="{H/2}" y2="{H/2}"/>'
            f'<rect class="bandr" x="{X(lo):.1f}" y="3" width="{X(hi)-X(lo):.1f}" height="{H-6}" rx="2"/>'
            f'<line class="edges" x1="{X(lo):.1f}" x2="{X(lo):.1f}" y1="2" y2="{H-2}"/><line class="edges" x1="{X(hi):.1f}" x2="{X(hi):.1f}" y1="2" y2="{H-2}"/>'
            + svgmark(shape, X(value), H / 2, 5.5) + '</svg>')


def small_multiple(vals, lo, hi, ymin, ymax, metric, name, today_txt, word, W=340, H=60, xlabels=None):
    c, shape, _ = MET[metric]
    L, R, T, B = 2, 8, 8, 16 if xlabels else 6
    pw, ph = W - L - R, H - T - B
    n = len(vals)
    X = lambda i: L + (i + .5) * pw / n
    Y = lambda v: T + sc(v, ymin, ymax, ph, 0)
    s = [f'<div><div style="display:flex;justify-content:space-between;align-items:baseline;font-size:13px;margin-bottom:2px;gap:8px">{lab(metric, name)}<span><span class="num" style="font-weight:700;font-size:15px">{today_txt}</span> <span class="muted">{word}</span></span></div>',
         f'<svg class="chart {c}" viewBox="0 0 {W} {H}" aria-hidden="true">',
         f'<rect class="bandr" x="{L}" y="{Y(hi):.1f}" width="{pw}" height="{Y(lo)-Y(hi):.1f}"/>',
         f'<line class="edge" x1="{L}" x2="{L+pw}" y1="{Y(hi):.1f}" y2="{Y(hi):.1f}"/><line class="edge" x1="{L}" x2="{L+pw}" y1="{Y(lo):.1f}" y2="{Y(lo):.1f}"/>',
         '<polyline class="thin" points="' + " ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(vals)) + '"/>']
    for i, v in enumerate(vals[:-1]):
        s.append(svgmark(shape, X(i), Y(v), 2.3, "dot"))
    s.append(svgmark(shape, X(n - 1), Y(vals[-1]), 5.2))
    if xlabels:
        for i, l in xlabels:
            s.append(f'<text class="ax" x="{X(i)+(8 if i == n-1 else 0):.1f}" y="{H-2}" text-anchor="{"end" if i == n-1 else "middle"}">{l}</text>')
    s.append('</svg></div>')
    return "".join(s)


def threshold_scale(score):
    W, H = 340, 36
    X = lambda v: sc(v, 0, 100, 2, W - 2)
    segs = [(0, 50, "Rustig aan  < 50"), (50, 75, "Matig  50–74"), (75, 100, "Gereed  ≥ 75")]
    s = [f'<svg class="chart thresh m-ink" viewBox="0 0 {W} {H}" aria-hidden="true">']
    for a, b, l in segs:
        on = a <= score < b
        s.append(f'<rect class="bandr" x="{X(a)+1:.1f}" y="4" width="{X(b)-X(a)-2:.1f}" height="8" rx="2"/>')
        s.append(f'<text class="{"lab" if on else "ax"}" x="{(X(a)+X(b))/2:.1f}" y="31" text-anchor="middle" style="white-space:pre">{l}</text>')
    s.append(f'<circle class="inkmark" cx="{X(score):.1f}" cy="8" r="6.5"/></svg>')
    return "".join(s)


def beeswarm(xs, r, step):
    placed = []
    out = []
    for x in sorted(xs, key=lambda v: abs(v)):
        k = 0
        while True:
            off = (0 if k == 0 else ((k + 1) // 2) * step * (1 if k % 2 else -1))
            if all((x - px) ** 2 + (off - py) ** 2 >= (2 * r + .6) ** 2 for px, py in placed):
                break
            k += 1
        placed.append((x, off))
        out.append((x, off))
    return out


def effect_strip(deltas, sd, dom, metric, unit, W=340, H=78):
    """full-width effect strip (iPhone): one dot per session (difference from that metric's normal), the mean marker,
    the 'je normaal' band = +-0.5 SD around 0 ('geen duidelijk verschil')."""
    c, shape, _ = MET[metric]
    X = lambda v: sc(max(-dom, min(dom, v)), -dom, dom, 8, W - 8)
    cy = 44
    mean = sum(deltas) / len(deltas)
    s = [f'<svg class="chart {c}" viewBox="0 0 {W} {H}" aria-hidden="true">',
         f'<line class="grid" x1="0" x2="{W}" y1="{cy}" y2="{cy}"/>',
         f'<rect class="bandr" x="{X(-sd/2):.1f}" y="{cy-20}" width="{X(sd/2)-X(-sd/2):.1f}" height="40" rx="2"/>',
         f'<line class="edges" x1="{X(-sd/2):.1f}" x2="{X(-sd/2):.1f}" y1="{cy-20}" y2="{cy+20}"/><line class="edges" x1="{X(sd/2):.1f}" x2="{X(sd/2):.1f}" y1="{cy-20}" y2="{cy+20}"/>',
         f'<line class="zero" x1="{X(0):.1f}" x2="{X(0):.1f}" y1="{cy-20}" y2="{cy+20}"/>',
         f'<text class="ax" x="{X(0):.1f}" y="{H-2}" text-anchor="middle">je normaal</text>']
    pts = beeswarm([X(d) for d in deltas], 4.6, 9.8)
    for x, off in pts:
        s.append(svgmark(shape, x, cy + off, 4.6, "sdot"))
    mx = X(mean)
    s.append(f'<line class="mean" x1="{mx:.1f}" x2="{mx:.1f}" y1="{cy-22}" y2="{cy+22}"/>')
    t = f"gem. {nl(mean, 1, True)} {unit}".strip()
    anchor = "end" if mean < 0 else "start"
    w = len(t) * 6.7 + 16
    px = mx + (w / 2 if mean < 0 else -w / 2)
    px = max(w, min(W, px)) if anchor == "end" else max(0, min(W - w, px))
    s.append(pill(px, 18, t, anchor))
    s.append('</svg>')
    return "".join(s)


def gauge(sd_val, metric, W=150, H=30):
    c, shape, _ = MET[metric]
    X = lambda v: sc(max(-1.6, min(1.6, v)), -1.6, 1.6, 8, W - 8)
    return (f'<svg class="chart {c}" viewBox="0 0 {W} {H}" aria-hidden="true">'
            f'<rect class="bandr" x="{X(-0.5):.1f}" y="6" width="{X(0.5)-X(-0.5):.1f}" height="{H-12}" rx="2"/>'
            f'<line class="zero" x1="{X(0):.1f}" x2="{X(0):.1f}" y1="3" y2="{H-3}"/>'
            f'<line style="stroke:var(--m);stroke-width:2.5" x1="{X(0):.1f}" x2="{X(sd_val):.1f}" y1="{H/2}" y2="{H/2}"/>'
            + svgmark(shape, X(sd_val), H / 2, 6) + '</svg>')


def body_svg(view, marks=None, callouts=None, width=None, cls=""):
    marks = marks or {}
    sx0 = 0
    s = [f'<svg class="chart body {cls}" viewBox="-6 0 212 444" role="img" aria-label="Lichaam, {"voorkant" if view == "front" else "achterkant"}"{f" style=max-width:{width}px;margin:0 auto" if width else ""}>',
         f'<path class="sil" d="{BODY["silhouette"]}"/><path class="sil" d="{BODY["head"]}"/>'
         + "".join(f'<path class="sil" d="{h}"/>' for h in BODY["hands"])]
    for sh in BODY["shapes"]:
        if sh["view"] != view:
            continue
        k = marks.get(sh["id"], "")
        s.append(f'<path class="part {k}" d="{sh["d"]}"/>')
        if not k:
            for f in sh["fibres"]:
                s.append(f'<path class="fib" d="{f}"/>')
    for pid, text, side in (callouts or []):
        bx = [sh["box"] for sh in BODY["shapes"] if sh["id"] == pid and sh["view"] == view]
        if not bx:
            continue
        x = sum(b["x"] + b["w"] / 2 for b in bx) / len(bx)
        y = sum(b["y"] + b["h"] / 2 for b in bx) / len(bx)
        tx = 206 if side == "r" else -6
        s.append(f'<line class="call-l" x1="{x:.1f}" y1="{y:.1f}" x2="{tx - (0 if side == "r" else 0):.1f}" y2="{y:.1f}"/>')
    s.append('</svg>')
    return "".join(s)


# ------------------------------------------------------------------ data (invented, consistent)
HRV28 = [61, 58, 64, 60, 57, 63, 66, 59, 62, 60, 55, 61, 65, 63, 58, 60, 62, 57, 61, 64, 60, 56, 59, 62, 57, 55, 58, 46]
XL28 = [(0, "26 okt"), (7, "2 nov"), (14, "9 nov"), (21, "16 nov"), (27, "vannacht")]
SLEEP14 = [78, 82, 75, 80, 84, 77, 79, 81, 76, 80, 79, 76, 78, 64]
RHR14 = [50, 51, 50, 49, 51, 50, 50, 50, 51, 50, 50, 51, 51, 55]
BB14 = [74, 80, 70, 76, 82, 72, 75, 78, 70, 74, 73, 70, 72, 52]
HRV14 = HRV28[-14:]
XL14 = [(0, "9 nov"), (7, "16 nov"), (13, "vannacht")]
BANDS = {"sleep": (68, 86), "hrv": (52, 71), "rhr": (48, 54), "bb": (58, 84)}

READINESS = [  # metric, value text, unit, points, max, word, arrow, value, strip lo/hi, scale
    ("sleep", "64", "score", 19.2, 30, "onder normaal", "▼", 64, 68, 86, 50, 100),
    ("hrv", "46", "ms", 16.4, 25, "onder normaal", "▼", 46, 52, 71, 36, 82),
    ("rhr", "55", "bpm", 12.4, 20, "iets boven normaal", "▲", 55, 48, 54, 42, 60),
    ("bb", "52", "", 7.8, 15, "onder normaal", "▼", 52, 58, 84, 30, 100),
    ("load", "1,18", "", 10.0, 10, "binnen veilig bereik", "●", 1.18, 0.8, 1.3, 0.4, 1.8),
]
WSUM = "<b>66</b> = slaap 19,2 + HRV 16,4 + rusthartslag 12,4 + Body Battery 7,8 + belasting 10 <span class=\"muted\">(65,8, afgerond)</span>"

EFFECTS = [  # kind, subject, metric, headline, deltas, sd, dom, unit, size, valence, n, cons
    ("Training", "Basketbal", "rhr", "Rusthartslag 3,2 bpm hoger", [9, 7.5, 7, 6.1, 5, 4.5, 4, 4, 3.5, 3, 3, 2.5, 2, 1.5, -0.5, -1, -1.5, -2], 2.5, 10, "bpm", "duidelijk", "teken van belasting", "18 keer", "14 van 18 hoger"),
    ("Dagboek", "Alcohol", "hrv", "HRV 7,4 ms lager", [-14, -11, -10, -9, -8, -7, -6, -4.6, 3], 6.5, 20, "ms", "duidelijk", "teken van belasting", "9 keer", "8 van 9 lager"),
    ("Tijdstip", "Avondtraining vs. ochtendtraining", "sleep", "Slaapscore 5 lager", [-12, -10, -8, -7, -6, -5, -4, -3, -2, 1, 1], 7, 20, "", "duidelijk", "teken van belasting", "11 en 8 keer", "9 van 11 lager"),
    ("Training", "Yoga", "hrv", "HRV 4,1 ms hoger", [12, 9, 8, 7, 6, 5.5, 5, 4, 3, -1, -2, -7.3], 6.5, 20, "ms", "duidelijk", "goed teken", "12 keer", "9 van 12 hoger"),
]


# ================================================================== TODAY
def call_panel(ax=False):
    return f'''<section class="panel call" aria-labelledby="call-h">
      <div class="wscale" role="img" aria-label="Advies: Rustige dag, stap 2 van 4"><span>Rustdag</span><span class="on">Rustige dag</span><span>Gewone dag</span><span>Goed om te gaan</span></div>
      <p class="advies">Advies voor vandaag</p>
      <h2 id="call-h">Beweeg vandaag, maar hou het rustig.</h2>
      <ul class="reasons">
        <li>{mk("hrv")}<span><b>HRV 46 ms</b>, onder je normaal (52–71)</span></li>
        <li>{mk("load")}<span><b>Basketbal gisteren</b> was zwaar: 38 min in zone&nbsp;4–5</span></li>
        <li>{BODYGLYPH}<span><b>Rechterkuit</b> nog stijf (matig) sinds donderdag</span></li>
      </ul>
      <a class="why" href="day.html"><span>Waarom: gereedheid <span class="num">66</span> en afgelopen nacht</span><span class="chev">›</span></a>
    </section>'''


def readouts_panel():
    def ro(metric, val, unit, word, arrow, vals, ymin, ymax):
        c, s, name = MET[metric]
        lo, hi = BANDS[metric]
        return f'''<a class="readout" href="day.html"><span class="lab">{mk(metric)}{name}</span>
          <span class="val num">{val}<span class="unit">{unit}</span></span>
          <span class="word"><span class="dir" aria-hidden="true">{arrow}</span><b>{word}</b></span>
          <span class="ph">{spark(vals, lo, hi, ymin, ymax, metric)}</span><span class="pad">{spark(vals, lo, hi, ymin, ymax, metric, W=180, H=62)}</span></a>'''
    return sec("Afgelopen nacht · tegen je normaal", f'''<div class="panel flush"><div class="readouts">
        {ro("sleep", "64", "score", "onder normaal", "▼", SLEEP14[-7:], 55, 92)}
        {ro("hrv", "46", "ms", "onder normaal", "▼", HRV14[-7:], 40, 75)}
        {ro("rhr", "55", "bpm", "iets boven normaal", "▲", RHR14[-7:], 44, 58)}
        {ro("bb", "52", "bij wakker", "onder normaal", "▼", BB14[-7:], 40, 90)}
      </div><div style="padding:0 16px 14px">{see("Elke lijn is 7 nachten, de stip is vannacht. De grijze baan is jouw normaal over 28 dagen. Drie van de vier liggen vannacht onder die baan, rusthartslag erboven.")}</div></div>''')


def checkin_panel():
    return sec("Jouw ochtend", f'''<div class="panel">
        <p class="q">Hoeveel energie heb je?</p>
        <div class="seg energy" role="radiogroup" aria-label="Energie"><span>Leeg</span><span>Moe</span><span class="sel">Oké</span><span>Fris</span><span>Vol</span></div>
        <p class="q" style="margin-top:16px;display:flex;gap:8px;align-items:center">{SEV["mod"][0]}Rechterkuit · stijf <span class="muted" style="font-weight:500">sinds do</span></p>
        <div class="seg four" role="radiogroup" aria-label="Rechterkuit vergeleken met gisteren"><span>Beter</span><span class="sel">Hetzelfde</span><span>Slechter</span><span>Weg</span></div>
        <a class="btn" href="#">Check-in opslaan (2 antwoorden)</a>
      </div>''', "Alles tonen")


def hr_mini():
    hr = [100, 112, 124, 131, 136, 140, 150, 162, 171, 158, 149, 166, 178, 169, 155, 160, 174, 181, 163, 150, 158, 170, 176, 165, 148]
    W, H = 112, 44
    pts = " ".join(f"{sc(i,0,len(hr)-1,2,W-2):.1f},{sc(v,95,190,H-2,2):.1f}" for i, v in enumerate(hr))
    return f'<svg class="chart m-rhr" viewBox="0 0 {W} {H}" aria-hidden="true"><rect class="zoneband" x="0" y="{sc(190,95,190,H-2,2):.1f}" width="{W}" height="{sc(157,95,190,H-2,2)-sc(190,95,190,H-2,2):.1f}"/><polyline class="thin" points="{pts}"/></svg>'


def workout_panel():
    return sec("Laatste training", f'''<a class="panel" href="workout.html" style="display:block">
        <div class="wk"><div><p style="font-weight:650;display:flex;align-items:center;gap:8px">{mk("load")}Basketbal</p>
          <p class="foot">za 21 nov (gisteren) · 19:30 · <span class="num">1:32</span> · gem. <span class="num">148</span> bpm · binnen, geen route</p></div>{hr_mini()}</div>
        <p class="small" style="margin-top:10px;padding-top:10px;border-top:1px solid var(--hair)">Vanochtend: HRV <b class="num">12 ms</b> lager dan de ochtend ervoor. Ochtend 2 volgt morgen.</p>
      </a>''', "Alle ›")


def body_panel():
    marks = {"knee-left": "mild", "gastrocnemius-right": "mod"}
    return sec("Lichaam", f'''<a class="panel bodymini" href="body.html">
        <div style="display:grid;grid-template-columns:1fr 1fr;gap:2px">{body_svg("front", marks)}{body_svg("back", marks)}</div>
        <div><p style="font-weight:650">2 plekken gemarkeerd</p>
          <p class="foot" style="display:flex;gap:6px;align-items:center;margin-top:4px">{SEV["mod"][0]}<span><b style="color:var(--ink)">Rechterkuit</b>, stijf · matig · sinds do</span></p>
          <p class="foot" style="display:flex;gap:6px;align-items:center;margin-top:2px">{SEV["mild"][0]}<span><b style="color:var(--ink)">Linkerknie</b>, spierpijn · licht · beter</span></p></div></a>''', "Dagboek ›")


def moment_panel():
    return sec("Dagboek · een moment van gisteren", f'''<div class="panel">
        <p class="small"><b>Erg ontspannen, 15:10–15:45</b> (+6 Body Battery). Je hartslag lag 7 bpm onder je normaal voor dat tijdstip. Wat was het?</p>
        <div class="chips" style="margin-top:12px"><span class="chip">Sportmassage</span><span class="chip">Sauna</span><span class="chip">Stretchen</span><span class="chip">Fysio</span><span class="chip">Foam rollen</span><span class="chip">Koude douche</span><span class="chip dash">Een dutje</span><span class="chip dash">Iets anders</span></div>
        <p class="foot" style="margin-top:10px">Eén tik bewaart het. Later zie je in Wat werkt wat het doet.</p>
      </div>''', "Dagboek ›")


def today(ax3=False):
    n = nav("Vandaag", "zondag 22 november", SETBTN)
    if ax3:
        main = f'''{n}<div class="stack">{call_panel()}{readouts_panel()}{checkin_panel()}
        <section class="panel"><p class="foot">Hieronder volgen Laatste training, Lichaam en het Dagboek-moment in dezelfde vorm: één kolom, niets afgekapt, tekst loopt door.</p></section></div>'''
        return shell("Vandaag (AX3)", "today", main, "GarminCoach v2: Vandaag bij tekstgrootte AX3", html_cls="ax3")
    main = f'''{n}<div class="cols wide-l"><div class="col">{call_panel()}<div class="pad">{checkin_panel()}</div><div class="pad">{moment_panel()}</div></div>
      <div class="col">{readouts_panel()}<div class="ph">{checkin_panel()}</div>{workout_panel()}{body_panel()}<div class="ph">{moment_panel()}</div></div></div>'''
    return shell("Vandaag", "today", main, "GarminCoach v2: Vandaag")


# ================================================================== DAY
def readiness_panel():
    slots = "".join(f'<div class="slot {MET[m][0]}" style="flex:{w}"><i style="width:{p/w*100:.0f}%"></i></div>' for m, _, _, p, w, *_ in READINESS)
    slotlab = "".join(f'<span style="flex:{w}">{mk(m)}<b class="num">{nl(p) if p != 10 else "10"}</b></span>' for m, _, _, p, w, *_ in READINESS)
    rows = "".join(f'''<li class="brow"><span class="l">{mk(m)}{MET[m][2]}</span>
        <span class="v num">{vt}<span class="unit">{u}</span></span>
        <span class="strip">{strip(v, lo, hi, smin, smax, m)}</span><span class="w"><span class="dir">{ar}</span> <b>{word}</b></span>
        <span class="pts"><b class="num">{nl(p) if p != 10 else "10"}</b> van {w} punten</span></li>'''
                   for m, vt, u, p, w, word, ar, v, lo, hi, smin, smax in READINESS)
    return sec("Gereedheid · onze score, niet die van Garmin", f'''<div class="panel flush">
        <div style="padding:16px">
          <p class="takeaway">66 van 100: matig. Slaap en HRV kosten de meeste punten; je belasting is in orde.</p>
          <div class="score" style="margin-top:14px"><span class="big num">66</span><span class="of">/100</span><span class="bandword"><b>Matig</b>50–74</span></div>
          <p class="wsum num">{WSUM}</p>
          {threshold_scale(66)}
          <div class="slots" role="img" aria-label="Vijf vakken, elk zo breed als het maximum. Gevuld is wat je haalt.">{slots}</div>
          <div class="slotlab" aria-hidden="true">{slotlab}</div>
          <p class="foot" style="margin-top:8px">Elk vak is zo breed als het maximum van die factor; gevuld = de punten van vandaag.</p>
        </div>
        <ul class="hairlist bt">{rows}</ul>
        <div class="sumrow"><span>Samen</span><span><span class="num">66</span> <span class="muted" style="font-weight:500;font-size:15px">van 100</span></span></div>
        <p class="note bt">Baan = jouw normaal over 28 dagen; belasting: veilig bereik 0,8–1,3. Tik een rij voor de rekensom.</p>
      </div>''')


def hrv_panel():
    chart = band_chart(HRV28, 52, 71, 36, 76, [40, 52, 71], XL28, "hrv", "vannacht 46 ms", "jouw normaal 52–71",
                       aria="HRV, 28 nachten. Jouw normaal 52 tot 71 milliseconden. Vannacht 46, je laagste in 4 weken.")
    keys = ('<span><svg width="18" height="6" aria-hidden="true"><line x1="0" x2="18" y1="3" y2="3" style="stroke:var(--hrv);stroke-width:2.5"/></svg>7-daggemiddelde</span>'
            '<span><i class="mk ci m-hrv" style="opacity:.5;width:7px;height:7px"></i>per nacht</span><span><svg width="18" height="10" aria-hidden="true"><rect width="18" height="10" rx="1" style="fill:var(--band);stroke:var(--edge);stroke-dasharray:3 3"/></svg>jouw normaal</span>')
    return sec("HRV · 28 nachten", f'''<div class="panel">
        <div style="margin-bottom:12px"><span class="ranges" role="radiogroup" aria-label="Periode"><span>7 d</span><span class="sel">4 w</span><span>3 m</span><span>1 j</span></span></div>
        <p class="takeaway">HRV zakte vannacht naar 46&nbsp;ms: onder je normaal en je laagste in 4 weken.</p>
        <div style="margin-top:10px">{chart}</div>
        {see("De dikke lijn is je 7-daggemiddelde, de stippen zijn losse nachten. Tot gisteren lag alles in de grijze baan. Vannacht viel de stip eronder, na een zware basketbaltraining.", keys)}
      </div>''')


def sm_panel():
    return sec("Afgelopen 14 nachten, onder elkaar", f'''<div class="panel" style="display:flex;flex-direction:column;gap:10px">
        <p class="takeaway" style="font-size:15px">Vannacht zakten slaap en Body Battery onder je normaal, en lag je rusthartslag 4&nbsp;bpm hoger dan de nacht ervoor.</p>
        {small_multiple(SLEEP14, 68, 86, 55, 92, "sleep", "Slaap", "64", "onder")}
        {small_multiple(RHR14, 48, 54, 44, 58, "rhr", "Rusthartslag", "55 bpm", "boven")}
        {small_multiple(BB14, 58, 84, 40, 90, "bb", "Body Battery bij wakker worden", "52", "onder", xlabels=XL14)}
      </div>''')


def morning_panel():
    return sec("Jouw ochtend", '''<div class="panel flush"><ul class="hairlist">
        <li class="row"><span class="grow">Jouw energie</span><b>Oké</b></li>
        <li class="row"><span class="grow">Wat je metingen zeggen</span><b>onder normaal</b></li></ul>
        <p class="note bt">Je voelt je beter dan je metingen zeggen. Dat komt vaak voor de dag na een zware training.</p></div>''')


def sofar_panel():
    return sec("Vandaag tot nu toe · 9:41", '''<div class="panel flush"><ul class="hairlist">
        <li class="row"><span class="grow">Stappen</span><span class="num"><b>2.140</b></span><span class="r">normaal rond deze tijd</span></li>
        <li class="row"><span class="grow">Stress</span><span class="num"><b>22</b></span><span class="r">laag</span></li>
        <li class="row"><span class="grow">Body Battery nu</span><span class="num"><b>49</b></span><span class="r">−3 sinds wakker</span></li></ul></div>''')


def trends_panel():
    return sec("Trends in woorden · 4 weken", '''<div class="panel flush"><ul class="hairlist">
        <li class="row"><span class="grow small">Je rusthartslag is 4 weken stabiel; alleen vannacht hoger.</span></li>
        <li class="row"><span class="grow small">Je slaapt gemiddeld 7 u 25 min, 10 min meer dan vorige maand.</span></li></ul></div>''')


def day_list():
    days = [("zo 22 nov", "Rustige dag", 66), ("za 21 nov", "Goed om te gaan", 78), ("vr 20 nov", "Gewone dag", 74), ("do 19 nov", "Gewone dag", 71),
            ("wo 18 nov", "Gewone dag", 69), ("di 17 nov", "Goed om te gaan", 76), ("ma 16 nov", "Goed om te gaan", 80), ("zo 15 nov", "Goed om te gaan", 82),
            ("za 14 nov", "Goed om te gaan", 77), ("vr 13 nov", "Gewone dag", 72), ("do 12 nov", "Gewone dag", 70), ("wo 11 nov", "Goed om te gaan", 75)]
    rows = "".join(f'<a class="li" href="#"{" aria-current=\"true\"" if i == 0 else ""}><span class="t">{d}</span><span class="n num">{v}</span><span class="s">{w}</span></a>' for i, (d, w, v) in enumerate(days))
    return f'<aside class="list" aria-label="Dagen"><header><h1>Dagen</h1><p class="sub">Gereedheid per dag</p></header>{rows}</aside>'


def day():
    n = nav("zondag 22 nov", "Gereedheid en afgelopen nacht",
            '<div style="display:flex;gap:8px"><a class="iconbtn" href="#" aria-label="Vorige dag">‹</a><a class="iconbtn dim" href="#" aria-label="Volgende dag (nog niet)">›</a></div>')
    main = f'''{n}<div class="cols"><div class="col">{readiness_panel()}<div class="pad">{morning_panel()}</div></div>
      <div class="col">{hrv_panel()}{sm_panel()}<div class="ph">{morning_panel()}</div>{sofar_panel()}{trends_panel()}</div></div>'''
    return shell("Dagen", "days", main, "GarminCoach v2: Dagdetails", split=day_list())


# ================================================================== WORKOUT
def hr_chart():
    random.seed(3)
    hr = []
    for m in range(93):
        if m < 12:
            base = 98 + m * 3.4
        elif m < 47:
            base = 146 + 14 * math.sin(m / 2.1)
        elif m < 52:
            base = 128
        else:
            base = 154 + 17 * math.sin(m / 1.7) + (m - 52) * 0.12
        hr.append(base + random.uniform(-5, 5))
    hr[71] = 187
    W, H, L, R, T, B = 340, 190, 2, 30, 18, 20
    pw, ph = W - L - R, H - T - B
    X = lambda i: L + i * pw / 92
    Y = lambda v: T + sc(v, 90, 195, ph, 0)
    s = [f'<svg class="chart m-rhr" viewBox="0 0 {W} {H}" role="img" aria-label="Hartslag tijdens basketbal, 92 minuten. Zone 4 en 5 grijs. Hoogste 187 na 71 minuten.">']
    for k, (a, b, l) in enumerate([(90, 120, "Z1"), (120, 139, "Z2"), (139, 157, "Z3"), (157, 175, "Z4"), (175, 195, "Z5")]):
        if k >= 3:
            s.append(f'<rect class="zoneband" x="{L}" y="{Y(b):.1f}" width="{pw}" height="{Y(a)-Y(b):.1f}"/>')
        s.append(f'<line class="grid" x1="{L}" x2="{L+pw}" y1="{Y(a):.1f}" y2="{Y(a):.1f}"/>')
        s.append(f'<text class="{"axs" if k >= 3 else "ax"}" x="{W-2}" y="{(Y(a)+Y(b))/2+4:.1f}" text-anchor="end">{l}</text>')
    s.append('<polyline class="thin" style="stroke-width:1.75" points="' + " ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(hr)) + '"/>')
    s.append(svgmark("di", X(71), Y(187), 4.5))
    s.append(pill(X(71) - 8, Y(187) + 4, "max 187 bpm"))
    s.append(f'<text class="ax" x="{X(49):.1f}" y="{Y(112):.1f}" text-anchor="middle">rust</text>')
    for m in (0, 30, 60, 90):
        s.append(f'<text class="ax" x="{X(m):.1f}" y="{H-4}" text-anchor="{"start" if m == 0 else "middle"}">{m} min</text>')
    s.append('</svg>')
    return "".join(s)


MORN = [("hrv", "ms", 58, 46), ("rhr", "bpm", 51, 55), ("sleep", "", 78, 64), ("bb", "", 72, 52)]
SCALES = {"hrv": (40, 76), "rhr": (44, 58), "sleep": (55, 92), "bb": (40, 90)}


def slope_plot():
    W, rowh, top = 340, 50, 26
    H = top + rowh * len(MORN) + 4
    XS = [140, 232, 318]
    s = [f'<svg class="chart" viewBox="0 0 {W} {H}" role="img" aria-label="De ochtenden erna: HRV 58 voor, 46 op ochtend 1. Rusthartslag 51 en 55. Slaap 78 en 64. Body Battery 72 en 52. Ochtend 2 volgt morgen.">']
    for i, t in enumerate(["voor (za)", "ochtend 1 (zo)", "ochtend 2"]):
        s.append(f'<text class="{"axs" if i < 2 else "ax"}" x="{XS[i]}" y="12" text-anchor="middle">{t}</text>')
    for r, (m, u, before, m1) in enumerate(MORN):
        c, shape, name = MET[m]
        lo, hi = BANDS[m]
        ymin, ymax = SCALES[m]
        y0 = top + r * rowh
        Y = lambda q: y0 + 6 + sc(q, ymin, ymax, rowh - 14, 0)
        s.append(f'<g class="{c}">')
        s.append(f'<line class="grid" x1="0" x2="{W}" y1="{y0:.1f}" y2="{y0:.1f}"/>')
        s.append(svgmark(shape, 7, y0 + rowh / 2, 4.5, "mark", ' style="stroke:none"'))
        s.append(f'<text class="lab" x="16" y="{y0 + rowh/2 + 4:.1f}">{name}</text>')
        s.append(f'<rect class="bandr" x="104" y="{Y(hi):.1f}" width="{W-104}" height="{Y(lo)-Y(hi):.1f}" rx="2"/>')
        s.append(f'<line class="edge" x1="104" x2="{W}" y1="{Y(hi):.1f}" y2="{Y(hi):.1f}"/><line class="edge" x1="104" x2="{W}" y1="{Y(lo):.1f}" y2="{Y(lo):.1f}"/>')
        s.append(f'<line class="dash" x1="{XS[0]}" x2="{XS[1]}" y1="{Y(before):.1f}" y2="{Y(m1):.1f}"/>')
        s.append(svgmark(shape, XS[0], Y(before), 4.2))
        s.append(svgmark(shape, XS[1], Y(m1), 6))
        s.append(f'<text class="lab" x="{XS[0]-10}" y="{Y(before)+4:.1f}" text-anchor="end">{before}</text>')
        s.append(f'<text class="lab" x="{XS[1]-11}" y="{Y(m1)+4:.1f}" text-anchor="end">{m1}</text>')
        s.append(f'<circle class="hollow" cx="{XS[2]}" cy="{y0 + rowh/2:.1f}" r="6"/>')
        s.append('</g>')
    s.append('</svg>')
    return "".join(s)


def workout_list():
    w = [("Basketbal", "za 21 nov · 1:32", "load"), ("Hardlopen", "do 19 nov · 7,5 km", None), ("Basketbal", "wo 18 nov · 1:28", None), ("Yoga", "ma 16 nov · 0:45", None),
         ("Basketbal", "za 14 nov · 1:30", None), ("Krachttraining", "do 12 nov · 0:55", None), ("Basketbal", "wo 11 nov · 1:15", None), ("Hardlopen", "di 10 nov · 6,2 km", None),
         ("Basketbal", "za 7 nov · 1:31", None), ("Yoga", "do 5 nov · 0:45", None)]
    rows = "".join(f'<a class="li" href="#"{" aria-current=\"true\"" if i == 0 else ""}><span class="t" style="display:flex;gap:8px;align-items:center">{mk("load")}{t}</span><span class="s">{s}</span></a>' for i, (t, s, _) in enumerate(w))
    return f'<aside class="list" aria-label="Trainingen"><header><h1>Trainingen</h1><p class="sub">Nieuwste eerst</p></header>{rows}</aside>'


def workout():
    n = nav(f'<span style="display:flex;align-items:center;gap:10px"><i class="mk ba m-load" style="height:24px;width:7px"></i>Basketbal</span>', "zaterdag 21 november · 19:30–21:02", back="Trainingen")
    recap = '<div class="panel"><p class="takeaway">Je zwaarste basketbal van de laatste 5: 38 min in zone&nbsp;4–5, normaal is dat 28. De ochtend erna lagen alle vier je metingen buiten je normaal.</p></div>'
    stats = '''<div class="panel flush"><div class="stats">
      <div class="stat"><p class="k">Duur</p><p class="v num">1:32</p></div>
      <div class="stat"><p class="k">Gem. hartslag</p><p class="v num">148<span class="unit">bpm</span></p></div>
      <div class="stat"><p class="k">Max</p><p class="v num">187<span class="unit">bpm</span></p></div>
      <div class="stat"><p class="k">Trainingseffect</p><p class="v num">3,8<span class="unit">aeroob</span></p></div></div>
      <p class="note bt">Binnen gespeeld: geen route. Bij een buitentraining staat hier de kaart.</p></div>'''
    zl = [("Zone 1", "< 120", 12, False), ("Zone 2", "120–138", 18, False), ("Zone 3", "139–156", 24, False), ("Zone 4", "157–174", 29, True), ("Zone 5", "175+", 9, True)]
    zrows = "".join(f'<div class="zone{" hot" if hot else ""}"><span class="zl"><b>{z}</b> {r}</span><span><span class="bar" style="width:{mins/29*100:.0f}%"></span></span><span class="zv num">{mins} min</span></div>' for z, r, mins, hot in zl)
    hrsec = sec("Hartslag", f'''<div class="panel"><p class="takeaway">Na de rust ging je harder: de meeste minuten in zone&nbsp;4–5 vielen in de tweede helft.</p>
      <div style="margin-top:12px">{hr_chart()}</div>
      {see("De lijn is je hartslag per minuut. De grijze vlakken zijn zone 4 en 5, de zware minuten. Na de rust (minuut 47–52) zat je vaker en langer in die vlakken.")}
      <p class="q" style="margin:16px 0 8px">Tijd per zone</p><div class="zones">{zrows}</div>
      <p class="foot" style="margin-top:8px">Samen 92 min = 1:32. Zones uit je Garmin-instellingen. Gekleurde balken = zone&nbsp;4–5.</p></div>''')
    table = "".join(f'<tr><td class="l">{lab(m)}</td><td>{b}</td><td>{a}</td><td>{nl(a-b,0,True)}</td><td>morgen</td></tr>' for m, u, b, a in MORN)
    morn = sec("De ochtenden erna", f'''<div class="panel"><p class="takeaway">Ochtend 1: alle vier buiten je normaal. Ochtend 2 zie je morgen.</p>
      <div style="margin-top:10px">{slope_plot()}</div>
      <p class="foot" style="margin-top:6px">Grijze baan = jouw normaal per meting. Groot teken = ochtend 1. Open rondje = volgt nog.</p>
      <div class="disclose"><span>Toon als tabel</span><span class="chev">⌄</span></div>
      <table class="tbl inpanel num"><thead><tr><th style="text-align:left">Meting</th><th>Voor</th><th>Ochtend 1</th><th>Verschil</th><th>Ochtend 2</th></tr></thead><tbody>{table}</tbody></table></div>''')
    cmp = sec("Vergeleken met eerdere basketbal", '''<div class="panel flush"><p class="note" style="font-size:15px;color:var(--ink);font-weight:600">Meer zware minuten dan de vorige vier, en je HRV zakte meer.</p>
      <table class="tbl num"><thead><tr><th>Sessie</th><th>Duur</th><th>Gem.</th><th>Z4–5</th><th>HRV erna</th></tr></thead><tbody>
      <tr class="me"><td>za 21 nov</td><td>1:32</td><td>148</td><td>38 m</td><td>−12 ms</td></tr>
      <tr><td>wo 18 nov</td><td>1:28</td><td>144</td><td>31 m</td><td>−8 ms</td></tr>
      <tr><td>za 14 nov</td><td>1:30</td><td>141</td><td>27 m</td><td>−5 ms</td></tr>
      <tr><td>wo 11 nov</td><td>1:15</td><td>139</td><td>22 m</td><td>−3 ms</td></tr>
      <tr><td>za 7 nov</td><td>1:31</td><td>146</td><td>33 m</td><td>−9 ms</td></tr></tbody></table></div>''', "Alle 18")
    main = f'{n}<div class="stack" style="margin-bottom:20px">{recap}{stats}</div><div class="cols"><div class="col">{hrsec}</div><div class="col">{morn}{cmp}</div></div>'
    return shell("Training", "workouts", main, "GarminCoach v2: Training", split=workout_list())


# ================================================================== WHAT WORKS
def howto(open_=True):
    if not open_:
        return '<a class="panel row" href="#" style="padding:0 16px"><span class="grow" style="font-weight:650;font-size:15px">Zo lees je een kaart</span><span class="chev">›</span></a>'
    dot = '<svg width="28" height="14" aria-hidden="true" class="chart m-hrv"><circle class="sdot" cx="14" cy="7" r="4"/></svg>'
    mean = '<svg width="28" height="18" aria-hidden="true" class="chart"><line class="mean" x1="14" x2="14" y1="0" y2="18"/></svg>'
    band = '<svg width="28" height="14" aria-hidden="true" class="chart"><rect class="bandr" x="4" y="1" width="20" height="12" rx="2"/><line class="edges" x1="4" x2="4" y1="1" y2="13"/><line class="edges" x1="24" x2="24" y1="1" y2="13"/></svg>'
    return f'''<div class="panel howto"><h3>Zo lees je een kaart <span class="foot" style="font-weight:600">Inklappen ⌃</span></h3>
      <ul><li>{dot}<span>Elk teken is één keer: de ochtend erna, vergeleken met je normaal.</span></li>
      <li>{mean}<span>De dikke streep is het gemiddelde.</span></li>
      <li>{band}<span>De baan is je normale schommeling. Valt het gemiddelde erbuiten, dan heet het <b>duidelijk</b>.</span></li></ul>
      <p class="guard">Een verband, geen bewijs: andere dingen kunnen meespelen. We vergelijken met ochtenden zonder, en tonen een verband pas vanaf 5 keer.</p></div>'''


def effect_cards():
    out = []
    for i, (kind, subj, m, head, deltas, sd, dom, unit, size, val, n, cons) in enumerate(EFFECTS):
        out.append(f'''<li class="effcard"><p class="kind">{kind} · {subj}</p>
          <p class="h">{mk(m)}<span>{head} <span class="muted" style="font-weight:500">de ochtend erna</span></span></p>
          <div style="margin-top:6px">{effect_strip(deltas, sd, dom, m, unit)}</div>
          <div class="axisw" aria-hidden="true"><span>← lager</span><span>geen verschil</span><span>hoger →</span></div>
          <p class="meta"><b>{size}</b><span>{val}</span><span class="num">{n}</span><span class="num">{cons}</span></p></li>''')
    return "".join(out)


def small_row():
    return f'''<li class="effcard"><p class="kind">Dagboek · Sauna</p><p class="h">{mk("bb")}<span>Body Battery 1,5 hoger <span class="muted" style="font-weight:500">de ochtend erna</span></span></p>
      <p class="meta"><b>klein</b><span>nog geen duidelijk effect</span><span class="num">7 keer</span></p></li>'''


def progress_rows():
    rows = [("Koude douche of ijsbad", "Dagboek", 3), ("Fysio", "Dagboek", 2), ("Basketbal twee dagen achter elkaar", "Achter elkaar", 1)]
    return "".join(f'<li class="progress"><span>{t} <span class="foot">· {k}</span></span><span class="num foot"><b style="color:var(--ink)">{c}</b> van 5</span><span class="pbar" aria-hidden="true">{"".join("<i class=on></i>" if j < c else "<i></i>" for j in range(5))}</span></li>' for t, k, c in rows)


def strip_plot():
    random.seed(11)
    W, H = 340, 182
    X = lambda v: sc(v, -22, 16, 8, W - 8)
    after = EFFECTS[1][4]
    others = [random.gauss(0.6, 5.2) for _ in range(61)]
    s = [f'<svg class="chart m-hrv" viewBox="0 0 {W} {H}" role="img" aria-label="HRV de ochtend na alcohol: 9 ochtenden, gemiddeld 7,4 milliseconden onder je 7-daggemiddelde. Zonder alcohol: 61 ochtenden, gemiddeld 0,6 erboven.">',
         f'<rect class="bandr" x="{X(-3.25):.1f}" y="22" width="{X(3.25)-X(-3.25):.1f}" height="124" rx="3"/>',
         f'<line class="edges" x1="{X(-3.25):.1f}" x2="{X(-3.25):.1f}" y1="22" y2="146"/><line class="edges" x1="{X(3.25):.1f}" x2="{X(3.25):.1f}" y1="22" y2="146"/>',
         f'<text class="axs" x="{X(0):.1f}" y="14" text-anchor="middle">geen duidelijk verschil</text>',
         f'<line class="zero" x1="{X(0):.1f}" x2="{X(0):.1f}" y1="22" y2="146"/>',
         '<text class="lab" x="8" y="38">Na alcohol · 9 ochtenden</text>']
    for x, off in beeswarm([X(v) for v in after], 4.5, 9.5):
        s.append(svgmark("ci", x, 62 + off, 4.5, "sdot"))
    s.append(f'<line class="mean" x1="{X(-7.4):.1f}" x2="{X(-7.4):.1f}" y1="46" y2="80"/>')
    s.append(pill(X(-7.4) - 6, 94, "gem. −7,4 ms"))
    s.append('<text class="ax" x="8" y="116" style="fill:var(--ink2);font-weight:600">Zonder alcohol · 61 ochtenden</text>')
    for v in others:
        s.append(f'<circle class="ghost" cx="{X(max(-21, min(15, v))):.1f}" cy="{134 + random.uniform(-6, 6):.1f}" r="2.6"/>')
    s.append(f'<line style="stroke:var(--ink2);stroke-width:2" x1="{X(0.6):.1f}" x2="{X(0.6):.1f}" y1="122" y2="146"/>')
    for t in (-20, -10, 0, 10):
        s.append(f'<text class="ax" x="{X(t):.1f}" y="{H-14}" text-anchor="middle">{"+" if t > 0 else ""}{nl(t, 0)} ms</text>')
    s.append(f'<text class="axs" x="8" y="{H-1}">← lager</text><text class="axs" x="{W-8}" y="{H-1}" text-anchor="end">hoger →</text>')
    s.append('</svg>')
    return "".join(s)


def whatworks():
    n = nav("Wat werkt", "Wat er de ochtend erna met jou gebeurt", SETBTN)
    filt = '<div class="chips" style="margin-bottom:16px"><span class="chip on">Alles</span><span class="chip">Trainingen</span><span class="chip">Dagboek</span><span class="chip">Tijdstip</span></div>'
    phone = f'''<div class="ph stack">{howto(True)}
      {sec("4 duidelijke verbanden", f'<div class="panel flush"><ul class="hairlist">{effect_cards()}</ul></div>')}
      {sec("Klein of nog onduidelijk", f'<div class="panel flush"><ul class="hairlist">{small_row()}</ul></div>')}
      {sec("Nog niet genoeg gegevens", f'<div class="panel flush"><ul class="hairlist">{progress_rows()}</ul></div>')}</div>'''
    rows = ""
    for i, (kind, subj, m, head, deltas, sd, dom, unit, size, val, nn, cons) in enumerate(EFFECTS):
        mean = sum(deltas) / len(deltas)
        rows += f'''<li class="effrow{" open" if i == 1 else ""}"><span><span class="k">{kind} · {subj}</span><span class="t">{mk(m)}{head}</span></span>{gauge(mean/sd, m)}
          <span class="meta"><b>{size}</b><span>{val}</span><span class="num">{nn} · {cons}</span></span></li>'''
    rows += f'''<li class="effrow"><span><span class="k">Dagboek · Sauna</span><span class="t">{mk("bb")}Body Battery 1,5 hoger</span></span>{gauge(0.2, "bb")}
          <span class="meta"><b>klein</b><span>nog geen duidelijk effect</span><span class="num">7 keer</span></span></li>'''
    detail = sec("Na alcohol · het bewijs", f'''<div class="panel detail">
        <p class="takeaway">8 van de 9 keer lag je HRV de ochtend na alcohol lager dan je 7-daggemiddelde, gemiddeld 7,4&nbsp;ms.</p>
        {strip_plot()}
        {see("Elke stip is één ochtend. Bovenaan de ochtenden na alcohol, onderaan de 61 zonder. Het gemiddelde na alcohol valt ver buiten de grijze baan: daarom duidelijk, en een teken van belasting.")}
        <p class="foot bt" style="padding-top:10px">Een verband, geen bewijs. Alcohol valt bij jou vaak op een laat weekend.</p></div>''')
    pad = f'''<div class="pad"><div class="cols"><div class="col">{sec("Ranglijst · groot effect eerst", f'<div class="panel flush"><ul class="hairlist">{rows}</ul></div>')}
      {sec("Nog niet genoeg gegevens", f'<div class="panel flush"><ul class="hairlist">{progress_rows()}</ul></div>')}</div>
      <div class="col">{detail}{howto(False)}</div></div></div>'''
    return shell("Wat werkt", "works", f"{n}{filt}{phone}{pad}", "GarminCoach v2: Wat werkt")


# ================================================================== JOURNAL (Dagboek tab, segment Dagboek)
GROUPS = [("Herstelzorg", [("Sportmassage", None, False), ("Sauna", None, False), ("Stretchen of mobiliteit", "08:10", True), ("Fysio", None, False),
                           ("Foam rollen", "07:55 · kuiten", True), ("Koude douche of ijsbad", None, False)]),
          ("Leefstijl", [("Alcohol", None, False), ("Cafeïne na 14:00", None, False), ("Zware maaltijd laat", None, False), ("Scherm in bed", None, False)]),
          ("Stress en stemming", [("Stressvolle dag", None, False), ("Reizen", None, False), ("Ziek of ziek worden", None, False)])]


def scope(sel):
    return f'<div class="seg two quiet scope" role="tablist" aria-label="Dagboek of lichaam"><span{" class=sel" if sel == 0 else ""}>Dagboek</span><span{" class=sel" if sel == 1 else ""}>Lichaam</span></div>'


def journal_groups():
    out = ""
    for g, items in GROUPS:
        rows = "".join(f'<li class="jrow"><span class="check{" on" if on else ""}" aria-hidden="true">{"✓" if on else ""}</span><span class="grow">{name}{f"<span class=s>gelogd {t}</span>" if t else ""}</span>{"<span class=chev>›</span>" if name in ("Sportmassage", "Fysio", "Foam rollen") else ""}</li>' for name, t, on in items)
        out += sec(g, f'<div class="panel flush"><ul class="hairlist">{rows}</ul></div>')
    return out


def calendar():
    random.seed(5)
    items = [("Stretchen", 14, "→ Wat werkt"), ("Foam rollen", 9, "→ Wat werkt"), ("Alcohol", 4, "→ Wat werkt"), ("Sauna", 3, "→ Wat werkt"), ("Koude douche", 3, "nog 2 keer")]
    rows = ""
    for name, k, r in items:
        on = set(random.sample(range(35), k))
        if name in ("Stretchen", "Foam rollen"):
            on.add(34)
        sq = "".join(f'<i class="{"on" if j in on else ""}"></i>' for j in range(35))
        rows += f'<li class="cal"><span>{name}</span><span class="sqs" aria-label="{len(on)} keer in 5 weken">{sq}</span><span class="r">{len(on)}× · {r}</span></li>'
    return sec("Hoe vaak · laatste 5 weken", f'<div class="panel flush"><ul class="hairlist">{rows}</ul><p class="note bt">Elk vakje is één dag, rechts is vandaag. Vanaf 5 keer zie je in Wat werkt wat het doet.</p></div>')


def journal():
    n = nav("Dagboek", "Wat je deed, naast je metingen", SETBTN)
    days = '<div class="seg two" role="radiogroup" aria-label="Dag" style="margin-bottom:16px"><span class="sel">Vandaag · zo 22 nov</span><span>Gisteren · za 21 nov</span></div>'
    main = f'''{n}{scope(0)}<div class="cols"><div class="col"><div>{days}<div class="stack">{moment_panel()}{journal_groups()}</div></div></div>
      <div class="col">{calendar()}{sec("Lichaam", f'<a class="panel row" href="body.html"><span class="grow">2 plekken gemarkeerd<span class="foot" style="display:block">Rechterkuit stijf · matig, linkerknie beter</span></span><span class="chev">›</span></a>')}
      <p class="foot" style="padding:0 4px">Alleen vandaag en gisteren kun je aanpassen. Tik nog eens om iets te verwijderen.</p></div></div>'''
    return shell("Dagboek", "journal", main, "GarminCoach v2: Dagboek")


# ================================================================== BODY (Dagboek tab, segment Lichaam)
def body():
    n = nav("Lichaam", "Plekken die je voelt, en hoe ze gaan", SETBTN)
    marks = {"knee-left": "mild", "gastrocnemius-right": "mod"}
    figs = f'''<div class="panel"><div class="figs">
        <figure>{body_svg("front", marks, width=200)}<figcaption>Voorkant</figcaption></figure>
        <figure>{body_svg("back", marks, width=200)}<figcaption>Achterkant</figcaption></figure></div>
        <p class="foot" style="display:flex;gap:14px;flex-wrap:wrap;margin-top:12px;justify-content:center"><span class="lbl" style="font-weight:500">{SEV["mild"][0]}licht</span><span class="lbl" style="font-weight:500">{SEV["mod"][0]}matig</span><span class="lbl" style="font-weight:500">{SEV["bad"][0]}ernstig</span></p>
        <a class="btn ghost" href="#">Plek toevoegen</a></div>'''
    trend_k = '<span class="trend" aria-label="Laatste 7 dagen: nieuw donderdag, vrijdag en zaterdag hetzelfde"><i></i><i></i><i></i><i class="b"></i><i class="s"></i><i class="s"></i><i></i></span>'
    trend_n = '<span class="trend" aria-label="Laatste 7 dagen: nieuw dinsdag, daarna beter"><i></i><i></i><i class="b"></i><i class="w"></i><i class="w"></i><i class="w"></i><i></i></span>'
    lst = sec("Gemarkeerd", f'''<div class="panel flush"><ul class="hairlist">
        <li class="row" style="align-items:flex-start">{SEV["mod"][0]}<span class="grow"><b>Rechterkuit</b><span class="foot" style="display:block">stijf · matig · sinds do 19 nov (4 dagen)</span><span class="foot" style="display:flex;gap:8px;align-items:center;margin-top:4px">{trend_k} hetzelfde</span></span><span class="chev">›</span></li>
        <li class="row" style="align-items:flex-start">{SEV["mild"][0]}<span class="grow"><b>Linkerknie</b><span class="foot" style="display:block">spierpijn · licht · sinds di 17 nov</span><span class="foot" style="display:flex;gap:8px;align-items:center;margin-top:4px">{trend_n} beter</span></span><span class="chev">›</span></li></ul>
        <p class="note bt">Vakjes: zwart = gemarkeerd, grijs = hetzelfde, open = beter. Rechts is vandaag.</p></div>''')
    follow = sec("Vandaag nog te beantwoorden", f'''<div class="panel"><p class="q">Hoe is je rechterkuit vandaag?</p>
        <div class="seg four"><span>Beter</span><span>Hetzelfde</span><span>Slechter</span><span>Weg</span></div></div>''')
    pattern = sec("Wat je lichaamslog laat zien", '<div class="panel"><p class="small">Je rechterkuit werd <b>3 van de 4 keer</b> stijf de dag na basketbal.</p><p class="foot" style="margin-top:6px">Een verband, geen bewijs. Vanaf 5 keer tellen we het mee in Wat werkt.</p></div>')
    sheet = sec("Rechterkuit aanpassen", f'''<div class="panel sheet" style="display:flex;flex-direction:column;gap:14px">
        <div class="field"><label>Soort</label><div class="seg three"><span>Pijn</span><span>Spierpijn</span><span class="sel">Stijf</span></div></div>
        <div class="field"><label>Ernst</label><div class="seg three"><span>Licht</span><span class="sel">Matig</span><span>Ernstig</span></div></div>
        <a class="btn" href="#" style="margin-top:0">Opslaan</a></div>''')
    main = f'{n}{scope(1)}<div class="cols"><div class="col">{figs}</div><div class="col">{follow}{lst}<div class="pad">{sheet}</div>{pattern}</div></div>'
    return shell("Lichaam", "journal", main, "GarminCoach v2: Lichaam (in Dagboek)")


# ================================================================== SETTINGS
def settings():
    n = nav("Instellingen", "Taal, server en synchronisatie", back="Vandaag")
    order = "".join(f'<li class="row"><span class="handle" aria-hidden="true">≡</span>{lab(m)}<span class="grow"></span><span class="toggle on" role="switch" aria-checked="true" aria-label="{MET[m][2]} tonen"></span></li>' for m in ("sleep", "hrv", "rhr", "bb"))
    left = f'''{sec("Taal", '<div class="panel"><div class="seg two" role="radiogroup" aria-label="Taal"><span class="sel">Nederlands</span><span>English</span></div></div>')}
      {sec("Server", '<div class="panel" style="display:flex;flex-direction:column;gap:12px"><div class="field"><label>Adres van je GarminCoach-server</label><div class="input num">http://192.168.1.10:8080</div></div><p class="state">Verbonden · laatste contact 07:12</p></div>')}
      {sec("Synchronisatie", '<div class="panel flush"><ul class="hairlist"><li class="row"><span class="grow">Laatst gesynchroniseerd</span><span class="r">vandaag 07:12</span></li><li class="row"><span class="grow">Automatisch</span><span class="r">elk uur, via je server</span></li></ul><div style="padding:0 16px 16px"><a class="btn ghost" href="#">Nu synchroniseren</a></div></div>')}'''
    right = f'''{sec("Vandaag: metingen", f'<div class="panel flush"><ul class="hairlist">{order}</ul><p class="note bt">Sleep om de volgorde te wijzigen. Het advies staat altijd bovenaan.</p></div>')}
      {sec("Garmin", f'<div class="panel flush"><ul class="hairlist"><li class="row"><span class="grow">Garmin-sleutel</span><span class="state">ingesteld</span></li><li class="row"><span class="grow">Beheren op de webpagina</span><span style="width:20px;height:20px;color:var(--ink2)">{icon("ext")}</span></li></ul><p class="note bt">Je sleutel voer je alleen in op de webpagina van je server. De app ziet hem nooit.</p></div>')}
      {sec("Over", '<div class="panel flush"><ul class="hairlist"><li class="row"><span class="grow">Versie</span><span class="r num">2.0 (mock)</span></li><li class="row"><span class="grow small">Je gegevens blijven op je eigen netwerk. Geen analyse, geen reclame.</span></li></ul></div>')}'''
    main = f'{n}<div class="cols"><div class="col">{left}</div><div class="col">{right}</div></div>'
    return shell("Instellingen", "settings", main, "GarminCoach v2: Instellingen")


# ================================================================== STATES (component sheet)
def states():
    n = nav("Toestanden", "Laden, opbouwen, leeg, fout")
    warm = f'''<div class="panel"><p class="takeaway">Je normaal voor HRV is nog niet bekend.</p>
        <svg class="chart m-hrv" viewBox="0 0 340 120" aria-hidden="true" style="margin-top:10px">{"".join(svgmark("ci", 12 + i*14.5, 60 + 18*math.sin(i/1.7), 3, "dot") for i in range(22))}{svgmark("ci", 12+21*14.5, 60+18*math.sin(21/1.7), 6)}</svg>
        <p class="small">Nog ongeveer <b>6 nachten</b> tot je normaal bekend is. Tot dan tonen we geen baan en geen woord als ‘onder normaal’.</p>
        <span class="pbar" style="display:grid;grid-template-columns:repeat(28,1fr);margin-top:10px">{"".join("<i class=on></i>" if j < 22 else "<i></i>" for j in range(28))}</span>
        <p class="foot" style="margin-top:6px">22 van 28 nachten</p></div>'''
    load = '<div class="panel" aria-busy="false" style="display:flex;flex-direction:column;gap:10px"><div class="skel" style="width:40%"></div><div class="skel" style="height:34px;width:70%"></div><div class="skel" style="height:90px"></div><p class="foot">Laden… (vaste vlakken, geen glans of puls bij Beweging beperken)</p></div>'
    empty = '<div class="panel"><p style="font-weight:650">Nog geen trainingen</p><p class="small muted" style="margin-top:4px">Zodra je horloge een training synchroniseert, staat hij hier met hartslag, zones en de ochtenden erna.</p></div>'
    err = '<div class="panel"><p style="font-weight:650">Kan je server niet bereiken</p><p class="small muted" style="margin-top:4px">Controleer of je telefoon op hetzelfde netwerk zit als http://192.168.1.10:8080.</p><a class="btn" href="#">Probeer opnieuw</a><a class="btn ghost" href="#" style="margin-top:8px">Serveradres aanpassen</a></div>'
    stale = '<div class="banner"><span style="font-weight:650">Gegevens van 07:12.</span><span class="muted">Je bent niet verbonden; wat je invult wordt bewaard en later verstuurd.</span></div>'
    main = f'{n}<div class="stack">{sec("Opbouwen (WARMING_UP)", warm)}{sec("Laden", load)}{sec("Leeg", empty)}{sec("Fout", err)}{sec("Verouderd", stale)}</div>'
    return shell("Toestanden", "today", main, "GarminCoach v2: toestanden")


PAGES = [("today", lambda: today()), ("today-ax3", lambda: today(True)), ("day", day), ("workout", workout), ("whatworks", whatworks),
         ("journal", journal), ("body", body), ("settings", settings), ("states", states)]
for name, fn in PAGES:
    with open(os.path.join(OUT, name + ".html"), "w") as f:
        f.write(fn())
print("ok", len(PAGES))
