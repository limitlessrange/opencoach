#!/usr/bin/env python3
"""Build the v4 final mock pages (docs/design/v4/system.md). Synthetic data only: zondag 22 november 2026.
Run: python3 build.py  ->  today.html, herstel.html, verloop.html, settings.html"""
from pathlib import Path

HERE = Path(__file__).parent
CAIRN = ('<path d="M3.5 20.25C2.2 20.25 2 17.95 3.2 16.75 4.6 15.45 8.6 15.15 12.5 15.25 16.6 15.35 20.2 15.75 21.2 17.15 22 18.35 21.4 20.25 20 20.25Z"/>'
         '<path d="M6 14.35C4.7 14.35 4.5 12.35 5.5 11.35 6.6 10.25 9 9.95 11.2 10.05 13.6 10.15 15.9 10.55 16.4 11.75 16.9 13.15 16.3 14.35 15.1 14.35Z"/>'
         '<path d="M9.6 9.15C8.5 9.15 8.4 7.75 9.3 6.95 10.4 6.05 12.6 5.65 14.6 5.85 16.3 6.05 17.5 6.65 17.4 7.75 17.3 8.75 16.6 9.15 15.6 9.15Z"/>')
ICON = {
    'vandaag': f'<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">{CAIRN}</svg>',
    'vandaag-o': f'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true">{CAIRN}</svg>',
    'verloop': '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true"><path d="M3 4v16h18M6 15l4-5 4 3 6-7"/></svg>',
    'trainingen': '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true"><path d="M2 12h4l2-5 4 10 3-7 2 2h5"/></svg>',
    'watwerkt': '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true"><circle cx="6" cy="5" r="2.2"/><circle cx="18" cy="9" r="2.2"/><circle cx="12" cy="19" r="2.2"/><path d="M7.5 6.6 11 17M16.3 10.5 13 17"/></svg>',
    'dagboek': '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true"><rect x="5" y="3" width="14" height="18" rx="2"/><path d="M9 8h6M9 12h6M9 16h4"/></svg>',
    'settings': '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" aria-hidden="true"><path d="M4 7h10M18 7h2M4 17h4M12 17h8"/><circle cx="16" cy="7" r="2"/><circle cx="10" cy="17" r="2"/></svg>',
}
CHEV = '<svg class="chev" viewBox="0 0 8 13" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true"><path d="M1.5 1.5 6.5 6.5 1.5 11.5"/></svg>'
BACK = '<svg viewBox="0 0 11 18" fill="none" stroke="currentColor" stroke-width="2.2" aria-hidden="true"><path d="M9 2 2 9l7 7"/></svg>'
CHECK = '<svg viewBox="0 0 12 12" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="M2 6.5 5 9.5 10 2.5"/></svg>'
SYNC = '<svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true"><path d="M13.5 8a5.5 5.5 0 1 1-1.7-4"/><path d="M12.2 1.2v3.2H9"/></svg>'
TABS = [('vandaag', 'Vandaag'), ('verloop', 'Verloop'), ('trainingen', 'Trainingen'), ('watwerkt', 'Wat werkt'), ('dagboek', 'Dagboek')]


def stair(level, w=36, h=18):
    """v4 stair: ONE connected staircase silhouette (4 steps), band + 1 pt edge outline, ink fill up to the level."""
    sw, sh = w / 4, h / 4
    outline = f'M.5 {h - .5}V{h - sh}H{sw}V{h - 2 * sh}H{2 * sw}V{h - 3 * sh}H{3 * sw}V.5H{w - .5}V{h - .5}Z'
    fill = 'M0 %s' % h + ''.join(f'V{h - (i + 1) * sh}H{(i + 1) * sw}' for i in range(level)) + f'V{h}Z' if level else ''
    return (f'<svg width="{w}" height="{h}" viewBox="0 0 {w} {h}" aria-hidden="true"><path d="{outline}" fill="var(--band)" stroke="var(--edge)" stroke-width="1"/>'
            + (f'<path d="{fill}" fill="var(--ink)"/>' if level else '') + '</svg>')


def head(title):
    return f'''<!doctype html>
<html lang="nl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="theme-color" content="#EEECE9" media="(prefers-color-scheme: light)"><meta name="theme-color" content="#0F0E0C" media="(prefers-color-scheme: dark)">
<title>{title} (v4 final mock, synthetic)</title>
<link rel="preconnect" href="https://fonts.googleapis.com"><link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link href="https://fonts.googleapis.com/css2?family=Archivo:wdth,wght@62..125,100..900&display=swap" rel="stylesheet">
<link rel="stylesheet" href="v4.css"><script src="charts.js"></script></head>
<body>
<!-- Synthetic mock story: zondag 22 november 2026. Not real data. -->
'''


def sidebar(active):
    items = ''.join(
        f'<a href="#"{" class=on aria-current=page" if k == active else ""}>{ICON[k if (k != "vandaag" or active == "vandaag") else "vandaag-o"]}{label}</a>'
        for k, label in TABS)
    return (f'<nav class="side" aria-label="Hoofdmenu">{items}<div class="foot"><a href="#">{ICON["settings"]}Instellingen</a></div></nav>'
            '<div class="status" aria-hidden="true"><span>9:41</span><span>100%</span></div>')


def tabbar(active):
    lis = ''.join(f'<li{" class=on" if k == active else ""}>{ICON[k if (k != "vandaag" or active == "vandaag") else "vandaag-o"]}{label}</li>'
                  for k, label in TABS)
    return f'<nav class="tabbar" aria-label="Tabs"><ul>{lis}</ul></nav>'


def track(options, selected=None, energy=False, label=''):
    btns = ''.join(
        f'<button role="radio" aria-checked="{"true" if o == selected else "false"}">{CHECK if o == selected else ""}{o}</button>'
        for o in options)
    return f'<div class="track{" energy" if energy else ""}" role="radiogroup" aria-label="{label}">{btns}</div>'


def today():
    sev_half = '<span class="sev half" aria-label="matig"></span>'
    sev_open = '<span class="sev" aria-label="licht"></span>'
    band_key = '<span class="key"><svg width="14" height="8" aria-hidden="true"><rect x=".5" y=".5" width="13" height="7" fill="var(--band)" stroke="var(--edge)" stroke-dasharray="2 2"/></svg>je normaal</span>'
    need_key = '<span class="key"><svg width="10" height="8" aria-hidden="true"><line x1="0" x2="10" y1="4" y2="4" stroke="var(--ink)" stroke-width="1.5"/></svg>nodig</span>'
    return head('Vandaag') + sidebar('vandaag') + f'''
<main>
  <div class="top"><p><span class="date">Zondag 22 november</span> · <button class="sync" aria-label="Bijgewerkt 07:12. Nu ophalen">Bijgewerkt 07:12 {SYNC}</button></p>
    <a class="roundbtn settings" href="settings.html" aria-label="Instellingen">{ICON["settings"]}</a></div>
  <section class="hero" aria-describedby="spoken">
    <div>
      <div class="eyebrow"><span class="call">{stair(2)}Rustige dag</span>
        <a class="ready" href="#">Gereedheid <span class="num">66</span> {CHEV}</a></div>
      <h1 class="verdict"><span class="s1">Je lijf is nog bezig met zaterdag.</span><span class="s2">Beweeg vandaag licht.</span></h1>
      <p class="because">Vooral door <span class="mk ci m-hrv"></span><b>HRV onder je normaal</b> en <span class="mk ba m-load"></span><b>zwaar basketbal</b> zaterdag.</p>
      <p id="spoken" class="vh">Rustige dag, stap 2 van 4. Je lijf is nog bezig met zaterdag: beweeg vandaag licht. Presteren: je bouwt op. Herstel: nog bezig. Slaap en stress: korte nacht.</p>
    </div>
    <dl class="fits wide-only"><dt>Past</dt><dd>Yoga, een wandeling</dd><dt>Liever niet</dt><dd>Basketbal, zolang je rechterkuit stijf is</dd></dl>
  </section>

  <h2 class="vh">Hoe het met je gaat</h2>
  <div class="answers">
    <div class="group"><a class="ans" href="herstel.html" aria-label="Presteren: je bouwt op. 4 trainingen, iets meer dan je normale week.">
      <span class="lab"><span class="mk ba m-load"></span>Presteren</span>
      <span class="word">Je bouwt op</span>
      <span class="line"><b>4 trainingen</b>, iets meer dan je normale week. Je conditie blijft gelijk.</span>
      <span class="trend" id="t-load"><span class="capt"><span class="span-w">6 weken</span>{band_key}</span></span>
      <span class="extra">Deze week tot nu toe: <b>4 trainingen</b> en 2 rustdagen.</span>
      {CHEV}</a></div>
    <div class="group"><a class="ans" href="herstel.html" aria-label="Herstel: nog bezig. HRV 46 milliseconden, onder je normaal.">
      <span class="lab"><span class="mk ci m-hrv"></span>Herstel</span>
      <span class="word">Nog bezig</span>
      <span class="line"><b>HRV <span class="num">46</span>&nbsp;ms</b> (hoe soepel je hart varieert in je slaap): onder je normaal.</span>
      <span class="trend" id="t-hrv"><span class="capt"><span>7 nachten</span>{band_key}</span></span>
      <span class="extra">Rusthartslag <b class="num">55</b> · Body Battery bij wakker <b class="num">61</b><span class="pt">{sev_half}{sev_open} 2 plekken, hieronder</span></span>
      {CHEV}</a>
      <div class="spots" aria-label="Plekken">
        <a class="spot" href="#">{sev_half}<span><span class="p">Rechterkuit</span> <span class="d">· dag&nbsp;4 ·</span> <span class="w">Op schema</span></span>{CHEV}</a>
        <a class="spot" href="#">{sev_open}<span><span class="p">Linkerknie</span> <span class="d">· dag&nbsp;2 ·</span> <span class="w">Gaat beter</span></span>{CHEV}</a>
      </div></div>
    <div class="group"><a class="ans" href="herstel.html" aria-label="Slaap en stress: korte nacht. 6 uur 12, 1 uur 18 korter dan je lijf vroeg.">
      <span class="lab"><span class="mk sq m-sleep"></span>Slaap &amp; stress</span>
      <span class="word" id="w-sleep">Korte nacht</span>
      <span class="line"><b><span class="num">6</span>&nbsp;u&nbsp;<span class="num">12</span></b>, 1&nbsp;u&nbsp;18 korter dan je lijf vroeg. Stress tot nu toe laag.</span>
      <span class="trend" id="t-sleep"><span class="capt"><span>7 nachten</span>{need_key}</span></span>
      <span class="extra">7 nachten samen <b>3&nbsp;u&nbsp;40</b> korter dan nodig. Vannacht nodig: 7&nbsp;u&nbsp;30.</span>
      {CHEV}</a></div>
  </div>

  <dl class="fits phone-only"><dt>Past</dt><dd>Yoga, een wandeling</dd><dt>Liever niet</dt><dd>Basketbal, zolang je rechterkuit stijf is</dd></dl>

  <div class="lower">
    <section class="check" aria-labelledby="ch">
      <div class="check-h"><h2 id="ch">Even checken</h2><p>3 vragen · telt mee in je advies</p></div>
      <div class="q energy-q"><p class="q-h">Hoe voel je je?</p>
        {track(["Leeg", "Moe", "Oké", "Fris", "Top"], "Oké", True, "Hoe voel je je?")}
        <p class="saved" role="status">{CHECK}Opgeslagen · telt mee in je advies</p></div>
      <div class="q q-row"><p class="q-h">{sev_half}<a class="p" href="#">Rechterkuit {CHEV}</a><span class="d">stijf · dag&nbsp;4 ·</span><span class="w">Op schema</span></p><p class="q-sub">Vergeleken met gisteren?</p>
        <div class="rail" id="rail-kuit"></div>
        {track(["Beter", "Zelfde", "Slechter", "Weg"], None, False, "Rechterkuit vergeleken met gisteren")}</div>
      <div class="q q-row"><p class="q-h">{sev_open}<a class="p" href="#">Linkerknie {CHEV}</a><span class="d">spierpijn · dag&nbsp;2 ·</span><span class="w">Gaat beter</span></p><p class="q-sub">Vergeleken met gisteren?</p>
        {track(["Beter", "Zelfde", "Slechter", "Weg"], None, False, "Linkerknie vergeleken met gisteren")}</div>
    </section>
    <div class="r3">
      <section aria-labelledby="seen"><div class="sec"><h2 id="seen" style="font:inherit">Bij jou gezien</h2></div>
        <div class="seen"><p class="k">Training · yoga</p>
          <h3><span class="mk tr m-bb" style="margin-right:6px"></span>Body Battery bij wakker 13 punten hoger <span>de ochtend na yoga</span></h3>
          <div class="plot" id="effect"></div>
          <div class="capt"><span>← lager</span><span>een verband, geen bewijs</span><span>hoger →</span></div></div>
      </section>
      <nav class="doors" aria-label="Verder">
        <a class="door" href="#"><span><b>Wat werkt</b><small>Nog 3 verbanden bij jou</small></span>{CHEV}</a>
        <a class="door" href="#"><span><b>Alle cijfers en de methode</b><small>Gereedheid 66, HRV, rusthartslag, Body Battery, belasting, VO2 max, slaap</small></span>{CHEV}</a>
      </nav>
    </div>
  </div>
</main>
''' + tabbar('vandaag') + '''
<script>
const W = window.matchMedia('(min-width: 900px)').matches, H = W ? 72 : 36;
GC.weekBars(document.getElementById('t-load'), { data: [410, 455, 380, 520, 470, 430, 500, 445, 590], normal: { low: 400, high: 560 }, h: H, canvas: W, label: 'Presteren: deze week boven je normale week.' });
GC.bandLine(document.getElementById('t-hrv'), { data: [55, 58, 53, 56, 51, 48, 46], band: { low: 52, high: 71 }, h: H, canvas: W, label: 'Herstel, 7 nachten HRV: vannacht 46, onder je normaal 52 tot 71.' });
GC.shortBars(document.getElementById('t-sleep'), { diff: [-20, 10, -45, -12, 5, -30, -78], h: H, label: 'Slaap, 7 nachten tegen wat je lijf nodig had: 5 van 7 korter, vannacht 1 u 18 korter.' });
if (W) document.querySelector('#t-load .span-w').textContent = '9 weken';
GC.effectStrip(document.getElementById('effect'), { min: -20, max: 30, band: [-4, 4], pts: [-12, 9, 11, 13, 16, 19, 24], other: [-8, -3, -1, 2, 3, 5], mean: 13, meanLabel: 'gem. +13', label: 'Body Battery de ochtend na yoga: gemiddeld 13 hoger dan andere ochtenden.' });
const rail = document.getElementById('rail-kuit'); if (getComputedStyle(rail).display !== 'none') GC.dayRail(rail, { days: ['matig', 'matig', 'licht', 'pending'], usual: { low: 5, high: 6 }, max: 7, label: 'Rechterkuit dag 4, bij jou meestal weg na 5 tot 6 dagen.' });
if (new URLSearchParams(location.search).has('fold')) {
  const bar = 852 - 96, l = document.createElement('div'); l.className = 'fold-line'; l.style.top = bar + 'px';
  const wb = document.getElementById('w-sleep').getBoundingClientRect().bottom + scrollY;
  l.innerHTML = `<span>tab bar top ${bar} · Slaap word ends ${Math.round(wb)} · slack ${Math.round(bar - wb)}</span>`; document.body.appendChild(l);
  document.body.dataset.fold = JSON.stringify({ bar, wordBottom: Math.round(wb), slack: Math.round(bar - wb) });
}
</script>
</body></html>'''


def herstel():
    band_key = '<span class="key"><svg width="14" height="8" aria-hidden="true"><rect x=".5" y=".5" width="13" height="7" fill="var(--band)" stroke="var(--edge)" stroke-dasharray="2 2"/></svg>je normaal</span>'
    cards = [
        ('ci m-hrv', 'HRV', 'h-hrv', '<b>46&nbsp;ms</b> vannacht, onder je normaal (52–71). Al 3 nachten zakt hij.', [('Je normaal (28 nachten)', '52–71 ms'), ('Gemiddeld deze week', '52 ms')]),
        ('di m-rhr', 'Rusthartslag', 'h-rhr', '<b>55</b> vannacht, net boven je normaal (49–54).', [('Je normaal (28 nachten)', '49–54'), ('Gemiddeld deze week', '53')]),
        ('tr m-bb', 'Body Battery bij wakker', 'h-bb', '<b>61</b> vanochtend, binnen je normaal (58–84), aan de lage kant.', [('Je normaal (28 dagen)', '58–84'), ('Gemiddeld deze week', '66')]),
    ]
    html = ''.join(f'''<section class="card"><h2><span class="mk {c}"></span>{t}</h2><p class="take">{take}</p>
      <div class="plot" id="{i}" data-max="640"><div class="capt"><span>4 weken</span>{band_key}</div></div>
      <dl class="kv">{''.join(f'<div><dt>{k}</dt><dd class="num">{v}</dd></div>' for k, v in kv)}</dl></section>''' for c, t, i, take, kv in cards)
    return head('Herstel') + sidebar('vandaag') + f'''
<main>
  <div class="navbar"><a class="back icon" href="today.html" aria-label="Terug naar Vandaag">{BACK}</a>
    <div class="seg" role="tablist" aria-label="Domein"><button role="tab">Presteren</button><button role="tab" aria-selected="true">Herstel</button><button role="tab">Slaap &amp; stress</button></div></div>
  <p class="eyebrow2"><span class="mk ci m-hrv"></span>Herstel</p>
  <h1 class="lede" style="margin-top:4px"><span class="s1">Nog bezig.</span> <span class="s2">Je HRV ligt onder je normaal, je rusthartslag er net boven.</span></h1>
  <div class="seg range" role="radiogroup" aria-label="Periode"><button role="radio">7 d</button><button role="radio" aria-checked="true">4 w</button><button role="radio">3 m</button><button role="radio">1 j</button></div>
  <div class="cards detail-grid">{html}
    <nav class="doorgroup" aria-label="Verder" style="margin-top:0">
      <a class="door" href="#"><span><b>Alle cijfers en de methode</b><small>Hoe we je normaal berekenen</small></span>{CHEV}</a>
      <a class="door" href="verloop.html"><span><b>In Verloop</b><small>8 weken herstel, per week</small></span>{CHEV}</a>
    </nav>
  </div>
</main>
''' + tabbar('vandaag') + '''
<script>
const hrv = [62,60,64,59,57,61,63,60,58,62,65,61,59,57,60,62,58,56,59,61,57,55,58,55,51,48,47,46];
const rhr = [50,51,50,49,51,52,50,51,50,49,50,51,52,51,50,51,52,51,50,52,53,52,51,53,54,55,54,55];
const bb  = [78,74,80,72,76,70,79,75,73,77,81,74,72,70,76,78,73,69,74,71,68,70,66,64,62,60,63,61];
const H = window.matchMedia('(min-width: 900px)').matches ? 120 : 110;
GC.bandLine(document.getElementById('h-hrv'), { data: hrv, band: { low: 52, high: 71 }, h: H, endLabel: '46 ms', label: 'HRV, 28 nachten: vannacht 46, onder je normaal.' });
GC.bandLine(document.getElementById('h-rhr'), { data: rhr, band: { low: 49, high: 54 }, h: H, metric: 'rhr', shape: 'di', endLabel: '55', label: 'Rusthartslag, 28 nachten: vannacht 55, net boven je normaal.' });
GC.bandLine(document.getElementById('h-bb'), { data: bb, band: { low: 58, high: 84 }, h: H, metric: 'bb', shape: 'tr', endLabel: '61', label: 'Body Battery bij wakker, 28 dagen: vandaag 61, binnen je normaal.' });
</script></body></html>'''


def verloop():
    rows = [
        ('di m-rhr', 'Rusthartslag', 52, 55, 'hoger', dict(min=46, max=58, band=[49, 54], shape='di', color='rhr')),
        ('ci m-hrv', 'HRV', 60, 52, 'lager', dict(min=44, max=74, band=[52, 71], shape='ci', color='hrv')),
        ('', 'VO2 max', 51, 51, 'gelijk', dict(min=44, max=56, band=[50, 52], shape='ci')),
        ('sq m-sleep', 'Slaap', '7:35', '7:02', 'korter', dict(min=360, max=500, band=[430, 490], shape='sq', color='sleep', then=455, now=422)),
        ('', 'Pijndagen', 2, 6, 'meer', dict(min=0, max=28, shape='sev')),
    ]
    import json
    srows, js = '', []
    for i, (mk, name, then, now, d, o) in enumerate(rows):
        mark = f'<span class="mk {mk}"></span>' if mk else ''
        srows += f'<div class="srow" role="row"><span class="name" role="rowheader">{mark}{name}</span><span class="then num" role="cell">{then}</span><span class="trk" id="trk{i}" role="cell"></span><span class="now num" role="cell">{now}</span><span class="dir" role="cell">{d}</span></div>'
        o = dict(o); o.setdefault('then', then); o.setdefault('now', now); o['label'] = f'{name}: {then} naar {now}, {d}'
        js.append(f"GC.bandTrack(document.getElementById('trk{i}'), {json.dumps(o)});")
    weeks = [('Deze week · 16 – 22 nov', 'Je bouwt op', '3 van 7 ochtenden hersteld · 3 korte nachten'),
             ('9 – 15 nov', 'Je houdt vast', '5 van 7 ochtenden hersteld · 1 korte nacht'),
             ('2 – 8 nov', 'Je houdt vast', '6 van 7 ochtenden hersteld · geen korte nacht')]
    days = [('za 21 nov', 'basketbal 1:32', '71'), ('vr 20 nov', 'rust', '68'), ('do 19 nov', 'yoga 0:45', '74'), ('wo 18 nov', 'krachttraining 0:50', '72')]
    w = ''.join(f'<a class="lrow" href="#"><span class="main"><b>{a}</b><span>{b} · {c}</span></span>{CHEV}</a>' for a, b, c in weeks)
    dd = ''.join(f'<a class="lrow" href="#"><span class="main"><b>{a}</b><span>{b}</span></span><span class="r">gereedheid <b class="num">{c}</b></span>{CHEV}</a>' for a, b, c in days)
    return head('Verloop') + sidebar('verloop') + f'''
<main>
  <div class="top"><p><button class="sync" aria-label="Bijgewerkt 07:12. Nu ophalen">Bijgewerkt 07:12 {SYNC}</button></p><a class="roundbtn settings" href="settings.html" aria-label="Instellingen">{ICON["settings"]}</a></div>
  <div class="verloop-grid">
    <div>
      <h1 class="lede" style="margin-top:8px"><span class="s1">Je hart rust hoger en je slaapt korter</span> <span class="s2">dan 4 weken geleden.</span></h1>
      <h2 class="h2">Jij nu, en 4 weken geleden <span style="font-weight:400">· gemiddelde van 7 dagen</span></h2>
      <div class="slope" role="table" aria-label="Jij nu en 4 weken geleden">{srows}</div>
      <p class="capt" style="margin:8px 4px 0;justify-content:flex-start;gap:14px"><span class="key"><svg width="12" height="12" aria-hidden="true"><circle cx="6" cy="6" r="4.5" fill="none" stroke="var(--ink3)" stroke-width="1.5"/></svg>4 weken geleden</span><span class="key"><svg width="12" height="12" aria-hidden="true"><circle cx="6" cy="6" r="5" fill="var(--ink)"/></svg>nu</span><span class="key"><svg width="14" height="8" aria-hidden="true"><rect x=".5" y=".5" width="13" height="7" fill="var(--band)" stroke="var(--edge)" stroke-dasharray="2 2"/></svg>je normaal</span></p>
    </div>
    <div>
      <h2 class="h2">Per week</h2><div class="list">{w}</div>
      <h2 class="h2">Per dag</h2><div class="list">{dd}</div>
    </div>
  </div>
</main>
''' + tabbar('verloop') + '<script>' + '\n'.join(js) + '</script></body></html>'


def settings():
    return head('Instellingen') + f'''
<div class="sheet-host">
  <div class="presenter" aria-hidden="true"></div>
  <section class="sheet" role="dialog" aria-modal="true" aria-labelledby="st">
    <div class="sheetbar"><span></span><h1 id="st">Instellingen</h1><button class="done">Klaar</button></div>
    <div class="sgroup"><h2>Taal</h2><div class="seg" role="radiogroup" aria-label="Taal" style="height:40px"><button role="radio" aria-checked="true">Nederlands</button><button role="radio">English</button></div></div>
    <div class="sgroup"><h2>Gegevens</h2><div class="box">
      <div class="srow2"><span>Laatst opgehaald</span><span class="v">vandaag 07:12</span></div>
      <div class="srow2"><button class="act">Nu ophalen</button></div></div>
      <p class="note">We halen je gegevens elk uur op. Je nacht komt hier meestal binnen rond 07:30.</p></div>
    <div class="sgroup"><h2>Server</h2><div class="box"><a class="srow2" href="#"><span>Adres</span><span class="v">http://127.0.0.1:8080</span>{CHEV}</a></div></div>
    <div class="sgroup"><h2>Garmin-sleutel</h2><div class="box">
      <div class="srow2"><span>Sleutel</span><span class="v">ingesteld</span></div>
      <a class="srow2" href="#"><span class="act">Sleutel vervangen</span><span class="v"></span>{CHEV}</a></div>
      <p class="note">De sleutel blijft op je eigen server. We tonen hem nooit.</p></div>
    <div class="sgroup danger"><div class="box"><button class="srow2 act" style="width:100%">Sleutel verwijderen</button></div>
      <p class="note">Daarna halen we niets meer op tot je een nieuwe sleutel invult. Je bevestigt eerst.</p></div>
  </section>
</div></body></html>'''


for name, fn in [('today', today), ('herstel', herstel), ('verloop', verloop), ('settings', settings)]:
    (HERE / f'{name}.html').write_text(fn())
print('built 4 pages')
