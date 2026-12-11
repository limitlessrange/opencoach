# v4 debate: visual & brand on interaction, data-viz and platform

- Author: visual & brand designer, Level 12 step 2. Reads `proposal-{interaction,dataviz,platform}.md`, their mocks
  (`mock-dataviz/shots/answers-*`), my `proposal-visual.md` + `mock-visual/shots/today-*`. `walkthrough.md` did not
  exist yet when I finished (folders `walkthrough/{iphone,ipad}` were empty): no simulator evidence used.
- Labels: **AGREE** (adopt as is) · **OBJECT** (do not adopt) · **COUNTER** (adopt with my change).

## (a) Control placement and grouping on Today

| # | Their proposal | Verdict | Argument |
|---|---|---|---|
| a1 | Interaction §3.1: check-in always open, **tap = saved**, no Antwoorden/Opslaan/Later | **AGREE** on behaviour, **COUNTER** on form | 13 separately outlined chips (5 energy + 2 × 4) is "pill badges for everything" and makes the lower half of Today look like a form. Draw each question as **one segmented track**: 1 pt `edge` outline (3.94:1, passes 1.4.11), `hair` dividers, selected segment = **ink fill + ✓** in `surface` text (18:1). One object per question, not five. Heights 56 / 48 as they ask. |
| a2 | Interaction rule 1: **one ink fill per screen** | **AGREE** | Same as my §2.3 "ink is the only interaction colour". With a1, the selected segment is the ink; no ink button at rest on Today. In PENDING, **Nu ophalen** is the ink and the tracks go to outline-only (their rule). |
| a3 | Interaction §3.2: spots become **their own 44 pt rows with ›**, no nested targets | **AGREE** (concede) | My mock nested them inside the Herstel row (30 pt lines). They are right: two targets in one. Fold cost: +28 pt on phone, see a6. |
| a4 | Interaction §3.3: top line "Bijgewerkt 07:12 ↻" = the sync control; sidebar loses its own sync line | **AGREE**, **COUNTER** on look | It stays typographic: 15/400 `ink2`, ↻ 15 pt `ink3`, no capsule, no tint; pressed = `surface2` behind the text run (44 pt box). It must not compete with the date (560 `ink`). |
| a5 | Interaction §1: "Gereedheid 66 ›" on iPad at the right edge of the verdict column | **COUNTER** | Right edge of the **hero's left column** (7 of 11), on the eyebrow line, so it stays on the same line as the stair + call word it explains. Not at the page edge (the 1:1 relation to the call breaks across 600 pt). |
| a6 | Fold (v3 must-fix 1) with a3 + platform P2 bottom clearance | **COUNTER**: re-budget | My mock had 9 pt slack; a3 eats 28. Recover: verdict phone **33/35** (−3), eyebrow margin **8** (−4), answer-row padding **12/13** (−6 per row × 2 above the Slaap word), spot rows visually 36 pt with the hit box grown into the 8 pt gap (−16). Net ≈ +11 pt slack. Re-measure in the final mock. |
| a7 | Which controls sit **together** | position | (1) stair + call word + Gereedheid › (one line); (2) each question + its answer track + its inline "✓ telt mee · Ongedaan maken" (one row); (3) the doors **Wat werkt ›** and **Alle cijfers ›** as one link list at the end (phone) / right column under Bij jou gezien (iPad, interaction's wireframe). |
| a8 | Which must be **apart** | position | Sync (top-left, text) ↔ Instellingen (top-right, round): already apart, keep. Nu ophalen ↔ answer tracks (never both ink). Ongedaan maken ↔ any commit. Destructive ↔ safe actions (Settings, body sheet): hairline + 24 pt gap, last (interaction rule 5). |
| a9 | Interaction rule 5: destructive = text in a **`problem` role** | **OBJECT** to a new hue | v2 §10–11 say errors are words, `error = ink`. A red `problem` would be the 6th saturated hue and is visually `rhr` (◆ red). Destructive = **ink text with an explicit verb** ("Sleutel verwijderen"), separated by position, confirmed inline with Annuleren first. **Exception (concede)**: a *native* `.confirmationDialog` (platform P1 shell) may show system red; that is system chrome, not our palette. |

## (b) Colour roles

| # | Topic | Verdict | Argument |
|---|---|---|---|
| b1 | Data-viz §4 role table (identity hues, ink = now, band = normal, ink2 for other references, ink SeverityMarks) | **AGREE** | Identical to my §2.3. Adopt their table verbatim in system v4 and add one row: **chrome** = neutrals only. |
| b2 | Data-viz rule 2 "ink budget" (bars ≤ 8/14 pt, coloured area ≤ 30 %) | **AGREE** (concede) | It solves the same problem as my equal-lightness hues from the other side (mass vs. lightness). Both are needed: my mock still had 40 pt slabs on wide, which is wrong. |
| b3 | Data-viz mock uses the v2 cool palette (`#875F00` brown, `#2D5BD2` blue) | **COUNTER** | Their grammar on my values: `load #905100 / #F2B366`, `sleep #445DAD / #A8BFFC`, etc. (all ≥ 4.5 on `surface`, ≥ 3 on `band`). Their diverging sleep bars become quiet *and* calm-coloured. |
| b4 | Warm stone vs cool neutrals | **HOLD** | Nobody objected; the platform's Liquid Glass picks up the canvas, so a warm-neutral canvas gives the glass a recognisable tint for free. The guard stays: chroma ≤ 0.012 (not cream), no serif. |
| b5 | Amber/bronze for Presteren | **HOLD** | Data-viz keeps `load` as identity; no one proposes another hue. Guard: amber never on a control, focus or selection. |
| b6 | Any accent? | **No accent** (all four agree) | Interaction = ink; data-viz: "an accent in a chart reads as data"; platform: none. System v4 should say it explicitly: *there is no accent token*. |
| b7 | Interaction rule 8 "ink 8 % overlay" pressed state; P7 hover `surface2` | **COUNTER** | One pressed/hover token, not an overlay: **`surface2`** on `surface`, **`surface`** on `bg` rows (flat ledger, sidebar). An alpha overlay on warm stone muddies; a token is checkable. |

## (c) iPad Today layout

| Option | Verdict |
|---|---|
| **Ledger** (mine: no box, 1.5 pt ink rule, `hair` column rules, subgrid rows) | **HOLD** for the three answers. |
| Interaction: **3 equal-height columns, spots move to row 3** with their questions | **AGREE** (concede, combined with the ledger). Moving spots out is the only fix that makes the columns *end together* by content, not by padding; and the question sits next to the thing it asks about. Herstel keeps the one-line pointer "2 plekken · ◐ ○" so the domain still owns them (v3 IA holds in spirit). |
| Platform P3 lean: shared baseline + free extras | **Partly**: that is my subgrid; with spots in row 3 it is enough. |
| Data-viz mock: one white box around three columns, healing inside Herstel | **OBJECT** | It reproduces the ragged half-empty box of the user's iPad shot (their own shot shows it: Presteren and Slaap end at 290 px, Herstel at 495). |

Resulting iPad composition: row 1 hero (verdict 7 | Past/Liever niet 4, `hair` rule, not the 2 pt ink caret) ·
row 2 ledger (3 equal answers, subgrid: label · word · line · mini · extra) · row 3 left 2 cols: **"Even checken"**
(energy track, then one row per spot: SeverityMark · part · dag N · healing word · day rail (data-viz 3.5, only with
`usual`) · track) on **one `surface` panel** (the only box on iPad Today: it is the form) · row 3 right: Bij jou
gezien (flat) + door list. Phone: one answers panel + the check-in panel (two boxes), rest flat.

## (d) Native SwiftUI shell + Liquid Glass vs honest flat chrome

| # | Topic | Verdict | Argument |
|---|---|---|---|
| d1 | Platform P1: SwiftUI `TabView(.sidebarAdaptable)` shell, Compose screens | **AGREE** | The Compose capsule is the "almost iOS" uncanny look; real glass on chrome is the biggest beauty gain per screen. Content stays flat (my §4: no elevation, no glass in content). |
| d2 | My mock's translucent tab bar (`color-mix 92 %`) | **WITHDRAW** | It is fake glass (platform "What NOT to do" 1). If P1 is rejected: P1b flat full-width bar, top `hair`, opaque `surface`. |
| d3 | Platform P3/interaction: brand row in the sidebar | **COUNTER** | With the system sidebar, **no brand row** on iPad (iPadOS sidebars don't carry app logos; the cairn already is the Vandaag icon). Web keeps a wordmark in 720 wdth 90, one colour. |
| d4 | SF Symbols for four tabs + custom cairn symbol | **AGREE** | Weight-match the cairn to SF *regular* (1.6 pt outline at 24 pt). Chrome in SF Pro, content in Archivo: that is how good iOS apps look (system chrome, own content voice). |
| d5 | Platform P9: phone web = flat full-width bar | **AGREE** | No second capsule under Safari's. |
| d6 | Platform P2 top gradient `bg → transparent` | **AGREE** | 24 pt, token `bg`; it is chrome, not decoration. |

## (e) Motion

| # | Topic | Verdict | Argument |
|---|---|---|---|
| e1 | Cairn stacking as refresh indicator vs platform "never animate the cairn" | **CONCEDE** | Platform is right on two counts: a sync can take 3–10 s, so the stack must loop or freeze (a loop = "breathing cairn", banned); and refresh is the most repeated moment in the app, so the "delight" becomes a tic. Adopt their 20 pt ink 8-spoke indicator. The cairn stays static everywhere. |
| e2 | Verdict reveal once per new day (mine) + chart draw-in once per session (data-viz rule 12) | **COUNTER: merge** | One entrance per **new verdict day**, not per session: verdict s1/s2 rise 6 pt 320 ms (+60 ms), minis draw 250 ms after, stair fills. Re-opens and refreshes: no motion; changed values crossfade 150 ms (platform P6). Reduce Motion: none. |
| e3 | Interaction: 600 ms ink underline flash on the call word after a check-in changes it | **COUNTER** | No flash (it blinks). The call word **crossfades** (150 ms) and a 2 pt ink underline **draws once** (240 ms) and stays until the next scroll; VoiceOver live region as they say. |
| e4 | Platform P6: drop shimmer, static `band` skeletons after 250 ms | **AGREE** | Matches the anti-pattern list ("reserve the answer area"). |
| e5 | Haptic map (platform P4) | **AGREE** | Add: success haptic when the last check-in answer is taken (Meegenomen). |

## Revised position (8 bullets)

1. **Neutrals = stone & ink** (warm-neutral, chroma ≤ 0.012), values as in `proposal-visual.md` §2.1; chrome uses only neutrals.
2. **No accent.** Ink is the only interaction colour (one ink fill per screen); destructive = ink words, separated; system red only inside native dialogs.
3. **Five metric hues at equal lightness** (bronze/apricot Presteren) **plus data-viz's ink budget**; their role table is adopted.
4. **Phone Today has two boxes** (answers, check-in); spots are separate 36 pt rows with 44 pt hit boxes; fold re-budgeted (verdict 33/35).
5. **iPad Today = hero / ledger / form**: answers as an unboxed ledger with equal content (spots moved to row 3), check-in with spots as the one panel, doors right.
6. **Check-in answers are segmented tracks** (one outlined track per question, ink selected segment + ✓), tap = saved.
7. **Native SwiftUI shell with real glass for chrome only**; no fake glass anywhere; no brand row in the iPad sidebar; SF Symbols + cairn.
8. **Motion: one entrance per verdict day**, crossfades otherwise; the **cairn never animates** (concede), refresh uses the ink spinner.
