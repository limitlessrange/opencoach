#!/usr/bin/env python3
"""OpenCoach palette checker (V5-3 onwards). Python 3 stdlib only; run with `python3 -I`.

    python3 -I tools/palette/check.py                      # all checks on docs/design/v5/v5-3-tokens.json; exit 1 on a FAIL
    python3 -I tools/palette/check.py --json other.json    # the same on another token file (a next round, a scratch try)
    python3 -I tools/palette/check.py --tables             # markdown tables for the spec (contrast pivot, ΔE, ladder, screens)
    python3 -I tools/palette/check.py --tokens             # markdown token tables, every token x every mode
    python3 -I tools/palette/check.py --css                # the 42 custom properties per mode, as globals.css declarations
    python3 -I tools/palette/check.py --kotlin             # the GcColors constructor bodies for Colors.kt

What it measures (the same maths as docs/design/v5/tokens.py, so V5-2 and V5-3 numbers compare):
  - WCAG 2.x contrast ratio; text needs 4.5:1 (IC 7:1), graphics 3:1 (IC 4.5:1). IC = darkIC / lightIC, which is also the
    "Grote letters" palette (data-display=large) on web and app.
  - OKLab ΔE x100 for normal vision, and for deuteranopia after Machado 2009 (severity 1) in linear sRGB.
  - The day ladder: OKLab L of the four day signals, rising in the dark modes and falling in the light modes, by at least
    the step in `rules`.
  - Screens: metrics that meet on one screen get different tones, or an entry in `screens.*.accepted` says what keeps
    them apart; neighbours in an ordered bar (`adjacent`) must always differ.
  - Primary (spec §2.5 "Ink & volt", 2026-12-09): the fill carries its own boundary (no edge), the light fill is the mode's
    ink with the theme hue as its label, the pressed state (`primary`) keeps its label readable and differs from the fill,
    and the selection wash (`accent-tint`) differs from every ground.

The token file is the single source: the 42 tokens per mode are neutrals (8) + accent (4) + days (4 x 4) + one line and
one tint per metric (7 x 2), where a metric's colours are its tone's (`metrics` maps metric -> tone). Themes swap only the
four accent tokens. `accepted` lists the measured exceptions a ruling allowed; they print as ACCEPTED, never as FAIL.
"""
import itertools
import json
import math
import os
import sys

# ---------------------------------------------------------------- colour maths

def _lin(c):
    c /= 255
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def _rgb(h):
    h = h.lstrip('#')
    if len(h) != 6:
        raise ValueError(f'not a #RRGGBB colour: {h}')
    return [int(h[i:i + 2], 16) for i in (0, 2, 4)]


def lum(h):
    r, g, b = map(_lin, _rgb(h))
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def cr(a, b):
    x, y = sorted([lum(a), lum(b)])
    return (y + 0.05) / (x + 0.05)


def _oklab(l):
    r, g, b = l
    l_ = 0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b
    m = 0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b
    s = 0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b
    l_, m, s = [max(v, 0) ** (1 / 3) for v in (l_, m, s)]
    return (0.2104542553 * l_ + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l_ - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l_ + 0.7827717662 * m - 0.8086757660 * s)


_DEUT = [[0.367322, 0.860646, -0.227968], [0.280085, 0.672501, 0.047413], [-0.011820, 0.042940, 0.968881]]


def oklab(h):
    return _oklab([_lin(c) for c in _rgb(h)])


def _deut(h):
    l = [_lin(c) for c in _rgb(h)]
    return [min(1, max(0, sum(_DEUT[i][j] * l[j] for j in range(3)))) for i in range(3)]


def dE(a, b):
    return 100 * math.dist(oklab(a), oklab(b))


def dEd(a, b):
    return 100 * math.dist(_oklab(_deut(a)), _oklab(_deut(b)))


def okL(h):
    return oklab(h)[0]


# ---------------------------------------------------------------- token file

DEFAULT_JSON = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'docs', 'design', 'v5', 'v5-3-tokens.json')
NEUTRALS = ['bg', 'surface', 'surface2', 'hair', 'edge', 'ink', 'ink2', 'ink3']
ACCENT = ['accent', 'on-accent', 'accent-text', 'accent-tint']
DAYS = ['rust', 'rustig', 'gewoon', 'goed']
DAYPARTS = ['fill', 'ink', 'ink2', 'sig']
METRICS = ['sleep', 'hrv', 'rhr', 'bb', 'load', 'food', 'weight']


def load(path):
    with open(path, encoding='utf-8') as f:
        T = json.load(f)
    modes = T['modes']
    for group in ('neutrals', 'accent'):
        for k, per in T[group].items():
            for m in modes:
                _rgb(per[m])
    return T


def is_ic(mode):
    return mode.endswith('IC')


def is_dark(mode):
    return mode.startswith('dark')


def flat(T, mode, theme=None):
    """The 42 tokens of one mode as {css name: hex}; a theme replaces only the four accent tokens."""
    v = {k: T['neutrals'][k][mode] for k in NEUTRALS}
    acc = T['themes'][theme] if theme else T['accent']
    v.update({k: acc[k][mode] for k in ACCENT})
    for d in DAYS:
        for p in DAYPARTS:
            v[f'day-{d}-{p}'] = T['days'][d][p][mode]
    for met in METRICS:
        tone = T['tones'][T['metrics'][met]]
        v[met] = tone['line'][mode]
        v[f'{met}-tint'] = tone['tint'][mode]
    return v


# ---------------------------------------------------------------- checks

class Report:
    def __init__(self, T):
        self.T = T
        self.rows = []      # (section, mode, label, value, need, status)
        self.accepted = {(a['check'], a.get('mode', '*')): a['why'] for a in T.get('accepted', [])}

    def _status(self, key, mode, ok):
        if ok:
            return 'ok'
        if (key, mode) in self.accepted or (key, '*') in self.accepted:
            return 'ACCEPTED'
        return 'FAIL'

    def add(self, section, mode, label, value, need, ok, key=None):
        self.rows.append((section, mode, label, value, need, self._status(key or label, mode, ok)))

    def fails(self):
        return [r for r in self.rows if r[5] == 'FAIL']


def contrast(R):
    T = R.T
    for mode in T['modes']:
        v = flat(T, mode)
        X, G = (7, 4.5) if is_ic(mode) else (4.5, 3)
        pairs = [('ink', 'surface', X), ('ink', 'bg', X), ('ink2', 'surface', X), ('ink2', 'bg', X), ('ink2', 'surface2', X),
                 ('ink3', 'surface', X), ('ink3', 'bg', X), ('ink3', 'surface2', X),
                 ('edge', 'surface', G), ('edge', 'bg', G)]
        for a, b, n in pairs:
            c = cr(v[a], v[b]); R.add('contrast', mode, f'{a} / {b}', c, n, c >= n)
        R.add('contrast', mode, 'hair / surface (decorative; disabled Secondary border; info)', cr(v['hair'], v['surface']), '–', True)
        themes = [(None, 'volt')] + [(t, t) for t in T.get('themes', {})]
        for th, name in themes:
            a = flat(T, mode, th)
            tag = '' if th is None else f'[{name}] '
            c = cr(a['on-accent'], a['accent']); R.add('contrast', mode, f'{tag}on-accent / accent (button label)', c, X, c >= X)
            for bg in ('surface', 'bg'):
                c = cr(a['accent-text'], a[bg]); R.add('contrast', mode, f'{tag}accent-text / {bg} (links, focus, logo mark)', c, X, c >= X)
            c = cr(a['ink'], a['accent-tint']); R.add('contrast', mode, f'{tag}ink / accent-tint', c, X, c >= X)
            # §2.5 (Ink & volt): no edge in any mode, so the fill alone must carry the boundary of the Primary and the selected pill.
            for bg in ('surface', 'bg'):
                c = cr(a['accent'], a[bg]); R.add('contrast', mode, f'{tag}accent / {bg} (fill boundary, no edge; graphic)', c, G, c >= G)
            fill, lab = press(T, mode, a)
            c = cr(lab, fill); R.add('contrast', mode, f'{tag}press-label / press (pressed Primary)', c, X, c >= X)
            R.add('contrast', mode, f'{tag}accent-text / accent (focus ring beside the fill, 2 px gap of surface; info)',
                  cr(a['accent-text'], a['accent']), '–', True)
        for d in DAYS:
            f = v[f'day-{d}-fill']
            for p in ('ink', 'ink2', 'sig'):
                c = cr(v[f'day-{d}-{p}'], f); R.add('contrast', mode, f'day {d}: {p} / fill', c, X, c >= X)
        f = v['day-goed-fill']
        c = cr(v['accent-text'], f)
        R.add('contrast', mode, 'Goed hero: accent-text / goed fill (info: the hero sets --focus to day ink)', c, '–', True)
        for tone, t in T['tones'].items():
            line, tint = t['line'][mode], t['tint'][mode]
            for lab, a, b, n in [(f'{tone} / surface', line, v['surface'], X), (f'{tone} / {tone}-tint', line, tint, X),
                                 (f'ink / {tone}-tint', v['ink'], tint, X), (f'ink2 / {tone}-tint', v['ink2'], tint, X),
                                 (f'{tone} / bg (graphic)', line, v['bg'], G)]:
                c = cr(a, b); R.add('contrast', mode, lab, c, n, c >= n)


def press(T, mode, a):
    """The pressed Primary of one mode as (fill, label) hexes; `primary` values are a hex or an accent token name of the theme."""
    p = T['primary']
    pick = lambda x: x if x.startswith('#') else a[x]
    return pick(p['press'][mode]), pick(p['press-label'][mode])


def primary(R):
    """§2.5 Ink & volt: the light fill is the mode's ink, the light label is the theme's hue (= its swatch = its dark accent),
    a pressed light Primary is visibly not the resting one, and the selection wash (accent-tint) differs from every ground."""
    T = R.T
    twin = {'light': 'dark', 'lightIC': 'darkIC'}
    themes = [(None, 'volt')] + [(t, t) for t in T.get('themes', {})]
    for mode in T['modes']:
        Q = rules(T, mode)
        for th, name in themes:
            a = flat(T, mode, th)
            if not is_dark(mode):
                R.add('primary', mode, f'[{name}] fill = the mode\'s ink', a['accent'] == a['ink'], True, a['accent'] == a['ink'])
                hue = flat(T, twin[mode], th)['accent']
                R.add('primary', mode, f'[{name}] label = the theme hue (its dark accent, the swatch)', a['on-accent'],
                      'the dark twin\'s accent', a['on-accent'] == hue)
            if not is_dark(mode) and not is_ic(mode):
                # Only light changes its fill while pressed; dark, dark IC and light IC (lead ruling R1) keep the fill and
                # show the press by the 0.97 scale alone, so press_vs_fill does not apply there.
                fill, _ = press(T, mode, a)
                n = dE(fill, a['accent'])
                R.add('primary', mode, f'[{name}] pressed fill – fill (ΔE; light only, R1)', n, Q['press_vs_fill'], n >= Q['press_vs_fill'])
            for g in ('surface', 'surface2', 'bg'):
                n = dE(a['accent-tint'], a[g])
                R.add('primary', mode, f'[{name}] accent-tint – {g} (selection wash visible; ΔE)', n, Q['tint_vs_ground'],
                      n >= Q['tint_vs_ground'])


def rules(T, mode):
    """The thresholds for one mode: `rules`, with `rules_ic` on top in the increased-contrast modes (less room there)."""
    return {**T['rules'], **(T.get('rules_ic', {}) if is_ic(mode) else {})}


def distance(R):
    T = R.T
    for mode in T['modes']:
        Q = rules(T, mode)
        v = flat(T, mode)
        tones = {k: t['line'][mode] for k, t in T['tones'].items()}
        for a, b in itertools.combinations(tones, 2):
            n, d = dE(tones[a], tones[b]), dEd(tones[a], tones[b])
            R.add('distance', mode, f'data {a} – {b}', (n, d), (Q['data_pair'], Q['data_pair_deut']),
                  n >= Q['data_pair'] and d >= Q['data_pair_deut'])
        themes = [(None, 'volt')] + [(t, t) for t in T.get('themes', {})]
        for th, name in themes:
            a = flat(T, mode, th)
            # §2.5: in the light modes the control's hue is the label (`on-accent`) on an ink fill, so it is measured too.
            keys = ('accent', 'accent-text') if is_dark(mode) else ('accent', 'accent-text', 'on-accent')
            for tone, line in tones.items():
                for k in keys:
                    n, d = dE(line, a[k]), dEd(line, a[k])
                    R.add('distance', mode, f'[{name}] data {tone} – {k}', (n, d), (Q['data_vs_accent'], Q['data_vs_accent_deut']),
                          n >= Q['data_vs_accent'] and d >= Q['data_vs_accent_deut'], key=f'data {tone} – {name} {k}')
            if is_dark(mode):
                for dname in DAYS:
                    s = v[f'day-{dname}-sig']
                    d = dEd(s, a['accent'])
                    R.add('distance', mode, f'[{name}] day {dname} sig – accent (deut, dark modes)', (dE(s, a['accent']), d),
                          ('–', Q['day_vs_accent_deut_dark']), d >= Q['day_vs_accent_deut_dark'], key=f'day {dname} – {name} accent')
        for dname in DAYS:
            s = v[f'day-{dname}-sig']
            for tone, line in tones.items():
                n, d = dE(s, line), dEd(s, line)
                R.add('distance', mode, f'day {dname} sig – data {tone}', (n, d), (Q['day_vs_data'], Q['day_vs_data_deut']),
                      n >= Q['day_vs_data'] and d >= Q['day_vs_data_deut'], key=f'day {dname} – data {tone}')
        for a, b in zip(DAYS, DAYS[1:]):
            sa, sb = v[f'day-{a}-sig'], v[f'day-{b}-sig']
            n, d = dE(sa, sb), dEd(sa, sb)
            R.add('distance', mode, f'ladder {a} – {b} (sig)', (n, d), (Q['ladder_pair'], Q['ladder_pair_deut']),
                  n >= Q['ladder_pair'] and d >= Q['ladder_pair_deut'])


def ladder(R):
    T = R.T
    for mode in T['modes']:
        Q = rules(T, mode)
        ls = [okL(T['days'][d]['sig'][mode]) for d in DAYS]
        need = Q['ladder_step_dark'] if is_dark(mode) else Q['ladder_step_light']
        sign = 1 if is_dark(mode) else -1
        for (a, la), (b, lb) in zip(zip(DAYS, ls), list(zip(DAYS, ls))[1:]):
            step = sign * (lb - la)
            R.add('ladder', mode, f'{a} → {b} ({"rises" if sign > 0 else "falls"})', step, need, step >= need)


def screens(R):
    T = R.T
    for name, s in T['screens'].items():
        tone = {m: T['metrics'][m] for m in s['metrics']}
        acc = s.get('accepted', {})
        for a, b in s.get('adjacent', []):
            ok = tone[a] != tone[b]
            R.add('screens', '*', f'{name}: neighbours {a} / {b} ({tone[a]} / {tone[b]})', ok, True, ok)
        for a, b in itertools.combinations(s['metrics'], 2):
            if tone[a] == tone[b]:
                why = acc.get(f'{a}+{b}') or acc.get(f'{b}+{a}')
                R.add('screens', '*', f'{name}: {a} + {b} share {tone[a]}', why or 'no ruling', True, why is not None,
                      key=f'screen {name} {a}+{b}')


def run(T):
    R = Report(T)
    contrast(R); distance(R); primary(R); ladder(R); screens(R)
    return R


# ---------------------------------------------------------------- output

def _fmt(v):
    if isinstance(v, tuple):
        return ' / '.join(_fmt(x) for x in v)
    if isinstance(v, float):
        return f'{v:.3f}' if abs(v) < 1 else (f'{v:.2f}' if v < 30 else f'{v:.1f}')
    return str(v)


def print_report(R):
    for sec in ('contrast', 'distance', 'primary', 'ladder', 'screens'):
        rows = [r for r in R.rows if r[0] == sec]
        bad = [r for r in rows if r[5] != 'ok']
        print(f'\n== {sec}: {len(rows)} checks, {sum(r[5] == "FAIL" for r in rows)} FAIL, {sum(r[5] == "ACCEPTED" for r in rows)} ACCEPTED')
        for r in bad:
            print(f'  {r[5]:8s} {r[1]:8s} {r[2]}: {_fmt(r[3])} (need {_fmt(r[4])})')
    f = R.fails()
    print(f'\nFAILS: {len(f)}')
    return 1 if f else 0


def tables(R):
    T = R.T
    modes = T['modes']
    print('### Contrast (WCAG 2.x; need text 4.5 · IC 7, graphics 3 · IC 4.5)\n')
    print('| Pair | ' + ' | '.join(modes) + ' |\n|---|' + '---|' * len(modes))
    labels = []
    for r in R.rows:
        if r[0] == 'contrast' and r[2] not in labels:
            labels.append(r[2])
    by = {(r[1], r[2]): r for r in R.rows if r[0] == 'contrast'}
    for l in labels:
        cells = []
        for m in modes:
            r = by.get((m, l))
            cells.append('–' if r is None else f'{r[3]:.2f}' + ('' if r[5] == 'ok' else f' **{r[5]}**'))
        print(f'| {l} | ' + ' | '.join(cells) + ' |')
    print('\n### Distance (OKLab ΔE ×100: normal / deuteranopia; need in brackets)\n')
    print('| Pair | ' + ' | '.join(modes) + ' | Need |\n|---|' + '---|' * len(modes) + '---|')
    labels = []
    for r in R.rows:
        if r[0] == 'distance' and r[2] not in labels:
            labels.append(r[2])
    by = {(r[1], r[2]): r for r in R.rows if r[0] == 'distance'}
    for l in labels:
        need = next(_fmt(r[4]) for (m, ll), r in by.items() if ll == l)
        cells = []
        for m in modes:
            r = by.get((m, l))
            cells.append('–' if r is None else _fmt(r[3]) + ('' if r[5] == 'ok' else f' **{r[5]}**'))
        print(f'| {l} | ' + ' | '.join(cells) + f' | {need} |')
    print('\n### Primary (§2.5 Ink & volt; ΔE ×100 normal vision; need in brackets)\n')
    print('| Check | ' + ' | '.join(modes) + ' | Need |\n|---|' + '---|' * len(modes) + '---|')
    labels = []
    for r in R.rows:
        if r[0] == 'primary' and r[2] not in labels:
            labels.append(r[2])
    by = {(r[1], r[2]): r for r in R.rows if r[0] == 'primary'}
    for l in labels:
        need = next(_fmt(r[4]) for (m, ll), r in by.items() if ll == l)
        cells = []
        for m in modes:
            r = by.get((m, l))
            cells.append('–' if r is None else _fmt(r[3]) + ('' if r[5] == 'ok' else f' **{r[5]}**'))
        print(f'| {l} | ' + ' | '.join(cells) + f' | {need} |')
    print('\n### Day ladder (OKLab L of `day-*-sig`, rust → goed)\n')
    print('| Mode | L rust → rustig → gewoon → goed | Steps in the required direction | Need |\n|---|---|---|---|')
    for m in modes:
        ls = [okL(T['days'][d]['sig'][m]) for d in DAYS]
        steps = [r for r in R.rows if r[0] == 'ladder' and r[1] == m]
        print(f'| {m} | ' + ' → '.join(f'{x:.3f}' for x in ls) + ' | ' + ' · '.join(f'{r[3]:+.3f}' + ('' if r[5] == 'ok' else ' **FAIL**') for r in steps)
              + f' | {"rise" if is_dark(m) else "fall"} ≥ {steps[0][4]} |')
    print('\n### Screens (metrics that meet; same tone = shape + label + place keep them apart)\n')
    print('| Check | Result |\n|---|---|')
    for r in R.rows:
        if r[0] == 'screens':
            res = r[3] if isinstance(r[3], str) else ('different' if r[3] else 'SAME TONE')
            print(f'| {r[2]} | {r[5]}: {res} |')


def token_tables(T):
    modes = T['modes']
    head = '| Token | ' + ' | '.join(modes) + ' |\n|---|' + '---|' * len(modes)
    print('### Neutrals\n\n' + head)
    for k in NEUTRALS:
        print(f'| `{k}` | ' + ' | '.join(f'`{T["neutrals"][k][m]}`' for m in modes) + ' |')
    print('\n### Accent (Volt)\n\n' + head)
    for k in ACCENT:
        print(f'| `{k}` | ' + ' | '.join(f'`{T["accent"][k][m]}`' for m in modes) + ' |')
    print('\n### Day ramp (`fill` · `ink` · `ink2` · `sig`)\n\n' + head)
    for d in DAYS:
        print(f'| `day-{d}-*` | ' + ' | '.join(' · '.join(f'`{T["days"][d][p][m]}`' for p in DAYPARTS) for m in modes) + ' |')
    print('\n### Data tones (`line` · `tint`)\n\n' + head)
    for t, x in T['tones'].items():
        users = ', '.join(m for m in METRICS if T['metrics'][m] == t)
        print(f'| {t} ({users}) | ' + ' | '.join(f'`{x["line"][m]}` · `{x["tint"][m]}`' for m in modes) + ' |')
    for th, acc in T.get('themes', {}).items():
        print(f'\n### Theme {th} (the four accent tokens)\n\n' + head)
        for k in ACCENT:
            print(f'| `{k}` | ' + ' | '.join(f'`{acc[k][m]}`' for m in modes) + ' |')


def css(T):
    for m in T['modes']:
        v = flat(T, m)
        print(f'/* {m} */')
        line = []
        for k, x in v.items():
            line.append(f'--{k}: {x};')
        print(' '.join(line))
        # §2.5: the pressed Primary, theme-independent as written (a token name becomes var(), so a theme block needs no copy).
        ref = lambda x: x if x.startswith('#') else f'var(--{x})'
        p = T['primary']
        print(f'/* {m} rules (§2.5; no --accent-edge any more) */ --accent-press: {ref(p["press"][m])}; '
              f'--on-accent-press: {ref(p["press-label"][m])};')
        for th in T.get('themes', {}):
            a = flat(T, m, th)
            print(f'/* {m} [{th}] */ ' + ' '.join(f'--{k}: {a[k]};' for k in ACCENT))


def kotlin(T):
    names = {'Dark': 'dark', 'Light': 'light', 'DarkIc': 'darkIC', 'LightIc': 'lightIC'}
    def h(x):
        return f'hex(0x{x.lstrip("#").upper()})'
    for kn, m in names.items():
        if m not in T['modes']:
            continue
        v = flat(T, m)
        print(f'val {kn} = GcColors(')
        print('    ' + ', '.join(f'{k} = {h(v[k])}' for k in ['bg', 'surface', 'surface2', 'hair', 'edge']) + ',')
        print('    ' + ', '.join(f'{k} = {h(v[k])}' for k in ['ink', 'ink2', 'ink3']) + ',')
        print(f'    accent = {h(v["accent"])}, onAccent = {h(v["on-accent"])}, accentText = {h(v["accent-text"])}, accentTint = {h(v["accent-tint"])},')
        print('    day = DayColors(')
        for d in DAYS:
            print(f'        {d} = DayTone(' + ', '.join(h(v[f"day-{d}-{p}"]) for p in DAYPARTS) + '),')
        print('    ),')
        print('    ' + ', '.join(f'{k} = {h(v[k])}' for k in METRICS) + ',')
        print('    ' + ', '.join(f'{k}Tint = {h(v[k + "-tint"])}' for k in METRICS) + ',')
        print(f'    isDark = {"true" if is_dark(m) else "false"}, highContrast = {"true" if is_ic(m) else "false"},\n)')
    print('// §2.5 pressed Primary per set (fill · label); a name is the set\'s own (themed) field, a hex is a constant in Colors.kt.')
    camel = {'accent': 'accent', 'on-accent': 'onAccent'}
    kref = lambda x: h(x) if x.startswith('#') else camel[x]
    for kn, m in names.items():
        print(f'//   {kn}: fill = {kref(T["primary"]["press"][m])}, label = {kref(T["primary"]["press-label"][m])}')
    for th, acc in T.get('themes', {}).items():
        print(f'val {th} = mapOf(')
        for kn, m in names.items():
            print(f'    GcColors.{kn} to AccentColors(' + ', '.join(h(acc[k][m]) for k in ACCENT) + '),')
        print(')')


def main(argv):
    path = DEFAULT_JSON
    if '--json' in argv:
        path = argv[argv.index('--json') + 1]
    T = load(path)
    if '--tokens' in argv:
        token_tables(T); return 0
    if '--css' in argv:
        css(T); return 0
    if '--kotlin' in argv:
        kotlin(T); return 0
    R = run(T)
    if '--tables' in argv:
        tables(R); return 0
    print(f'{os.path.normpath(path)}: {T.get("version", "?")}')
    return print_report(R)


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
