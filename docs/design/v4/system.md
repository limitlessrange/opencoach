# GarminCoach design system v4 "Steen en inkt" (binding from Level 12)

> **Colour superseded (2026-12-07) by v5 "Floodlight" (`../v5/system.md`), a delta on this file.** Tokens §2, the
> colour roles §2.4 and the colour rules of §6 follow v5; everything else here still holds.

- Status: **binding** for the app (KMP/Compose, ADR 0012) and the web once Level 12 builds it. **Delta on v3**
  (`../v3/system.md`): IA (§3), words (§9), states (§10), ADR 0014 data (§13) hold unless named here. Where they differ, v4 wins.
- Why each rule exists: `decisions.md` (D1–D26; Fitter of voorzichtig, ADR 0020: D27–D32; Week and coach, ADR 0021:
  D33–D51, screens in `week-coach.md`; tabs are now Vandaag · Week · Verloop · Trainingen · Dagboek, D33; app settings
  forms, ADR 0021 R32: D52; food log and daily target, ADR 0022: D53–D65, screens in `food.md`). Mock (synthetic, zondag 22 november 2026): `final/` (`build.py`,
  `v4.css`, `charts.js`), shots `final/shots/<page>-{393,1180}-{light,dark}.png`, fold `today-fold-393-{light,dark}.png`.
  Tokens are checked by `final/tokens.py` (run it after any colour change). No page overflows (tool exit 0).
- **Provisional until the iOS 26 simulator confirms** (walkthrough did not run): tab-bar top on 393 (§4), the shell
  spike (§9), Compose hover on iPad.

## 1. What changes, in one screen

Stone-and-ink neutrals instead of cool SaaS grey · five metric hues at one lightness, rhr/bb offset for colour blindness ·
headline + deck verdict in one ink · phone Today has two boxes, wide Today one · the wide answers become a boxless
**ledger** · the check-in is always open, one segmented track per question, saved on tap · spots are their own rows
(phone) or move to row 3 with their question (wide) · one freshness control · domain pages pushed with a switcher in the
nav bar · settings is a sheet · native SwiftUI shell behind a spike · one entrance animation per day, nothing else moves.

## 2. Tokens

### 2.1 Neutrals (OKLCH hue ≈ 80, chroma ≤ 0.012: warm grey, never cream)

| Token | Light | Dark | Light IC | Dark IC | Use |
|---|---|---|---|---|---|
| `bg` | `#EEECE9` | `#0F0E0C` | `#EAE7E4` | `#030303` | canvas; `theme-color` |
| `surface` | `#FFFFFF` | `#1B1917` | `#FFFFFF` | `#151412` | the one panel per tier; sidebar; hover on `bg` rows |
| `surface2` | `#F5F3F0` | `#262421` | `#F5F3F0` | `#201F1D` | pressed/hover on `surface`, selected tab/sidebar pill, segmented track |
| `hair` | `#DDDAD6` | `#32302C` | `#95928B` | `#6C6863` | hairlines (decorative) |
| `band` · `edge` | `#E9E6E1` · `#83807A` | `#2D2B27` · `#898680` | `#E5E2DE` · `#4B4742` | `#2A2926` · `#C1BDB7` | "je normaal" on `surface`; control outlines |
| `band-bg` · `edge-bg` (new) | `#DFDBD5` · `#6F6B65` | `#34312C` · `#8E8B85` | `#DAD6D0` · `#4B4742` | `#2E2C29` · `#C1BDB7` | the same, for charts drawn on `bg` only |
| `ink` | `#161310` | `#F3F1EE` | `#030303` | `#FFFFFF` | text, the one primary, selection, focus, "now"; iOS `AccentColor` |
| `ink2` · `ink3` | `#514C46` · `#67635C` | `#BEBAB3` · `#9F9B94` | `#302D28` · `#45423C` | `#DAD7D2` · `#C7C3BD` | secondary · tertiary, chevrons, axes |

### 2.2 Metric hues (identity; shape always with it)

| Token · shape | Light | Dark | Light IC | Dark IC |
|---|---|---|---|---|
| `sleep` ■ Slaap | `#445DAD` | `#A8BFFC` | `#2F448B` | `#C8D7FD` |
| `hrv` ● Herstel | `#0D736A` | `#5DDABC` | `#07564F` | `#8CEDD4` |
| `rhr` ◆ | `#85272B` | `#E58F92` | `#6C151B` | `#FDB0B1` |
| `bb` ▲ | `#4B7F27` | `#AFE393` | `#386616` | `#CBF8B4` |
| `load` ▮ Presteren | `#905100` | `#F2B366` | `#6E3C00` | `#FECE96` |

### 2.3 Measured contrast (WCAG 2.x, `tokens.py`, 2026-11-23; light / dark / light IC / dark IC)

| Pair | Value | Need |
|---|---|---|
| `ink` on `surface` · on `bg` | 18.51 / 15.55 / 20.62 / 18.41 · 15.70 / 17.11 / 16.74 / 20.62 | 4.5 |
| `ink2` on `surface` · on `bg` (deck, because) | 8.49 / 9.07 / 13.71 / 12.83 · 7.20 / 9.98 / 11.13 / 14.37 | 4.5 |
| `ink3` on `surface` · `bg` · `band` | 5.97 / 6.34 / 10.01 / 10.49 · 5.07 / 6.97 / 8.13 / 11.76 · 4.80 / 5.11 / 7.75 / 8.29 | 4.5 |
| `surface` text on `ink` (selected segment, primary) | 18.51 / 15.55 / 20.62 / 18.41 | 4.5 |
| `edge` on `surface` (track outline) · on `band` | 3.94 / 4.83 / 9.21 / 9.85 · 3.16 / 3.89 / 7.14 / 7.78 | 3 |
| `edge-bg` on `bg` · on `band-bg` | 4.49 / 5.68 / 7.48 / 11.03 · 3.84 / 3.81 / 6.37 / 7.44 | 3 |
| `sleep` on `surface` · `band` | 6.15 / 9.62 / 9.05 / 12.79 · 4.94 / 7.75 / 7.01 / 10.11 | 4.5 · 3 |
| `hrv` on `surface` · `band` | 5.71 / 10.20 / 8.56 / 13.31 · 4.59 / 8.22 / 6.63 / 10.51 | 4.5 · 3 |
| `rhr` on `surface` · `band` | 9.04 / 7.24 / 11.93 / 10.54 · 7.26 / 5.84 / 9.24 / 8.33 | 4.5 · 3 |
| `bb` on `surface` · `band` · `bg` | 4.81 / 11.88 / 6.82 / 15.45 · 3.87 / 9.57 / 5.28 / 12.21 · **4.08** / 13.08 / 5.53 / 17.31 | 4.5 · 3 |
| `load` on `surface` · `band` · `band-bg` | 6.24 / 9.53 / 9.09 / 12.70 · 5.02 / 7.68 / 7.04 / 10.03 · 4.53 / 7.04 / 6.28 / 9.60 | 4.5 · 3 |
| hues on `band-bg` (lowest: `bb` light) | 3.49 | 3 |

Deuteranopia ΔE (light / dark / L-IC / D-IC): sleep–hrv 12.5 / 9.5 / 11.9 / 5.7 · rhr–bb 11.8 / 12.4 / 10.5 / 10.2 ·
rhr–load 9.1 / 10.6 / 6.5 / 7.3 · bb–load 4.0 / 5.8 / 4.6 / 5.1 (decisions D13). `surface`/`bg` 1.18 and `hair` 1.39
carry nothing alone (decorative; every boundary that matters uses `edge`).

### 2.4 Colour roles: where each colour may appear

| Colour | May | Never |
|---|---|---|
| `bg`, `surface`, `surface2`, `hair` | canvas, the one panel per tier, pressed/hover/selected fills, hairlines | gradients, glass in content, state tints, alpha overlays |
| `ink` | text; the **one** ink-filled button per screen; selected segment; selected tab label/icon; focus ring; "now" in charts; SeverityMarks; destructive verbs | a second ink button in the same viewport |
| `ink2` / `ink3` | secondary text, labels / tertiary, chevrons, captions, axes | opacity as "muted" |
| `band`·`edge` / `band-bg`·`edge-bg` | your normal, gap boxes, control outlines / the same on `bg` | coloured bands; `band` on `bg` (1.06) |
| metric hues | that metric's own marks and lines; its mark beside a label; end labels as text **on `surface` only** | buttons, links, focus, selection, backgrounds, state ("green = good"), text on `bg`, any chrome |
| system red | inside native iOS confirmation sheets only | our own UI (it reads as `rhr`) |
| accent | **there is no accent token** | — |

## 3. Type (Archivo variable; `wdth` 62–125 used on purpose; numbers tabular lining)

| Role | Phone | Wide ≥ 900 | Weight · width | Where |
|---|---|---|---|---|
| `verdict` s1 (headline) | 33 / 35, −1.2 % | 48 / 50, −1.8 % | 760 · wdth 86 | Today h1 sentence 1 |
| `verdict-deck` s2 | 33 / 35 | 48 / 50 | 440 · wdth 100 · **ink** | "Beweeg vandaag licht." |
| `lede` | 28 / 32 | 36 / 40 | 760 wdth 86 + 440 tail | tab roots, domain pages, spot, Cijfers |
| `answer-word` | 25 / 29 | 30 / 34 | 720 · wdth 90 | the three words |
| `title` | 17 / 23 | 17 / 23 | 680 | panel heads ("Even checken"), card titles 640 |
| `body` | 17 / 24 | 18 / 26 | 400, bold 640 | because, sentences |
| `sub` | 15 / 21 | 15 / 21 | 400; labels 560 `ink2`; spot name/healing word 600 | answer lines, spots, track labels 560 |
| `foot` · `caption` | 13 / 18 · 12 / 14 | same | 400/560 · 560 | door previews, meta · chart text (native text, never scaled SVG) |
| `num` | context | | 640 · wdth 84 · tabular | every number |

Weight budget **400 · 440 · 560 · 600 · 640 · 680 · 720 / 760**; bold (640) is one number or phrase per line; links 600
+ › or underline. Balanced wraps: web `text-wrap: balance` (verdict, lede, word), Compose `LineBreak.Heading`. Chrome in
SF Pro (system), content in Archivo.

## 4. Space, surfaces, fold, affordance

- 4 pt grid: 4 · 8 · 12 · 16 · 20 · 24 · 32 · 48 · 64. Phone gutter 20, panel inset 16, answer row 12 / 13, spot row 36
  visual / 44 hit, sections above the fold 12–18, below 32. Wide: gutter 40, hero 7 : 4 gap 48, ledger column padding 28,
  row 3 on the ledger grid, 48 above it. Radii: panel 20, control 12, sheet 22, capsules full.
- **Boxes:** phone Today = 2 (answers, check-in); wide Today = 1 (check-in); detail pages = cards; Bij jou gezien and
  doors are flat on `bg` between hairlines. Elevation only on floating chrome.
- **Fold (v3 must-fix 1 kept, re-measured):** 393 × 852, default text, inline jargon on, 2 spots: the Slaap word ends at
  **741 pt**; tab-bar top budget **756** (852 − 96, conservative): 15 pt slack. Budget: eyebrow +4, verdict +6, answers
  +18, rows 12/13, phone minis **120 × 36 + 14 caption** (key only; span spoken), spots 36. Snapshot test asserts word
  bottom ≤ bar top − 8. If the simulator bar is higher: drop the inline jargon first, then verdict 32/34.
- **Affordance (binding):** every navigating row ends with › in `ink3` in a fixed right column; tracks have a 1 pt
  `edge` outline at rest; selected = ink fill + ✓; pressed/hover = `surface2` on `surface`, `surface` on `bg` (100 ms);
  focus 2 pt ink, offset 2, never removed; disabled controls are hidden, not greyed; targets ≥ 44 (tracks 48, energy 56),
  ≥ 8 pt between targets; no nested targets; results inline as one line, never a toast.

## 5. Placement and grouping per screen

**Rules:** one ink button per screen max (Today at rest: none; PENDING: Nu ophalen). Top = rare (sync, settings);
middle = read; lower 2/3 = do. A chip/segment never shares a line with a ›. Destructive = ink verb, last group, hairline
+ ≥ 24 pt gap, consequence note, native action sheet (iOS) / inline confirm with Annuleren first (web).

iPhone Today (393; `final/shots/today-393-*.png`)
```
9:41                                                    (status)
Zondag 22 november · Bijgewerkt 07:12 ↻        (⚙)   <- sync = text button; settings = toolbar circle (sheet)
▁▃ Rustige dag                         Gereedheid 66 ›
Je lijf is nog bezig met zaterdag.                     <- 760 wdth 86
Beweeg vandaag licht.                                  <- 440, same ink
Vooral door ● HRV onder je normaal en ▮ zwaar basketbal zaterdag.
┌ answers panel ─────────────────────────────────────┐
│ ▮ Presteren                 ▂▃▂▅▃█  ›│  head row = one target
│ Je bouwt op            ▭ je normaal  │
│ 4 trainingen, iets meer …            │
│ ● Herstel  Nog bezig        ─╲─●    ›│
│ HRV 46 ms (…): onder je normaal.     │
│ ┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄ │
│ ◐ Rechterkuit · dag 4 · Op schema   ›│  own row, own target
│ ○ Linkerknie · dag 2 · Gaat beter   ›│
│ ■ Slaap & stress  Korte nacht  ╥╥╨  ›│  <- word ends 741 (bar 756)
└──────────────────────────────────────┘
Past  Yoga, een wandeling · Liever niet  Basketbal, zolang …
┌ Even checken            3 vragen · telt mee ┐
│ Hoe voel je je?                              │
│ [ Leeg | Moe | ✓Oké | Fris | Top ]  56       │  one track, tap = saved
│ ✓ Opgeslagen · telt mee in je advies         │
│ ◐ Rechterkuit › stijf · dag 4 · Op schema    │
│   Vergeleken met gisteren?                   │
│ [ Beter | Zelfde | Slechter | Weg ]  48      │
│ ○ Linkerknie › …   [ Beter | … ]             │
└──────────────────────────────────────────────┘
Bij jou gezien ── effect strip (on bg) ──
Wat werkt ›  ·  Alle cijfers en de methode ›           <- one door list
[ ⛰Vandaag | Verloop | Trainingen | Wat werkt | Dagboek ]
```

iPad Today (1180 window; sidebar 220 floating; `today-1180-*.png`)
```
┌side 220┐ Zondag 22 november · Bijgewerkt 07:12 ↻
│(52 pt) │ ▁▃ Rustige dag            Gereedheid 66 ›│ Past        Yoga, een wandeling
│⛰Vandaag│ Je lijf is nog bezig met zaterdag.       │ Liever niet Basketbal, zolang …
│ Verloop│ Beweeg vandaag licht.   Vooral door …    │ (1 pt hair rule)
│ Traini.│ ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━  1.5 pt ink
│ Wat w. │ ▮ Presteren      › ┆ ● Herstel        › ┆ ■ Slaap & stress  ›  <- subgrid rows
│ Dagboek│ Je bouwt op        ┆ Nog bezig          ┆ Korte nacht
│        │ line               ┆ line               ┆ line
│        │ mini 72 (9 weken)  ┆ mini 72            ┆ mini 72 (diverging)
│        │ extra              ┆ extra · ◐○ 2 plekken, hieronder ┆ extra
│        │ ┌ Even checken (cols 1–2) ───────────────┐  Bij jou gezien (col 3)
│        │ │ Hoe voel je je? [Leeg|Moe|✓Oké|Fris|Top]│  effect strip on band-bg
│        │ │ ◐ Rechterkuit › stijf·dag 4·Op schema ◐◐○◌▭│  Wat werkt ›
│        │ │ [ Beter | Zelfde | Slechter | Weg ]    │  Alle cijfers ›
│⚙ Inst. │ └────────────────────────────────────────┘
```
< 900: one column, phone order. Day rail only ≥ 1000 and with `usual` and ≥ 2 days.

Detail page (Herstel; pushed; `herstel-*.png`)
```
‹  [ Presteren | Herstel | Slaap & stress ]    <- nav bar: back + switcher (P1: native principal slot)
● Herstel
Nog bezig. Je HRV ligt onder je normaal, …    <- lede
[ 7 d | 4 w | 3 m | 1 j ]                      <- range: under lede, left, 248 × 32, drives all charts
┌ ● HRV  takeaway · chart (band, end label "46 ms") · kv ┐   wide: 2 columns of cards
┌ ◆ Rusthartslag … ┐ ┌ ▲ Body Battery bij wakker … ┐
┌ Alle cijfers en de methode ›  /  In Verloop › ┐            <- doors, grouped, last
```

Verloop (tab root; `verloop-*.png`): top line (sync only) → lede (facts, no grade) → "Jij nu, en 4 weken geleden"
rows: name + mark … direction word / then · band track · now (hollow = then, shape = now, ink arrow; equal = one mark)
→ key line → Per week list › → Per dag list (sport · gereedheid N ›). Wide: left lede + table, right week + day lists.

Fitter of voorzichtig (ADR 0020; decisions D27–D32, sketch and rules there)
```
Today, phone panel:   ▮ Presteren … Je bouwt op … line (no VO2 tail) ›
                      ┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄  dashed hair, as the spot rows
                      Je wordt fitter.                     ›   <- own row, 600, one line, effective verdict
Today, wide ledger:   6th subgrid row in the Presteren column only (rule + week row, sibling of the column link)
Page (pushed):        ▮ eyebrow → lede (sentence 760 + "Vooral door …" 440) → range → Wat meetelt (6 rows, + / −
                      marks, push words) → key + foot → De laatste 8 weken → doors. Wide 7 : 4.
Verloop week row:     "Vorige week · 16 – 22 nov" ……………… fitter   (word right on line 1)
```

Settings sheet (`settings-*.png`; iPhone `.large`, iPad form sheet 580)
```
            Instellingen                    Klaar     <- title centre, Klaar top-trailing (ink 640)
Taal         [ Nederlands | English ]
Gegevens     Laatst opgehaald   vandaag 07:12
             Nu ophalen                               <- ink 600 text row, not a filled button
Server       Adres   http://127.0.0.1:8080  ›
Garmin-sleutel  Sleutel  ingesteld / Sleutel vervangen ›
────────────── (≥ 24 pt gap + hairline)
             Sleutel verwijderen                      <- ink verb, last; confirm = native action sheet
             Daarna halen we niets meer op …
```
Forms inside sheets (body spot, Dagboek editor, key): **Annuleren top-leading · Opslaan top-trailing**. Web forms: bottom
row, Annuleren left, Opslaan right (the one ink button).

Web: same placement; phone web bottom bar flat full-width (top `hair`, safe-area inset, no capsule/shadow); desktop
sidebar 220 (web, 2026-12-24, #216: it widens with the text size, `--rail`) with a one-colour wordmark; `/settings` is a page with the sheet's groups; ⌘R / Ctrl+R not overridden on the
web (browser reload): the sync button is the control.

Gebruikers (web, admin only, ADR 0019; design review 2026-11-24, `frontend/components/settings/users.css`). Settings is
one 38rem column at every width, so a list of people is never a wide table (seven columns scrolled sideways at 1440 with
the verbs off-screen). One ruled row per user, same layout at every width:
```
anna (jij)                                                <- name 650; "jij" ink2
Heeft het beginwachtwoord nog niet gewijzigd             <- a line of ink text, not a pill
Rol          Status        Garmin-sleutel                 <- label (13, ink2) over value (15, ink, tabular);
Laatst opgehaald   Aangemaakt                                one shared grid: 3 columns from a 28rem row, else 2
Uitschakelen   Nieuw beginwachtwoord          Verwijderen <- ink 600 text verbs, the destructive one last, far end
  [ well in `bg`: consequence sentence · Annuleren | Verwijderen (outline) ]   <- focus moves in, and back after
eva is overal uitgelogd …                                 <- the result line sits in the row it is about
──────────────
Gebruiker toevoegen                                    ⌄  <- a row that opens the form, as "Wachtwoord wijzigen"
```
It stays a `<table>` with explicit roles (row header per user, a hidden header per fact); the verbs carry the
username as their description. Disabled user: name ink2, status word 650. Own row (U17): verbs ink3 at 400 + the
CANNOT_CHANGE_SELF line.

## 6. Chart grammar (delta on v2 §8 / v3 §8; data-viz rules adopted)

1. One frame per mini: phone **120 × 36** + 14 caption (reference key only); wide column × **72**, plot ≤ 360, extra
   width = whitespace. Detail charts fill their card.
2. Ink budget: bars ≤ 8 pt phone / ≤ 14 pt wide, gap ≥ bar; lines 2 pt; coloured area ≤ 30 % of the plot.
3. Wide shows more, not bigger: Presteren 9 weeks (`weeks`), Herstel/Slaap 7 nights.
4. Reference named the same way everywhere: `▭ je normaal` (band swatch) or `— nodig` (ink tick), right of the caption.
5. y-domain = union(band, data) ± 12 %; an outlier sits visibly outside, never clipped.
6. Now = ink: bar → 2.5 pt ink cap; line → shape r 5, 2 pt `surface`/`bg` ring, 1.5 pt ink outline; pending → dashed
   hollow ink ring on the baseline.
7. **Slaap mini diverges from each night's need** (`last7[].needMinutes`): 1.5 pt ink "nodig" rule, bars down = short;
   span ≥ 120 min down / 30 up. Slaap page: absolute bars + per-night need tick + gap box.
8. Colour = identity, never verdict; no accent in a plot; body = ink SeverityMarks.
9. Minis carry no numbers; detail charts label the **end** (ink on canvas, hue allowed on `surface`), 46 pt right gutter.
10. ≤ 3 y-ticks (band edges, thresholds, 0); no gridlines but the baseline. 11. No chart below 3 points (text instead).
12. No dual axis: LoadTwoLines → two small multiples (7-day sum on the normal-week band; daily bars below, own scale).
- Herstel mini: HRV line only, no per-night dots. VO2: band "gelijk" = first value ± 1, plot 96 high.
- **Day rail** (wide row 3): 16 pt cells day 1 … max(day, usual.high + 1), SeverityMarks, today dashed hollow until
  answered (fills on tap, same frame), `band` "meestal weg" with dashed start, label right-aligned to the band, "dag N" under today.
  *(App, 2026-12-22, #91: a bracket above the days in place of the band; `docs/design/v5/p1-app-rulings.md`.)*
- **Verloop band tracks**: per-metric normal as `band`, then hollow `ink3`, now metric shape, 1.5 pt ink arrow; pain days
  0 … max(then, now, 28), no band.
- Effect strip on `bg`: `band-bg` labelled "je normaal" above; ▲ `bb` marks; other days hollow `ink3` r 3; mean 2 pt ink
  + label on the same baseline. Grayscale card redone for every changed mini.

## 7. Motion and haptics

| Moment | Motion (Reduce Motion: none / cut) | Haptic |
|---|---|---|
| First open of a new verdict day | s1, s2 rise 6 pt + fade 320 ms `cubic-bezier(.2,.7,.2,1)`, s2 +60 ms; minis draw 250 ms after; stair appears filled | — |
| Re-open, refresh result | changed words/numbers crossfade 150 ms; no layout move | — |
| Pull to refresh (Today, Verloop, Trainingen) | cairn stones appear at 33 / 66 / 100 % of the threshold; static while fetching + "Ophalen…" | light impact at stone 3 |
| ↻ button, ⌘R, Nu ophalen | ↻ → 15 pt 8-spoke ink spinner in place | error on failure |
| Track tap (save) | segment fills (no scale); saved line appears | selection |
| Check-in complete | head line → "✓ Meegenomen · …"; call word crossfade 150 ms if changed | success (once) |
| Save failed | segment reverts; "Niet opgeslagen · Opnieuw" | error |
| Press | rows `surface2` 100 ms; capsule buttons scale 0.97 | — |
| Push / pop / sheet | native (P1b: slide, 30 % parallax) | — |
| Tab switch, row tap, scroll | none | none |
| Scrub detail chart | dashed ink rule follows finger | selection per day |
| Loading > 250 ms | static `band` skeleton at final positions, content fades in 150 ms; no shimmer | — |

Never: looping/pulsing/breathing cairn, stair fill, flashes, parallax, bouncy cards, confetti. Screenshot runs: no motion.

## 8. Accessibility (adds to v3 §11)

- Tracks are radio groups (`role=radiogroup` / Compose `selectableGroup` + `Role.RadioButton`); arrow keys move, Space
  selects (= saves); selected state spoken. Saved / failed lines are polite live regions; "Meegenomen …" once.
- VoiceOver order (iPad): verdict sentence → Presteren · Herstel · Slaap columns (traversal groups) → Even checken (each
  spot: name → question → track) → Bij jou gezien → doors. Settings last on roots (toolbar item under P1).
- Observe **Reduce Transparency** and **Bold Text** (Archivo 400→600, 640→760) beside the existing observers; IC switches
  to the IC columns of §2. Dynamic Type to AX5: answers stack, mini under the line, track labels wrap to two lines,
  spot rows wrap; nothing truncates. Shots to add: Today + Herstel at AX3 and AX5, dark + IC, grayscale card.
- Anything we draw over content is opaque (ink ≥ 4.5 on it); the system glass owns its own legibility.

## 9. Platform shell (decisions D19–D22)

- **First build task: 1-day SwiftUI shell spike**, go/no-go: push/pop without a blank frame; interactive swipe-back over a
  chart; Today state survives tab switches; `./gradlew build` + snapshots green and unchanged; VoiceOver order correct
  across shell and Compose. Before it: move `AppStores` out of the composition. Needs ADR 0012 §1 amendment (architect).
- **Go (P1):** `TabView(.sidebarAdaptable)`, one `NavigationStack` per tab, Compose screens via `ComposeUIViewController`,
  flat `Route(key, arg)` + `onNavigate`/`onBack`, `LocalUseNativeNavigation` drops Compose back links, `AccentColor` =
  ink ×4, `.tint(ink)`, SF Symbols + custom cairn symbol, `.commands` ⌘1–5 / ⌘R / ⌘, / ⌘[ / Esc, Settings sheet from a
  toolbar item, domain switcher in the principal slot. No minimise-on-scroll claim unless the spike shows it works.
- **No-go (P1b):** opaque stone capsule bar (`surface`, 0.5 pt `hair`, soft shadow), 220 inset sidebar (radius 22,
  ≥ 52 pt top clearance, collapsible ⌘⌃S), hand-rolled edge-swipe back (20 pt edge, follows the finger), our segmented
  switcher, Compose sheet. **No fake glass or blur in either case.**
- Edge-to-edge content in both: padding moves into scroll content (top: safe inset + 24 pt `bg → transparent`; bottom:
  bar clearance + 16), so the last item always scrolls clear of the bar.

## 10. Mapping: what changes where

| Area | Compose (`mobile/ui/src/commonMain/.../ui/`) | Web (`frontend/`) |
|---|---|---|
| Tokens §2 | `theme/Colors.kt` (+ `bandBg`, `edgeBg`, IC sets), `theme/GcTheme.kt` | `app/globals.css` custom properties; `theme-color` in `app/layout.tsx` |
| Type §3 | `theme/Type.kt` (verdict 33/48, deck 440, wdth axis, weights) | `app/globals.css` `--fs-*`, `status/status.css` |
| Verdict, stair §3/§6 | `components/V3.kt` VerdictHeader, StairGlyph (connected silhouette, no overhang) | `status/VerdictHeader.tsx`, `status/Glyphs.tsx` |
| Answers + spots §5 | `screens/today/TodayScreen.kt`, `components/V3.kt` AnswerRow: spot rows split out; wide ledger | `status/Answers.tsx`, `status/TodayView.tsx` (subgrid ledger, row 3) |
| Check-in §5/§7 | QuestionStrip → **CheckInPanel** (tracks, tap = save, Meegenomen on next visit) | `status/QuestionStrip.tsx` → same; `ui/Segmented.tsx` gains the track variant |
| Minis + charts §6 | `components/Charts.kt` (frame 120 × 36 / 72, diverging sleep, day rail, band tracks) | `status/Charts.tsx`, `v2/MiniBand.tsx`, `v2/EffectStrip.tsx` |
| Detail pages §5 | `screens/today/Pages.kt`: switcher in bar, range under lede, door group | `status/DomainView.tsx`, `app/{presteren,herstel,slaap}` |
| Verloop §5 | `screens/days/VerloopScreen.kt` band tracks | `status/VerloopView.tsx` |
| Sync §5/§7 | top-line button + pull (`PullToRefreshState`, cairn indicator), sidebar sync line removed | top-line button; `ui/AppShell.tsx` drops the sidebar sync line |
| Shell §9 | `components/Navigation.kt` (P1b) or `iosApp` SwiftUI shell (P1); haptics `expect/actual` | `ui/AppShell.tsx`: flat phone bar, 220 sidebar, wordmark; manifest + touch icon |
| Settings §5 | `screens/settings/SettingsScreen.kt` as sheet, groups, destructive last | `app/settings`, `GarminConnectionCard.tsx` (Annuleren first, outline confirm) |
| Week verdict (ADR 0020, D27–D32) | `Pages.kt` PerformingSection door + new week screen (`TodaySub.Week`), `TodayScreen.kt` answers/ledger week row, `VerloopScreen.kt` Weeks word | `status/Answers.tsx` week row + ledger row 6, `app/presteren/week`, `status/VerloopView.tsx` Weeks word, Presteren page lead door |
| Tests | `TodayFoldTest.kt`: word bottom ≤ bar − 8; snapshots for tracks (rest, selected, failed) | vitest for track radio semantics; shots 360/1440/3440 |

## 11. New anti-patterns (proposed for `design-anti-patterns.md`)

- "A bold headline with a grey second sentence at the same size": the generated-landing-page hero; it also mutes the
  actionable half. Use weight/width contrast in one ink.
- "Data hues at unequal lightness, so one saturated series outshouts the headline." Balance OKLCH lightness, cap bar mass.
- "One container around columns of unequal height (a half-empty white field)." Drop the box or move the extra content out.
- "A disclosure button that opens a form plus a second commit button (Antwoorden → Opslaan)." Show the choice; save on tap.
- "Two freshness readouts that disagree (top line vs sidebar)." One readout, and it is the refresh control.
- "Two stacked segmented controls of the same size (domain + range)." Put one in the nav bar; make the other small, under the lede.
