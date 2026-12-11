import math, os, random
OUT = os.path.dirname(os.path.abspath(__file__))

def ic(body, sw=2):
    return f'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">{body}</svg>'
I = {
 'today': ic('<circle cx="12" cy="12" r="4.5"/><path d="M12 2.5v2.5M12 19v2.5M2.5 12H5M19 12h2.5M5.3 5.3l1.8 1.8M16.9 16.9l1.8 1.8M5.3 18.7l1.8-1.8M16.9 7.1l1.8-1.8"/>'),
 'days': ic('<rect x="3.5" y="5" width="17" height="15" rx="4"/><path d="M3.5 10h17M8 3v4M16 3v4"/><circle cx="12" cy="15" r="1.4" fill="currentColor" stroke="none"/>'),
 'workouts': ic('<path d="M13.5 2.5 5 13.5h6l-1 8 8.5-11h-6z"/>'),
 'works': ic('<path d="M4 18.5 9 13l3.5 3.5L20 8.5"/><path d="M15 8.5h5v5"/>'),
 'journal': ic('<rect x="5" y="3" width="14" height="18" rx="3.5"/><path d="M9 8h6M9 12h6M9 16h3.5"/>'),
 'body': ic('<circle cx="12" cy="4.8" r="2.3"/><path d="M6 9.5c4 1 8 1 12 0M12 10v5.5M12 15.5 9 21.5M12 15.5l3 6"/>'),
 'gear': ic('<circle cx="12" cy="12" r="3"/><path d="M10.3 3h3.4l.5 2.4 1.9 1.1 2.3-.8 1.7 2.9-1.8 1.6v2.2l1.8 1.6-1.7 2.9-2.3-.8-1.9 1.1-.5 2.4h-3.4l-.5-2.4-1.9-1.1-2.3.8-1.7-2.9 1.8-1.6v-2.2L3.9 8.6l1.7-2.9 2.3.8 1.9-1.1z"/>', 1.8),
 'sleep': ic('<path d="M19.5 14.5A8 8 0 0 1 9.5 4.5a8 8 0 1 0 10 10z"/>'),
 'hrv': ic('<path d="M2.5 12h4l2-5 3.5 10 2.5-7 1.5 2h5.5"/>'),
 'heart': ic('<path d="M12 20s-7.5-4.6-7.5-10A4.2 4.2 0 0 1 12 7.3 4.2 4.2 0 0 1 19.5 10c0 5.4-7.5 10-7.5 10z"/>'),
 'battery': ic('<rect x="3" y="7" width="16" height="10" rx="3"/><path d="M21.5 10.5v3"/><path d="M7 10.5v3M10.5 10.5v3" />'),
 'load': ic('<path d="M13.5 2.5 5 13.5h6l-1 8 8.5-11h-6z"/>'),
 'spot': ic('<circle cx="12" cy="12" r="4"/><circle cx="12" cy="12" r="8.5"/>'),
 'chev': ic('<path d="m9 5 7 7-7 7"/>', 2.4),
 'back': ic('<path d="m15 5-7 7 7 7"/>', 2.6),
 'info': ic('<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.5v.5"/>'),
 'up': ic('<path d="M12 19V5M6 11l6-6 6 6"/>', 2.4),
 'down': ic('<path d="M12 5v14M6 13l6 6 6-6"/>', 2.4),
}
def sized(k, px, extra=''):
    return I[k].replace('<svg', f'<svg style="width:{px}px;height:{px}px;flex:none;{extra}"', 1)
NAV = [('today','Vandaag','today.html'),('days','Dagen','day.html'),('workouts','Trainingen','workout.html'),('works','Wat werkt','what-works.html'),('journal','Dagboek','#')]

def frame(title, current, main, desc):
    cur = lambda k: ' aria-current="page"' if k == current else ''
    side = ''.join(f'<a href="{h}"{cur(k)}>{I[k]}{n}</a>' for k,n,h in NAV)
    tabs = ''.join(f'<a class="tab" href="{h}"{cur(k)}>{I[k]}<span>{n}</span></a>' for k,n,h in NAV)
    brand = '<svg viewBox="0 0 28 28" aria-hidden="true"><path d="M14 2c4 0 7 2 9 5s3 7 0 11-6 8-9 8-6-4-9-8-2-8 0-11 5-5 9-5z" style="fill:var(--recovery)"/><path d="M7 15h4l2-4 3 7 2-3h3" fill="none" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" style="stroke:var(--surface)"/></svg>'
    return f'''<!doctype html>
<html lang="nl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>{title}</title><meta name="description" content="{desc}"><link rel="stylesheet" href="vital.css"></head>
<body><div class="app">
<nav class="side" aria-label="Hoofdmenu"><div class="brand">{brand}GarminCoach</div>{side}
<div class="grp">Meer</div><a href="#">{I['body']}Lichaam</a>
<div class="spacer"></div><a href="#">{I['gear']}Instellingen</a><p class="sync">Gesynchroniseerd om 07:42</p></nav>
<main class="main">{main}</main>
<nav class="tabbar" aria-label="Hoofdmenu">{tabs}</nav>
</div></body></html>'''

def scallop(cx=50, cy=50, R=46, lobes=9, amp=0.07, n=180):
    pts = []
    for i in range(n):
        t = 2*math.pi*i/n
        r = R*(1-amp+amp*math.cos(lobes*t))
        pts.append(f'{cx+r*math.cos(t-math.pi/2):.2f},{cy+r*math.sin(t-math.pi/2):.2f}')
    return 'M' + ' L'.join(pts) + ' Z'
SCALLOP = scallop()

def score_shape(v, word):
    return f'''<div class="score-shape" role="img" aria-label="Gereedheid {v} van 100, {word}"><svg viewBox="0 0 100 100" aria-hidden="true">
<path d="{SCALLOP}" style="fill:var(--recovery-t);stroke:var(--recovery)" stroke-width="2.5"/></svg>
<div class="in" aria-hidden="true"><span class="v num">{v}</span><span class="w">{word}</span></div></div>'''

def mini(vals, lo, hi, dom, vmin, vmax, w=160, h=44):
    pad = 6
    X = lambda i: pad + i*(w-2*pad)/(len(vals)-1)
    Y = lambda v: h-4 - (v-vmin)/(vmax-vmin)*(h-10)
    path = ' '.join(f'{"M" if i==0 else "L"}{X(i):.1f},{Y(v):.1f}' for i,v in enumerate(vals))
    last = len(vals)-1
    xp = X(last)/w*100; yp = Y(vals[last])
    return f'''<div style="position:relative;margin-top:4px"><svg class="mini" viewBox="0 0 {w} {h}" preserveAspectRatio="none" aria-hidden="true" style="margin-top:0">
<rect x="0" y="{Y(hi):.1f}" width="{w}" height="{Y(lo)-Y(hi):.1f}" rx="4" style="fill:var(--dt)"/>
<path d="{path}" fill="none" stroke-width="2.5" stroke-linejoin="round" stroke-linecap="round" vector-effect="non-scaling-stroke" style="stroke:{dom}"/>
</svg><span style="position:absolute;left:calc({xp:.2f}% - 6px);top:{yp-6:.1f}px;width:12px;height:12px;border-radius:50%;background:{dom};outline:2.5px solid var(--surface)"></span></div>'''

def tile(dcls, icon, name, val, unit, word, arrow, vals, lo, hi, dom, vmin, vmax):
    arr = sized(arrow, 14) if arrow else ''
    return f'''<a class="tile {dcls}" href="day.html" aria-label="{name}: {val} {unit}, {word}. Laatste 7 nachten met je normaal."><div class="tile-h"><span>{I[icon]}{name}</span>{I['chev'].replace('<svg','<svg class="chev"')}</div>
<div class="val">{val}<small>{unit}</small></div><div class="word">{arr}{word}</div>
{mini(vals, lo, hi, dom, vmin, vmax)}</a>'''

def figure(spots):
    s = ''
    for x,y,l in spots:
        for k in range(l-1, 0, -1):
            s += f'<circle cx="{x}" cy="{y}" r="{4+k*3.2}" fill="none" stroke-width="1.6" style="stroke:var(--body)"/>'
        s += f'<circle cx="{x}" cy="{y}" r="4.6" style="fill:var(--body-fill);stroke:var(--body)" stroke-width="1.6"/>'
    limb = 'style="fill:var(--raised)"'
    return f'''<svg class="fig" viewBox="0 0 100 150" aria-hidden="true">
<circle cx="50" cy="15" r="10" {limb}/><rect x="45" y="24" width="10" height="8" rx="3" {limb}/>
<path d="M33 33 Q50 28 67 33 L66 72 Q50 78 34 72 Z" {limb}/>
<rect x="21" y="33" width="11" height="44" rx="5.5" transform="rotate(10 26 33)" {limb}/>
<rect x="68" y="33" width="11" height="44" rx="5.5" transform="rotate(-10 74 33)" {limb}/>
<rect x="35" y="72" width="13" height="70" rx="6.5" {limb}/><rect x="52" y="72" width="13" height="70" rx="6.5" {limb}/>
{s}</svg>'''

def bandsvg(lo, hi, v, dom='var(--ink)', extra=None, w=300):
    width = hi - lo
    smin, smax = lo - 0.75*width, hi + 0.75*width
    X = lambda x: 8 + (min(max(x, smin), smax)-smin)/(smax-smin)*(w-16)
    pct = lambda x: (X(x)/w)*100
    out = f'<svg viewBox="0 0 {w} 26" preserveAspectRatio="none" aria-hidden="true" style="position:absolute;inset:0;height:26px;margin:0"><line x1="8" y1="13" x2="{w-8}" y2="13" stroke-width="2" style="stroke:var(--line)" vector-effect="non-scaling-stroke"/>'
    out += f'<rect x="{X(lo):.1f}" y="6" width="{X(hi)-X(lo):.1f}" height="14" rx="7" style="fill:var(--dt);stroke:var(--band-edge)" stroke-width="1.2" stroke-dasharray="3 2" vector-effect="non-scaling-stroke"/></svg>'
    dots = ''
    for x, shape in (extra or []):
        if shape == 'hollow':
            dots += f'<span style="position:absolute;left:calc({pct(x):.2f}% - 7px);top:6px;width:14px;height:14px;border-radius:50%;border:2.5px solid var(--ink-2);background:var(--surface)"></span>'
        if shape == 'square':
            dots += f'<span style="position:absolute;left:calc({pct(x):.2f}% - 7px);top:6px;width:14px;height:14px;border-radius:3px;background:var(--d);outline:2px solid var(--surface)"></span>'
    dots += f'<span style="position:absolute;left:calc({pct(v):.2f}% - 8px);top:5px;width:16px;height:16px;border-radius:50%;background:{dom};outline:2.5px solid var(--surface)"></span>'
    return f'<div style="grid-column:1/-1;position:relative;height:26px;margin-top:4px">{out}{dots}</div>'

BAND_KEY = '<svg width="26" height="14" aria-hidden="true"><rect x="1" y="1" width="24" height="12" rx="6" style="fill:var(--raised);stroke:var(--band-edge)" stroke-dasharray="3 2"/></svg>'

# ============================ TODAY ============================
def page_today():
    reasons = f'''<ul class="reasons">
<li class="d-sleep"><span class="ic">{I['sleep']}</span><span><b>Korte nacht:</b> 6&nbsp;u&nbsp;12 geslapen, normaal slaap je 7&nbsp;u&nbsp;30.</span></li>
<li class="d-rec"><span class="ic">{I['hrv']}</span><span><b>HRV 49&nbsp;ms,</b> 4 nachten op rij gezakt en nu net onder je normaal.</span></li>
<li class="d-body"><span class="ic">{I['spot']}</span><span><b>Rechterkuit</b> is sinds gisteren stijf (matig).</span></li></ul>'''
    call = f'''<section class="panel call" aria-labelledby="call-h"><div class="call-top"><div>
<span class="chip dom d-rec">{I['heart']}Rustige dag</span>
<h2 id="call-h">Beweeg vandaag, maar hou het rustig.</h2></div>{score_shape(72,'Matig')}</div>
{reasons}<a class="more" href="day.html">Waarom: gereedheid en afgelopen nacht {sized('chev',16)}</a></section>'''
    tiles = '<div class="tiles">' + \
        tile('d-sleep','sleep','Slaap','62','','lager dan normaal','down',[78,81,70,76,83,68,62],66,84,'var(--sleep)',55,90) + \
        tile('d-rec','hrv','HRV','49','ms','net onder normaal','down',[63,60,62,58,55,52,49],52,71,'var(--recovery)',44,76) + \
        tile('d-rec','heart','Rusthartslag','54','bpm','bovenkant normaal','up',[51,52,51,53,52,53,54],49,54,'var(--recovery)',46,57) + \
        tile('d-rec','battery','Body Battery','50','','bij opstaan, lager','down',[82,77,85,70,74,61,50],62,88,'var(--recovery)',40,95) + '</div>'
    tiles_h = '<div class="sec-h"><h2>Afgelopen nacht</h2><a href="day.html">Alles</a></div>'
    checkin = f'''<section class="panel ci" aria-labelledby="ci-h"><h2 id="ci-h">Hoe voel je je?</h2>
<p class="sub" style="margin-top:4px">Je antwoord staat straks naast de cijfers van je horloge.</p>
<div class="q"><div class="q-l">Energie <span>1 = leeg, 5 = vol</span></div>
<div class="energy" role="radiogroup" aria-label="Energie"><label>1</label><label>2</label><label class="on">3</label><label>4</label><label>5</label></div></div>
<div class="q"><div class="q-l">Rechterkuit, sinds gisteren <span>matig</span></div>
<div class="seg" role="radiogroup" aria-label="Rechterkuit"><span>Beter</span><span class="on">Hetzelfde</span><span>Slechter</span><span>Weg</span></div></div>
<button class="btn" type="button">Check-in opslaan (2 antwoorden)</button>
<div class="q-l" style="margin-top:22px">Gisteravond: alcohol? <span>dagboek, slaat direct op</span></div>
<div class="yn"><span>Ja</span><span>Nee</span></div>
<a class="rowlink" href="#" style="margin-top:12px">Dagboek<span class="r">Sauna, laat gegeten {sized('chev',14)}</span></a></section>'''
    dot1 = '<svg viewBox="0 0 18 18"><circle cx="9" cy="9" r="7.5" fill="none" stroke-width="1.6" style="stroke:var(--body)"/><circle cx="9" cy="9" r="4" style="fill:var(--body-fill);stroke:var(--body)" stroke-width="1.6"/></svg>'
    dot0 = '<svg viewBox="0 0 18 18"><circle cx="9" cy="9" r="4" style="fill:var(--body-fill);stroke:var(--body)" stroke-width="1.6"/></svg>'
    body = f'''<a class="panel body-card d-body" href="#" aria-label="Lichaam: 3 plekken, ergste rechterkuit, matig">{figure([(58,128,2),(36,40,1),(50,66,1)])}
<div><div class="card-h"><h3>Lichaam</h3>{sized('chev',16,'color:var(--ink-3)')}</div>
<p class="sub">3 plekken gemarkeerd</p>
<ul class="spots"><li>{dot1}Rechterkuit, matig</li><li>{dot0}Linkerschouder, licht</li><li>{dot0}Onderrug, licht</li></ul></div></a>'''
    random.seed(4)
    hr = []
    for i in range(95):
        base = 105 + 45*min(i/10,1)
        if 20 < i < 85: base = 150 + 18*math.sin(i/3.1) + random.uniform(-8,8)
        if i >= 85: base = 150 - (i-85)*4
        hr.append(base)
    w,h = 300,64
    pts = ' '.join(f'{"M" if i==0 else "L"}{i*w/94:.1f},{h-4-(v-90)/(190-90)*(h-8):.1f}' for i,v in enumerate(hr))
    work = f'''<a class="panel d-load" href="workout.html" style="color:var(--ink);display:block" aria-label="Laatste training: basketbal, zaterdag 21 november">
<div class="card-h"><span class="chip dom">{I['load']}Laatste training</span>{sized('chev',16,'color:var(--ink-3)')}</div>
<h3 style="font:700 22px/28px var(--f-display);margin-top:10px">Basketbal</h3><p class="sub">za 21 nov · 19:30 – 21:05 · binnen, geen route</p>
<div class="stats"><div class="stat"><div class="k">Duur</div><div class="v">1:35</div></div><div class="stat"><div class="k">Gemiddeld</div><div class="v">148<small>bpm</small></div></div>
<div class="stat"><div class="k">Max</div><div class="v">181<small>bpm</small></div></div><div class="stat"><div class="k">Aeroob</div><div class="v">3,8</div></div></div>
<div class="chart" style="margin-top:10px"><svg viewBox="0 0 {w} {h}" preserveAspectRatio="none" style="height:64px" aria-hidden="true"><path d="{pts}" fill="none" stroke-width="2" vector-effect="non-scaling-stroke" style="stroke:var(--load)"/></svg></div>
<p class="foot" style="margin-top:8px">Vanochtend: HRV 49 ms, 3 ms onder je normaal. De tweede ochtend zie je morgen.</p></a>'''
    main = f'''<header class="topbar"><div><p class="eyebrow">Zondag 22 november</p><h1 class="title">Vandaag</h1></div>
<button class="round-btn" aria-label="Instellingen">{I['gear']}</button></header>
<div class="cols"><div class="col">{call}{tiles_h}{tiles}</div><div class="col">{checkin}{body}{work}</div></div>'''
    return frame('Vandaag', 'today', main, 'Concept Vital: Vandaag')

# ============================ DAY ============================
def readiness_bar():
    parts = [('var(--sleep)',18.6,30,1),('var(--recovery)',20.0,25,1),('var(--recovery)',16.0,20,.72),('var(--recovery)',7.5,15,.5),('var(--load)',10.0,10,1)]
    x = 0; s = ''
    for c,p,mx,op in parts:
        ew = p*10; mw = mx*10
        s += f'<rect x="{x+3:.1f}" y="4" width="{mw-6:.1f}" height="28" rx="10" style="fill:var(--raised)"/>'
        s += f'<rect x="{x+3:.1f}" y="4" width="{ew-6:.1f}" height="28" rx="10" style="fill:{c};opacity:{op}"/>'
        x += mw
    return f'<div class="rbar"><svg viewBox="0 0 1000 36" preserveAspectRatio="none" aria-hidden="true">{s}</svg></div>'

def hrv_chart():
    vals = [61,64,58,62,66,63,60,59,65,67,62,60,63,61,58,64,66,62,59,63,61,60,62,58,55,52,51,49]
    avg = [sum(vals[max(0,i-6):i+1])/len(vals[max(0,i-6):i+1]) for i in range(len(vals))]
    W,H = 360, 200; L,R,T,B = 4, 30, 36, 26
    vmin, vmax = 44, 74
    X = lambda i: L + i*(W-L-R)/27
    Y = lambda v: T + (vmax-v)/(vmax-vmin)*(H-T-B)
    lo, hi = 52, 71
    band = f'<rect x="{L}" y="{Y(hi):.1f}" width="{W-L-R}" height="{Y(lo)-Y(hi):.1f}" style="fill:var(--recovery-t)"/>'
    g = ''
    for v in (50,60,70):
        g += f'<line x1="{L}" x2="{W-R}" y1="{Y(v):.1f}" y2="{Y(v):.1f}" stroke-width="1" style="stroke:var(--line)"/><text x="{W-R+6}" y="{Y(v)+4:.1f}" font-size="12" style="fill:var(--ink-2)">{v}</text>'
    edges = ''.join(f'<line x1="{L}" x2="{W-R}" y1="{Y(e):.1f}" y2="{Y(e):.1f}" stroke-width="1.3" stroke-dasharray="5 4" style="stroke:var(--band-edge)"/>' for e in (lo,hi))
    edges += f'<text x="{L+6}" y="{Y(lo)+15:.1f}" font-size="12" font-weight="700" style="fill:var(--ink-2)">je normaal 52–71 ms</text>'
    nl = ' '.join(f'{"M" if i==0 else "L"}{X(i):.1f},{Y(v):.1f}' for i,v in enumerate(vals))
    al = ' '.join(f'{"M" if i==0 else "L"}{X(i):.1f},{Y(v):.1f}' for i,v in enumerate(avg))
    lines = f'<path d="{nl}" fill="none" stroke-width="1" style="stroke:var(--ink-3)"/>' + ''.join(f'<circle cx="{X(i):.1f}" cy="{Y(v):.1f}" r="2.4" style="fill:var(--ink-3)"/>' for i,v in enumerate(vals[:-1]))
    lines += f'<path d="{al}" fill="none" stroke-width="3.5" stroke-linecap="round" stroke-linejoin="round" style="stroke:var(--recovery)"/>'
    tx, ty = X(27), Y(49)
    today = f'<line x1="{tx:.1f}" x2="{tx:.1f}" y1="{T-6}" y2="{H-B}" stroke-width="1.2" style="stroke:var(--ink)"/>'
    today += f'<circle cx="{tx:.1f}" cy="{ty:.1f}" r="6" style="fill:var(--recovery);stroke:var(--surface)" stroke-width="2.5"/>'
    today += f'<rect x="{tx-104:.1f}" y="{T-30}" width="100" height="24" rx="12" style="fill:var(--ink)"/><text x="{tx-54:.1f}" y="{T-13}" text-anchor="middle" font-size="12.5" font-weight="700" style="fill:var(--bg)">Vannacht 49 ms</text>'
    xl = ''.join(f'<text x="{X(i):.1f}" y="{H-6}" font-size="12" text-anchor="{a}" style="fill:var(--ink-2)">{t}</text>' for i,t,a in ((0,'25 okt','start'),(14,'8 nov','middle'),(27,'22 nov','end')))
    return f'<div class="chart"><svg viewBox="0 0 {W} {H}" role="img" aria-label="HRV per nacht, 25 oktober tot 22 november. Je normaal is 52 tot 71 ms. Het 7-daggemiddelde zakt sinds 18 november; vannacht 49 ms.">{band}{g}{edges}{lines}{today}{xl}</svg></div>'

def page_day():
    rows = [
        ('d-sleep','Slaap','62','','slaapscore · lager dan normaal',66,84,62,'18,6 van 30'),
        ('d-rec','HRV','49','ms','net onder je normaal (52–71)',52,71,49,'20 van 25'),
        ('d-rec','Rusthartslag','54','bpm','2 boven je 7-daggemiddelde',49,54,54,'16 van 20'),
        ('d-rec','Body Battery','50','','bij opstaan · lager dan normaal',62,88,50,'7,5 van 15'),
        ('d-load','Belasting','1,05','','7 dagen ÷ 28 dagen · binnen 0,8–1,3',0.8,1.3,1.05,'10 van 10'),
    ]
    rh = ''.join(f'''<li class="brow {d}"><span class="lab"><i></i>{n}</span><span class="val">{v}<small>{(" "+u) if u else ""}</small></span>
{bandsvg(lo,hi,val)}<span class="w">{wd}</span><span class="pts">{p}</span></li>''' for d,n,v,u,wd,lo,hi,val,p in rows)
    readiness = f'''<section class="panel" aria-labelledby="r-h"><div class="call-top"><div><p class="eyebrow">Gereedheid · onze score, niet die van Garmin</p>
<h2 id="r-h" class="takeaway" style="font-size:24px;line-height:30px;margin-top:6px">Matig: vooral je slaap en Body Battery kosten punten.</h2></div>{score_shape(72,'Matig')}</div>
{readiness_bar()}<p class="formula">72 = slaap 18,6 + HRV 20 + rusthartslag 16 + Body Battery 7,5 + belasting 10. Grijs = punten die je vandaag mist.</p>
<ul class="rows" style="margin-top:8px">{rh}</ul>
<p class="keyline"><span>{BAND_KEY}je normaal (28 dagen)</span><span><svg width="14" height="14" aria-hidden="true"><circle cx="7" cy="7" r="6" style="fill:var(--ink)"/></svg>vandaag</span></p></section>'''
    chart = f'''<section class="panel d-rec" aria-labelledby="hrv-h"><div class="card-h"><span class="chip dom">{I['hrv']}HRV · 4 weken</span>
<button class="round-btn" style="width:44px;height:44px;box-shadow:none;background:var(--raised)" aria-label="Wat is HRV?">{I['info']}</button></div>
<h2 id="hrv-h" class="takeaway" style="margin-top:10px">Je HRV zakt al 4 nachten en ligt vannacht net onder je normaal.</h2>
<div class="seg-range" role="radiogroup" aria-label="Periode" style="margin-top:12px"><span>7 d</span><span class="on">4 w</span><span>3 m</span><span>1 j</span></div>
{hrv_chart()}
<p class="keyline"><span><svg width="10" height="10" aria-hidden="true"><circle cx="5" cy="5" r="3.5" style="fill:var(--ink-3)"/></svg>per nacht</span><span><svg width="22" height="10" aria-hidden="true"><path d="M2 5h18" stroke-width="3.5" stroke-linecap="round" style="stroke:var(--recovery)"/></svg>7-daggemiddelde</span><span><svg width="22" height="12" aria-hidden="true"><rect x="1" y="1" width="20" height="10" style="fill:var(--recovery-t);stroke:var(--band-edge)" stroke-dasharray="3 2"/></svg>je normaal</span></p>
<div class="explain"><b>Wat zie je?</b> Elke stip is één nacht. De dikke lijn is het gemiddelde van 7 nachten; die schommelt minder. De band is je normaal volgens Garmin. Eén lage nacht zegt weinig, een dalend gemiddelde wel.</div></section>'''
    sleep = f'''<section class="panel d-sleep" aria-labelledby="s-h"><span class="chip dom">{I['sleep']}Slaap</span>
<h2 id="s-h" class="takeaway" style="margin-top:10px">6 u 12: ruim een uur korter dan je normaal.</h2>
<ul class="small-list" style="margin-top:6px"><li>In bed<span class="r">00:41 – 07:08</span></li><li>Diep<span class="r">58 min</span></li><li>REM<span class="r">1 u 21</span></li><li>Wakker<span class="r">15 min</span></li></ul></section>'''
    words = f'''<section class="panel" aria-labelledby="t-h"><h2 id="t-h" style="font:700 22px/28px var(--f-display)">Trends in woorden</h2>
<ul class="small-list" style="margin-top:6px"><li><span>Rusthartslag deze week</span><span class="r">{sized('up',14,'vertical-align:-2px')} 1,5 bpm hoger</span></li>
<li><span>Stappen per dag</span><span class="r">gelijk, 9.400</span></li><li><span>Stress overdag</span><span class="r">gelijk, 31</span></li><li><span>Slaapduur</span><span class="r">{sized('down',14,'vertical-align:-2px')} 25 min korter</span></li></ul></section>'''
    main = f'''<header class="topbar"><div><p class="eyebrow">Zondag 22 november</p><h1 class="title">Je dag</h1></div>
<button class="round-btn" aria-label="Kies een dag">{I['days']}</button></header>
<div class="cols"><div class="col">{readiness}{sleep}</div><div class="col">{chart}{words}</div></div>'''
    return frame('Dagdetails', 'days', main, 'Concept Vital: Dagdetails')

# ============================ WORKOUT ============================
def hr_chart():
    random.seed(7)
    s = []
    for m in range(20): s.append(104 + m*1.9 + random.uniform(-1.5,1.5))
    for k in range(6):
        for m in range(6): s.append(146 + m*(3.4+k*0.4) + random.uniform(-1,1))
        for m in range(4): s.append(162+k*2 - (m+1)*6 + random.uniform(-1,1))
    for m in range(16): s.append(138 - m*1.8 + random.uniform(-1.5,1.5))
    pk = 20 + 5*10 + 5
    s[pk] = 178
    n = len(s)
    W,H = 360, 210; L,R,T,B = 4, 28, 34, 24
    vmin, vmax = 95, 190
    X = lambda i: L + i*(W-L-R)/(n-1)
    Y = lambda v: T + (vmax-v)/(vmax-vmin)*(H-T-B)
    zs = ''
    for i,(a,b,nm) in enumerate([(95,114,'Z1'),(114,133,'Z2'),(133,152,'Z3'),(152,171,'Z4'),(171,190,'Z5')]):
        zs += f'<rect x="{L}" y="{Y(b):.1f}" width="{W-L-R}" height="{Y(a)-Y(b):.1f}" style="fill:var(--load-t);opacity:{0.25+i*0.18:.2f}"/>'
        zs += f'<text x="{W-R+5}" y="{(Y(a)+Y(b))/2+4:.1f}" font-size="12" font-weight="700" style="fill:var(--ink-2)">{nm}</text>'
        zs += f'<line x1="{L}" x2="{W-R}" y1="{Y(b):.1f}" y2="{Y(b):.1f}" stroke-width="1" style="stroke:var(--surface)"/>'
    line = ' '.join(f'{"M" if i==0 else "L"}{X(i):.1f},{Y(v):.1f}' for i,v in enumerate(s))
    ann = f'<circle cx="{X(pk):.1f}" cy="{Y(178):.1f}" r="5" style="fill:var(--load);stroke:var(--surface)" stroke-width="2.5"/>'
    ann += f'<text x="{X(pk)+9:.1f}" y="{Y(178)+4:.1f}" font-size="12.5" font-weight="700" style="fill:var(--ink)">max 178</text>'
    x1, x2 = X(20), X(79)
    ann += f'<path d="M{x1:.1f},{T-6} V{T-12} H{x2:.1f} V{T-6}" fill="none" stroke-width="1.4" style="stroke:var(--ink-2)"/><text x="{(x1+x2)/2:.1f}" y="{T-17}" text-anchor="middle" font-size="12.5" font-weight="600" style="fill:var(--ink)">6 × 3 min intervallen</text>'
    xl = ''.join(f'<text x="{X(i):.1f}" y="{H-4}" font-size="12" text-anchor="{a}" style="fill:var(--ink-2)">{t}</text>' for i,t,a in ((0,'0 min','start'),(40,'20','middle'),(80,'40','middle'),(n-1,'48','end')))
    return f'<div class="chart"><svg viewBox="0 0 {W} {H}" role="img" aria-label="Hartslag: 10 minuten opbouw, 6 intervallen van 3 minuten tot in zone 4, maximum 178 bpm, 8 minuten uitlopen.">{zs}<path d="{line}" fill="none" stroke-width="2.4" stroke-linejoin="round" style="stroke:var(--load)"/>{ann}{xl}</svg></div>'

def route():
    pts = [(20,70),(30,52),(48,40),(70,34),(92,30),(112,38),(126,54),(130,74),(118,92),(96,100),(70,104),(46,98),(28,86),(20,70)]
    p = ' '.join(f'{"M" if i==0 else "L"}{x},{y}' for i,(x,y) in enumerate(pts))
    bg = "background-color:var(--raised);background-image:linear-gradient(var(--line) 1px,transparent 1px),linear-gradient(90deg,var(--line) 1px,transparent 1px);background-size:18px 18px;background-position:center"
    return f'<div style="border-radius:16px;overflow:hidden;{bg}"><svg viewBox="0 0 150 130" style="width:100%;height:160px;display:block" aria-hidden="true"><path d="{p}" fill="none" stroke-width="3.5" stroke-linejoin="round" style="stroke:var(--load)"/><circle cx="20" cy="70" r="4.5" style="fill:var(--ink);stroke:var(--surface)" stroke-width="2"/></svg></div>'

def page_workout():
    stats = '''<div class="stats"><div class="stat"><div class="k">Afstand</div><div class="v">8,42<small>km</small></div></div><div class="stat"><div class="k">Tijd</div><div class="v">47:53</div></div>
<div class="stat"><div class="k">Tempo</div><div class="v">5:41<small>/km</small></div></div><div class="stat"><div class="k">Gemiddeld</div><div class="v">151<small>bpm</small></div></div></div>'''
    head = f'''<section class="panel d-load"><span class="chip dom">{I['load']}Hardlopen · intervallen</span>
<h2 class="takeaway" style="font-size:26px;line-height:32px;margin-top:10px">Een stevige training die je lichaam in 2 ochtenden verwerkte.</h2>
<p class="sub" style="margin-top:4px">do 19 nov · 18:04 · trainingseffect aeroob 3,6 · anaeroob 2,1</p>{stats}
<div style="margin-top:14px">{route()}</div></section>'''
    hr = f'''<section class="panel d-load" aria-labelledby="hr-h"><span class="chip dom">{I['heart']}Hartslag</span>
<h2 id="hr-h" class="takeaway" style="margin-top:10px">Zes keer tot in zone 4; tussendoor zakte je steeds binnen 2 minuten terug naar zone 3.</h2>
{hr_chart()}
<ul class="zones" aria-label="Tijd per zone"><li>Zone 5<div class="bar"><i style="width:4%"></i></div><span class="m">2 min</span></li>
<li>Zone 4<div class="bar"><i style="width:34%"></i></div><span class="m">16 min</span></li><li>Zone 3<div class="bar"><i style="width:30%"></i></div><span class="m">14 min</span></li>
<li>Zone 2<div class="bar"><i style="width:19%"></i></div><span class="m">9 min</span></li><li>Zone 1<div class="bar"><i style="width:15%"></i></div><span class="m">7 min</span></li></ul></section>'''
    rows = [
        ('d-rec','HRV','54 → 45 → 58','ms','ochtend 1: 7 ms onder je normaal · ochtend 2: terug',52,71,58,[(54,'hollow'),(45,'square')]),
        ('d-rec','Rusthartslag','51 → 55 → 52','bpm','ochtend 1: 4 hoger · ochtend 2: terug',49,54,52,[(51,'hollow'),(55,'square')]),
        ('d-rec','Body Battery','78 → 58 → 80','','bij opstaan · ochtend 2 weer normaal',62,88,80,[(78,'hollow'),(58,'square')]),
        ('d-sleep','Slaap','80 → 71 → 83','','slaapscore · ochtend 1 iets lager',66,84,83,[(80,'hollow'),(71,'square')]),
    ]
    rh = ''.join(f'''<li class="brow {d}"><span class="lab"><i></i>{n}</span><span class="val" style="font-size:15px">{v}<small>{(" "+u) if u else ""}</small></span>
{bandsvg(lo,hi,val,'var(--d)',ex)}<span class="w" style="grid-column:1/-1">{wd}</span></li>''' for d,n,v,u,wd,lo,hi,val,ex in rows)
    resp = f'''<section class="panel" aria-labelledby="m-h"><span class="chip dom d-rec">{I['heart']}De ochtenden erna</span>
<h2 id="m-h" class="takeaway" style="margin-top:10px">Ochtend 1 lag je HRV 7 ms onder je normaal. Ochtend 2 was alles terug.</h2>
<p class="keyline"><span><span style="width:14px;height:14px;border-radius:50%;border:2.5px solid var(--ink-2);display:inline-block"></span>ervoor (do)</span>
<span class="d-rec"><span style="width:14px;height:14px;border-radius:3px;background:var(--recovery);display:inline-block"></span>ochtend 1 (vr)</span>
<span><span style="width:16px;height:16px;border-radius:50%;background:var(--recovery);display:inline-block"></span>ochtend 2 (za)</span>
<span>{BAND_KEY}je normaal</span></p>
<ul class="rows" style="margin-top:6px">{rh}</ul></section>'''
    comp = f'''<section class="panel" aria-labelledby="c-h"><h2 id="c-h" style="font:700 22px/28px var(--f-display)">Vergeleken met eerder</h2>
<p class="sub" style="margin-top:4px">Je laatste 5 intervaltrainingen</p>
<ul class="small-list" style="margin-top:6px"><li>Hartslag bij hetzelfde tempo<span class="r">{sized('down',14,'vertical-align:-2px')} 4 bpm lager</span></li>
<li>Daling 1 min na interval<span class="r">31 slagen, normaal 27</span></li><li>HRV ochtend 2<span class="r">gelijk aan normaal</span></li></ul></section>'''
    main = f'''<header class="topbar"><a class="back" href="#">{sized('back',20)}Trainingen</a>
<button class="round-btn" aria-label="Uitleg">{I['info']}</button></header>
<div class="cols"><div class="col">{head}{comp}</div><div class="col">{hr}{resp}</div></div>'''
    return frame('Training', 'workouts', main, 'Concept Vital: Training')

# ============================ WHAT WORKS ============================
def strip(sd, dom, label_left='lager', label_right='hoger'):
    W,H = 340, 74; L,R = 4, 4
    X = lambda v: L + (v+1.5)/3*(W-L-R)
    s = f'<text x="{X(0):.1f}" y="12" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">je normale schommeling</text>'
    s += f'<line x1="{L}" x2="{W-R}" y1="36" y2="36" stroke-width="2" style="stroke:var(--line)"/>'
    s += f'<rect x="{X(-0.5):.1f}" y="24" width="{X(0.5)-X(-0.5):.1f}" height="24" rx="12" style="fill:var(--raised);stroke:var(--band-edge)" stroke-width="1.2" stroke-dasharray="4 3"/>'
    s += f'<line x1="{X(0):.1f}" x2="{X(0):.1f}" y1="20" y2="52" stroke-width="1.5" style="stroke:var(--ink-3)"/>'
    s += f'<line x1="{X(0):.1f}" x2="{X(sd):.1f}" y1="36" y2="36" stroke-width="5" stroke-linecap="round" style="stroke:{dom}"/>'
    s += f'<circle cx="{X(sd):.1f}" cy="36" r="8" style="fill:{dom};stroke:var(--surface)" stroke-width="3"/>'
    s += f'<text x="{X(0):.1f}" y="68" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">geen verschil</text>'
    s += f'<text x="{L}" y="68" font-size="12" style="fill:var(--ink-2)">← {label_left}</text><text x="{W-R}" y="68" text-anchor="end" font-size="12" style="fill:var(--ink-2)">{label_right} →</text>'
    return f'<svg class="strip" viewBox="0 0 {W} {H}" aria-hidden="true">{s}</svg>'

def effect(dcls, icon, chip, title, sd, dom, n, same, word, valence, sub):
    arrow = 'up' if valence.startswith('gunstig') else 'down'
    return f'''<article class="panel effect {dcls}"><div class="who"><span class="chip dom">{I[icon]}{chip}</span><span class="size">{word}</span></div>
<h3>{title}</h3>{strip(sd, dom)}
<p class="foot" style="display:flex;align-items:center;gap:6px;color:var(--ink)">{sized(arrow,14)}<b>{valence}</b></p>
<p class="foot">{same} van de {n} keer dezelfde kant op · n = {n} · {sub}</p></article>'''

def page_works():
    head = f'''<section class="panel"><h2 class="takeaway" style="font-size:24px;line-height:30px">3 dingen hebben een duidelijk effect op je volgende ochtend.</h2>
<p class="sub" style="margin-top:6px">Gemeten tegen je eigen normale schommeling (de gestippelde zone). Hoe verder de stip daarbuiten, hoe groter het effect.</p></section>'''
    e1 = effect('d-rec','hrv','Yoga ’s avonds','Na yoga is je HRV de volgende ochtend 6,2 ms hoger.',0.9,'var(--recovery)',7,6,'duidelijk','gunstig voor je herstel','vergeleken met dagen zonder training')
    e2 = effect('d-load','load','Basketbal na 19:00','Na basketbal laat op de avond is je HRV 8,1 ms lager.',-1.1,'var(--load)',9,8,'duidelijk','minder gunstig voor je herstel','vergeleken met trainingen vóór 12:00')
    e3 = effect('d-sleep','journal','Dagboek: alcohol','Na alcohol is je slaapscore 9 punten lager.',-0.8,'var(--sleep)',11,9,'duidelijk','minder gunstig voor je slaap','vergeleken met 38 dagen zonder')
    small = f'''<section class="panel"><h2 style="font:700 22px/28px var(--f-display)">Kleine effecten</h2>
<p class="sub" style="margin-top:4px">Binnen je normale schommeling: geen duidelijk verschil.</p>
<ul class="small-list" style="margin-top:6px"><li>Krachttraining → slaap<span class="r">+2 · n = 8</span></li><li>Sauna → rusthartslag<span class="r">−1 bpm · n = 6</span></li><li>Twee dagen basketbal → HRV<span class="r">−3 ms · n = 5</span></li></ul>
<div class="progress"><span class="foot" style="color:var(--ink)">4 patronen hebben nog data nodig. Dichtstbij: <b>laat gegeten</b>, 3 van 5.</span><span class="dots" aria-hidden="true"><i class="f"></i><i class="f"></i><i class="f"></i><i></i><i></i></span></div></section>'''
    note = f'<p class="note">{I["info"]}Dit zijn verbanden in jouw gegevens, geen bewijs. Er speelt vaak meer mee, zoals werk of reizen.</p>'
    main = f'''<header class="topbar"><div><p class="eyebrow">Laatste 90 dagen · 64 trainingen</p><h1 class="title">Wat werkt</h1></div>
<button class="round-btn" aria-label="Uitleg">{I['info']}</button></header>
<div class="cols"><div class="col">{head}{e1}{e2}</div><div class="col">{e3}{small}{note}</div></div>'''
    return frame('Wat werkt', 'works', main, 'Concept Vital: Wat werkt')

os.makedirs(OUT, exist_ok=True)
for name, fn in (('today', page_today), ('day', page_day), ('workout', page_workout), ('what-works', page_works)):
    open(f'{OUT}/{name}.html', 'w').write(fn())
print('ok')
