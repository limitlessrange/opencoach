#!/usr/bin/env python3
"""Generates the static 'instrument' mockups (invented data only). Output: docs/design/v2/mock-instrument/*.html"""
import math, random, os

OUT = os.path.dirname(os.path.abspath(__file__))

def nl(x, d=1):
    s = f"{x:.{d}f}"
    return s.replace(".", ",").replace("-", "−")

def sc(v, d0, d1, r0, r1):
    return r0 + (v - d0) * (r1 - r0) / (d1 - d0)

# ---------------- icons ----------------
I = {
 "today": '<path d="M3 18h18M7 18a5 5 0 0 1 10 0M12 6V4M5.3 11.3 3.9 9.9M18.7 11.3l1.4-1.4"/>',
 "days": '<rect x="4" y="5" width="16" height="15" rx="2.5"/><path d="M4 10h16M9 3v4M15 3v4"/>',
 "workouts": '<path d="M3 12h4l2.2-5 4.6 10 2.2-5H21"/>',
 "works": '<circle cx="6.5" cy="7.5" r="2.75"/><circle cx="17.5" cy="16.5" r="2.75"/><path d="M8.6 9.4l6.8 5.2M14 5h5v5"/>',
 "body": '<circle cx="12" cy="4.8" r="2.3"/><path d="M6 9.2h12M12 9.2v6M12 15.2l-3 5.8M12 15.2l3 5.8M7.4 9.2l-1 6M16.6 9.2l1 6"/>',
 "journal": '<path d="M6 3.5h11a1.5 1.5 0 0 1 1.5 1.5v15.5H7.5A1.5 1.5 0 0 1 6 19z"/><path d="M6 17h12.5M10 7.5h5"/>',
 "settings": '<path d="M4 7h9M17 7h3M4 17h3M11 17h9"/><circle cx="15" cy="7" r="2"/><circle cx="9" cy="17" r="2"/>',
 "mark": '<path d="M3 15h4l2-6 3 10 2.5-7 1.5 3H21"/>',
}
def icon(k, sw=1.75):
    return f'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">{I[k]}</svg>'

TABS = [("today", "Vandaag", "today.html"), ("days", "Dagen", "day.html"), ("workouts", "Trainingen", "workout.html"),
        ("works", "Wat werkt", "whatworks.html"), ("body", "Lichaam", "#")]

def shell(title, active, nav, body, desc):
    tabs = "".join(f'<li><a href="{h}"{" aria-current=\"page\"" if k == active else ""}>{icon(k)}<span>{l}</span></a></li>' for k, l, h in TABS)
    side = "".join(f'<a href="{h}"{" aria-current=\"page\"" if k == active else ""}>{icon(k)}{l}</a>' for k, l, h in TABS)
    return f'''<!doctype html>
<html lang="nl">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{title}</title>
<meta name="description" content="{desc}">
<link rel="preconnect" href="https://fonts.googleapis.com"><link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link href="https://fonts.googleapis.com/css2?family=Archivo:wdth,wght@62..125,100..900&display=swap" rel="stylesheet">
<link rel="stylesheet" href="instrument.css">
</head>
<body>
<div class="shell">
  <nav class="side" aria-label="Hoofdmenu">
    <div class="brand">{icon("mark", 2.2)}GarminCoach</div>
    {side}
    <hr>
    <a href="#">{icon("journal")}Dagboek</a>
    <div class="sp"></div>
    <a href="#">{icon("settings")}Instellingen</a>
    <div class="sync">Gesynchroniseerd om 07:12</div>
  </nav>
  <div>
    <div class="status" aria-hidden="true"><span class="num">9:41</span><span class="r"><span class="sig"></span><span class="bat"></span></span></div>
    <main class="app">
      {nav}
      {body}
    </main>
  </div>
</div>
<nav class="tabbar" aria-label="Hoofdmenu"><ul>{tabs}</ul></nav>
</body>
</html>
'''

# ---------------- charts ----------------
def band_chart(vals, lo, hi, ymin, ymax, yticks, xlabels, mcls, today_lab, band_lab, W=340, H=170, avg=True, unit=""):
    L, R, T, B = 2, 30, 30, 20
    pw, ph = W - L - R, H - T - B
    n = len(vals)
    X = lambda i: L + (i + .5) * pw / n
    Y = lambda v: T + sc(v, ymin, ymax, ph, 0)
    s = [f'<svg class="chart {mcls}" viewBox="0 0 {W} {H}" role="img">']
    for t in yticks:
        s.append(f'<line class="grid" x1="{L}" x2="{L+pw}" y1="{Y(t):.1f}" y2="{Y(t):.1f}"/><text class="ax" x="{W-2}" y="{Y(t)+4:.1f}" text-anchor="end">{t}</text>')
    s.append(f'<rect class="bandr" x="{L}" y="{Y(hi):.1f}" width="{pw}" height="{Y(lo)-Y(hi):.1f}"/>')
    s.append(f'<line class="edge" x1="{L}" x2="{L+pw}" y1="{Y(hi):.1f}" y2="{Y(hi):.1f}"/><line class="edge" x1="{L}" x2="{L+pw}" y1="{Y(lo):.1f}" y2="{Y(lo):.1f}"/>')
    s.append(f'<text class="axs" x="{L+6}" y="{Y(hi)+14:.1f}">{band_lab}</text>')
    for i, v in enumerate(vals[:-1]):
        s.append(f'<circle class="dot" cx="{X(i):.1f}" cy="{Y(v):.1f}" r="2.6"/>')
    if avg:
        a = [sum(vals[max(0, i-6):i+1]) / len(vals[max(0, i-6):i+1]) for i in range(n)]
        s.append('<polyline class="line" points="' + " ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(a)) + '"/>')
    tx, ty = X(n-1), Y(vals[-1])
    s.append(f'<line class="leader" x1="{tx:.1f}" x2="{tx:.1f}" y1="{T-10}" y2="{ty-6:.1f}"/>')
    s.append(f'<text class="lab" x="{tx+2:.1f}" y="{T-14}" text-anchor="end">{today_lab}</text>')
    s.append(f'<circle class="mark" cx="{tx:.1f}" cy="{ty:.1f}" r="5.5"/>')
    for i, lab in xlabels:
        anchor = "end" if i == n-1 else "middle"
        s.append(f'<text class="ax" x="{X(i)+(4 if i == n-1 else 0):.1f}" y="{H-4}" text-anchor="{anchor}">{lab}</text>')
    s.append('</svg>')
    return "".join(s)

def spark(vals, lo, hi, ymin, ymax, mcls, W=132, H=34):
    n = len(vals)
    X = lambda i: 4 + i * (W - 10) / (n - 1)
    Y = lambda v: 3 + sc(v, ymin, ymax, H - 6, 0)
    s = [f'<svg class="chart {mcls}" viewBox="0 0 {W} {H}" aria-hidden="true" style="max-width:{W}px">',
         f'<rect class="bandr" x="0" y="{Y(hi):.1f}" width="{W}" height="{Y(lo)-Y(hi):.1f}" rx="2"/>',
         '<polyline class="thin" points="' + " ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(vals)) + '"/>',
         f'<circle class="mark" cx="{X(n-1):.1f}" cy="{Y(vals[-1]):.1f}" r="4"/></svg>']
    return "".join(s)

def strip(value, lo, hi, smin, smax, mcls, W=200, H=18):
    """band strip: a personal band on a shared scale with today's marker"""
    X = lambda v: sc(max(smin, min(smax, v)), smin, smax, 6, W - 6)
    return (f'<svg class="chart {mcls}" viewBox="0 0 {W} {H}" aria-hidden="true">'
            f'<line class="grid" x1="0" x2="{W}" y1="{H/2}" y2="{H/2}"/>'
            f'<rect class="bandr" x="{X(lo):.1f}" y="3" width="{X(hi)-X(lo):.1f}" height="{H-6}" rx="2"/>'
            f'<line class="edge" x1="{X(lo):.1f}" x2="{X(lo):.1f}" y1="2" y2="{H-2}" style="stroke-dasharray:none"/>'
            f'<line class="edge" x1="{X(hi):.1f}" x2="{X(hi):.1f}" y1="2" y2="{H-2}" style="stroke-dasharray:none"/>'
            f'<circle class="mark" cx="{X(value):.1f}" cy="{H/2}" r="5.5"/></svg>')

def small_multiple(vals, lo, hi, ymin, ymax, mcls, label_html, today_txt, W=340, H=64, xlabels=None):
    L, R, T, B = 2, 2, 6, 16 if xlabels else 4
    pw, ph = W - L - R, H - T - B
    n = len(vals)
    X = lambda i: L + (i + .5) * pw / n
    Y = lambda v: T + sc(v, ymin, ymax, ph, 0)
    s = [f'<div class="sm"><div style="display:flex;justify-content:space-between;align-items:baseline;font-size:13px;margin-bottom:2px">{label_html}<span class="num" style="font-weight:650">{today_txt}</span></div>',
         f'<svg class="chart {mcls}" viewBox="0 0 {W} {H}" aria-hidden="true">',
         f'<rect class="bandr" x="{L}" y="{Y(hi):.1f}" width="{pw}" height="{Y(lo)-Y(hi):.1f}"/>',
         f'<line class="edge" x1="{L}" x2="{L+pw}" y1="{Y(hi):.1f}" y2="{Y(hi):.1f}"/><line class="edge" x1="{L}" x2="{L+pw}" y1="{Y(lo):.1f}" y2="{Y(lo):.1f}"/>',
         '<polyline class="thin" points="' + " ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(vals)) + '"/>']
    for i, v in enumerate(vals[:-1]):
        s.append(f'<circle class="dot" cx="{X(i):.1f}" cy="{Y(v):.1f}" r="2.2" style="opacity:.8"/>')
    s.append(f'<circle class="mark" cx="{X(n-1):.1f}" cy="{Y(vals[-1]):.1f}" r="4.5"/>')
    if xlabels:
        for i, lab in xlabels:
            s.append(f'<text class="ax" x="{X(i):.1f}" y="{H-3}" text-anchor="{"end" if i == n-1 else "middle"}">{lab}</text>')
    s.append('</svg></div>')
    return "".join(s)

def threshold_scale(score):
    W, H = 340, 34
    X = lambda v: sc(v, 0, 100, 2, W - 2)
    segs = [(0, 50, "Rustig aan"), (50, 75, "Matig"), (75, 100, "Gereed")]
    s = [f'<svg class="chart thresh m-ink" viewBox="0 0 {W} {H}" aria-hidden="true">']
    for a, b, lab in segs:
        s.append(f'<rect class="bandr" x="{X(a)+1:.1f}" y="4" width="{X(b)-X(a)-2:.1f}" height="8" rx="2"/>')
        s.append(f'<text class="ax" x="{(X(a)+X(b))/2:.1f}" y="30" text-anchor="middle">{lab}</text>')
    for t in (50, 75):
        s.append(f'<text class="ax" x="{X(t):.1f}" y="30" text-anchor="middle" style="font-size:10px"></text>')
    s.append(f'<rect class="slotfill" x="{X(50)+1:.1f}" y="4" width="{X(score)-X(50)-1:.1f}" height="8" rx="2" style="fill:var(--ink)"/>')
    s.append(f'<circle class="inkmark" cx="{X(score):.1f}" cy="8" r="6.5"/></svg>')
    return "".join(s)

# ---------------- data (invented) ----------------
random.seed(7)
hrv28 = [61, 58, 64, 60, 57, 63, 66, 59, 62, 60, 55, 61, 65, 63, 58, 60, 62, 57, 61, 64, 60, 56, 59, 62, 54, 50, 47, 46]
xl28 = [(1, "27 okt"), (8, "3 nov"), (15, "10 nov"), (22, "17 nov")]
sleep14 = [78, 82, 75, 80, 84, 77, 79, 81, 73, 80, 76, 72, 69, 64]
rhr14 = [50, 51, 50, 49, 51, 52, 50, 50, 51, 50, 52, 53, 54, 55]
bb14 = [74, 80, 70, 76, 82, 72, 75, 78, 66, 74, 68, 63, 58, 52]
hrv14 = hrv28[-14:]
xl14 = [(0, "9 nov"), (7, "16 nov"), (13, "vannacht")]

LAB = lambda mcls, shape, name: f'<span style="display:inline-flex;align-items:center;gap:6px;font-weight:600"><i class="mk {shape} {mcls}"></i>{name}</span>'

# ======================= TODAY =======================
def today():
    nav = f'''<header class="nav"><div><h1>Vandaag</h1><p class="sub">zaterdag 22 november</p></div>
      <a class="iconbtn set" href="#" aria-label="Instellingen">{icon("settings")}</a></header>'''
    call = f'''<section class="module call" aria-labelledby="call-h">
      <div class="kicker"><span class="meter" aria-hidden="true"><i class="on"></i><i class="on"></i><i></i><i></i></span>Rustige dag <span class="muted" style="font-weight:500">· advies</span></div>
      <h2 id="call-h">Beweeg vandaag, maar hou het rustig.</h2>
      <ul class="reasons">
        <li><i class="mk ci m-hrv"></i><span><b>HRV 46 ms</b>, onder je normaal (52–71)</span></li>
        <li><i class="mk ba m-load"></i><span><b>Basketbal gisteren</b> was zwaar: 38 min in zone&nbsp;4–5</span></li>
        <li><i class="mk sq m-ink" style="border-radius:50%;background:none;border:2px solid var(--ink);width:10px;height:10px"></i><span><b>Rechterkuit</b> nog stijf sinds donderdag</span></li>
      </ul>
      <a class="why" href="day.html"><span>Waarom: gereedheid <span class="num">66</span> en afgelopen nacht</span><span class="chev">›</span></a>
    </section>'''
    def ro(mcls, shape, name, val, unit, word, arrow, vals, lo, hi, ymin, ymax):
        return f'''<a class="readout" href="day.html"><span class="lab"><i class="mk {shape} {mcls}"></i>{name}</span>
          <span class="val num">{val}<span class="unit">{unit}</span></span>
          <span class="word"><span class="dir" aria-hidden="true">{arrow}</span><b>{word}</b></span>
          {spark(vals, lo, hi, ymin, ymax, mcls)}</a>'''
    readouts = f'''<section class="sec" aria-labelledby="ro-h"><div class="sec-h"><h2 id="ro-h">Afgelopen nacht · tegen je normaal</h2></div>
      <div class="module flush"><div class="readouts">
        {ro("m-sleep","sq","Slaap","64","score","onder normaal","▼",sleep14[-7:],68,86,55,92)}
        {ro("m-hrv","ci","HRV","46","ms","onder normaal","▼",hrv14[-7:],52,71,40,75)}
        {ro("m-rhr","di","Rusthartslag","55","bpm","iets boven normaal","▲",rhr14[-7:],48,54,44,58)}
        {ro("m-bb","tr","Body Battery","52","bij wakker","onder normaal","▼",bb14[-7:],58,84,40,90)}
      </div>
      <p class="foot" style="padding:10px 16px;border-top:1px solid var(--hair)">Lijn = 7 nachten. Grijze baan = jouw normaal (28 dagen). Stip = vannacht.</p></div></section>'''
    checkin = f'''<section class="sec" aria-labelledby="ci-h"><div class="sec-h"><h2 id="ci-h">Jouw ochtend</h2><a href="#">Alles tonen</a></div>
      <div class="module">
        <p class="q">Hoeveel energie heb je?</p>
        <div class="seg" role="radiogroup" aria-label="Energie"><span>Leeg</span><span>Moe</span><span class="sel">Oké</span><span>Fris</span><span>Top</span></div>
        <p class="q" style="margin-top:16px">Rechterkuit · stijf <span class="muted" style="font-weight:500">sinds do</span></p>
        <div class="seg four"><span class="sel">Beter</span><span>Hetzelfde</span><span>Slechter</span><span>Weg</span></div>
        <a class="btn" href="#">Check-in opslaan (2 antwoorden)</a>
      </div></section>'''
    journal = f'''<section class="sec" aria-labelledby="jr-h"><div class="sec-h"><h2 id="jr-h">Dagboek · gisteravond</h2><a href="#">Dagboek ›</a></div>
      <div class="module">
        <p class="small" style="margin-bottom:12px">Na basketbal: deed je nog iets voor je herstel?</p>
        <div class="chips"><span class="chip on">Rekken</span><span class="chip">Foamrollen</span><span class="chip">Sauna</span><span class="chip">Alcohol</span><span class="chip">Laat gegeten</span></div>
        <p class="foot" style="margin-top:10px">Wordt meteen bewaard. Je ziet later in Wat werkt wat het doet.</p>
      </div></section>'''
    hr = [100,112,124,131,136,140,150,162,171,158,149,166,178,169,155,160,174,181,163,150,158,170,176,165,148]
    W, H = 112, 44
    pts = " ".join(f"{sc(i,0,len(hr)-1,2,W-2):.1f},{sc(v,95,190,H-2,2):.1f}" for i, v in enumerate(hr))
    hrsvg = f'<svg class="chart m-rhr" viewBox="0 0 {W} {H}" aria-hidden="true"><rect class="zoneband" x="0" y="{sc(174,95,190,H-2,2):.1f}" width="{W}" height="{sc(157,95,190,H-2,2)-sc(174,95,190,H-2,2):.1f}"/><polyline class="thin" points="{pts}"/></svg>'
    workout = f'''<section class="sec" aria-labelledby="wk-h"><div class="sec-h"><h2 id="wk-h">Laatste training</h2><a href="#">Alle ›</a></div>
      <a class="module" href="workout.html" style="display:block">
        <div class="wk"><div><p style="font-weight:650;display:flex;align-items:center;gap:8px"><i class="mk ba m-load"></i>Basketbal</p>
          <p class="foot">vr 21 nov · 19:30 · <span class="num">1:32</span> · gem. <span class="num">148</span> bpm</p></div>{hrsvg}</div>
        <p class="small" style="margin-top:10px;padding-top:10px;border-top:1px solid var(--hair)">Vanochtend: HRV <b class="num">15 ms</b> lager dan de ochtend ervoor. Ochtend 2 volgt morgen.</p>
      </a></section>'''
    body = f'''<section class="sec" aria-labelledby="bd-h"><div class="sec-h"><h2 id="bd-h">Lichaam</h2></div>
      <a class="module bodymini" href="#">{bodysvg()}<div><p style="font-weight:650">2 plekken gemarkeerd</p>
        <p class="foot">Ergst: rechterkuit, stijf (matig). Linkerknie: beter sinds dinsdag.</p></div></a></section>'''
    main = f'<div class="cols wide-l"><div class="col"><div style="order:1">{call}</div><div style="order:3">{checkin}</div><div style="order:6">{journal}</div></div><div class="col"><div style="order:2">{readouts}</div><div style="order:4">{workout}</div><div style="order:5">{body}</div></div></div>'
    return shell("Vandaag", "today", nav, main, "GarminCoach v2 instrument concept: Vandaag")

def bodysvg():
    return '''<svg class="chart" viewBox="0 0 76 120" aria-hidden="true" style="max-width:76px">
      <g fill="var(--band)" stroke="var(--edge)" stroke-width="1">
      <circle cx="38" cy="12" r="9"/><rect x="24" y="24" width="28" height="40" rx="9"/>
      <rect x="12" y="26" width="9" height="36" rx="4.5"/><rect x="55" y="26" width="9" height="36" rx="4.5"/>
      <rect x="25" y="64" width="11" height="52" rx="5.5"/><rect x="40" y="64" width="11" height="52" rx="5.5"/></g>
      <circle cx="45.5" cy="98" r="5.5" fill="var(--ink)" stroke="var(--surface)" stroke-width="2"/>
      <circle cx="30.5" cy="78" r="4.5" fill="none" stroke="var(--ink)" stroke-width="2"/></svg>'''

# ======================= DAY =======================
def day():
    nav = f'''<header class="nav"><div><h1>Za 22 nov</h1><p class="sub">Gereedheid en afgelopen nacht</p></div>
      <div style="display:flex;gap:8px"><a class="iconbtn" href="#" aria-label="Vorige dag">‹</a><a class="iconbtn" href="#" aria-label="Volgende dag" style="opacity:.4">›</a></div></header>'''
    F = [("m-sleep","sq","Slaap",64,30,"score",19.2,"onder normaal","▼",68,86,50,100,"64"),
         ("m-hrv","ci","HRV",46,25,"ms",16.4,"onder normaal","▼",52,71,36,82,"46"),
         ("m-rhr","di","Rusthartslag",55,20,"bpm",12.4,"iets boven normaal","▲",48,54,42,60,"55"),
         ("m-bb","tr","Body Battery",52,15,"",7.8,"onder normaal","▼",58,84,30,100,"52"),
         ("m-load","ba","Belasting",1.18,10,"",10.0,"binnen veilig bereik","●",0.8,1.3,0.4,1.8,"1,18")]
    slots = "".join(f'<div class="slot {m}" style="flex:{w}"><i style="width:{p/w*100:.0f}%"></i></div>' for m,_,_,_,w,_,p,*_ in F)
    slotlab = "".join(f'<span style="flex:{w}"><b class="num">{nl(p)}</b>/{w}</span>' for m,_,_,_,w,_,p,*_ in F)
    rows = "".join(f'''<li class="brow"><span class="l"><i class="mk {sh} {m}"></i>{name}</span>
        <span class="v num">{vt}<span class="unit">{u}</span><span class="pts">{nl(p)}/{w}</span></span>
        <span class="strip">{strip(v,lo,hi,smin,smax,m)}</span><span class="w"><span class="dir">{ar}</span> <b>{word}</b></span></li>'''
        for m,sh,name,v,w,u,p,word,ar,lo,hi,smin,smax,vt in F)
    readiness = f'''<section class="sec" aria-labelledby="rd-h"><div class="sec-h"><h2 id="rd-h">Gereedheid · onze score, niet die van Garmin</h2></div>
      <div class="module flush">
        <div style="padding:16px">
          <p class="takeaway">66 van 100: matig. Slaap en HRV kosten de meeste punten; je belasting is in orde.</p>
          <div class="score" style="margin-top:14px"><span class="big num">66</span><span class="of">/100</span><span class="bandword"><b>Matig</b>50–74</span></div>
          {threshold_scale(66)}
          <div class="slots" aria-hidden="true">{slots}</div>
          <div class="slotlab" aria-hidden="true">{slotlab}</div>
          <p class="foot" style="margin-top:8px">Elk vak is het maximum van die factor. Gevuld = de punten die je vandaag haalt. Samen 66.</p>
        </div>
        <ul class="hairlist" style="border-top:1px solid var(--hair)">{rows}</ul>
        <p class="note" style="border-top:1px solid var(--hair)">Baan = jouw normaal over 28 dagen; belasting: veilig bereik 0,8–1,3. Tik een rij voor de rekensom.</p>
      </div></section>'''
    chart = band_chart(hrv28, 52, 71, 36, 76, [40, 52, 71], xl28, "m-hrv", "vannacht 46 ms", "jouw normaal 52–71")
    hrvsec = f'''<section class="sec" aria-labelledby="hv-h"><div class="sec-h"><h2 id="hv-h">HRV · 28 nachten</h2></div>
      <div class="module">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;margin-bottom:12px;flex-wrap:wrap"><span class="ranges" role="radiogroup" aria-label="Periode"><span>7 d</span><span class="sel">4 w</span><span>3 m</span><span>1 j</span></span></div>
        <p class="takeaway">HRV ligt <span class="hl">3 nachten</span> op rij onder je normaal. Vannacht 46&nbsp;ms, je laagste in 4 weken.</p>
        <div style="margin-top:12px">{chart}</div>
        <p class="foot" style="margin-top:6px;display:flex;gap:14px;flex-wrap:wrap"><span style="display:inline-flex;gap:6px;align-items:center"><svg width="18" height="6" aria-hidden="true"><line x1="0" x2="18" y1="3" y2="3" style="stroke:var(--hrv);stroke-width:2.5"/></svg>7-daggemiddelde</span><span style="display:inline-flex;gap:6px;align-items:center"><i class="mk ci m-hrv" style="opacity:.5;width:6px;height:6px"></i>per nacht</span></p>
        <p class="foot" style="margin-top:8px">Waarom telt dit? Een lagere HRV dan normaal betekent vaak dat je lichaam nog herstelt, bijvoorbeeld na een zware training of slecht slapen.</p>
      </div></section>'''
    sm = f'''<section class="sec" aria-labelledby="sm-h"><div class="sec-h"><h2 id="sm-h">Afgelopen 14 nachten, onder elkaar</h2></div>
      <div class="module" style="display:flex;flex-direction:column;gap:12px">
        <p class="takeaway" style="font-size:15px">Slaap en Body Battery zakten sinds woensdag; je rusthartslag steeg 5&nbsp;bpm in 5 nachten.</p>
        {small_multiple(sleep14,68,86,55,92,"m-sleep",LAB("m-sleep","sq","Slaap"),"64")}
        {small_multiple(rhr14,48,54,44,58,"m-rhr",LAB("m-rhr","di","Rusthartslag"),"55 bpm")}
        {small_multiple(bb14,58,84,40,90,"m-bb",LAB("m-bb","tr","Body Battery bij wakker worden"),"52",xlabels=xl14)}
      </div></section>'''
    main = f'<div class="cols wide-r"><div class="col"><div style="order:1">{readiness}</div></div><div class="col"><div style="order:2">{hrvsec}</div><div style="order:3">{sm}</div></div></div>'
    return shell("Dagdetails", "days", nav, main, "GarminCoach v2 instrument concept: Dagdetails")

# ======================= WORKOUT =======================
def workout():
    nav = f'''<header class="nav"><div><a class="back" href="#">‹ Trainingen</a><h1 style="display:flex;align-items:center;gap:10px"><i class="mk ba m-load" style="height:24px;width:7px"></i>Basketbal</h1><p class="sub">dinsdag 18 nov · 19:30–21:02</p></div></header>'''
    recap = f'''<div class="module"><p class="takeaway">Je zwaarste basketbal van de laatste 5: 38 min in zone&nbsp;4–5, normaal is dat 28. Twee ochtenden later was je hersteld.</p></div>'''
    stats = f'''<div class="module flush"><div class="stats">
      <div class="stat"><p class="k">Duur</p><p class="v num">1:32</p></div>
      <div class="stat"><p class="k">Gem. hartslag</p><p class="v num">148<span class="unit">bpm</span></p></div>
      <div class="stat"><p class="k">Max</p><p class="v num">187<span class="unit">bpm</span></p></div>
      <div class="stat"><p class="k">Trainingseffect</p><p class="v num">3,8<span class="unit">aeroob</span></p></div>
    </div></div>'''
    # HR series
    random.seed(3)
    hr = []
    for m in range(93):
        if m < 12: base = 98 + m * 3.4
        elif m < 47: base = 146 + 14 * math.sin(m / 2.1)
        elif m < 52: base = 128
        else: base = 154 + 17 * math.sin(m / 1.7) + (m - 52) * 0.12
        hr.append(base + random.uniform(-5, 5))
    hr[71] = 187
    W, H, L, R, T, B = 340, 190, 2, 30, 18, 20
    pw, ph = W - L - R, H - T - B
    X = lambda i: L + i * pw / 92
    Y = lambda v: T + sc(v, 90, 195, ph, 0)
    s = [f'<svg class="chart m-rhr" viewBox="0 0 {W} {H}" role="img" aria-label="Hartslag tijdens de training">']
    zones = [(90, 120, "Z1"), (120, 139, "Z2"), (139, 157, "Z3"), (157, 175, "Z4"), (175, 195, "Z5")]
    for k, (a, b, lab) in enumerate(zones):
        if k >= 3:
            s.append(f'<rect class="zoneband" x="{L}" y="{Y(b):.1f}" width="{pw}" height="{Y(a)-Y(b):.1f}"/>')
        s.append(f'<line class="grid" x1="{L}" x2="{L+pw}" y1="{Y(a):.1f}" y2="{Y(a):.1f}"/>')
        s.append(f'<text class="{"axs" if k>=3 else "ax"}" x="{W-2}" y="{(Y(a)+Y(b))/2+4:.1f}" text-anchor="end">{lab}</text>')
    s.append('<polyline class="thin" style="stroke-width:1.75" points="' + " ".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(hr)) + '"/>')
    s.append(f'<circle class="mark" cx="{X(71):.1f}" cy="{Y(187):.1f}" r="4.5"/><text class="lab" x="{X(71)-8:.1f}" y="{Y(187)-2:.1f}" text-anchor="end">max 187</text>')
    s.append(f'<text class="ax" x="{X(49):.1f}" y="{Y(104):.1f}" text-anchor="middle">rust</text>')
    for m in (0, 30, 60, 90):
        s.append(f'<text class="ax" x="{X(m):.1f}" y="{H-4}" text-anchor="{"start" if m==0 else "middle"}">{m} min</text>')
    s.append('</svg>')
    hrchart = "".join(s)
    zl = [("Zone 1", "< 120", 12, False), ("Zone 2", "120–138", 18, False), ("Zone 3", "139–156", 24, False), ("Zone 4", "157–174", 29, True), ("Zone 5", "175+", 9, True)]
    zrows = "".join(f'<div class="zone{" hot" if hot else ""}"><span class="zl"><b>{z}</b> {r}</span><span><span class="bar" style="display:block;width:{mins/29*100:.0f}%"></span></span><span class="zv num">{mins} min</span></div>' for z, r, mins, hot in zl)
    hrsec = f'''<section class="sec" aria-labelledby="hr-h"><div class="sec-h"><h2 id="hr-h">Hartslag</h2></div>
      <div class="module"><p class="takeaway">Na de rust ging je harder: de meeste tijd in zone&nbsp;4–5 viel in de tweede helft.</p>
      <div style="margin-top:12px">{hrchart}</div>
      <p class="q" style="margin:16px 0 8px">Tijd per zone</p><div class="zones">{zrows}</div>
      <p class="foot" style="margin-top:8px">Zones uit je Garmin-instellingen. Gekleurde balken = zone&nbsp;4–5, de zware minuten.</p></div></section>'''
    # mornings after
    M = [("m-hrv","ci","HRV","ms",[63,49,60],52,71,40,80),
         ("m-rhr","di","Rusthartslag","bpm",[50,56,51],48,54,44,58),
         ("m-sleep","sq","Slaap","",[82,66,80],68,86,55,95),
         ("m-bb","tr","Body Battery","",[80,55,77],58,84,40,95)]
    def mrow(m, sh, name, u, v, lo, hi, ymin, ymax, first):
        W, H = 220, 58 if first else 44
        T = 28 if first else 14
        X = [30, 110, 190]
        Y = lambda q: T + sc(q, ymin, ymax, H - T - 4, 0)
        g = [f'<svg class="chart {m}" viewBox="0 0 {W} {H}" aria-hidden="true">',
             f'<rect class="bandr" x="0" y="{Y(hi):.1f}" width="{W}" height="{Y(lo)-Y(hi):.1f}" rx="2"/>',
             '<polyline class="thin" style="stroke-dasharray:4 3" points="' + " ".join(f"{X[i]},{Y(q):.1f}" for i, q in enumerate(v)) + '"/>']
        if first:
            for i, lab in enumerate(["voor", "ochtend 1", "ochtend 2"]):
                g.append(f'<text class="ax" x="{X[i]}" y="10" text-anchor="middle">{lab}</text>')
        for i, q in enumerate(v):
            out = q < lo or q > hi
            g.append(f'<circle class="{"mark" if out else "mark"}" cx="{X[i]}" cy="{Y(q):.1f}" r="{5.5 if out else 4}"/>')
            g.append(f'<text class="lab" x="{X[i]}" y="{Y(q)-8:.1f}" text-anchor="middle" style="font-size:11px">{q}</text>')
        g.append('</svg>')
        return f'<li style="display:grid;grid-template-columns:110px 1fr;gap:8px;align-items:center;padding:2px 0"><span style="font-size:13px;display:flex;align-items:center;gap:6px;font-weight:600"><i class="mk {sh} {m}"></i>{name}</span>{"".join(g)}</li>'
    mrows = "".join(mrow(*r, first=(i == 0)) for i, r in enumerate(M))
    morn = f'''<section class="sec" aria-labelledby="mo-h"><div class="sec-h"><h2 id="mo-h">De ochtenden erna</h2></div>
      <div class="module"><p class="takeaway">Ochtend 1 lagen alle vier buiten je normaal. Ochtend 2 was alles terug binnen je normaal.</p>
      <ul style="margin-top:8px">{mrows}</ul>
      <p class="foot" style="margin-top:6px">Grijze baan = jouw normaal (28 dagen). Grote stip = buiten je normaal.</p></div></section>'''
    cmp = f'''<section class="sec" aria-labelledby="cm-h"><div class="sec-h"><h2 id="cm-h">Vergeleken met eerdere basketbal</h2><a href="#">Alle 18</a></div>
      <div class="module flush"><p class="note" style="font-size:15px;color:var(--ink);font-weight:600">Meer zware minuten, en je HRV zakte meer dan na de vorige vier.</p>
      <table class="tbl num"><thead><tr><th>Sessie</th><th>Duur</th><th>Gem.</th><th>Z4–5</th><th>HRV erna</th></tr></thead><tbody>
      <tr class="me"><td>di 18 nov</td><td>1:32</td><td>148</td><td>38 m</td><td>−12 ms</td></tr>
      <tr><td>do 13 nov</td><td>1:28</td><td>144</td><td>31 m</td><td>−8 ms</td></tr>
      <tr><td>di 11 nov</td><td>1:30</td><td>141</td><td>27 m</td><td>−5 ms</td></tr>
      <tr><td>do 6 nov</td><td>1:15</td><td>139</td><td>22 m</td><td>−3 ms</td></tr>
      <tr><td>di 4 nov</td><td>1:31</td><td>146</td><td>33 m</td><td>−9 ms</td></tr></tbody></table></div></section>'''
    main = f'<div class="stack" style="margin-bottom:20px"><div>{recap}</div>{stats}</div><div class="cols"><div class="col"><div style="order:1">{hrsec}</div></div><div class="col"><div style="order:2">{morn}</div><div style="order:3">{cmp}</div></div></div>'
    return shell("Training", "workouts", nav, main, "GarminCoach v2 instrument concept: Training")

# ======================= WHAT WORKS =======================
def effgauge(sd, mcls, W=118, H=26):
    X = lambda v: sc(max(-1.6, min(1.6, v)), -1.6, 1.6, 6, W - 6)
    return (f'<svg class="chart {mcls}" viewBox="0 0 {W} {H}" aria-hidden="true">'
            f'<rect class="bandr" x="{X(-0.5):.1f}" y="6" width="{X(0.5)-X(-0.5):.1f}" height="{H-12}" rx="2"/>'
            f'<line class="zero" x1="{X(0):.1f}" x2="{X(0):.1f}" y1="2" y2="{H-2}"/>'
            f'<line style="stroke:var(--m);stroke-width:2.5" x1="{X(0):.1f}" x2="{X(sd):.1f}" y1="{H/2}" y2="{H/2}"/>'
            f'<circle class="mark" cx="{X(sd):.1f}" cy="{H/2}" r="5.5"/></svg>')

def whatworks():
    nav = f'''<header class="nav"><div><h1>Wat werkt</h1><p class="sub">Wat er de ochtend erna met jou gebeurt</p></div>
      <a class="iconbtn set" href="#" aria-label="Instellingen">{icon("settings")}</a></header>'''
    filt = '<div class="chips" style="margin-bottom:16px"><span class="chip on">Alles</span><span class="chip">Trainingen</span><span class="chip">Dagboek</span></div>'
    E = [("Na alcohol: HRV 7,4 ms lager", "m-hrv", "ci", -1.1, "duidelijk", "teken van belasting", "9 keer", "8 van 9 lager", "Dagboek", True),
         ("Na basketbal: rusthartslag 3,2 bpm hoger", "m-rhr", "di", -0.8, "duidelijk", "teken van belasting", "18 keer", "14 van 18", "Training", False),
         ("Na yoga: HRV 4,1 ms hoger", "m-hrv", "ci", 0.7, "duidelijk", "goed teken", "12 keer", "9 van 12", "Training", False),
         ("Avondtraining: slaapscore 5 lager dan na ochtendtraining", "m-sleep", "sq", -0.6, "duidelijk", "teken van belasting", "11 + 8 keer", "", "Tijdstip", False),
         ("Na sauna: slaapscore 3 hoger", "m-sleep", "sq", 0.3, "klein", "nog geen duidelijk effect", "7 keer", "", "Dagboek", False)]
    def row(t, m, sh, sd, size, val, n, cons, kind, open_):
        arrow = "▲" if sd > 0 else "▼"
        return f'''<li class="eff{" open" if open_ else ""}"><span class="t">{t}</span>{effgauge(sd, m)}
          <span class="meta"><span class="tag"><i class="mk {sh} {m}"></i>{kind}</span><span><b>{size}</b> · {val}</span><span class="num">{n}{" · " + cons if cons else ""}</span></span></li>'''
    rows = "".join(row(*e) for e in E)
    # strip plot detail for alcohol
    random.seed(11)
    W, H = 340, 172
    X = lambda v: sc(v, -22, 16, 8, W - 8)
    after = [-13, -10, -9, -8.5, -7, -6, -5.5, -4, 3]
    others = [random.gauss(0.9, 5.2) for _ in range(61)]
    s = [f'<svg class="chart m-hrv" viewBox="0 0 {W} {H}" role="img" aria-label="HRV-verschil na alcohol en op andere ochtenden">',
         f'<rect class="bandr" x="{X(-6.5):.1f}" y="20" width="{X(6.5)-X(-6.5):.1f}" height="124" rx="3"/>',
         f'<text class="axs" x="{X(0):.1f}" y="13" text-anchor="middle">je normale schommeling ±6,5</text>',
         f'<line class="zero" x1="{X(0):.1f}" x2="{X(0):.1f}" y1="20" y2="144"/>']
    s.append(f'<text class="lab" x="8" y="38">Na alcohol · 9 ochtenden</text>')
    for v in after:
        s.append(f'<circle class="dot" style="opacity:.8" cx="{X(v):.1f}" cy="{60 + random.uniform(-6,6):.1f}" r="4.5"/>')
    s.append(f'<line style="stroke:var(--ink);stroke-width:3" x1="{X(-7.4):.1f}" x2="{X(-7.4):.1f}" y1="48" y2="74"/><text class="lab" x="{X(-7.4)-6:.1f}" y="88" text-anchor="end">gem. −7,4 ms</text>')
    s.append(f'<text class="ax" x="8" y="112" style="fill:var(--ink2);font-weight:600">Zonder alcohol · 61 ochtenden</text>')
    for v in others:
        s.append(f'<circle class="ghost" cx="{X(max(-21, min(15, v))):.1f}" cy="{130 + random.uniform(-5,5):.1f}" r="2.6"/>')
    s.append(f'<line style="stroke:var(--ink2);stroke-width:2" x1="{X(0.9):.1f}" x2="{X(0.9):.1f}" y1="120" y2="140"/>')
    for t in (-20, -10, 0, 10):
        s.append(f'<text class="ax" x="{X(t):.1f}" y="{H-6}" text-anchor="middle">{"+" if t>0 else ""}{nl(t,0)} ms</text>')
    s.append('</svg>')
    detail = f'''<section class="sec" aria-labelledby="dt-h"><div class="sec-h"><h2 id="dt-h">Na alcohol · het bewijs</h2></div>
      <div class="module detail">
        <p class="takeaway">8 van de 9 keer lag je HRV de ochtend na alcohol lager dan je 7-daggemiddelde, gemiddeld 7,4 ms.</p>
        {"".join(s)}
        <p class="foot">Elke stip is één ochtend: het verschil met je 7-daggemiddelde. Grijze baan = hoeveel je HRV normaal schommelt (±6,5 ms). Na alcohol valt het gemiddelde erbuiten: daarom “duidelijk”.</p>
        <p class="foot" style="border-top:1px solid var(--hair);padding-top:10px">Samenhang, geen bewijs. Andere dingen kunnen meespelen: alcohol valt vaak op een laat weekend.</p>
      </div></section>'''
    lst = f'''<section class="sec" aria-labelledby="ef-h"><div class="sec-h"><h2 id="ef-h">5 patronen met genoeg gegevens</h2></div>
      <div class="module flush"><ul class="hairlist">{rows}</ul>
      <p class="note" style="border-top:1px solid var(--hair)">Nog 3 patronen hebben gegevens nodig. Dichtstbij: koude douche, 3 van 5 keer.</p></div>
      <p class="foot" style="padding:0 4px">Schaal: midden = je normaal; baan = klein verschil (minder dan een halve normale schommeling). Vergeleken met ochtenden zonder.</p></section>'''
    main = f'{filt}<div class="cols"><div class="col"><div style="order:1">{lst}</div></div><div class="col"><div style="order:2">{detail}</div></div></div>'
    return shell("Wat werkt", "works", nav, main, "GarminCoach v2 instrument concept: Wat werkt")

os.makedirs(OUT, exist_ok=True)
for name, fn in [("today", today), ("day", day), ("workout", workout), ("whatworks", whatworks)]:
    with open(os.path.join(OUT, name + ".html"), "w") as f:
        f.write(fn())
print("ok")
