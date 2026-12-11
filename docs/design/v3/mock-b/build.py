#!/usr/bin/env python3
"""Concept B mock: "Het verhaal van je lijf". Invented, synthetic data only. Run: python3 build.py"""
import json, os

OUT = os.path.dirname(os.path.abspath(__file__))
BODY = json.load(open(os.path.join(OUT, "..", "..", "v2", "final", "src", "body.json")))

# ------------------------------------------------------------------ synthetic data (consistent across pages)
# Mock date: zondag 22 november 2026. Basketbal za 21 nov 19:30-21:02. Readiness 66. HRV 46 (normaal 52-71).
# Rechterkuit stijf, matig, sinds do 19 nov (dag 4). Linkerknie spierpijn, licht, sinds di 17 nov, bijna weg.
WEEK = [("ma", 70, "yoga"), ("di", 300, "basketbal"), ("wo", 340, "basketbal"), ("do", 0, None),
        ("vr", 60, "yoga"), ("za", 380, "basketbal"), ("zo", 0, None)]
WEEK_SUM = sum(v for _, v, _ in WEEK)          # 1150
HRV28 = [61, 58, 64, 60, 57, 63, 66, 59, 62, 60, 55, 61, 65, 63, 58, 60, 62, 57, 61, 64, 60, 56, 59, 62, 57, 55, 58, 46]
# daily load, 42 days (6 weeks) ending today; derived 7-day sum and 28-day weekly average
PATTERN = [[70, 0, 280, 0, 60, 300, 0], [70, 0, 290, 0, 0, 320, 0], [70, 260, 0, 0, 60, 310, 0],
           [70, 0, 300, 0, 60, 340, 0], [0, 280, 300, 0, 60, 320, 0], [70, 300, 340, 0, 60, 380, 0]]
PATTERN[2] = [70, 260, 0, 60, 60, 310, 0]
DAILY = [v for w in PATTERN for v in w]
WEEK_NORM = round(sum(DAILY[-28:]) / 4)                         # your average week over the last 28 days
WEEK_LO, WEEK_HI = round(WEEK_NORM * .85), round(WEEK_NORM * 1.15)  # "normal" band (rule to be fixed in the ADR)
VO2 = [46, 46, 46, 47, 47, 47, 47, 47, 48, 48, 48, 48]

HATCH = ('<svg width="0" height="0" style="position:absolute" aria-hidden="true"><defs>'
         '<pattern id="hatch" width="5" height="5" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">'
         '<rect width="5" height="5" style="fill:var(--surface)"/><rect width="2.4" height="5" style="fill:var(--ink)"/></pattern></defs></svg>')

ICONS = {
    "today": '<circle cx="12" cy="12" r="4"/><path d="M12 3v2M12 19v2M3 12h2M19 12h2M5.6 5.6l1.4 1.4M17 17l1.4 1.4M5.6 18.4 7 17M17 7l1.4-1.4"/>',
    "story": '<path d="M4 18h16M6 18V9M11 18V5M16 18v-7"/>',
    "body": '<circle cx="12" cy="4.6" r="2.2"/><path d="M7 9h10M12 9v6.2M12 15.2l-2.8 5.6M12 15.2l2.8 5.6M8 9l-1 5.5M16 9l1 5.5"/>',
    "train": '<path d="M3 12h4l2-5 4 10 2-5h6"/>',
    "works": '<circle cx="6" cy="7" r="2.5"/><circle cx="18" cy="17" r="2.5"/><path d="M8 8.5 16 15.5"/><path d="M14 7h4v4"/>',
    "set": '<path d="M4 7h10M18 7h2M4 17h4M12 17h8"/><circle cx="16" cy="7" r="2"/><circle cx="10" cy="17" r="2"/>',
    "sun": '<circle cx="12" cy="14" r="4"/><path d="M12 5v2M5 14H3M21 14h-2M6.5 8.5 7.9 9.9M17.5 8.5l-1.4 1.4M3 19h18"/>',
    "moon": '<path d="M19 14.5A7.5 7.5 0 0 1 9.5 5a7.5 7.5 0 1 0 9.5 9.5Z"/>',
}
TABS = [("today", "Vandaag", "today"), ("story", "Verloop", "story"), ("body", "Lichaam", "body"),
        ("train", "Trainingen", "train"), ("works", "Wat werkt", "works")]


def icon(name):
    return f'<svg viewBox="0 0 24 24" aria-hidden="true">{ICONS[name]}</svg>'


def shell(title, active, body, desc):
    tabs = "".join(f'<li><a href="#"{" aria-current=page" if k == active else ""}>{icon(i)}{l}</a></li>' for k, l, i in TABS)
    side = "".join(f'<a href="#"{" aria-current=page" if k == active else ""}>{icon(i)}{l}</a>' for k, l, i in TABS)
    return f'''<!doctype html><html lang="nl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>{title} - GarminCoach concept B</title><meta name="description" content="{desc}"><link rel="stylesheet" href="b.css"></head>
<body>{HATCH}
<div class="status" aria-hidden="true"><span class="num">9:41</span><span class="bat"></span></div>
<nav class="side" aria-label="Hoofdmenu"><div class="brand">GarminCoach</div>{side}<span class="sp"></span>
<a href="#">{icon("set")}Instellingen</a><p class="sync">Gesynchroniseerd om 07:12</p></nav>
<main class="app">{body}</main>
<nav class="tabbar" aria-label="Tabbladen"><ul>{tabs}</ul></nav>
</body></html>'''


def body_svg(view, marks, cls=""):
    s = [f'<svg class="body {cls}" viewBox="-6 0 212 444" role="img" aria-label="Lichaam, {"voorkant" if view == "front" else "achterkant"}">',
         f'<path class="sil" d="{BODY["silhouette"]}"/><path class="sil" d="{BODY["head"]}"/>'
         + "".join(f'<path class="sil" d="{h}"/>' for h in BODY["hands"])]
    for sh in BODY["shapes"]:
        if sh["view"] != view:
            continue
        k = marks.get(sh["id"], "")
        s.append(f'<path class="part {k}" d="{sh["d"]}"/>')
        if not k and "mini" not in cls:
            s += [f'<path class="fib" d="{f}"/>' for f in sh["fibres"]]
    return "".join(s) + "</svg>"


MARKS = {"knee-left": "mild", "gastrocnemius-right": "mod"}
MARKS_EVE = {"knee-left": "mild", "gastrocnemius-right": "mild"}


def nl(n):
    return f"{n:,}".replace(",", ".")


# ------------------------------------------------------------------ evidence minis
def ev_sleep(slept="6 u 41", frac=401 / 470, need="7 u 50"):
    return f'''<div class="need" role="img" aria-label="Geslapen {slept}, nodig {need}"><span class="fill" style="width:{frac*100:.1f}%"></span>
      <span class="tick" style="left:calc(100% - 2px)"></span></div>
      <div class="need-l"><span><span class="mk sq m-sleep"></span> <b class="num">{slept}</b> geslapen</span><span>nodig <b class="num">{need}</b></span></div>
      <p class="kv only-wide"><span class="mk ci m-hrv"></span> HRV <b>46</b>ms · onder je normaal (52–71)</p>'''


def ev_heal(today_sev=None):
    # do vr za zo | ma di wo do : days 1..8, usual end band day 4-6
    cells = []
    days = [("do", "mod"), ("vr", "mod"), ("za", "mod"), ("zo", today_sev), ("ma", ""), ("di", ""), ("wo", ""), ("do", "")]
    for i, (d, sev) in enumerate(days):
        if i == 3 and sev is None:
            c = '<span class="q" aria-label="nog niet ingevuld">?</span>'
        elif sev:
            c = f'<span class="sev {sev}"></span>'
        else:
            c = ''
        cells.append(f'<div class="d{" today" if i == 3 else ""}"><span class="c">{c}</span>{"vandaag" if i == 3 else d}</div>')
    return f'''<div class="heal"><div><div class="days" role="img" aria-label="Rechterkuit: donderdag, vrijdag en zaterdag matig. Vandaag dag 4. Bij jou meestal weg na 4 tot 6 dagen.">
      <span class="usual" style="left:calc(100%/8*3);width:calc(100%/8*3)"><em>meestal weg</em></span>{"".join(cells)}</div></div>
      <div class="minibody only-phone" aria-hidden="true">{body_svg("front", MARKS, "mini")}{body_svg("back", MARKS, "mini")}</div></div>'''


def ev_week():
    lo, hi, mx = 0, 1400, 1400
    pos = lambda v: f"{(v - lo) / (hi - lo) * 100:.1f}%"
    bars = []
    for d, v, kind in WEEK:
        h = f'<i class="{"yoga" if kind == "yoga" else ""}" style="height:{max(0, v / 400 * 30):.0f}px"></i>' if v else ''
        lab = {"yoga": "yoga", "basketbal": "basket", None: "rust"}[kind]
        bars.append(f'<div class="c{" rest" if not v else ""}"><span class="bar">{h}</span>{d}<span class="t">{lab}</span></div>')
    return f'''<div class="strip" role="img" aria-label="Belasting 7 dagen {nl(WEEK_SUM)}, je normale week {nl(WEEK_LO)} tot {nl(WEEK_HI)}">
      <span class="axis"></span><span class="bandr" style="left:{pos(WEEK_LO)};width:calc({pos(WEEK_HI)} - {pos(WEEK_LO)})"></span>
      <span class="v" style="left:{pos(WEEK_SUM)}"></span></div>
      <div class="strip-l"><span style="left:{pos(WEEK_LO)};transform:translateX(-100%);padding-right:6px">je normale week</span><span style="left:{pos(WEEK_SUM)};font-weight:650;color:var(--ink)" class="num">{nl(WEEK_SUM)}</span></div>
      <div class="wk only-wide" aria-hidden="true">{"".join(bars)}</div>'''


def ev_fit():
    return '''<div class="slope"><span class="mk di m-rhr"></span><span>Rusthartslag gem. <b>54</b> → <b>51</b>bpm · rustiger</span>
      <span class="mk ring"></span><span>VO2 max <b>47</b> → <b>48</b> · beter</span></div>'''


def chapter(when, word, dom, text, ev="", more="", node=""):
    ch = f'<span class="chev" aria-hidden="true">›</span>' if more else ""
    return f'''<li><span class="node {node}" aria-hidden="true"></span><a class="ch-a" href="#"{f' aria-label="{word}, {dom}. Open {more}"' if more else ""}>
      <p class="ch-when">{when}</p><div class="ch-head"><h3 class="ch-word">{word}</h3><span class="ch-dom">{dom} {ch}</span></div>
      <p class="ch-text">{text}</p>{f'<div class="ch-ev">{ev}</div>' if ev else ''}</a></li>'''


def story(chs, label="Hoe je ervoor staat"):
    return f'<section class="sec" aria-label="{label}"><ol class="panel story">{"".join(chs)}</ol></section>'


def hero(h1, act, basis):
    return f'<header class="hero"><h1>{h1}</h1><p class="act">{act}</p><div class="basis">{basis}</div></header>'


def top(when, ic="sun"):
    return f'''<div class="top"><p class="when">{icon(ic)}{when}</p><a class="iconbtn" href="#" aria-label="Instellingen">{icon("set")}</a></div>'''


def dayword(word, n):
    steps = "".join(f'<i class="{"on" if i < n else ""}"></i>' for i in range(4))
    return f'<span class="dayword">Advies <b>{word}</b><span class="steps" aria-label="stap {n} van 4">{steps}</span></span>'


def yours_morning():
    return '''<section class="sec"><div class="sec-h"><h2>Jouw deel</h2></div><div class="panel pad yours">
      <div class="lead"><h3>Vertel hoe het voelt</h3><span>2 vragen · telt mee in je advies</span></div>
      <p class="qlabel">Hoeveel energie heb je?</p>
      <div class="seg tall"><span>Leeg</span><span>Moe</span><span>Oké</span><span>Fris</span><span>Vol</span></div>
      <p class="qlabel"><span class="sev mod"></span>Je rechterkuit, vergeleken met gisteren?</p>
      <div class="seg"><span>Beter</span><span>Hetzelfde</span><span>Slechter</span><span>Weg</span></div>
      <a class="btn" href="#">Opslaan</a></div></section>'''


def then_panel():
    def sl(a, b, lo, hi, cls):
        y = lambda v: 22 - (v - lo) / (hi - lo) * 18
        return (f'<svg viewBox="0 0 64 26" aria-hidden="true"><line x1="6" y1="{y(a):.1f}" x2="58" y2="{y(b):.1f}" stroke="var(--ink3)" stroke-width="1.5"/>'
                f'<circle cx="6" cy="{y(a):.1f}" r="3" fill="var(--surface)" stroke="var(--ink3)" stroke-width="1.5"/>'
                f'<circle cx="58" cy="{y(b):.1f}" r="4.5" style="fill:var(--m,var(--ink))" class="{cls}"/></svg>')
    rows = [
        ("di m-rhr", "Rusthartslag", "bpm", "54", "51", sl(54, 51, 49, 56, "m-rhr"), "rustiger"),
        ("ci m-hrv", "HRV", "ms", "56", "59", sl(56, 59, 52, 62, "m-hrv"), "iets hoger"),
        ("ring", "VO2 max", "Garmin", "47", "48", sl(47, 48, 45, 50, "m-ink"), "beter"),
        ("sq m-sleep", "Slaap", "u:min", "7:02", "7:14", sl(422, 434, 400, 460, "m-sleep"), "gelijk"),
        ("sev", "Pijndagen", "per 4 weken", "9", "6", sl(9, 6, 0, 14, "m-ink"), "minder"),
    ]
    out = []
    for mk, lab, sub, a, b, svg, w in rows:
        m = '<span class="sev mod"></span>' if mk == "sev" else f'<span class="mk {mk}"></span>'
        out.append(f'<div class="r">{f"<span class=lab>{m}<span>{lab}<small>{sub}</small></span></span>"}'
                   f'<span class="a">{a}</span>{svg}<span class="b">{b}</span><span class="w">{w}</span></div>')
    return f'''<section class="sec"><div class="sec-h"><h2>Jij nu, en 4 weken geleden</h2><a href="#">Verloop ›</a></div>
      <div class="panel then"><p class="takeaway" style="padding-top:14px">Je bent fitter dan eind oktober: een rustiger hart en een hogere VO2 max.</p>
      <div class="hd"><span></span><span>26 okt–<br>1 nov</span><span></span><span>16–22<br>nov</span><span></span></div>{"".join(out)}
      <p class="foot" style="padding-top:8px">Gemiddelden per nacht over 7 dagen; pijndagen uit je lichaamslog. Jij tegenover jezelf, geen vergelijking met anderen.</p></div></section>'''


def body_panel(marks, items):
    li = "".join(f'<li><span class="sev {s}"></span><span>{t}</span></li>' for s, t in items)
    return f'''<section class="sec only-wide"><div class="sec-h"><h2>Je lijf</h2><a href="#">Lichaam ›</a></div>
      <div class="panel"><div class="bigbody"><figure>{body_svg("front", marks)}<figcaption>Voorkant</figcaption></figure>
      <figure>{body_svg("back", marks)}<figcaption>Achterkant</figcaption></figure></div><ul class="callouts">{li}</ul></div></section>'''


def works_line():
    return '''<section class="sec"><div class="sec-h"><h2>Wat werkt voor jou</h2><a href="#">Alles ›</a></div>
      <a class="panel pad" href="#" style="display:block"><p class="takeaway">Na een yogadag meld je je kuit vaker als ‘beter’: 4 van 5 keer.</p>
      <p class="foot" style="margin-top:6px">Uit je lichaamslog, 5 keer gezien. Een verband, geen bewijs.</p></a></section>'''


def last_training():
    return '''<section class="sec"><div class="panel"><a class="row" href="#"><span class="mk ba m-load"></span><span class="grow">
      <span class="t1" style="display:block">Basketbal, gisteren 19:30</span><span class="t2">1:32 · zwaarder dan je normaal · 38 min in zone 4–5</span></span><span class="chev">›</span></a></div></section>'''


# ------------------------------------------------------------------ pages
def today_morning():
    chs = [
        chapter("Vannacht", "Nog bezig", "Slaap en herstel",
                "<b>Korter geslapen</b> dan je nodig had, en je hart kwam minder tot rust.",
                ev_sleep(), "Alle cijfers"),
        chapter("Sinds donderdag", "Op schema", "Lichaam",
                "Je rechterkuit is <b>dag 4 stijf</b>. Bij jou meestal weg na 4 tot 6 dagen. Je knie: <b>bijna weg</b>.",
                ev_heal(), "Kuit"),
        chapter("Afgelopen 7 dagen", "Meer dan normaal", "Belasting",
                "<b>Een kwart meer</b> dan je normale week: 3× basketbal, 2× yoga. Rust past nu goed.",
                ev_week(), "Week"),
        chapter("Afgelopen 4 weken", "Fitter", "Conditie",
                "Je hart is rustiger en je VO2 max steeg. Wat je doet, werkt.", f'<div class="only-wide">{ev_fit()}</div>', "Verloop"),
    ]
    h = hero("Je lijf is nog bezig met zaterdag.",
             "Beweeg vandaag rustig. Yoga of een wandeling past goed.",
             f'{dayword("Rustige dag", 2)}<span>gereedheid <b class="num">66</b></span><a href="#">nog zonder jouw gevoel ↓</a>')
    left = top("zondag 22 november · 07:48") + h + story(chs)
    right = (body_panel(MARKS, [("mod", "<b>Rechterkuit</b>, stijf · matig · dag 4 van meestal 4–6"),
                                ("", "<b>Linkerknie</b>, spierpijn · licht · bijna weg")])
             + yours_morning() + then_panel() + works_line() + last_training())
    return shell("Vandaag, ochtend", "today", f'<div class="wide"><div class="colL">{left}</div><div class="colR">{right}</div></div>',
                 "Concept B, Vandaag in de ochtend")


def bb_day():
    # Body Battery 07:00 -> 21:40, with yoga at 17:10 and two stress moments
    pts = [(7, 52), (8, 50), (9, 49), (10, 46), (11, 45), (12, 42), (13, 41), (14, 43), (15, 41), (16, 39), (17, 38),
           (17.2, 38), (17.8, 33), (18.5, 34), (19, 34), (20, 33), (21, 32), (21.67, 31)]
    W, H = 300, 76
    X = lambda t: 4 + (t - 7) / (22 - 7) * (W - 8)
    Y = lambda v: 6 + (60 - v) / 40 * (H - 18)
    d = "M" + " L".join(f"{X(t):.1f},{Y(v):.1f}" for t, v in pts)
    return f'''<svg class="chart" width="100%" height="{H + 18}" viewBox="0 0 {W} {H + 18}" preserveAspectRatio="xMinYMin meet" role="img" aria-label="Body Battery van 52 om 7 uur naar 31 nu. Yoga om 17:10.">
      <rect class="bandr" x="{X(15):.1f}" y="4" width="{X(16.5)-X(15):.1f}" height="{H-14}" opacity=".0"/>
      <rect x="{X(17.17):.1f}" y="4" width="{X(17.75)-X(17.17):.1f}" height="{H-12}" fill="var(--band)"/>
      <text x="{X(17.46):.1f}" y="{H+12}" text-anchor="middle">yoga</text>
      <line class="gridl" x1="4" x2="{W-4}" y1="{H-6}" y2="{H-6}"/>
      <path d="{d}" fill="none" stroke="var(--bb)" stroke-width="2.5" stroke-linejoin="round"/>
      <polygon points="{X(7)},{Y(52)-6} {X(7)+5.5},{Y(52)+4} {X(7)-5.5},{Y(52)+4}" fill="var(--bb)"/>
      <polygon points="{X(21.67)},{Y(31)-7} {X(21.67)+6.5},{Y(31)+5} {X(21.67)-6.5},{Y(31)+5}" fill="var(--bb)" stroke="var(--surface)" stroke-width="2"/>
      <text x="{X(7)+10:.1f}" y="{Y(52)-2:.1f}" class="b">52</text><text x="{X(21.67)-10:.1f}" y="{Y(31)-8:.1f}" text-anchor="end" class="b">31 nu</text>
      <text x="4" y="{H+12}">07:00</text><text x="{X(12):.1f}" y="{H+12}" text-anchor="middle">12:00</text></svg>'''


def today_evening():
    chs = [
        chapter("Vandaag", "Rustig", "Energie en stress",
                "Yoga om 17:10, verder weinig stress. Je Body Battery zakte <b>van 52 naar 31</b>: een gewone dag voor jou.",
                f'<p class="kv"><span class="mk tr m-bb"></span> Body Battery vandaag</p>{bb_day()}', "Dag"),
        chapter("Sinds donderdag", "Herstelt", "Lichaam",
                "Je meldde vanochtend <b>‘beter’</b> voor je rechterkuit. Dag 4, precies zoals eerdere keren.",
                ev_heal("mild"), "Kuit"),
        chapter("Afgelopen 7 dagen", "Meer dan normaal", "Belasting",
                "Met deze rustdag zakt je week <b>dinsdag</b> terug naar je normaal. Rust hoort erbij.", ev_week(), "Week"),
        chapter("Afgelopen 4 weken", "Fitter", "Conditie",
                "Je hart is rustiger en je VO2 max steeg.", f'<div class="only-wide">{ev_fit()}</div>', "Verloop"),
    ]
    h = hero("Een rustige dag, zoals je lijf vroeg.",
             "Nu vooral slapen: ga rond 22:45 naar bed.",
             '<span>Vannacht nodig <b class="num">7 u 50</b></span><span>gisteren <b class="num">1 u 09</b> tekort</span>')
    moment = '''<section class="sec"><div class="sec-h"><h2>Jouw deel</h2></div><div class="panel pad yours">
      <div class="lead"><h3>Iets dat je dag kleurde?</h3><span>1 tik, of overslaan</span></div>
      <div class="chips"><span>Stretchen</span><span>Sauna</span><span>Laat gegeten</span><span>Alcohol</span><span>Schermtijd laat</span><span>Cafeïne na 14:00</span><span class="dash">Niets bijzonders</span></div>
      <p class="foot" style="margin-top:12px">Morgen zie je wat het met je nacht deed. In Wat werkt telt het vanaf 5 keer.</p></div></section>'''
    left = top("zondag 22 november · 21:40", "moon") + h + story(chs)
    right = (body_panel(MARKS_EVE, [("mild", "<b>Rechterkuit</b>, stijf · licht · vanochtend beter"),
                                    ("", "<b>Linkerknie</b>, spierpijn · licht · bijna weg")]) + moment + then_panel())
    return shell("Vandaag, avond", "today", f'<div class="wide"><div class="colL">{left}</div><div class="colR">{right}</div></div>',
                 "Concept B, Vandaag in de avond")


def today_notin():
    chs = [
        chapter("Vannacht", "Nog niet binnen", "Slaap en herstel",
                "Je horloge heeft je nacht nog niet doorgestuurd. Dat gebeurt bij jou <b>meestal rond 07:20</b>. Open Garmin Connect op je telefoon om het te versnellen.",
                '<p class="kv" style="margin-top:0">Laatst binnen: zaterdag 21:14</p>', "", "pending"),
        chapter("Sinds donderdag", "Op schema", "Lichaam",
                "Je rechterkuit is <b>dag 4 stijf</b>. Bij jou was dat eerder na 4 tot 6 dagen weg.", ev_heal(), "Kuit"),
        chapter("Afgelopen 7 dagen", "Meer dan normaal", "Belasting",
                "Drie keer basketbal en twee keer yoga: <b>een kwart meer</b> dan je normale week.", ev_week(), "Week"),
        chapter("Afgelopen 4 weken", "Fitter", "Conditie",
                "Je hart is rustiger en je VO2 max steeg.", f'<div class="only-wide">{ev_fit()}</div>', "Verloop"),
    ]
    h = hero("Je nacht komt nog binnen. De rest weet je al.",
             "Voorlopig: hou het rustig. Je week was vol en je kuit herstelt nog.",
             f'{dayword("Rustige dag", 2)}<span>voorlopig, zonder je nacht</span>')
    body = top("zondag 22 november · 06:52") + h + story(chs) + '<div style="height:20px"></div>' + yours_morning()
    return shell("Vandaag, nacht nog niet binnen", "today", f'<div class="narrow">{body}</div>', "Concept B, nacht nog niet binnen")


def today_new():
    chs = [
        chapter("Vannacht", "6 u 41 geslapen", "Slaap en herstel",
                "Wat normaal is <b>voor jou</b> weten we na 14 nachten. Tot dan tonen we je waarden zonder oordeel.",
                '<div class="need" role="img" aria-label="5 van 14 nachten"><span class="fill" style="width:35.7%;background:var(--ink)"></span></div><div class="need-l"><span><b class="num">5</b> van 14 nachten</span><span>nog 9</span></div>',
                "", "learn"),
        chapter("Je lijf", "Niets gemeld", "Lichaam",
                "Voel je ergens iets? Tik het aan op je lichaam. Dan volgen we samen hoe het herstelt.", "", "Plek toevoegen", "learn"),
        chapter("Afgelopen 7 dagen", "3 trainingen", "Belasting",
                "Twee keer basketbal, één keer yoga. Na 4 weken weten we wat een <b>normale week</b> voor je is.", "", "", "learn"),
        chapter("Je startpunt", "VO2 max 47", "Conditie",
                "Dit is je beginpunt. Over 4 weken zie je hier of je fitter wordt.", "", "", "learn"),
    ]
    h = hero("We leren je lijf kennen.",
             "Dag 5 van 14. Train zoals je gewend bent; wij kijken mee.",
             '<span>Advies volgt na <b class="num">7</b> nachten</span>')
    body = top("woensdag 18 november · 07:31") + h + story(chs, "Wat we al weten")
    return shell("Vandaag, nieuw", "today", f'<div class="narrow">{body}</div>', "Concept B, eerste week")


def heal_detail():
    # healing curve: x = day 1..9 since onset, y = severity 3 ernstig .. 0 weg
    W, H, L, R, T, B = 329, 190, 52, 8, 10, 44
    X = lambda d: L + (d - 1) / 8 * (W - L - R)
    Y = lambda s: T + (3 - s) / 3 * (H - T - B)
    past = [[2, 2, 1, 1, 0], [2, 1, 1, 0], [2, 2, 2, 1, 1, 0]]  # aug (5), sep (4), okt (6)
    now = [2, 2, 2]
    g = [f'<rect class="bandr" x="{X(4):.1f}" y="{T}" width="{X(6)-X(4):.1f}" height="{H-T-B}"/>',
         f'<line class="edge" x1="{X(4):.1f}" x2="{X(4):.1f}" y1="{T}" y2="{H-B}"/><line class="edge" x1="{X(6):.1f}" x2="{X(6):.1f}" y1="{T}" y2="{H-B}"/>',
         f'<text x="{X(5):.1f}" y="{T+12}" text-anchor="middle">meestal weg</text>']
    for s, lab in [(3, "ernstig"), (2, "matig"), (1, "licht"), (0, "weg")]:
        g.append(f'<line class="gridl" x1="{L}" x2="{W-R}" y1="{Y(s):.1f}" y2="{Y(s):.1f}"/><text x="0" y="{Y(s)+4:.1f}">{lab}</text>')
    for p in past:
        d = "M" + " L".join(f"{X(i+1):.1f},{Y(v):.1f}" for i, v in enumerate(p))
        g.append(f'<path d="{d}" fill="none" stroke="var(--ink3)" stroke-width="1.5" stroke-dasharray="1 0" opacity=".55"/>')
    d = "M" + " L".join(f"{X(i+1):.1f},{Y(v):.1f}" for i, v in enumerate(now))
    g.append(f'<path d="{d}" fill="none" stroke="var(--ink)" stroke-width="2.5"/>')
    for i, v in enumerate(now):
        g.append(f'<circle cx="{X(i+1):.1f}" cy="{Y(v):.1f}" r="4.5" fill="var(--ink)"/>')
    g.append(f'<circle cx="{X(4):.1f}" cy="{Y(2):.1f}" r="7" fill="var(--surface)" stroke="var(--ink)" stroke-width="2" stroke-dasharray="3 2"/>'
             f'<text x="{X(4):.1f}" y="{Y(2)+4:.1f}" text-anchor="middle" class="b" style="font-size:10px">?</text>')
    for dd in range(1, 10):
        g.append(f'<text x="{X(dd):.1f}" y="{H-B+16}" text-anchor="middle"{" class=b" if dd == 4 else ""}>{dd}</text>')
    g.append(f'<text x="{W-R}" y="{H}" text-anchor="end">dagen sinds het begon →</text>')
    chart = f'<svg class="chart" width="{W}" height="{H}" viewBox="0 0 {W} {H}" style="max-width:100%;height:auto" role="img" aria-label="Rechterkuit: dag 1 tot 3 matig. Eerdere keren, grijs, waren na 4, 5 en 6 dagen weg.">{"".join(g)}</svg>'
    log = [("do 19 nov", "mod", "Stijf, matig", "de dag na basketbal (wo)"),
           ("vr 20 nov", "mod", "Hetzelfde", "yoga 's avonds"),
           ("za 21 nov", "mod", "Hetzelfde", "basketbal 1:32, zwaar"),
           ("zo 22 nov", "q", "Nog niet ingevuld", "")]
    rows = "".join(f'<tr><td class="num" style="white-space:nowrap">{d}</td><td>{"<span class=q>?</span>" if s == "q" else f"<span class=\"sev {s}\"></span>"}</td><td><b>{a}</b><br><span class="foot">{c}</span></td></tr>' for d, s, a, c in log)
    body = f'''<div class="top"><a class="back" href="#">‹ Vandaag</a></div>
    <header class="hero" style="padding-bottom:16px"><p class="ch-when" style="font-size:15px">Rechterkuit · stijf · sinds donderdag 19 nov</p>
      <h1 style="font-size:30px;margin-top:4px">Dag 4. Bij jou meestal weg na 4 tot 6 dagen.</h1>
      <p class="act" style="font-size:17px;font-weight:500;color:var(--ink2)">Basketbal zaterdag hield hem op ‘matig’. Hij wordt nog niet erger.</p></header>
    <div class="stack">
    <section class="sec"><div class="panel pad"><p class="takeaway">Je volgt dezelfde lijn als de drie keer hiervoor.</p>
      <div style="margin-top:12px">{chart}</div>
      <p class="foot" style="margin-top:8px"><b style="color:var(--ink)">Dikke lijn met stippen</b> = nu. Dunne lijnen = eerdere keren (aug, sep, okt). Het vlak = wanneer het bij jou meestal over was.</p></div></section>
    <section class="sec"><div class="panel pad yours"><div class="lead"><h3>Hoe is je kuit vandaag?</h3><span>vergeleken met gisteren</span></div>
      <div class="seg" style="margin-top:12px"><span>Beter</span><span>Hetzelfde</span><span>Slechter</span><span>Weg</span></div></div></section>
    <section class="sec"><div class="sec-h"><h2>Wat bij jou samenvalt</h2></div><div class="panel pad">
      <p class="takeaway">Na een yogadag meld je vaker ‘beter’: 4 van 5 keer.</p>
      <p class="takeaway" style="margin-top:12px">De dag na basketbal is hij vaker stijf: 3 van de 4 keer.</p>
      <p class="foot" style="margin-top:10px">Uit je eigen lichaamslog. Een verband, geen bewijs. Blijft het, of wordt het erger, vraag dan een fysiotherapeut.</p></div></section>
    <section class="sec"><div class="sec-h"><h2>Wat je meldde</h2></div><div class="panel pad" style="padding-top:6px">
      <table class="tbl"><tbody>{rows}</tbody></table></div></section>
    <section class="sec"><div class="sec-h"><h2>Eerdere keren</h2></div><div class="panel">
      <div class="row"><span class="grow"><span class="t1">12–16 augustus</span><br><span class="t2">5 dagen · na een toernooi</span></span></div>
      <div class="row"><span class="grow"><span class="t1">9–12 september</span><br><span class="t2">4 dagen</span></span></div>
      <div class="row"><span class="grow"><span class="t1">14–19 oktober</span><br><span class="t2">6 dagen · twee keer basketbal erin</span></span></div></div></section>
    </div>'''
    return shell("Rechterkuit", "body", f'<div class="narrow">{body}</div>', "Concept B, herstel van een plek")


def athlete():
    # HRV 28 nights band chart
    W, H = 329, 130
    L, R, T, B = 4, 34, 8, 20
    X = lambda i: L + i / 27 * (W - L - R)
    Y = lambda v: T + (72 - v) / (72 - 42) * (H - T - B)
    avg7 = [sum(HRV28[max(0, i - 6):i + 1]) / len(HRV28[max(0, i - 6):i + 1]) for i in range(28)]
    g = [f'<rect class="bandr" x="{L}" y="{Y(71):.1f}" width="{W-L-R}" height="{Y(52)-Y(71):.1f}"/>',
         f'<line class="edge" x1="{L}" x2="{W-R}" y1="{Y(71):.1f}" y2="{Y(71):.1f}"/><line class="edge" x1="{L}" x2="{W-R}" y1="{Y(52):.1f}" y2="{Y(52):.1f}"/>',
         f'<text x="{W-R+4}" y="{Y(71)+4:.1f}">71</text><text x="{W-R+4}" y="{Y(52)+4:.1f}">52</text>',
         f'<text x="{L+4}" y="{Y(71)+14:.1f}">jouw normaal</text>']
    g += [f'<circle cx="{X(i):.1f}" cy="{Y(v):.1f}" r="2.5" fill="var(--hrv)" opacity=".5"/>' for i, v in enumerate(HRV28[:-1])]
    g.append('<path d="M' + " L".join(f"{X(i):.1f},{Y(v):.1f}" for i, v in enumerate(avg7)) + '" fill="none" stroke="var(--hrv)" stroke-width="2.5"/>')
    g.append(f'<circle cx="{X(27):.1f}" cy="{Y(46):.1f}" r="6" fill="var(--hrv)" stroke="var(--surface)" stroke-width="2"/>')
    g.append(f'<line x1="{X(27)-12:.1f}" x2="{X(27)-7:.1f}" y1="{Y(46):.1f}" y2="{Y(46):.1f}" stroke="var(--ink)"/><rect x="{X(27)-88:.1f}" y="{Y(46)-9:.1f}" width="76" height="18" rx="9" class="pill"/><text x="{X(27)-50:.1f}" y="{Y(46)+4:.1f}" text-anchor="middle" class="pt">vannacht 46 ms</text>')
    g += [f'<text x="{X(i):.1f}" y="{H-4}" text-anchor="{a}">{t}</text>' for i, t, a in [(0, "26 okt", "start"), (14, "9 nov", "middle"), (27, "22 nov", "end")]]
    hrv = f'<svg class="chart" width="{W}" height="{H}" viewBox="0 0 {W} {H}" style="max-width:100%;height:auto" role="img" aria-label="HRV, 28 nachten. Jouw normaal 52 tot 71. Vannacht 46.">{"".join(g)}</svg>'

    # load: 7-day sum vs 28-day weekly average, last 28 days (needs 42 days of daily load)
    acute = [sum(DAILY[i - 6:i + 1]) for i in range(14, 42)]
    chronic = [sum(DAILY[i - 27:i + 1]) / 4 for i in range(27, 42)]
    chronic = [None] * (28 - len(chronic)) + chronic
    H2 = 140
    Xl = lambda i: L + i / 27 * (W - L - R)
    Yl = lambda v: T + (1300 - v) / 1300 * (H2 - T - B)
    g = [f'<line class="gridl" x1="{L}" x2="{W-R}" y1="{Yl(0):.1f}" y2="{Yl(0):.1f}"/>']
    g += [f'<rect x="{Xl(i)-2.5:.1f}" y="{Yl(v*2.5):.1f}" width="5" height="{Yl(0)-Yl(v*2.5):.1f}" fill="var(--load)" opacity=".35"/>' for i, v in enumerate(DAILY[14:]) if v]
    g.append('<path d="M' + " L".join(f"{Xl(i):.1f},{Yl(v):.1f}" for i, v in enumerate(acute)) + '" fill="none" stroke="var(--load)" stroke-width="2.5"/>')
    cpts = [(i, v) for i, v in enumerate(chronic) if v]
    g.append('<path d="M' + " L".join(f"{Xl(i):.1f},{Yl(v):.1f}" for i, v in cpts) + '" fill="none" stroke="var(--ink)" stroke-width="1.5" stroke-dasharray="5 3"/>')
    g.append(f'<text x="{W-R+4}" y="{Yl(acute[-1])+4:.1f}" class="b">{nl(acute[-1])}</text><text x="{W-R+4}" y="{Yl(cpts[-1][1])+12:.1f}">{nl(round(cpts[-1][1]))}</text>')
    g.append(f'<text x="{Xl(10):.1f}" y="{Yl(acute[10])-8:.1f}" style="fill:var(--ink)">7 dagen</text><text x="{Xl(16):.1f}" y="{Yl(cpts[3][1])+16:.1f}">gem. week (28 d)</text>')
    g += [f'<text x="{Xl(i):.1f}" y="{H2-4}" text-anchor="{a}">{t}</text>' for i, t, a in [(0, "26 okt", "start"), (14, "9 nov", "middle"), (27, "22 nov", "end")]]
    load = f'<svg class="chart" width="{W}" height="{H2}" viewBox="0 0 {W} {H2}" style="max-width:100%;height:auto" role="img" aria-label="Belasting 7 dagen {nl(acute[-1])}, gemiddelde week {nl(round(cpts[-1][1]))}.">{"".join(g)}</svg>'

    # VO2max 12 weeks
    H3 = 96
    Xv = lambda i: L + i / 11 * (W - L - R)
    Yv = lambda v: T + (50 - v) / 6 * (H3 - T - B)
    g = [f'<line class="gridl" x1="{L}" x2="{W-R}" y1="{Yv(v):.1f}" y2="{Yv(v):.1f}"/><text x="{W-R+4}" y="{Yv(v)+4:.1f}">{v}</text>' for v in (45, 48)]
    g.append('<path d="M' + " L".join(f"{Xv(i):.1f},{Yv(v):.1f}" for i, v in enumerate(VO2)) + '" fill="none" stroke="var(--ink)" stroke-width="2"/>')
    g += [f'<circle cx="{Xv(i):.1f}" cy="{Yv(v):.1f}" r="{5 if i == 11 else 3}" fill="{"var(--ink)" if i == 11 else "var(--surface)"}" stroke="var(--ink)" stroke-width="1.5"/>' for i, v in enumerate(VO2)]
    g += [f'<text x="{Xv(i):.1f}" y="{H3-4}" text-anchor="{a}">{t}</text>' for i, t, a in [(0, "7 sep", "start"), (11, "deze week", "end")]]
    vo2 = f'<svg class="chart" width="{W}" height="{H3}" viewBox="0 0 {W} {H3}" style="max-width:100%;height:auto" role="img" aria-label="VO2 max, 12 weken, van 46 naar 48.">{"".join(g)}</svg>'

    slots = [("sleep", "sq", 19.2, 30, "slaap"), ("hrv", "ci", 16.4, 25, "HRV"), ("rhr", "di", 12.4, 20, "rust"), ("bb", "tr", 7.8, 15, "BB"), ("load", "ba", 10, 10, "bel.")]
    sl = "".join(f'<div class="m-{m}" style="flex:{mx}"><i style="width:{p/mx*100:.0f}%"></i></div>' for m, s, p, mx, _ in slots)
    sll = "".join(f'<span style="flex:{mx}"><span class="mk {s} m-{m}"></span><b class="num">{str(p).replace(".", ",")}</b></span>' for m, s, p, mx, _ in slots)
    body = f'''<div class="top"><a class="back" href="#">‹ Vandaag</a></div>
    <header class="hero" style="padding-bottom:12px"><h1 style="font-size:30px">Alle cijfers</h1>
      <p class="act" style="font-size:16px;font-weight:500;color:var(--ink2)">Dezelfde vier hoofdstukken als Vandaag, met de getallen en de methode.</p></header>
    <div class="idx" role="tablist"><span class="on">Nacht</span><span>Lichaam</span><span>Week</span><span>Conditie</span></div>
    <div class="stack" style="margin-top:12px">
    <section class="sec"><div class="sec-h"><h2>Vannacht · gereedheid</h2><span class="foot">onze score, niet die van Garmin</span></div><div class="panel pad">
      <div style="display:flex;align-items:baseline;gap:10px"><span class="big">66</span><span style="font-weight:650;font-size:20px">Matig</span><span class="foot">van 100 · gereed vanaf 75</span></div>
      <div class="slots" role="img" aria-label="66 = slaap 19,2 + HRV 16,4 + rusthartslag 12,4 + Body Battery 7,8 + belasting 10">{sl}</div><div class="slot-l">{sll}</div>
      <p class="foot" style="margin-top:10px">66 = slaap 19,2 + HRV 16,4 + rusthartslag 12,4 + Body Battery 7,8 + belasting 10 (65,8, afgerond).</p>
      <table class="tbl" style="margin-top:10px"><thead><tr><th>Meting</th><th class="n">Vannacht</th><th class="n">Jouw normaal</th></tr></thead><tbody>
        <tr><td><span class="mk sq m-sleep"></span> Slaap / nodig</td><td class="n">6:41 / 7:50</td><td class="n">7:05–8:10</td></tr>
        <tr><td><span class="mk ci m-hrv"></span> HRV</td><td class="n">46 ms</td><td class="n">52–71</td></tr>
        <tr><td><span class="mk di m-rhr"></span> Rusthartslag</td><td class="n">55 bpm</td><td class="n">48–54</td></tr>
        <tr><td><span class="mk tr m-bb"></span> Body Battery wakker</td><td class="n">52</td><td class="n">58–84</td></tr></tbody></table></div></section>
    <section class="sec"><div class="panel pad"><p class="takeaway">HRV 46 ms: je laagste nacht in 4 weken, de ochtend na basketbal.</p>
      <div style="margin-top:12px">{hrv}</div><p class="foot" style="margin-top:6px">Stippen = nachten, lijn = gemiddelde van 7 nachten.</p></div></section>
    <section class="sec"><div class="sec-h"><h2>Week · belasting</h2><span class="foot">Garmin-belasting per training, opgeteld</span></div><div class="panel pad">
      <p class="takeaway">Je 7 dagen ({nl(acute[-1])}) liggen boven je gemiddelde week ({nl(round(cpts[-1][1]))}).</p>
      <div style="margin-top:12px">{load}</div>
      <p class="foot" style="margin-top:6px">Twee lijnen, geen verhouding met een ‘gevarenzone’: die voorspelt blessures niet beter dan toeval.</p></div></section>
    <section class="sec"><div class="sec-h"><h2>Conditie · VO2 max</h2><span class="foot">Garmin, ml/kg/min</span></div><div class="panel pad">
      <p class="takeaway">VO2 max van 46 naar 48 in 12 weken.</p><div style="margin-top:12px">{vo2}</div>
      <p class="method">Methode: gemiddelden over 7 dagen vergeleken met 4 weken eerder. VO2 max komt van Garmin en verandert langzaam; bij basketbal en yoga meet je horloge hem minder vaak. Bron per getal staat erbij.</p></div></section>
    </div>'''
    return shell("Alle cijfers", "today", f'<div class="narrow">{body}</div>', "Concept B, de laag voor atleten")


PAGES = {"today-morning": today_morning, "today-evening": today_evening, "today-notin": today_notin,
         "today-new": today_new, "heal": heal_detail, "athlete": athlete}
for name, fn in PAGES.items():
    open(os.path.join(OUT, f"{name}.html"), "w").write(fn())
print("built", ", ".join(PAGES))
