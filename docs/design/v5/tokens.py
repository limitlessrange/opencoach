#!/usr/bin/env python3
"""v5 colour round: the three directions' tokens (single source) + WCAG 2.x contrast + deuteranopia check.

Run: python3 -I tokens.py            -> markdown tables (pasted into directions.md section 6) + FAILS (incl. the dark ladder)
     python3 -I tokens.py --pivot    -> system.md §2.6;  --v52 -> system.md §2.5 V5-2 pairs (goed, gewoon, bb)
     build.py imports TOKENS and css() to write tokens.css. Synthetic mock only; nothing here ships.

Roles (same names in every direction, so a theme is a swap of a few of them):
  neutrals  bg surface surface2 hair edge ink ink2 ink3
  accent    accent (fill: primary button, selected tab pill)  on-accent (label on it)
            accent-text (links, selected segment text, focus ring; on bg and surface)  accent-tint (pressed/hover wash)
  day       per state rust / rustig / gewoon / goed:  fill (hero surface)  ink (headline on it)  ink2 (secondary on it)
            sig (day word + stair fill on it)
  domain    per domain sleep hrv rhr bb load food weight:  <m> (mark, line, label text)  <m>-tint (tile, band, header)
"""
import itertools
import math

# ---------------------------------------------------------------- colour maths (same as v4 final/tokens.py)
def lin(c):
    c /= 255
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4
def rgb(h): h = h.lstrip('#'); return [int(h[i:i + 2], 16) for i in (0, 2, 4)]
def L(h): r, g, b = map(lin, rgb(h)); return 0.2126 * r + 0.7152 * g + 0.0722 * b
def cr(a, b): x, y = sorted([L(a), L(b)]); return (y + 0.05) / (x + 0.05)
M = [[0.367322, 0.860646, -0.227968], [0.280085, 0.672501, 0.047413], [-0.011820, 0.042940, 0.968881]]  # Machado 2009 deutan sev. 1
def oklab(l):
    r, g, b = l
    l_ = 0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b
    m = 0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b
    s = 0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b
    l_, m, s = [max(v, 0) ** (1 / 3) for v in (l_, m, s)]
    return (0.2104542553 * l_ + 0.7936177850 * m - 0.0040720468 * s, 1.9779984951 * l_ - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l_ + 0.7827717662 * m - 0.8086757660 * s)
def sim(h): l = [lin(c) for c in rgb(h)]; return [min(1, max(0, sum(M[i][j] * l[j] for j in range(3)))) for i in range(3)]
def dE(a, b): return 100 * math.dist(oklab(sim(a)), oklab(sim(b)))
def okL(h): return oklab([lin(c) for c in rgb(h)])[0]

# ---------------------------------------------------------------- domain hues (shared identity; tuned per canvas family)
# Light values sit on white surfaces and on their own tint; dark values on the direction's dark surface and tint.
DOMAIN_LIGHT = dict(
    sleep=('#4145C4', '#ECEBFF'), hrv=('#00715F', '#D9F3EC'), rhr=('#AE2545', '#FCE5EA'), bb=('#236018', '#E4F3D8'),
    load=('#A84E00', '#FDEAD6'), food=('#9A2A80', '#F9E5F4'), weight=('#1C6590', '#DFEFF8'))
DOMAIN_DARK = dict(
    sleep=('#AEB0FF', '#23255A'), hrv=('#45DEC4', '#0D3B34'), rhr=('#F2708A', '#3D1C23'), bb=('#B5F08A', '#1F3D12'),
    load=('#FF9F45', '#46290A'), food=('#F79BE2', '#45193B'), weight=('#82CBF4', '#0F3349'))
DOMAIN_DARK_NAVY = dict(  # B "Track" dark: tints on navy need a touch more lift to separate from the surface
    sleep=('#B4B6FF', '#2A2D6E'), hrv=('#4DE2C9', '#0F4148'), rhr=('#F87A92', '#4F1F39'), bb=('#B8F190', '#1F4227'),
    load=('#FFA24E', '#4A3021'), food=('#F9A2E5', '#46215A'), weight=('#8AD0F6', '#123E64'))
# Increased contrast (A only; iOS "Increase Contrast", web `prefers-contrast: more`): text targets 7:1, graphics 4.5:1.
DOMAIN_LIGHT_IC = dict(
    sleep=('#2B2F9A', '#ECEBFF'), hrv=('#00513F', '#D9F3EC'), rhr=('#82132D', '#FCE5EA'), bb=('#174510', '#E4F3D8'),
    load=('#753500', '#FDEAD6'), food=('#741A60', '#F9E5F4'), weight=('#0F4868', '#DFEFF8'))
DOMAIN_DARK_IC = dict(
    sleep=('#CFD0FF', '#1C1E48'), hrv=('#8AF2DE', '#0A2F2A'), rhr=('#FFAABB', '#33171D'), bb=('#D2F8B6', '#18300E'),
    load=('#FFC88A', '#382108'), food=('#FCC2EE', '#37142F'), weight=('#7FD8F5', '#0C2A3C'))
# V5-2 (2026-12-08, owner O1): Body Battery moves from green to gold in A (Floodlight) only, so green belongs to the day
# call "Goed om te gaan" and volt to the controls. B and C keep the shared dicts above (they are the archived alternatives).
BB_GOLD = dict(dark=('#FCCC4C', '#342E08'), light=('#8D630A', '#FAF4C2'), darkIC=('#FED33F', '#272201'), lightIC=('#6A4C06', '#FAF4C2'))
# V5-2 round 2 (lead, 2026-12-08): the light golds #614905 / #443202 read brown at icon and line size. A brighter gold
# (L 0.53 light, 0.44 light IC) only clears load orange in deuteranopia when light `load` moves deeper and redder, so
# load changes in light and light IC (its tint stays): #A84E00 -> #8F3B06, #753500 -> #6A2903.
LOAD_A = dict(light=('#8F3B06', '#FDEAD6'), lightIC=('#6A2903', '#FDEAD6'))
DOMAIN_A = dict(dark=dict(DOMAIN_DARK, bb=BB_GOLD['dark']), light=dict(DOMAIN_LIGHT, bb=BB_GOLD['light'], load=LOAD_A['light']),
                darkIC=dict(DOMAIN_DARK_IC, bb=BB_GOLD['darkIC']), lightIC=dict(DOMAIN_LIGHT_IC, bb=BB_GOLD['lightIC'], load=LOAD_A['lightIC']))
SHAPE = dict(sleep='■', hrv='●', rhr='◆', bb='▲', load='▮', food='⬣', weight='▼')
NAME = dict(sleep='Slaap', hrv='HRV / Herstel', rhr='Rusthartslag', bb='Body Battery', load='Belasting / Presteren', food='Eten', weight='Gewicht')

DAYS = ['rust', 'rustig', 'gewoon', 'goed']
MODES = ['dark', 'light', 'darkIC', 'lightIC']
DAYWORD = dict(rust='Rustdag', rustig='Rustige dag', gewoon='Gewone dag', goed='Goed om te gaan')

def day(fill, ink, ink2, sig): return dict(fill=fill, ink=ink, ink2=ink2, sig=sig)

TOKENS = {
    # ------------------------------------------------------------ A  Floodlight: black + volt, tinted hero panel
    'a': {
        'name': 'Floodlight', 'default': 'dark',
        'dark': dict(
            bg='#0A0B0A', surface='#161816', surface2='#212421', hair='#2C302C', edge='#7F857F',
            ink='#F4F6F2', ink2='#BCC2BB', ink3='#9AA099',
            accent='#CBFF33', **{'on-accent': '#0A0B0A', 'accent-text': '#CBFF33', 'accent-tint': '#262E0E'},
            # V5-2: Gewone dag sig #4FE3EF -> #5DE5F2 (lighter, a touch bluer: further from HRV and weight); Goed om te gaan
            # becomes emerald (O1): it no longer equals the volt accent.
            days=dict(rust=day('#1E1838', '#F4F2FF', '#CFC8F2', '#A96BFF'), rustig=day('#111D3B', '#F1F5FF', '#C3D0F0', '#6FB5FF'),
                      gewoon=day('#082B2F', '#EFFCFD', '#B9E0E3', '#5DE5F2'), goed=day('#09291B', '#EAFFF4', '#B5E0CA', '#7CFE9E')),
            domain=DOMAIN_A['dark']),
        'light': dict(
            bg='#F1F2EE', surface='#FFFFFF', surface2='#E8EAE4', hair='#D9DCD5', edge='#7A8078',
            ink='#0D0F0D', ink2='#4A4F49', ink3='#5E635D',
            # V5-2 (O4): the light Primary is a volt fill with an ink label and a 1.5 pt `ink` edge (was ink fill, volt label).
            accent='#CBFF33', **{'on-accent': '#0D0F0D', 'accent-text': '#476400', 'accent-tint': '#EEF8D2'},
            days=dict(rust=day('#ECE7FF', '#160F33', '#463E66', '#8E1F9E'), rustig=day('#E3ECFF', '#0B1733', '#3B4766', '#2A5FD6'),
                      gewoon=day('#D9F5F7', '#04262A', '#33585C', '#006B77'), goed=day('#DFFAE9', '#062114', '#2B543E', '#0D6332')),
            domain=DOMAIN_A['light']),
        'darkIC': dict(
            bg='#000000', surface='#111311', surface2='#1C1F1C', hair='#6B716A', edge='#C4CAC3',
            ink='#FFFFFF', ink2='#DDE2DC', ink3='#C9CEC8',
            accent='#CBFF33', **{'on-accent': '#000000', 'accent-text': '#D6FF5C', 'accent-tint': '#2B350C'},
            days=dict(rust=day('#160F2E', '#FFFFFF', '#E2DCFF', '#B98CFF'), rustig=day('#0A1530', '#FFFFFF', '#D8E3FF', '#9CCBFF'),
                      gewoon=day('#032226', '#FFFFFF', '#D2F1F3', '#7BEDFB'), goed=day('#05200F', '#FFFFFF', '#D2F2E0', '#B5FEC4')),
            domain=DOMAIN_A['darkIC']),
        'lightIC': dict(
            bg='#ECEEE9', surface='#FFFFFF', surface2='#E3E6DF', hair='#8E948C', edge='#4A4F48',
            ink='#000000', ink2='#2C302B', ink3='#3E433D',
            accent='#CBFF33', **{'on-accent': '#000000', 'accent-text': '#344A00', 'accent-tint': '#E6F3C2'},
            days=dict(rust=day('#ECE7FF', '#000000', '#2E2650', '#6A0F78'), rustig=day('#E3ECFF', '#000000', '#253250', '#1A3FA0'),
                      gewoon=day('#D9F5F7', '#000000', '#1E4044', '#00505A'), goed=day('#DFFAE9', '#000000', '#1C3B2A', '#074A24')),
            domain=DOMAIN_A['lightIC']),
        'themes': {  # accent swap only: the 4 accent tokens per mode, nothing else
            # V5-2: light and light IC follow O4 for every theme (hue fill, ink label, `ink` edge), so a theme never changes
            # how a Primary is built, only its hue.
            'flare': dict(dark={'accent': '#FF7A1A', 'on-accent': '#0A0B0A', 'accent-text': '#FF8C3A', 'accent-tint': '#33200F'},
                          light={'accent': '#FF7A1A', 'on-accent': '#0D0F0D', 'accent-text': '#B04A00', 'accent-tint': '#FDE9D9'},
                          darkIC={'accent': '#FF8C3A', 'on-accent': '#000000', 'accent-text': '#FFAA70', 'accent-tint': '#3A240F'},
                          lightIC={'accent': '#FF8C3A', 'on-accent': '#000000', 'accent-text': '#833700', 'accent-tint': '#FCE3CF'}),
            'pulse': dict(dark={'accent': '#FF4FA3', 'on-accent': '#0A0B0A', 'accent-text': '#FF6FB3', 'accent-tint': '#36142A'},
                          light={'accent': '#FF4FA3', 'on-accent': '#0D0F0D', 'accent-text': '#C2185F', 'accent-tint': '#FCE4EF'},
                          darkIC={'accent': '#FF6FB3', 'on-accent': '#000000', 'accent-text': '#FF9ACB', 'accent-tint': '#3D1630'},
                          lightIC={'accent': '#FF6FB3', 'on-accent': '#000000', 'accent-text': '#921046', 'accent-tint': '#FADCE9'}),
        },
    },
    # ------------------------------------------------------------ B  Track: navy + electric blue + coral, full-bleed day lane
    'b': {
        'name': 'Track', 'default': 'dark',
        'dark': dict(
            bg='#0A1130', surface='#131B42', surface2='#1C2552', hair='#2A3463', edge='#7C88B8',
            ink='#F3F5FF', ink2='#BAC2E2', ink3='#9AA3CA',
            accent='#3360F0', **{'on-accent': '#FFFFFF', 'accent-text': '#93B0FF', 'accent-tint': '#1E2D6E'},
            coral='#FF6E5E',
            days=dict(rust=day('#3A2F96', '#FFFFFF', '#DAD5FF', '#FFFFFF'), rustig=day('#0B6670', '#FFFFFF', '#CDEFF1', '#FFFFFF'),
                      gewoon=day('#1D56C8', '#FFFFFF', '#D6E3FF', '#FFFFFF'), goed=day('#FF6E5E', '#0A1130', '#2F1F3A', '#0A1130')),
            domain=DOMAIN_DARK_NAVY),
        'light': dict(
            bg='#F2F4FA', surface='#FFFFFF', surface2='#E7EBF6', hair='#D7DCEA', edge='#74809F',
            ink='#0A1130', ink2='#424B6C', ink3='#576084',
            accent='#2350F0', **{'on-accent': '#FFFFFF', 'accent-text': '#2350F0', 'accent-tint': '#E3EAFF'},
            coral='#D9412F',
            days=dict(rust=day('#3A2F96', '#FFFFFF', '#DAD5FF', '#FFFFFF'), rustig=day('#0B6670', '#FFFFFF', '#CDEFF1', '#FFFFFF'),
                      gewoon=day('#1D56C8', '#FFFFFF', '#D6E3FF', '#FFFFFF'), goed=day('#FF6E5E', '#0A1130', '#2F1F3A', '#0A1130')),
            domain=DOMAIN_LIGHT),
        'themes': {},
    },
    # ------------------------------------------------------------ C  Heat: the day IS the accent; solid poster hero
    'c': {
        'name': 'Heat', 'default': 'light',
        'light': dict(
            bg='#FBF6F1', surface='#FFFFFF', surface2='#F3ECE5', hair='#E6DDD4', edge='#857A70',
            ink='#1A1210', ink2='#574B45', ink3='#6B5F58',
            days=dict(rust=day('#4B2A7B', '#FFFFFF', '#E3D6F5', '#FFFFFF'), rustig=day('#B01F6C', '#FFFFFF', '#FBDDEB', '#FFFFFF'),
                      gewoon=day('#FF6A1A', '#1A1210', '#3D2418', '#1A1210'), goed=day('#FFC21A', '#1A1210', '#4A3A12', '#1A1210')),
            daytext=dict(rust='#5E3AA0', rustig='#B01F6C', gewoon='#A94100', goed='#7E5600'),
            domain=DOMAIN_LIGHT),
        'dark': dict(
            bg='#120D0B', surface='#1E1714', surface2='#2A211D', hair='#382D28', edge='#8E827A',
            ink='#FBF4EF', ink2='#CABEB6', ink3='#A99D95',
            days=dict(rust=day('#5A3592', '#FFFFFF', '#E3D6F5', '#FFFFFF'), rustig=day('#B8226F', '#FFFFFF', '#FDE3EF', '#FFFFFF'),
                      gewoon=day('#FF6A1A', '#1A1210', '#3D2418', '#1A1210'), goed=day('#FFC21A', '#1A1210', '#4A3A12', '#1A1210')),
            daytext=dict(rust='#C9AEFF', rustig='#FF86BF', gewoon='#FF9A5C', goed='#FFD15C'),
            domain=DOMAIN_DARK),
        'themes': {},
    },
}
# C: accent = the day's fill; accent-text = the day's text-safe tone (see css()).


def css():
    """tokens.css: one block per direction x mode; accent themes as attribute overrides; day mapping per state."""
    out = []
    def block(sel, d, extra=''):
        v = {k: d[k] for k in ['bg', 'surface', 'surface2', 'hair', 'edge', 'ink', 'ink2', 'ink3'] if k in d}
        for k in ['accent', 'on-accent', 'accent-text', 'accent-tint', 'coral']:
            if k in d: v[k] = d[k]
        for s, t in d['days'].items():
            for k, x in t.items(): v[f'd-{s}-{k}'] = x
        for s, x in d.get('daytext', {}).items(): v[f'd-{s}-text'] = x
        for m, (c, t) in d['domain'].items(): v[m] = c; v[f'{m}-tint'] = t
        body = ' '.join(f'--{k}: {x};' for k, x in v.items())
        return f'{sel} {{ {body} {extra}}}'
    for key, D in TOKENS.items():
        sel = f'html[data-dir="{key}"]'
        out.append(block(sel, D['light'], 'color-scheme: light; '))
        out.append('@media (prefers-color-scheme: dark) { ' + block(sel, D['dark'], 'color-scheme: dark; ') + ' }')
        if 'lightIC' in D:
            out.append('@media (prefers-contrast: more) { ' + block(sel, D['lightIC']) + ' }')
            out.append('@media (prefers-color-scheme: dark) and (prefers-contrast: more) { ' + block(sel, D['darkIC']) + ' }')
        media = {'light': None, 'dark': '(prefers-color-scheme: dark)', 'lightIC': '(prefers-contrast: more)',
                 'darkIC': '(prefers-color-scheme: dark) and (prefers-contrast: more)'}
        for th, modes in D['themes'].items():
            ts = f'{sel}[data-theme="{th}"]'
            for mode in ['light', 'dark', 'lightIC', 'darkIC']:
                if mode not in modes: continue
                rule = f'{ts} {{ ' + ' '.join(f'--{k}: {x};' for k, x in modes[mode].items()) + ' }'
                out.append(rule if media[mode] is None else f'@media {media[mode]} {{ {rule} }}')
    for s in DAYS:  # the day mapping: the hero reads --day-*; C also maps its accent to the day
        out.append(f'html[data-day="{s}"] {{ --day-fill: var(--d-{s}-fill); --day-ink: var(--d-{s}-ink); --day-ink2: var(--d-{s}-ink2); --day-sig: var(--d-{s}-sig); }}')
        out.append(f'html[data-dir="c"][data-day="{s}"] {{ --accent: var(--d-{s}-fill); --on-accent: var(--d-{s}-ink); --accent-text: var(--d-{s}-text); }}')
    for s in DAYS:  # per-element override, for the day-states strip
        out.append(f'.day-{s} {{ --day-fill: var(--d-{s}-fill); --day-ink: var(--d-{s}-ink); --day-ink2: var(--d-{s}-ink2); --day-sig: var(--d-{s}-sig); }}')
    return '\n'.join(out) + '\n'


def check():
    rows, fails = [], []
    def need(label, a, b, n, where):
        v = cr(a, b); ok = v >= n
        if not ok: fails.append(f'{where} {label} {v:.2f} < {n}')
        return v
    for key, D in TOKENS.items():
        for mode in [m for m in MODES if m in D]:
            d = D[mode]; w = f'{D["name"]} {mode}'
            X, G = (7, 4.5) if 'IC' in mode else (4.5, 3)  # text / graphics need; IC raises both
            sec = []
            for a, b, n in [('ink', 'surface', X), ('ink', 'bg', X), ('ink2', 'surface', X), ('ink2', 'bg', X), ('ink3', 'surface', X),
                            ('ink3', 'bg', X), ('ink3', 'surface2', X), ('edge', 'surface', G), ('edge', 'bg', G)]:
                sec.append((f'{a} / {b}', need(f'{a}/{b}', d[a], d[b], n, w), n))
            if 'accent' in d:
                sec.append(('on-accent / accent (button label)', need('on-accent/accent', d['on-accent'], d['accent'], X, w), X))
                for bg in ['surface', 'bg']:
                    sec.append((f'accent-text / {bg} (links, focus)', need(f'accent-text/{bg}', d['accent-text'], d[bg], X, w), X))
                sec.append(('accent / bg (tab pill vs canvas; info)', cr(d['accent'], d['bg']), '–'))
                sec.append(('ink / accent-tint', need('ink/accent-tint', d['ink'], d['accent-tint'], X, w), X))
                if key == 'a' and 'light' in mode:  # V5-2 O4: the 1.5 pt `ink` edge carries the light Primary's boundary
                    sec.append(('Primary edge (ink) / bg · surface (graphic)', need('edge/bg', d['ink'], d['bg'], G, w), G))
                    sec.append(('Primary edge (ink) / accent fill (graphic)', need('edge/accent', d['ink'], d['accent'], G, w), G))
                for th, modes in D['themes'].items():
                    t = modes[mode]
                    sec.append((f'[{th}] on-accent / accent', need(f'{th} on-accent/accent', t['on-accent'], t['accent'], X, w), X))
                    for bg in ['surface', 'bg']:
                        sec.append((f'[{th}] accent-text / {bg}', need(f'{th} accent-text/{bg}', t['accent-text'], d[bg], X, w), X))
                    sec.append((f'[{th}] ink / accent-tint', need(f'{th} ink/tint', d['ink'], t['accent-tint'], X, w), X))
            if 'coral' in d:
                sec.append(('coral / surface (graphic: "now", coach mark)', need('coral/surface', d['coral'], d['surface'], G, w), G))
            for s, t in d['days'].items():
                sec.append((f'day {s}: ink / fill', need(f'{s} ink/fill', t['ink'], t['fill'], X, w), X))
                sec.append((f'day {s}: ink2 / fill', need(f'{s} ink2/fill', t['ink2'], t['fill'], X, w), X))
                sec.append((f'day {s}: sig / fill (word, stair)', need(f'{s} sig/fill', t['sig'], t['fill'], X, w), X))
                if key == 'c':
                    for bg in ['surface', 'bg']:
                        sec.append((f'day {s}: text tone / {bg} (C accent-text)', need(f'{s} text/{bg}', d['daytext'][s], d[bg], X, w), X))
                    sec.append((f'day {s}: fill / bg (C button vs canvas; info)', cr(t['fill'], d['bg']), '–'))
            for m, (c, t) in d['domain'].items():
                sec.append((f'{m} / surface', need(f'{m}/surface', c, d['surface'], X, w), X))
                sec.append((f'{m} / {m}-tint', need(f'{m}/tint', c, t, X, w), X))
                sec.append((f'ink / {m}-tint', need(f'ink/{m}-tint', d['ink'], t, X, w), X))
                sec.append((f'ink2 / {m}-tint', need(f'ink2/{m}-tint', d['ink2'], t, X, w), X))
                sec.append((f'{m} / bg (graphic)', need(f'{m}/bg', c, d['bg'], G, w), G))
            rows.append((w, sec))
            if key == 'a' and 'dark' in mode:  # V5-2: the dark ladder must rise strictly, each step >= LADDER_STEP
                ls = [okL(d['days'][s]['sig']) for s in DAYS]
                for (a, la), (b, lb) in zip(zip(DAYS, ls), list(zip(DAYS, ls))[1:]):
                    if lb - la < LADDER_STEP:
                        fails.append(f'{w} ladder {a}->{b} step {lb - la:.3f} < {LADDER_STEP}')
    return rows, fails


LADDER_STEP = 0.04  # OKLab L: the smallest step that still reads as "lighter" between two neighbouring day words in dark


def v52(key='a'):
    """V5-2 checks for system.md §2.5: deuteranopia ΔE (and normal-vision ΔE) of the changed tones against what they meet."""
    def dn(a, b):
        return 100 * math.dist(oklab([lin(c) for c in rgb(a)]), oklab([lin(c) for c in rgb(b)]))
    D = TOKENS[key]
    print('| Mode | Pair | ΔE deutan | ΔE normal |\n|---|---|---|---|')
    for mode in MODES:
        d = D[mode]; dom = {m: c for m, (c, _) in d['domain'].items()}; ds = {s: d['days'][s]['sig'] for s in DAYS}
        pairs = [('goed sig', ds['goed'], 'hrv', dom['hrv']), ('goed sig', ds['goed'], 'bb', dom['bb']),
                 ('goed sig', ds['goed'], 'load', dom['load']), ('goed sig', ds['goed'], 'accent (fill)', d['accent']),
                 ('goed sig', ds['goed'], 'accent-text', d['accent-text']), ('goed sig', ds['goed'], 'gewoon sig', ds['gewoon']),
                 ('goed sig', ds['goed'], 'rhr', dom['rhr']),
                 ('gewoon sig', ds['gewoon'], 'hrv', dom['hrv']), ('gewoon sig', ds['gewoon'], 'weight', dom['weight']),
                 ('gewoon sig', ds['gewoon'], 'rustig sig', ds['rustig']),
                 ('bb', dom['bb'], 'load', dom['load']), ('bb', dom['bb'], 'accent (fill)', d['accent']),
                 ('bb', dom['bb'], 'accent-text', d['accent-text']), ('bb', dom['bb'], 'hrv', dom['hrv']),
                 ('bb', dom['bb'], 'rhr', dom['rhr']), ('bb-tint', d['domain']['bb'][1], 'load-tint', d['domain']['load'][1]),
                 ('load', dom['load'], 'rhr', dom['rhr']), ('load', dom['load'], 'food', dom['food']),
                 ('load', dom['load'], 'goed sig', ds['goed'])]
        for a, x, b, y in pairs:
            print(f'| {mode} | {a} – {b} | {dE(x, y):.1f} | {dn(x, y):.1f} |')
        ls = [okL(ds[s]) for s in DAYS]
        print(f'| {mode} | sig L rust → goed | ' + ' → '.join(f'{v:.3f}' for v in ls)
              + ' | steps ' + ' · '.join(f'{b - a:+.3f}' for a, b in zip(ls, ls[1:])) + ' |')


def cvd():
    out = []
    for key, D in TOKENS.items():
        for mode in [m for m in MODES if m in D]:
            d = D[mode]
            hues = {m: c for m, (c, _) in d['domain'].items()}
            pairs = sorted(((dE(hues[a], hues[b]), a, b) for a, b in itertools.combinations(hues, 2)))
            low = ', '.join(f'{a}–{b} {v:.1f}' for v, a, b in pairs[:4])
            ramp = [d['days'][s]['fill'] for s in DAYS]
            sigs = ' → '.join(f'{okL(x):.2f}' for x in ramp)
            dd = ', '.join(f'{a}–{b} {dE(d["days"][a]["fill"], d["days"][b]["fill"]):.1f}' for a, b in zip(DAYS, DAYS[1:]))
            ss = ', '.join(f'{a}–{b} {dE(d["days"][a]["sig"], d["days"][b]["sig"]):.1f}' for a, b in zip(DAYS, DAYS[1:]))
            sl = ' → '.join(f'{okL(d["days"][s]["sig"]):.2f}' for s in DAYS)
            out.append((f'{D["name"]} {mode}', low, sigs, dd, ss, sl))
    return out


def pivot(key='a'):
    """One table for the binding system doc: rows = pairs, columns = the direction's modes."""
    rows, _ = check()
    D = TOKENS[key]; modes = [m for m in MODES if m in D]
    data = {w.split(' ', 1)[1]: sec for w, sec in rows if w.split(' ', 1)[0] == D['name']}
    # Rows are matched by label (V5-2 adds light-only rows, so the modes no longer have the same row count).
    by = {m: {l: (v, n) for l, v, n in data[m]} for m in modes}
    labels = []
    for m in modes:
        labels += [l for l, _, _ in data[m] if l not in labels]
    print('| Pair | ' + ' | '.join(modes) + ' | Need (normal · IC) |\n|---|' + '---|' * len(modes) + '---|')
    for l in labels:
        normal = next((by[m][l][1] for m in ('dark', 'light') if l in by[m]), '–')
        ic = next((by[m][l][1] for m in ('darkIC', 'lightIC') if l in by[m]), '–')
        print(f'| {l} | ' + ' | '.join(f'{by[m][l][0]:.2f}' if l in by[m] else '–' for m in modes) + f' | {normal} · {ic} |')


if __name__ == '__main__':
    import sys as _s
    if '--pivot' in _s.argv:
        pivot('a'); raise SystemExit
    if '--v52' in _s.argv:
        v52('a'); raise SystemExit
    rows, fails = check()
    for w, sec in rows:
        print(f'\n#### {w}\n\n| Pair | Ratio | Need |\n|---|---|---|')
        for label, v, n in sec: print(f'| {label} | {v:.2f} | {n} |')
    print('\n#### Deuteranopia (OKLab ΔE x100, Machado sev. 1): 4 closest domain pairs; day fills OKLab L (rust → goed); ΔE between neighbouring days\n')
    print('| Variant | Closest domain pairs | Day fill L | Day fill neighbours ΔE | Day word/stair (sig) neighbours ΔE | sig L |\n|---|---|---|---|---|---|')
    for r in cvd(): print('| ' + ' | '.join(r) + ' |')
    print('\nFAILS:', len(fails)); [print(' ', f) for f in fails]
