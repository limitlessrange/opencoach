# GarminCoach design system v2 "Instrument" (binding)

- Status: **binding** for the iPhone/iPad app (ADR 0012 §6) from 2026-11-22, and for the web app from Level 10
  (2026-11-23; supersedes `../system.md`). Web adaptation: < 700 px = the floating tab bar, ≥ 700 px = the 260 px
  sidebar; single screens go two-column from 1100 px. Web shots: `web-shots/`. Lead designer, v2 design team.
- Source: concept "Instrument" (winner, `critique.md` §2) + grafts from Clarity and Vital + all 12 must-fixes (§15).
- Mockups (invented data only): `final/*.html`, built by `final/build.py`; screenshots `final/shots/<page>-{393,1180}-{light,dark}.png`,
  AX3 `final/shots/today-ax3-393-*.png`, states `final/shots/states-393-*.png`, deuteranopia `final/shots/cvd/`.
- Mock date: **zondag 22 november 2026**. One last workout everywhere: Basketbal, **zaterdag 21 nov**, 19:30–21:02,
  1:32, 38 min zone 4–5, HRV the morning after **−12 ms** (58 → 46). Readiness **66** everywhere.

## 1. Principles

1. **Sentence, then chart, then detail.** Every chart has a one-sentence takeaway above it (template text, no LLM). The
   chart makes that thing stand out. Nothing important needs a tap.
2. **Against your normal, always.** The 28-day band (ADR 0011 `range`) is the reference for every value. Neutral words
   ("onder je normaal", "binnen", "iets boven"), never grades.
3. **No score without its parts.** Readiness is a receipt: five slots, points per part, a sum row, a written sum.
4. **Colour is identity, never verdict.** One colour + one shape per metric. Direction = word + arrow. Valence (ADR 0008)
   = a plain word in `ink2`, never a colour.
5. **Quiet by default, loud by exception.** In-band values stay small and neutral; out-of-band gets the big marker.
6. **Numbers stay numbers.** Words sit next to a number, never replace it.
7. **Fixed order.** Today never reshuffles. Readouts can be hidden/reordered in Settings; the call stays first.
8. **Honest effects.** N, consistency ("8 van 9"), size word, valence word, "een verband, geen bewijs". Below 5 = progress.
9. **Dense but calm.** Group rows in one panel with hairlines; at most two emphasis levels per panel.
10. **Not Claude, not generic AI.** No cream/beige, no serif, no orange/terracotta, no purple-blue gradient, no
    emoji-card soup, no default Material/shadcn look, no brand copying (§14).

## 2. Navigation

### iPhone (compact width, < 700 pt)
- **Five tabs**, one word, fixed, never disabled: **Vandaag · Dagen · Trainingen · Wat werkt · Dagboek**
  (EN Today · Days · Workouts · What works · Journal).
- **Dagboek** holds the journal **and Lichaam**, switched by a top segmented control `Dagboek | Lichaam` (state kept per
  session). Today links into both.
- **Instellingen** is a 44 pt round button, top trailing, on the root of Vandaag, Wat werkt and Dagboek. It pushes the
  settings screen ("‹ Vandaag"). Settings is never a tab.
- Tab bar: floating capsule, 64 pt incl. labels, 11 pt semibold labels, selected = `ink` on a `surface2` pill.
  Opaque. If the architect picks a native SwiftUI shell, the system Liquid Glass bar replaces it; the opaque bar stays
  the fallback (Reduce Transparency). Tab labels do not grow with Dynamic Type (long-press = large content viewer).
- Large title 32 pt left aligned + one-line subtitle. Sub-pages: "‹ <parent>" ≥ 44 pt, back swipe.

### iPad (regular width, ≥ 700 pt; landscape 1180 × 820, resizable)
- **Sidebar 260 pt**: brand, the same five items in the same order, spacer, **Instellingen**, "Gesynchroniseerd om 07:12".
  No settings button in content.
- **List + detail screens (Dagen, Trainingen)**: the sidebar shrinks to a **76 pt icon rail** (icons only, accessibility
  names = labels), then a **320 pt list** (days with readiness number + call word; workouts newest first), then the detail.
  The detail's back link is hidden while the list is visible.
- Single screens (Vandaag, Wat werkt, Dagboek, Lichaam, Instellingen): **two columns**. Left = the answer (call,
  ranking, journal, figure); right = the evidence (readouts, effect detail, frequency, list). Vandaag 1.15 : 1,
  Dagen detail 1 : 1, others 1 : 1.
- Wat werkt on iPad: tapping a row fills the right column (split detail); on iPhone it pushes.
- Resizing is non-destructive: scroll position and selection are kept; content reflows from two columns to one, never
  reorders.

## 3. Screen order (content order is the same on iPhone; iPad puts the same blocks in two columns)

| Screen | iPhone order | iPad left / right | Mock |
|---|---|---|---|
| Vandaag | call → readouts (+ Wat zie je?) → Jouw ochtend → Laatste training → Lichaam → Dagboek-moment | call, check-in, moment / readouts, training, lichaam | `today` |
| Dagen | date stepper → readiness receipt → HRV explained chart → 14-night small multiples → Jouw ochtend → Vandaag tot nu toe → Trends in woorden | rail + day list + (readiness, Jouw ochtend / charts, so far, trends) | `day` |
| Training | recap sentence → stats (2×2; 4 across on iPad) + route or "binnen, geen route" → HR + zones → De ochtenden erna (+ tabel) → vergelijking | rail + list + (HR / mornings, compare) | `workout` |
| Wat werkt | filter chips → Zo lees je een kaart (open first time) → clear effect cards with strips → klein → nog niet genoeg | ranking with compact gauges, progress / detail (strip plot), Zo lees je (collapsed) | `whatworks` |
| Dagboek | scope → Vandaag/Gisteren → open moment → 3 groups (13 items) → Hoe vaak (5 weeks) → Lichaam row | moment + groups / frequency + Lichaam | `journal` |
| Lichaam | scope → front + back figure, legend, Plek toevoegen → follow-up question → Gemarkeerd (trend squares) → lichaamslog pattern | figure / follow-up, list, edit panel, pattern | `body` |
| Instellingen | Taal → Server → Synchronisatie → Vandaag: metingen (order, show) → Garmin → Over | left 3 groups / right 3 groups | `settings` |

## 4. Colour tokens

Neutral and cool. **Interaction colour = ink** (primary button, selection, today marker). The five metric hues are the
only saturated colours. Values below are final; ratios computed with WCAG 2.x relative luminance (script run 2026-11-22).

| Token | Light | Dark | Light IC | Dark IC | Use |
|---|---|---|---|---|---|
| `bg` | `#ECEEF1` | `#0B0D10` | `#E6E9ED` | `#000000` | canvas |
| `surface` | `#FFFFFF` | `#16191E` | `#FFFFFF` | `#121418` | panels, bars, sidebar, list |
| `surface2` | `#F3F4F6` | `#1E2228` | `#F3F4F6` | `#1A1E24` | selected pill, open row, segmented track |
| `hair` | `#D5DAE0` | `#2B3139` | `#8D96A1` | `#5A626D` | hairlines (decorative; 3:1 in IC) |
| `band` | `#E3E7EC` | `#262C34` | `#DCE1E7` | `#2A313A` | "jouw normaal" fill, empty slot, empty square |
| `edge` | `#7A8490` | `#7D8793` | `#3E4651` | `#B4BCC7` | band edges |
| `ink` | `#0E1116` | `#F2F4F7` | `#000000` | `#FFFFFF` | text, primary, selection, today pill, mean, body marks |
| `ink2` | `#454D59` | `#AEB6C1` | `#2A313B` | `#D3D9E1` | secondary text, valence words |
| `ink3` | `#5B6470` | `#8C96A3` | `#3A424D` | `#B9C1CC` | axes, tertiary, zone 1–3 bars |
| `sleep` ■ square | `#2D5BD2` | `#7AA2FF` | `#1E46B0` | `#A3BFFF` | sleep score, duration |
| `hrv` ● circle | `#08776C` | `#3FD0C0` | `#005F56` | `#6FE3D6` | HRV |
| `rhr` ◆ diamond | `#BF2F3A` | `#FF8080` | `#9E1A26` | `#FFA3A3` | resting HR, workout HR, zones 4–5 |
| `bb` ▲ triangle | `#4A7311` | `#B6DF5A` | `#365A06` | `#CBEE7E` | Body Battery |
| `load` ▮ bar | `#875F00` | `#F2C84B` | `#664700` | `#FFD970` | training load, workouts |

| Pair | Light | Dark | Rule |
|---|---|---|---|
| `ink` on `surface` / `surface2` | 18.91 / 17.18 | 15.99 / 14.50 | text ✓ |
| `surface` on `ink` (primary button, today pill) | 18.91 | 15.99 | text ✓ |
| `ink2` on `surface` / `surface2` | 8.54 / 7.76 | 8.61 / 7.81 | text ✓ |
| `ink3` on `surface` / `surface2` / `band` | 6.00 / 5.45 / 4.83 | 5.88 / 5.33 / 4.70 | text ✓ |
| metric on `surface` (sleep / hrv / rhr / bb / load) | 5.93 / 5.43 / 5.70 / 5.60 / 5.73 | 7.08 / 9.22 / 7.26 / 11.49 / 11.02 | text ✓, graphic ✓ |
| `edge` on `surface` | 3.80 | 4.83 | graphic ✓ |
| `band` vs `surface` (fill only) | 1.24 | 1.25 | decorative: edges carry it |
| `hair` vs `surface` | 1.41 | 1.34 | decorative; IC ≈ 3.0 |

**Increase Contrast (must-fix 8).** The band fill stays at 1.32 (light) / 1.40 (dark) against `surface` in IC, too low
to carry meaning. So in IC the band **edge becomes solid at 2 pt** (dashed 1 pt by default), as hairlines go to 3:1.
In the mock: `--edge-w: 2px; --edge-dash: none` under `prefers-contrast: more`. Strip/slot edges are always solid.

**Colour-blind check (must-fix 10).** Deuteranopia simulation (Machado 2009, severity 1) on `final/shots/cvd/`
(`day`, `workout`, `today` at 393 light). ΔE (CIELAB) after simulation: HRV–BB 46 (light) / 64 (dark), fine. Close pairs
are **rhr–bb 8.1 (light)** and **bb–load 8.4**: they collapse to olive. Rule: these hues are never told apart by colour.
Every series shows its **shape at today's point** (band chart, small multiples, slope plot: all marks use the metric
shape) and its **row label starts with the shape** (small multiples, slope plot, table). The slot bar separates parts by
a 2 pt gap and shape-coded labels. Red/green never encode good/bad.

## 5. Type

- **Archivo** (SIL OFL), bundled. Text = width 100; **numerals = width 84, tabular lining figures**. Weights 400–750
  only. No serif, no light weights, no all-caps. Units: 0.52 em, weight 500, `ink2`, no-break space ("46 ms").

| Role | Size / line @Large | Weight | Follows iOS style | @AX3 (mock) | Where |
|---|---|---|---|---|---|
| `score` | 64 / 58 | 700 w84 | largeTitle × 1.9, cap 96 | 96 | readiness numeral |
| `largeTitle` | 32 / 35 (iPad 30) | 750 | largeTitle | 46 | screen title |
| `call` | 28 / 32 (iPad 30) | 750 | title1 | 48 | Today headline |
| `readout` | 34 / 36 (iPad 38) | 650 w84 | title1 | 56 | 2×2 readouts |
| `stat` | 26 / 29 | 650 w84 | title2 | 44 | workout stats |
| `title3` | 22 / 26 | 700 | title2 | 40 | band word "Matig" |
| `takeaway` | 17 / 22 | 600 | headline | 40 | sentence above a chart |
| `body` | 17 / 24 | 400 | body | 40 | rows, sentences |
| `subhead` | 15 / 20 | 600 / 400 | subheadline | 37 | section labels, reasons |
| `footnote` | 13 / 18 | 400–650 | footnote | 33 | meta, Wat zie je? keys |
| `caption` | 11–12 / 14–16 | 600 | caption2 / caption1 | 11–12 in charts (cap 17) | axes, tab labels |

- Scale with `UIFontMetrics(forTextStyle:).scaledValue(for:)` of the role's style (exact AX values come from iOS; the
  AX3 column is what the mock uses).
- **At AX1+** (mock `today-ax3`): readouts become **one column**; the word scale wraps to 2 × 2; reasons wrap; the
  energy control wraps to **2 rows (3 + 2)**, never truncates; follow-up answers become 2 × 2; buttons grow in height
  and wrap; section links drop under their label; chart axis labels cap at 17 pt (the chart grows taller instead);
  tab bar labels stay 11 pt. Stats: 2 × 2, then 1 column at AX3+.

## 6. Space, shape, elevation, motion

- **4 pt grid**: 4, 8, 12, 16, 20, 24, 32. Gutter 16 (iPhone) / 28 (iPad). Section gap 20. Panel padding 16. Row ≥ 48.
  Touch targets ≥ 44 × 44; **energy buttons ≥ 56 pt high** on iPhone.
- **Radii (concentric)**: panel 14, control 10, inner segment 7, chip/tab bar capsule, marks 1–2, chart bands 2.
- **Elevation**: none in content. Only the floating tab bar: shadow `0 6 24 / 10 %`. No glass, blur or gradient in content.
- **Motion**: state 150–200 ms ease-out; a chart draws in once (≤ 300 ms, left to right), never on refresh; a changed
  marker moves to its new place (≤ 200 ms); scrubbing: light haptic per day. **Reduce Motion**: no draw-in, crossfade
  only, skeletons static. No loops, confetti or streaks.

## 7. Components

| Component | Spec | Compose |
|---|---|---|
| **MetricMark** | 10 pt shape in metric colour: ■ 1.5 radius, ● circle, ◆ 45° square ×0.84, ▲ triangle 12×11, ▮ 5×12 | Canvas |
| **SeverityMark** (body only) | 12 pt ink: ring = licht, half-filled = matig, full = ernstig. On the map: outline 2.4 pt = licht, diagonal hatch = matig, solid = ernstig. Never a circle in a metric colour. | Canvas |
| **CallPanel** | **Word scale** (4 labelled steps Rustdag · Rustige dag · Gewone dag · Goed om te gaan; current = ink, 3 pt top rule, bold; others `ink3` on a 2 pt `hair` rule; no bars, no icon) → "Advies voor vandaag" → headline (ADR 0009 `call`) → ≤ 3 reasons (metric mark or body glyph + bold value) → row "Waarom: gereedheid 66 en je laatste slaap ›" (D81 S24; was "en afgelopen nacht") | Row/Text |
| **ReadoutPanel** | one panel, 2 × 2 quadrants (1 px `hair` gaps): mark + name, big numeral + unit, arrow + word, mini band chart. Mini chart fills the quadrant: iPhone 132 × 34, **iPad full quadrant width × ≥ 40 pt** (180 × 62 viewBox). "Wat zie je?" box under it | Canvas mini |
| **ReadinessReceipt** | takeaway → score + band word/range → **written sum** "66 = slaap 19,2 + HRV 16,4 + rusthartslag 12,4 + Body Battery 7,8 + belasting 10 (65,8, afgerond)" → threshold scale (Rustig aan < 50 · Matig 50–74 · Gereed ≥ 75, ink dot) → **slot bar** (5 slots, width ∝ max 30/25/20/15/10, filled ∝ points in metric colour, **2 pt gaps**, empty = `band` + 1 px `hair` inset; under each slot: shape + points) → band rows → **sum row** "Samen 66 van 100" (2 pt ink rule above) → note | Canvas slots |
| **BandRow** | label with mark, value + unit; band strip (shared ±2.5 SD scale, solid edges, metric-shape marker); arrow + word; "**19,2 van 30 punten**". Tap = arithmetic (ADR 0004) | Canvas strip |
| **ExplainedChart** | range control (7 d · 4 w · 3 m · 1 j) → takeaway → chart (§8) → **"Wat zie je?"** box (≤ 3 sentences + key) | Canvas + Text |
| **WatZieJe** | under the first explained chart of each screen: hair rule, bold 13 "Wat zie je?", ≤ 3 sentences 15 `ink2`, optional key with real marks | Column |
| **CheckIn** | energy 5 words **Leeg · Moe · Oké · Fris · Vol** (≥ 56 pt), one row per open part with severity mark (Beter · Hetzelfde · Slechter · Weg), ONE ink button counting answers | segmented, own |
| **EffectCard** (iPhone) | kind line "Dagboek · Alcohol" (plain word: Training / Dagboek / Tijdstip / Herstel / Achter elkaar) → headline **mark before metric name** "● HRV 7,4 ms lager de ochtend erna" → **effect strip** → axis words → meta "**duidelijk** · teken van belasting · 9 keer · 8 van 9 lager" | Canvas strip |
| **EffectStrip** | full width, **≥ 28 pt** (mock ≈ 76 pt): x in real units, symmetric; `band` ±0.5 SD around 0 labelled "je normaal"; **one dot per session** in metric shape (beeswarm, never stacked); mean = 3 pt ink rule + ink pill "gem. −7,4 ms"; under it "**← lager · geen verschil · hoger →**" | Canvas |
| **EffectRow + Gauge** (iPad only) | text left, compact gauge **≥ 120 pt** (mock 150): SD scale ±1.6, band ±0.5, stem + shape marker | Canvas |
| **Valence word** | from ADR 0008 `valence`: BETTER "goed teken", WORSE "teken van belasting", SMALL/null "nog geen duidelijk effect". `ink2`, never coloured, never iconised | Text |
| **HowToRead** | "Zo lees je een kaart": dot / mean / band legend + guardrail "Een verband, geen bewijs … pas vanaf 5 keer". Open on first visit; collapsed row afterwards (stored on device) | Column |
| **ProgressRow** | "Koude douche of ijsbad · Dagboek — 3 van 5" + 5-segment bar (ink = done) | Row |
| **JournalRow** | 52 pt toggle row: check circle (ink fill + ✓ when logged) + name + "gelogd 08:10"; body-part items have › to a part sheet. Saves on tap | Row |
| **MomentCard** | ADR 0010 §5 copy; label chips (6 recovery items) + dashed dismissal chips "Een dutje" / "Iets anders" | FlowRow |
| **FrequencyStrip** | 35 squares (5 weeks, today right), ink = logged, `band` + hair = not; "15× · → Wat werkt" or "nog 2 keer" | Canvas |
| **BodyMap** | our own 70-part geometry (`frontend/components/body`, exported to `final/src/body.json`), front + back, parts `band` + `edge`; marked parts per SeverityMark; legend; "Plek toevoegen". Tap → sheet: Soort (Pijn · Spierpijn · Stijf), Ernst (Licht · Matig · Ernstig), Opslaan | Canvas + hit test |
| **TrendSquares** | 7 days: ink = marked, `ink3` = hetzelfde, hollow ink ring = beter, `band` = no answer | Canvas |
| **States** | see §10 | — |

## 8. Chart grammar ("explainable graphs")

1. **Takeaway sentence above**, 17 pt semibold, from templates; it names a feature the chart makes prominent.
2. **Your-normal band behind** the data: `band` fill + `edge` lines (dashed 1 pt; solid 2 pt in IC), labelled once in
   the plot ("jouw normaal 52–71"). Load uses its safe range 0,8–1,3. WARMING_UP: no band, no word (§10).
3. **Today = ink pill + metric shape**: today's mark is the only big mark (r 6, `surface` ring), with a 1 pt ink leader
   to an **ink pill** carrying value + unit ("vandaag 46 ms"; D81 S27, was "vannacht": Garmin files a sleep under
   its wake-up date). Earlier days: 50 % small marks in the metric shape.
4. **Labels in place**, no legend hunting. The only key is the "Wat zie je?" key line with the real marks.
5. Nightly values as marks + **7-day average as a 2.5 pt line**. Bars start at zero. HR never starts at zero (90–195
   bpm) with zone 4–5 shaded in `surface2` and Z1–Z5 on the trailing edge. Y axis trailing, ≤ 3 ticks, at band edges.
6. **Small multiples instead of a second axis** (sleep / rusthartslag / Body Battery, 14 nights, shared X): each row has
   its own band, the shape in its label and at today's point, and today's value + word on the right.
7. **Mornings after = slope plot**: rows per metric, own band, "voor (za)" → "ochtend 1 (zo)" (dashed line, big mark
   = ochtend 1) → "ochtend 2" (hollow dashed circle until it exists). Values labelled. Always followed by "Toon als
   tabel" (open at accessibility sizes) with Voor / Ochtend 1 / Verschil / Ochtend 2.
8. **With vs without** (effect detail): strip plot, dots = mornings after the item vs ghost dots for the rest, both
   means as ink rules, the "geen duidelijk verschil" band, ← lager / hoger → under the axis.
9. Fixed ranges only (7 d / 4 w / 3 m / 1 j). Scrub: the whole plot is the target; a dashed ink rule + that day's value
   and word; the takeaway does not change while scrubbing.
10. **Allowed**: band line, band strip, mini band chart, slope plot, slot bar, effect strip, compact gauge (iPad), strip
    plot, zero-based bars, frequency squares. **Not allowed**: rings, donuts, gauges with needles, dual axes, area
    stacks, radar, 3D, red/green verdict colours.

## 9. Copy (NL first; glossary `../glossary-nl.md`)

- Informal "je", sentence case, no exclamation marks, short. Dates/numbers from the platform formatter (`nl-NL`:
  "22 nov", "7,4 ms", "−12 ms" with a true minus). Weekdays must match the date (22 nov 2026 = zondag).
- Neutral band words: onder normaal · binnen normaal · iets boven normaal · boven normaal. Call words exactly:
  Rustdag · Rustige dag · Gewone dag · Goed om te gaan. Readiness bands: Rustig aan · Matig · Gereed.
- "Onze score, niet die van Garmin" next to Gereedheid. Effects always say "de ochtend erna" and carry the guardrail.
- Takeaway templates name: the metric, the direction vs normal, one superlative or count at most.
- "Wat zie je?": sentence 1 = what the marks are, 2 = what the band is, 3 = what to notice today.
- EN mirrors NL from `frontend/lib/i18n`; Dutch runs 15–30 % longer: wrap, never shrink.
- D81 amendment (2026-12-02, `../v4/polish-b1.md` §1): sleep words name the sleep ("je laatste slaap"), the newest
  reading is "vandaag", counts are "dagen"; "nacht" only for clock time. The v2 rows above follow (S14, S24, S27, S28).
  Morning words ("de ochtend erna" on effects, "Jouw ochtend") are unchanged; only What works' recovery trio says
  "de dag erna" / "na 2 dagen" / "twee dagen later" (S23).

## 10. States

| State | Look | Copy |
|---|---|---|
| Loading | static `band` skeleton blocks in the final layout (no shimmer under Reduce Motion) | "Laden" (accessibility) |
| Warming up (ADR 0011) | marks without band, no band word; 28-step progress | "Nog ongeveer 6 dagen tot je normaal bekend is." "22 van 28 dagen" (D81 S14) |
| Not enough data (effects) | ProgressRow, never a guess | "3 van 5" |
| Empty | title + one explaining sentence, no illustration | "Nog geen trainingen" |
| Error | title, cause in plain words, ink "Probeer opnieuw" + ghost "Serveradres aanpassen" | "Kan je server niet bereiken" |
| Stale / offline | ink left-rule banner on top; inputs queue | "Gegevens van 07:12." |
| Pending (morning 2) | hollow dashed circle, "morgen" in table | "Ochtend 2 volgt morgen." |
| No route | one line in the stats panel | "Binnen gespeeld: geen route." |

## 11. Compose mapping (Compose Multiplatform, module `ui`)

- **Theme**: `GcTheme { colors, type, spacing, shapes, motion }` provided via own `CompositionLocal`s:
  `LocalGcColors` (`GcColors` data class with every token of §4, four instances: light, dark, lightIC, darkIC, chosen
  from `isSystemInDarkTheme()` + iOS `UIAccessibilityDarkerSystemColorsEnabled` via an `expect fun`),
  `LocalGcType` (§5 roles as `TextStyle`), `LocalGcSpacing` (4…32, gutter), `LocalGcShapes` (panel 14, control 10,
  inner 7, capsule), `LocalGcMotion` (durations; zero when Reduce Motion is on).
- `MaterialTheme` is wrapped only so stray Material widgets are not off-brand: `colorScheme.primary = ink`,
  `onPrimary = surface`, `background = bg`, `surface = surface`, `surfaceVariant = surface2`, `outline = hair`,
  `onSurface = ink`, `onSurfaceVariant = ink2`, `error = ink` (errors are words, not red). Do not use Material
  components for anything in §7: no `Card` elevation, no ripple colour from Material (use an ink 8 % indication).
- **Custom Canvas** (`DrawScope`): MetricMark, SeverityMark, mini band chart, BandStrip, SlotBar, BandLineChart,
  SmallMultiples, SlopePlot, EffectStrip, Gauge, StripPlot, HR chart, FrequencyStrip, TrendSquares, BodyMap.
  **Text in charts is a `Text` composable laid out over the canvas** (or `TextMeasurer` with scaled `sp`), never baked
  at a fixed size, so Dynamic Type works. The today pill is a `Box` with `ink` background.
- Plain composables: CallPanel (word scale = `Row` of 4 weighted `Text`s), ReadoutPanel (`LazyVerticalGrid` 2 → 1 col
  at AX1+), receipt rows, segmented controls (own, 10/7 radii), chips (`FlowRow`), toggles (own switch: ink track).
- Navigation: `NavigationSuiteScaffold`-like own scaffold: compact → bottom capsule; regular → sidebar 260; on Dagen and
  Trainingen → rail 76 + `ListDetailPaneScaffold`-style 320 pt list. Breakpoint 700 pt window width.
- **Accessibility**: every chart `Modifier.semantics { contentDescription = takeaway + band + today; }` plus custom
  accessibility actions per day (rotor); "Toon als tabel" as a real table of `Text`s. Mark decorative glyphs
  `invisibleToUser()`.
- **Font (must-fix 9)**: Compose on iOS (Skia) does not reliably apply variable-font axes. Ship **static instances**:
  `fonttools varLib.instancer Archivo[wdth,wght].ttf wdth=100 wght=400` (and 500, 600, 650→`wght=650`, 700, 750) for
  text, and `wdth=84` at 600/650/700 for numerals → e.g. `Archivo-Text-600.ttf`, `ArchivoNum-650.ttf`. Two
  `FontFamily`s: `GcText`, `GcNumerals`; numerals also set `fontFeatureSettings = "tnum, lnum"`. Never use
  `FontVariation.Settings` at runtime. Check licences (OFL) are bundled.
- Sizes: `sp` × iOS content-size multiplier from `UIFontMetrics` (spike before screen work, ADR 0012).

## 12. Accessibility

- VoiceOver labels: chart = takeaway + band + today ("HRV, 28 dagen. Jouw normaal 52 tot 71 milliseconden. Vandaag
  46, je laagste in 4 weken."; D81 S28); word scale = "Advies: Rustige dag, stap 2 van 4"; slot bar = the written sum; effect
  card = headline + valence + N + consistency; body part = "Rechterkuit, stijf, matig, sinds donderdag".
  No abbreviations in labels ("milliseconden", not "ms"; "8 van 9", not "8/9").
- Dynamic Type to AX5 (§5); nothing truncates; tables offered at AX sizes.
- Reduce Motion (§6), Reduce Transparency (opaque bars), Increase Contrast (§4 IC + solid edges).
- Colour-blind safe (§4): shape + word + position carry meaning; colour is the third signal.
- Targets ≥ 44 pt; check-in energy ≥ 56 pt; body map parts get 44 pt targets via zoom regions (ADR 0009) plus a
  searchable part list.

## 13. Research basis (summary; details in `research-*.md`)

Apple 2025–26 (HIG, Vitals typical range, Sleep Score contributors, 5-tab + sidebar), Garmin Connect (four morning
numbers, HRV status band, the 2025 redesign complaints about hidden data), Fitbit/Google Health (readiness
contributors; backlash against chat-first UI), WHOOP (Behavior Insights minimum N, "a link, not proof"), Oura
(contributor bands; complaint about reshuffling), Strava (compare with earlier efforts), Kim et al. CHI 2021
(takeaway sentence + emphasised feature). Taken: patterns. Refused: every brand's colours, rings, neon, gradients.

## 14. How this avoids the banned looks

| Banned | Here |
|---|---|
| Cream/beige paper + serif (Claude look, our Level 6 web) | cool grey `#ECEEF1` / near-black `#0B0D10`, Archivo only |
| Claude orange / terracotta | no accent hue; interaction = ink; yellow only = `load` |
| Purple-blue AI gradients | none anywhere |
| Rounded-card soup with emoji | grouped panels with hairlines, instrument-cluster quadrants, own line icons, no emoji |
| Default shadcn / Material | own slot bar, band strip, effect strip, word scale, slope plot; Material only as a fallback wrapper |
| Brand copying | no rings (Apple), no neon on black (WHOOP), no soft gradients (Oura), no Garmin gauges/colours; score labelled as ours |

## 15. Must-fix ledger (critique §4) and grafts (§3)

| # | Fix | Where |
|---|---|---|
| 1 | iPhone effect strip full width ≥ 28 pt, labels, value at the mean; gauge only on iPad ≥ 120 | §7 EffectStrip/Gauge; `whatworks` |
| 2 | Level meter → 4-step word scale | §7 CallPanel; `today` |
| 3 | Body uses severity marks / body glyph; mark before metric name; kind as a plain word | §7; `today`, `body`, `whatworks` |
| 4 | Consistent data (zondag 22 nov; za 21 nov workout; −12 ms; 66) | header; all mocks |
| 5 | Dagboek is tab 5 with Lichaam | §2 |
| 6 | Valence word, neutral; "nog geen duidelijk effect" for SMALL | §7 Valence |
| 7 | Slot points, Samen 66 van 100, written sum, 2 pt gaps + shape labels | §7 ReadinessReceipt; `day` |
| 8 | IC: solid 2 pt edges | §4 |
| 9 | Static Archivo instances | §11 |
| 10 | Deuteranopia check + shapes everywhere | §4; `shots/cvd/` |
| 11 | AX3 Today mock | §5; `today-ax3` |
| 12 | iPad readout minis fill quadrant, ≥ 40 pt | §7 ReadoutPanel; `today` 1180 |

Grafts: Clarity tabs, icon rail, points column + sum row, strip on the card, Zo lees je een kaart, Toon als tabel;
Vital axis words + valence, written sum, Wat zie je?, 56 pt energy, ink today pill. All in §2, §7, §8.

## 16. Open (architect)

Native SwiftUI glass shell vs Compose bar; a Dynamic Type / Reduce Motion / IC spike in Compose before screens; whether
the web adopts v2 (this would replace `../system.md` and change the web tab set to include Dagboek).
