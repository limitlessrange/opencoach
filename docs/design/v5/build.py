#!/usr/bin/env python3
"""Build the v5 colour-round mocks (directions.md). Synthetic data only: zondag 22 november 2026, a Rustige dag.
Run: python3 -I build.py  ->  tokens.css + <dir>-today.html, <dir>-herstel.html, <dir>-dagen.html, a-today-{flare,pulse}.html, index.html
Same content, IA and type as v4 / the current app (tabs Vandaag · Coach · Eten · Week · Verloop); only colour roles differ."""
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from tokens import TOKENS, DAYWORD, css  # noqa: E402

CAIRN = ('<path d="M3.5 20.25C2.2 20.25 2 17.95 3.2 16.75 4.6 15.45 8.6 15.15 12.5 15.25 16.6 15.35 20.2 15.75 21.2 17.15 22 18.35 21.4 20.25 20 20.25Z"/>'
         '<path d="M6 14.35C4.7 14.35 4.5 12.35 5.5 11.35 6.6 10.25 9 9.95 11.2 10.05 13.6 10.15 15.9 10.55 16.4 11.75 16.9 13.15 16.3 14.35 15.1 14.35Z"/>'
         '<path d="M9.6 9.15C8.5 9.15 8.4 7.75 9.3 6.95 10.4 6.05 12.6 5.65 14.6 5.85 16.3 6.05 17.5 6.65 17.4 7.75 17.3 8.75 16.6 9.15 15.6 9.15Z"/>')
S = 'fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"'
ICON = {
    'vandaag': f'<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">{CAIRN}</svg>',
    'coach': f'<svg viewBox="0 0 24 24" {S}><path d="M4 5h16v11H10l-4 3v-3H4z"/><path d="M8 9h8M8 12h5"/></svg>',
    'eten': f'<svg viewBox="0 0 24 24" {S}><path d="M7 3v8M5 3v5a2 2 0 0 0 4 0V3M7 11v10M16 21V3c-2 1.5-3 4-3 8h3"/></svg>',
    'week': f'<svg viewBox="0 0 24 24" {S}><rect x="4" y="5" width="16" height="15" rx="2"/><path d="M4 10h16M9 3v4M15 3v4M8 14h2M12 14h2M16 14h0M8 17h2"/></svg>',
    'verloop': f'<svg viewBox="0 0 24 24" {S}><path d="M3 4v16h18M6 15l4-5 4 3 6-7"/></svg>',
}
TABS = [('vandaag', 'Vandaag'), ('coach', 'Coach'), ('eten', 'Eten'), ('week', 'Week'), ('verloop', 'Verloop')]
CHEV = '<svg class="chev" viewBox="0 0 8 13" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true"><path d="M1.5 1.5 6.5 6.5 1.5 11.5"/></svg>'
BACK = '<svg viewBox="0 0 11 18" fill="none" stroke="currentColor" stroke-width="2.2" aria-hidden="true"><path d="M9 2 2 9l7 7"/></svg>'
SYNC = '<svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true"><path d="M13.5 8a5.5 5.5 0 1 1-1.7-4"/><path d="M12.2 1.2v3.2H9"/></svg>'
BALL = f'<svg viewBox="0 0 24 24" {S}><circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3v18M5.6 5.6c3 2.6 3 10.2 0 12.8M18.4 5.6c-3 2.6-3 10.2 0 12.8"/></svg>'
SPARK = f'<svg viewBox="0 0 24 24" {S}><path d="M4 5h16v11H10l-4 3v-3H4z"/></svg>'
LEVEL = dict(rust=1, rustig=2, gewoon=3, goed=4)


def stair(level, w=52, h=26, cls='stair'):
    """The v4 stair (one connected 4-step silhouette); outline + fill up to the level. Colours from CSS (.stair .o/.f)."""
    sw, sh = w / 4, h / 4
    outline = f'M.6 {h - .6}V{h - sh}H{sw}V{h - 2 * sh}H{2 * sw}V{h - 3 * sh}H{3 * sw}V.6H{w - .6}V{h - .6}Z'
    fill = f'M0 {h}' + ''.join(f'V{h - (i + 1) * sh}H{(i + 1) * sw}' for i in range(level)) + f'V{h}Z'
    return f'<svg class="{cls}" width="{w}" height="{h}" viewBox="0 0 {w} {h}" aria-hidden="true"><path class="f" d="{fill}"/><path class="o" d="{outline}"/></svg>'


def head(d, title, theme=None, day='rustig'):
    th = f' data-theme="{theme}"' if theme else ''
    D = TOKENS[d]
    return f'''<!doctype html>
<html lang="nl" data-dir="{d}" data-day="{day}"{th}><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="theme-color" content="{D['light']['bg']}" media="(prefers-color-scheme: light)"><meta name="theme-color" content="{D['dark']['bg']}" media="(prefers-color-scheme: dark)">
<title>{title} · v5 {D['name']}{' · ' + theme if theme else ''} (mock, synthetic)</title>
<link rel="preconnect" href="https://fonts.googleapis.com"><link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link href="https://fonts.googleapis.com/css2?family=Archivo:wdth,wght@62..125,100..900&display=swap" rel="stylesheet">
<link rel="stylesheet" href="tokens.css"><link rel="stylesheet" href="v5.css"><script src="charts.js"></script></head>
<body>
<!-- Synthetic mock story: zondag 22 november 2026. Not real data. Direction {D['name']}. -->
'''


def side(active):
    items = ''.join(f'<a href="#"{" class=on aria-current=page" if k == active else ""}>{ICON[k]}{label}</a>' for k, label in TABS)
    return f'<nav class="side" aria-label="Hoofdmenu"><div class="wm">GarminCoach</div>{items}</nav>'


def tabbar(active):
    lis = ''.join(f'<li{" class=on" if k == active else ""}>{ICON[k]}{label}</li>' for k, label in TABS)
    return f'<nav class="tabbar" aria-label="Tabs"><ul>{lis}</ul></nav>'


def hero(d, day='rustig', with_top=True, extra_cls=''):
    top = (f'<div class="top"><p><span class="date">Zondag 22 november</span> · <span class="sync">Bijgewerkt 07:12{SYNC}</span></p></div>'
           if with_top else '')
    word = DAYWORD[day]
    lines = {'rust': ('Vandaag rust je.', 'Je lijf vraagt erom.'), 'rustig': ('Je lijf is nog bezig met zaterdag.', 'Beweeg vandaag licht.'),
             'gewoon': ('Je bent hersteld van zaterdag.', 'Train zoals gepland.'), 'goed': ('Je lijf is er klaar voor.', 'Ga er vandaag voor.')}[day]
    score = dict(rust=38, rustig=66, gewoon=74, goed=88)[day]
    fits = ('<dl class="fits wide-only"><dt>Past</dt><dd>Yoga, een wandeling</dd><dt>Liever niet</dt><dd>Basketbal, zolang je rechterkuit stijf is</dd></dl>'
            if day == 'rustig' else '')
    inner = f'''<section class="hero {extra_cls}" aria-describedby="spoken-{day}">
      <div class="eyebrow"><span class="call">{stair(LEVEL[day])}{word}</span>
        <a class="ready" href="#">Gereedheid <span class="num">{score}</span>{CHEV}</a></div>
      <div class="wide"><div><h1 class="verdict"><span class="s1">{lines[0]}</span><span class="s2">{lines[1]}</span></h1>
      <p id="spoken-{day}" class="vh">{word}, stap {LEVEL[day]} van 4. {lines[0]} {lines[1]}</p></div>{fits}</div>
      <span class="lane-lines" aria-hidden="true"></span></section>'''
    if d == 'b':  # Track: the lane holds the date line and the hero, full-bleed
        return f'<div class="lane day-{day}">{top}{inner}</div>'
    return top + inner.replace(f'class="hero {extra_cls}"', f'class="hero day-{day} {extra_cls}"')


def today(d, theme=None):
    key = lambda m: f'<span class="key m-{m}"><i></i>je normaal</span>'
    status = '<div class="status" aria-hidden="true"><span>9:41</span><span>100%</span></div>'
    return head(d, 'Vandaag', theme) + side('vandaag') + status + f'''
<main>
  {hero(d)}
  <div class="row2">
    <div><div class="sec"><span>Gepland</span><a href="#">Je week{CHEV}</a></div>
      <a class="plan m-load" href="#"><span class="chip">{BALL}</span>
        <span><span class="t"><span class="num">19:30</span>Basketbal</span>
          <span class="s"><span class="z">{stair(4, 22, 11, 'minstair')} Zwaar<span style="color:var(--ink2);font-weight:400">&nbsp;·</span></span><span>90&nbsp;min · vaste training</span></span></span>{CHEV}</a></div>
    <div class="tiles">
      <a class="tile m-food" href="#"><span class="h"><span><span class="mk hx"></span>Eten</span>{CHEV}</span>
        <span class="big">Nog <span class="num">820</span> kcal</span><span class="sub">nog 48 g eiwit</span>
        <span class="bar" role="img" aria-label="64 procent van je doel gegeten"><i></i></span></a>
      <a class="tile m-weight" href="#"><span class="h"><span><span class="mk dn"></span>Gewicht</span>{CHEV}</span>
        <span class="big"><span class="num">84,2</span> <small>kg</small></span><span class="sub">daalt 0,4 kg per week</span>
        <span class="plot" id="t-weight"><span class="capt"><span class="key"><svg width="12" height="4" aria-hidden="true"><line x1="0" x2="12" y1="2" y2="2" stroke="currentColor" stroke-width="1.5" stroke-dasharray="4 3"/></svg>doel 80</span></span></span></a>
    </div>
  </div>
  <div class="row3">
    <div>
      <section class="check" aria-labelledby="ch"><div class="check-h"><h2 id="ch">Even checken</h2><p>3 vragen · telt mee in je advies</p></div>
        <div class="acts"><button class="primary">Vertel het de coach</button><button class="textbtn">Zelf invullen</button></div></section>
      <label class="ask">{SPARK}<span>Vraag je coach</span></label>
    </div>
    <div>
      <p class="because">Vooral door <span class="mk ci m-hrv"></span><b>HRV onder je normaal</b> en <span class="mk ba m-load"></span><b>zwaar basketbal</b> zaterdag.</p>
    </div>
  </div>
  <h2 class="vh">Hoe het met je gaat</h2>
  <div class="answers">
    <div class="group m-load"><a class="ans" href="#"><span class="lab"><span class="mk ba"></span>Presteren</span><span class="word">Je bouwt op</span>
      <span class="line"><b>4 trainingen</b>, iets meer dan je normale week.</span><span class="trend" id="t-load"><span class="capt">{key('load')}</span></span>{CHEV}</a></div>
    <div class="group m-hrv"><a class="ans" href="{d}-herstel.html"><span class="lab"><span class="mk ci"></span>Herstel</span><span class="word">Nog bezig</span>
      <span class="line"><b>HRV <span class="num">46</span>&nbsp;ms</b> (hoe soepel je hart varieert in je slaap): onder je normaal.</span>
      <span class="trend" id="t-hrv"><span class="capt">{key('hrv')}</span></span>{CHEV}</a>
      <div class="spots"><a class="spot" href="#"><span class="sev half" aria-label="matig"></span><span><span class="p">Rechterkuit</span> <span class="d">· dag&nbsp;4 ·</span> <span class="w">Op schema</span></span>{CHEV}</a>
        <a class="spot" href="#"><span class="sev" aria-label="licht"></span><span><span class="p">Linkerknie</span> <span class="d">· dag&nbsp;2 ·</span> <span class="w">Gaat beter</span></span>{CHEV}</a></div></div>
    <div class="group m-sleep"><a class="ans" href="#"><span class="lab"><span class="mk sq"></span>Slaap &amp; stress</span><span class="word">Korte nacht</span>
      <span class="line"><b><span class="num">6</span>&nbsp;u&nbsp;<span class="num">12</span></b>, 1&nbsp;u&nbsp;18 korter dan je lijf vroeg. Stress tot nu toe laag.</span>
      <span class="trend" id="t-sleep"><span class="capt"><span class="key"><svg width="10" height="8" aria-hidden="true"><line x1="0" x2="10" y1="4" y2="4" stroke="currentColor" stroke-width="1.5"/></svg>nodig</span></span></span>{CHEV}</a></div>
  </div>
  <dl class="fits phone-only"><dt>Past</dt><dd>Yoga, een wandeling</dd><dt>Liever niet</dt><dd>Basketbal, zolang je rechterkuit stijf is</dd></dl>
  <div class="row3">
    <section class="seen" aria-labelledby="seen"><p class="k" id="seen">Bij jou gezien · training · yoga</p>
      <h3><span class="mk tr m-bb"></span>Body Battery bij wakker 13 punten hoger <span class="r">de ochtend na yoga</span></h3>
      <div class="plot" id="effect" style="margin-top:10px"></div>
      <div class="capt" style="justify-content:space-between"><span>← lager</span><span>een verband, geen bewijs · 7 keer</span><span>hoger →</span></div></section>
    <nav class="doors" aria-label="Verder">
      <a class="door" href="#"><span><b>Fitter of voorzichtig</b><small>Je conditie over 8 weken</small></span>{CHEV}</a>
      <a class="door" href="#"><span><b>Alle cijfers en de methode</b><small>Gereedheid 66, HRV, rusthartslag, Body Battery, belasting, slaap</small></span>{CHEV}</a>
      <a class="door" href="#"><span><b>Dagboek</b></span>{CHEV}</a></nav>
  </div>
</main>
''' + tabbar('vandaag') + '''
<script>
const W = matchMedia('(min-width: 900px)').matches, H = W ? 64 : 36;
GC.weekBars(document.getElementById('t-load'), { data: W ? [410,455,380,520,470,430,500,445,590] : [430,500,445,520,470,590], normal: { low: 400, high: 560 }, h: H, wide: W, label: 'Presteren: deze week boven je normale week.' });
GC.bandLine(document.getElementById('t-hrv'), { data: [55,58,53,56,51,48,46], band: { low: 52, high: 71 }, h: H, metric: 'hrv', label: 'HRV 7 nachten: vannacht 46, onder je normaal 52 tot 71.' });
GC.shortBars(document.getElementById('t-sleep'), { diff: [-20,10,-45,-12,5,-30,-78], h: H, wide: W, label: 'Slaap 7 nachten: 5 van 7 korter dan nodig.' });
GC.weight(document.getElementById('t-weight'), { data: [85.6,85.4,85.3,85.1,85.0,84.8,84.7,84.5,84.4,84.2], goal: 80, h: 40, label: 'Gewicht 10 wegingen: daalt naar 84,2 kg.' });
GC.effect(document.getElementById('effect'), { min: -20, max: 30, band: [-4, 4], pts: [-12, 9, 11, 13, 16, 19, 24], other: [-8,-3,-1,2,3,5], mean: 13, label: 'Body Battery de ochtend na yoga: gemiddeld 13 hoger.' });
</script></body></html>'''


def today_v52(theme=None, goal=True):
    """V5-2 Today (system.md §11): verdict first, one fixed order, grouped cards. A goed day (emerald), a LOSE goal (goal=True:
    Eten │ Gewicht right under the coach note) or none (plan first). The disclosure is shown open (remembered open), so the
    answers, Bij jou gezien (Body Battery gold) and the doors card are all in the shot. Synthetic: zondag 22 november 2026."""
    d, day = 'a', 'goed'
    status = '<div class="status" aria-hidden="true"><span>9:41</span><span>100%</span></div>'
    key = lambda m: f'<span class="key m-{m}"><i></i>je normaal</span>'
    hero_html = f'''<div class="top"><p><span class="date">Zondag 22 november</span> · <span class="sync">Bijgewerkt 07:12{SYNC}</span></p></div>
  <section class="hero day-{day}" aria-describedby="spoken-goed">
    <div class="eyebrow"><span class="call">{stair(4)}{DAYWORD[day]}</span>
      <a class="ready" href="#">Gereedheid <span class="num">82</span>{CHEV}</a></div>
    <h1 class="verdict"><span class="s1">Je lijf is er klaar voor.</span><span class="s2">Ga er vandaag voor.</span></h1>
    <p id="spoken-goed" class="vh">Goed om te gaan, stap 4 van 4. Je lijf is er klaar voor. Ga er vandaag voor.</p></section>'''
    note = f'''<section class="card note" aria-label="Van je coach"><p class="k">{SPARK}Van je coach · 06:40</p>
    <p class="t">Je herstel is goed en vanavond staat basketbal op het plan. Eet rond de middag extra koolhydraten.</p>
    <a class="link" href="#">Reageer{CHEV}</a></section>'''
    tiles = f'''<div class="tiles">
      <a class="tile m-food" href="#"><span class="h"><span><span class="mk hx"></span>Eten</span>{CHEV}</span>
        <span class="big">Nog <span class="num">820</span> kcal</span><span class="sub">nog <span class="num">48</span> g eiwit</span>
        <span class="bar" role="img" aria-label="64 procent van je doel gegeten"><i></i></span></a>
      <a class="tile m-weight" href="#"><span class="h"><span><span class="mk dn"></span>Gewicht</span>{CHEV}</span>
        <span class="big"><span class="num">84,2</span> <small>kg</small></span><span class="sub">nog <span class="num">4,2</span>&nbsp;kg tot <span class="num">80,0</span>&nbsp;kg</span>
        <span class="plot" id="t-weight"></span></a></div>'''
    plan = f'''<div class="sec"><span>Gepland</span><a href="#">Je week{CHEV}</a></div>
      <a class="plan m-load" href="#"><span class="chip">{BALL}</span>
        <span><span class="t"><span class="num">19:30</span>Basketbal</span>
          <span class="s"><span class="z">{stair(4, 22, 11, 'minstair')} Zwaar<span style="color:var(--ink2);font-weight:400">&nbsp;·</span></span><span>90&nbsp;min · vaste training</span></span></span>{CHEV}</a>'''
    check = f'''<section class="card check" aria-labelledby="ch"><div class="check-h"><h2 id="ch">Even checken</h2><p>3 vragen · telt mee in je advies</p></div>
      <div class="acts"><button class="primary">Vertel het de coach</button><button class="textbtn">Zelf invullen</button></div>
      <a class="row askrow" href="#">{SPARK}<span>Vraag je coach</span>{CHEV}</a></section>'''
    why = f'''<section class="card why" aria-label="Waarom"><a class="because" href="#">Vooral door <span class="mk ci m-hrv"></span><b>HRV in je normaal</b> en <span class="mk sq m-sleep"></span><b>een lange nacht</b>.&nbsp;›</a>
      <dl class="fits"><dt>Past</dt><dd>Basketbal, krachttraining</dd><dt>Liever niet</dt><dd>Twee zware trainingen op één dag</dd></dl></section>'''
    body = f'''<section class="card list" aria-label="Je lijf"><a class="row spot" href="#"><span class="sev half" aria-label="matig"></span><span><span class="p">Rechterkuit</span> <span class="d">· dag&nbsp;4 ·</span> <span class="w">Op schema</span></span>{CHEV}</a>
      <a class="row spot" href="#"><span class="sev" aria-label="licht"></span><span><span class="p">Linkerknie</span> <span class="d">· dag&nbsp;2 ·</span> <span class="w">Gaat beter</span></span>{CHEV}</a>
      <a class="row" href="#"><span><b>Er doet iets pijn</b><small>Ook als iets stijf is of spierpijn heeft.</small></span>{CHEV}</a></section>'''
    up = '<svg class="chev" viewBox="0 0 13 8" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true" style="width:13px;height:8px"><path d="M1.5 6.5 6.5 1.5 11.5 6.5"/></svg>'
    doors = f'''<nav class="card list" aria-label="Verder"><a class="row" href="#"><span><b>Kracht: 2 voorstellen</b><small>Dumbbell bench press 18 → 20 kg en 1 ander</small></span>{CHEV}</a>
      <a class="row" href="#"><span><b>Fitter of voorzichtig</b><small>Je conditie over 8 weken</small></span>{CHEV}</a>
      <a class="row" href="#"><span><b>Dagboek</b></span>{CHEV}</a>
      <button class="row more" aria-expanded="true" aria-controls="more"><span><b>Training, herstel en slaap</b><small>De cijfers achter je advies</small></span>{up}</button></nav>'''
    more = f'''<div id="more" class="more-body"><h2 class="vh">Hoe het met je gaat</h2>
  <div class="answers">
    <div class="group m-load"><a class="ans" href="#"><span class="lab"><span class="mk ba"></span>Presteren</span><span class="word">Je bouwt op</span>
      <span class="line"><b>4 trainingen</b>, iets meer dan je normale week.</span><span class="trend" id="t-load"><span class="capt">{key('load')}</span></span>{CHEV}</a></div>
    <div class="group m-hrv"><a class="ans" href="a-herstel.html"><span class="lab"><span class="mk ci"></span>Herstel</span><span class="word">Hersteld</span>
      <span class="line"><b>HRV <span class="num">64</span>&nbsp;ms</b>, in je normaal.</span><span class="trend" id="t-hrv"><span class="capt">{key('hrv')}</span></span>{CHEV}</a></div>
    <div class="group m-sleep"><a class="ans" href="#"><span class="lab"><span class="mk sq"></span>Slaap &amp; stress</span><span class="word">Goed geslapen</span>
      <span class="line"><b><span class="num">7</span>&nbsp;u&nbsp;<span class="num">50</span></b>, genoeg voor wat je lijf vroeg. Stress tot nu toe laag.</span>
      <span class="trend" id="t-sleep"><span class="capt"><span class="key"><svg width="10" height="8" aria-hidden="true"><line x1="0" x2="10" y1="4" y2="4" stroke="currentColor" stroke-width="1.5"/></svg>nodig</span></span></span>{CHEV}</a></div>
  </div>
  <div class="more-foot"><section class="card seen" aria-labelledby="seen"><p class="k" id="seen">Bij jou gezien · training · yoga</p>
      <h3><span class="mk tr m-bb"></span>Body Battery bij wakker 13 punten hoger <span class="r">de ochtend na yoga</span></h3>
      <div class="plot" id="effect" style="margin-top:10px"></div>
      <div class="capt" style="justify-content:space-between"><span>← lager</span><span>een verband, geen bewijs · 7 keer</span><span>hoger →</span></div></section>
    <nav class="card list" aria-label="Methode"><a class="row" href="#"><span><b>Alle cijfers en de methode</b><small>Gereedheid 82, HRV, rusthartslag, Body Battery, belasting, slaap</small></span>{CHEV}</a></nav></div></div>'''
    first = (tiles + plan) if goal else (plan + tiles)
    order = 'goal' if goal else 'day'
    title = 'Vandaag' + (' (doel)' if goal else ' (geen doel)')
    return head(d, title, theme, day) + side('vandaag') + status + f'''
<main class="v52" data-order="{order}">
  <div class="cols">
    <div class="col-l">
      {hero_html}
      <div class="ph ph-first">{first}</div>
      {check}
      <div class="ph">{note}</div>
      {why}
      <div class="wd">{plan}</div>
    </div>
    <div class="col-r">
      <div class="wd">{note}</div>
      <div class="wd">{tiles}</div>
      {body}
      {doors}
    </div>
  </div>
  {more}
</main>
''' + tabbar('vandaag') + '''
<script>
const W = matchMedia('(min-width: 900px)').matches, H = W ? 64 : 36;
document.querySelectorAll('#t-weight').forEach((n) => GC.weight(n, { data: [85.6,85.4,85.3,85.1,85.0,84.8,84.7,84.5,84.4,84.2], goal: 80, h: 34, label: 'Gewicht 10 wegingen: daalt naar 84,2 kg, doel 80.' }));
GC.weekBars(document.getElementById('t-load'), { data: W ? [410,455,380,520,470,430,500,445,590] : [430,500,445,520,470,590], normal: { low: 400, high: 560 }, h: H, wide: W, label: 'Presteren: deze week boven je normale week.' });
GC.bandLine(document.getElementById('t-hrv'), { data: [55,58,57,60,62,63,64], band: { low: 52, high: 71 }, h: H, metric: 'hrv', label: 'HRV 7 nachten: vannacht 64, in je normaal 52 tot 71.' });
GC.shortBars(document.getElementById('t-sleep'), { diff: [-20,10,-45,12,5,20,8], h: H, wide: W, label: 'Slaap 7 nachten: 2 van 7 korter dan nodig.' });
GC.effect(document.getElementById('effect'), { min: -20, max: 30, band: [-4, 4], pts: [-12, 9, 11, 13, 16, 19, 24], other: [-8,-3,-1,2,3,5], mean: 13, label: 'Body Battery de ochtend na yoga: gemiddeld 13 hoger.' });
</script></body></html>'''


def herstel(d):
    cards = [('ci', 'hrv', 'HRV', '<b>46&nbsp;ms</b> vannacht, onder je normaal (52–71). Al 3 nachten zakt hij.', 'h-hrv', [('Je normaal (28 nachten)', '52–71 ms'), ('Gemiddeld, 4 weken', '61 ms')]),
             ('di', 'rhr', 'Rusthartslag', '<b>55</b> vannacht, net boven je normaal (49–54).', 'h-rhr', [('Je normaal (28 nachten)', '49–54'), ('Gemiddeld, 4 weken', '52')]),
             ('tr', 'bb', 'Body Battery bij wakker', '<b>61</b> vanochtend, binnen je normaal (58–84), aan de lage kant.', 'h-bb', [('Je normaal (28 dagen)', '58–84'), ('Gemiddeld, 4 weken', '66')])]
    html = ''.join(f'''<section class="card m-{m}"><h2><span class="chip"><span class="mk {sh}"></span></span>{t}</h2><p class="take">{take}</p>
      <div class="plot" id="{i}"><div class="capt" style="justify-content:space-between"><span>4 weken</span><span class="key"><i></i>je normaal</span></div></div>
      <dl class="kv">{''.join(f'<div><dt>{k}</dt><dd class="num">{v}</dd></div>' for k, v in kv)}</dl></section>''' for sh, m, t, take, i, kv in cards)
    status = '<div class="status" aria-hidden="true"><span>9:41</span><span>100%</span></div>'
    return head(d, 'Herstel') + side('vandaag') + status.replace('class="status"', 'class="status" style="background:none;color:inherit"') + f'''
<main>
  <div class="navbar"><a class="back" href="{d}-today.html" aria-label="Terug naar Vandaag">{BACK}</a>
    <div class="seg" role="tablist" aria-label="Domein"><button role="tab">Presteren</button><button role="tab" aria-selected="true">Herstel</button><button role="tab">Slaap &amp; stress</button></div></div>
  <header class="dhead"><p class="eb"><span class="mk ci m-hrv"></span>Herstel</p>
    <h1 class="lede"><span class="s1">Nog bezig.</span> <span class="s2">Je HRV ligt onder je normaal, je rusthartslag er net boven.</span></h1></header>
  <div class="seg range" role="radiogroup" aria-label="Periode"><button role="radio">7 d</button><button role="radio" aria-checked="true">4 w</button><button role="radio">3 m</button><button role="radio">1 j</button></div>
  <div class="cards">{html}
    <nav class="doors" aria-label="Verder" style="margin-top:4px"><a class="door" href="#"><span><b>Alle cijfers en de methode</b><small>Hoe we je normaal berekenen</small></span>{CHEV}</a>
      <a class="door" href="#"><span><b>In Verloop</b><small>Je weken en dagen, en hoe je nu staat</small></span>{CHEV}</a></nav></div>
</main>
''' + tabbar('vandaag') + '''
<script>
const hrv = [62,60,64,59,57,61,63,60,58,62,65,61,59,57,60,62,58,56,59,61,57,55,58,55,51,48,47,46];
const rhr = [50,51,50,49,51,52,50,51,50,49,50,51,52,51,50,51,52,51,50,52,53,52,51,53,54,55,54,55];
const bb  = [78,74,80,72,76,70,79,75,73,77,81,74,72,70,76,78,73,69,74,71,68,70,66,64,62,60,63,61];
GC.bandLine(document.getElementById('h-hrv'), { data: hrv, band: { low: 52, high: 71 }, h: 110, metric: 'hrv', endLabel: '46 ms', label: 'HRV 28 nachten: vannacht 46, onder je normaal.' });
GC.bandLine(document.getElementById('h-rhr'), { data: rhr, band: { low: 49, high: 54 }, h: 110, metric: 'rhr', endLabel: '55', label: 'Rusthartslag 28 nachten: vannacht 55, net boven je normaal.' });
GC.bandLine(document.getElementById('h-bb'), { data: bb, band: { low: 58, high: 84 }, h: 110, metric: 'bb', endLabel: '61', label: 'Body Battery 28 dagen: vandaag 61, binnen je normaal.' });
</script></body></html>'''


def dagen(d):
    """The day-colour rule in one view: the four calls (stair 1–4), same hero, default mode."""
    blocks = ''.join(f'<h2>Stap {LEVEL[s]} van 4 · {DAYWORD[s]}</h2>' + hero(d, s, with_top=False) for s in ['rust', 'rustig', 'gewoon', 'goed'])
    return head(d, 'Dagkleur') + f'<main style="padding-top:12px"><div class="states">{blocks}</div></main></body></html>'


def index():
    rows = ''.join(f'<li><b>{D["name"]}</b> ({k.upper()}, default {D["default"]}): <a href="{k}-today.html">Vandaag</a> · <a href="{k}-herstel.html">Herstel</a> · <a href="{k}-dagen.html">Dagkleur</a>'
                   + (' · <a href="a-today-nogoal.html">Vandaag zonder doel</a> · themes: <a href="a-today-flare.html">Flare</a> · <a href="a-today-pulse.html">Pulse</a>' if k == 'a' else '') + '</li>'
                   for k, D in TOKENS.items())
    return f'<!doctype html><html lang="nl" data-dir="a" data-day="rustig"><head><meta charset="utf-8"><title>v5 colour round</title><link rel="stylesheet" href="tokens.css"><link rel="stylesheet" href="v5.css"></head><body><main style="padding:24px"><h1>v5 colour round (mock, synthetic)</h1><ul style="margin-top:16px;display:grid;gap:10px">{rows}</ul><p style="margin-top:16px">Light/dark follows the system setting. See directions.md.</p></main></body></html>'


(HERE / 'tokens.css').write_text('/* generated by build.py from tokens.py: do not edit */\n' + css())
pages = {}
for k in TOKENS:
    pages[f'{k}-today'] = today(k); pages[f'{k}-herstel'] = herstel(k); pages[f'{k}-dagen'] = dagen(k)
# V5-2: A (the binding direction) shows the new Today: verdict first, grouped cards, a goed day; B and C stay as archived.
pages['a-today'] = today_v52(goal=True)
pages['a-today-nogoal'] = today_v52(goal=False)
for th in TOKENS['a']['themes']:
    pages[f'a-today-{th}'] = today_v52(th)
pages['index'] = index()
for n, html in pages.items():
    (HERE / f'{n}.html').write_text(html)
print(f'built tokens.css + {len(pages)} pages')
