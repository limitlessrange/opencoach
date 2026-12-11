# Concept "Instrument": GarminCoach v2 (iPhone, iPad, later web)

- Status: **concept proposal** from the v2 design team (2026-11-22), one of several concepts. Not binding until the
  lead picks a direction. It covers the native client (ADR 0012 §6) and can also serve the web later.
- Inputs: `research-apple.md`, `research-garmin-fitbit.md`, `research-whoop-oura-charts.md`, `../system.md` (the Level 6
  web look that v2 moves away from), ADRs 0004, 0007-0011 (what data each screen has).
- Mockups: `mock-instrument/{today,day,workout,whatworks}.html` (static HTML/CSS, made with invented data, NL);
  screenshots in `mock-instrument/shots/<page>-{393,1180}-{light,dark}.png`.

## 1. The idea in one paragraph

GarminCoach reads like a **precision instrument**: a calm, neutral panel (true near-black or cool grey, never cream),
big tabular numerals, and **one recurring visual: your own normal band**. Every number is shown against that band,
every chart has it behind the line, and every chart opens with one sentence that says what to see. Colour belongs to the
**metric** (sleep is always blue with a square, HRV always teal with a circle), never to good or bad. Words and position
tell the direction. The layout is dense but calm on the iPad (sidebar + two columns) and one column on the iPhone, with the
call first. Light mode is a full equal of dark, not an inverted afterthought.

## 2. Principles

1. **Sentence first, then the chart, then detail.** Each chart gets a one-sentence takeaway above it. The chart must make
   the thing the sentence names stand out (Kim et al., CHI 2021, see the WHOOP/Oura research). Nothing important needs a tap.
2. **Against your normal, always.** The 28-day band (ADR 0011 `range`) is the reference for every value and chart. We use
   neutral words ("onder je normaal", "binnen je normaal", "iets boven je normaal"), never grades. No "Excellent" or "Poor".
3. **Explain the score.** Readiness is shown as five slots that add up to the score (ADR 0004 R2). No score appears
   without its contributors.
4. **Colour is identity, not verdict.** One colour plus one shape per metric everywhere. Direction is carried by a word and
   an arrow glyph. Red and green are never the signal (Apple HIG Color; colour-blind guidance).
5. **Quiet by default.** Values inside the band stay neutral and small. Only values outside the band get the large marker
   and a mention in the call (the Vitals / Samsung "alert by exception" pattern).
6. **Numbers stay numbers.** Words go next to a number, never instead of it (DC Rainmaker's complaint about Garmin).
7. **Fixed order.** The Today order never reshuffles itself (Oura complaint). Users may hide or reorder the readout tiles
   in Settings (Garmin and Google complaints), but the call always stays first.
8. **Honest effects.** Effect cards show N, consistency ("8 van 9"), a size word, and "samenhang, geen bewijs".
   Below the minimum of 5 (ADR 0008) a card is a progress line, never a guess.
9. **Dense but calm.** Group rows into one panel with hairlines between them instead of many floating cards. Show at most
   two levels of emphasis per panel (one bold sentence, one big number).

## 3. Navigation

### iPhone (compact width)
- **Five tabs**, one word each, always visible, never disabled: **Vandaag · Dagen · Trainingen · Wat werkt · Lichaam**
  (EN: Today · Days · Workouts · What works · Body). Settings is a 44 pt button at the top trailing corner of Vandaag and
  Wat werkt (Apple: actions and settings are not tabs). **Dagboek** (Journal) opens from Vandaag (the journal panel's
  "Dagboek ›") and from Wat werkt; it is a pushed screen, not a tab.
- Tab bar: floating capsule at the bottom, 64 pt tall including labels, labels 11 pt semibold. Selected = ink colour on a
  `surface2` pill; unselected = `ink2`. **Opaque** in the mock. If the architect chooses the native SwiftUI shell
  (research-apple §5), it becomes the system Liquid Glass bar. The opaque version is still needed under Reduce
  Transparency, so both must work.
- Large title per screen (32 pt bold, left aligned) with a one-line subtitle (date or purpose). Sub-pages show
  "‹ <parent>" (≥ 44 pt) above the title. The back swipe works.

### iPad (regular width, landscape 1180 × 820 and resizable windows)
- **Sidebar** of 260 pt with the same five items in the same order, then a divider, Dagboek, and at the bottom
  Instellingen and "Gesynchroniseerd om 07:12". The sidebar is the iPadOS 26 adaptable tab bar in sidebar form. When the
  window gets narrower than ~700 pt it collapses to the top tab bar, then to the compact layout. Changes on resize are
  non-destructive: the scroll position and the open item are kept.
- Content: **two columns** (1fr / 1fr, or 1.15 / 1 on Today, 1 / 1.2 on Dagen). The left column holds the "answer"
  (call, readiness, effect list); the right column holds the evidence (readouts, charts, the selected effect's detail).
  On Wat werkt and Trainingen the right column is a **split-view detail**: tapping a row on the left fills the right
  column; on iPhone the same tap pushes a screen.
- No settings button in the content on iPad (it is in the sidebar).

## 4. Colour tokens

Neutral, cool, and non-branded. **No cream or beige, no serif, no terracotta or orange accent, no purple-blue gradient, no
glass in content.** The interactive accent is **ink itself** (primary button = ink fill, selection = ink), so no hue has
two meanings. The five metric hues are the only saturated colours.

| Token | Light | Dark | Light, Increase Contrast | Dark, Increase Contrast | Use |
|---|---|---|---|---|---|
| `bg` | `#ECEEF1` | `#0B0D10` | `#E6E9ED` | `#000000` | canvas (grouped background) |
| `surface` | `#FFFFFF` | `#16191E` | `#FFFFFF` | `#121418` | panels, tab bar, sidebar |
| `surface2` | `#F3F4F6` | `#1E2228` | `#F3F4F6` | `#1A1E24` | selected pill, open row, segmented track |
| `hair` | `#D5DAE0` | `#2B3139` | `#8D96A1` | `#5A626D` | hairlines between rows (decorative in default, 3:1 in IC) |
| `band` | `#E3E7EC` | `#262C34` | `#DCE1E7` | `#2A313A` | "your normal" fill (deliberately quiet) |
| `edge` | `#7A8490` | `#7D8793` | `#3E4651` | `#B4BCC7` | band edges (dashed), what must be seen of the band |
| `ink` | `#0E1116` | `#F2F4F7` | `#000000` | `#FFFFFF` | text, primary button, selection, today marker |
| `ink2` | `#454D59` | `#AEB6C1` | `#2A313B` | `#D3D9E1` | secondary text |
| `ink3` | `#5B6470` | `#8C96A3` | `#3A424D` | `#B9C1CC` | axis labels, tertiary |
| `sleep` (■ square) | `#2D5BD2` | `#7AA2FF` | `#1E46B0` | `#A3BFFF` | sleep score, duration |
| `hrv` (● circle) | `#08776C` | `#3FD0C0` | `#005F56` | `#6FE3D6` | HRV |
| `rhr` (◆ diamond) | `#BF2F3A` | `#FF8080` | `#9E1A26` | `#FFA3A3` | resting HR, workout HR, zone 4-5 |
| `bb` (▲ triangle) | `#4A7311` | `#B6DF5A` | `#365A06` | `#CBEE7E` | Body Battery |
| `load` (▮ bar) | `#875F00` | `#F2C84B` | `#664700` | `#FFD970` | training load, workouts |

`rhr` is a heart-rate hue, not "bad": the word next to it carries the direction. Shapes are the second signal in
charts, legends and list markers, so the metrics stay distinct in greyscale and for colour-blind users.

### Computed contrast (WCAG 2.x relative luminance, script run 2026-11-22)

Rules: text ≥ 4.5:1, graphics (lines, markers, edges, icons) ≥ 3:1. All metric colours also pass 4.5:1 as text on
`surface`, so a metric label may use its colour.

| Pair | Light | Dark | Light IC | Dark IC | Rule |
|---|---|---|---|---|---|
| `ink` on `bg` / `surface` | 16.27 / 18.91 | 17.66 / 15.99 | 17.24 / 21.00 | 21.00 / 18.44 | text ✓ |
| `ink` on `band` (today dot, labels in band) | 15.23 | 12.77 | 15.97 | 13.13 | ✓ |
| `ink2` on `bg` / `surface` / `surface2` | 7.35 / 8.54 / 7.76 | 9.51 / 8.61 / 7.81 | 10.77 / 13.12 / 11.92 | 14.78 / 12.98 / 11.78 | text ✓ |
| `ink3` on `bg` / `surface` / `band` | 5.16 / 6.00 / 4.83 | 6.49 / 5.88 / 4.70 | 8.34 / 10.16 / 7.73 | 11.56 / 10.15 / 7.23 | text ✓ |
| `sleep` on `surface` / `band` | 5.93 / 4.78 | 7.08 / 5.66 | 8.21 / 6.24 | 10.06 / 7.16 | text ✓ / graphic ✓ |
| `hrv` on `surface` / `band` | 5.43 / 4.37 | 9.22 / 7.37 | 7.58 / 5.76 | 11.97 / 8.53 | text ✓ / graphic ✓ |
| `rhr` on `surface` / `band` | 5.70 / 4.59 | 7.26 / 5.80 | 7.99 / 6.07 | 9.68 / 6.89 | text ✓ / graphic ✓ |
| `bb` on `surface` / `band` | 5.60 / 4.51 | 11.49 / 9.18 | 8.01 / 6.09 | 14.11 / 10.05 | text ✓ / graphic ✓ |
| `load` on `surface` / `band` | 5.73 / 4.61 | 11.02 / 8.80 | 8.51 / 6.47 | 13.53 / 9.64 | text ✓ / graphic ✓ |
| `edge` on `surface` / `band` | 3.80 / 3.06 | 4.83 / 3.86 | 9.55 / 7.26 | 9.62 / 6.85 | graphic ✓ |
| button text (`surface` on `ink`) | 18.91 | 15.99 | 21.00 | 18.44 | text ✓ |
| `band` vs `surface` (fill only) | 1.24 | 1.25 | 1.32 | 1.40 | decorative: the edges carry it |
| `hair` vs `surface` | 1.41 | 1.34 | 3.00 | 2.99 | decorative separator; IC ≈ 3:1 |

`hrv` on `band` in light (4.37) is used only as a graphic. HRV text is set on `surface` (5.43).

## 5. Type

- Face: **Archivo** (SIL OFL, Google Fonts, variable width 62-125 and weight 100-900). Ships in the app, so it does not
  depend on the unclear SF licence for a Compose renderer (research-apple §5). Text uses width 100. **Numerals use width
  84 with tabular lining figures**: narrow, upright, instrument-like, and they line up in columns. No serif anywhere, no
  light weights (≤ 400 is the minimum), and no all-caps labels (Dutch runs 15-30 % longer; sentence case reads better).
- Scale at the iOS default size ("Large"), with each step's Dynamic Type role. Compose: `sp` × the iOS content-size
  multiplier (spike needed, research-apple §5):

| Role | Size / line | Weight | iOS text style it follows | Where |
|---|---|---|---|---|
| Score numeral | 64 / 58 | 700, w84 | largeTitle × 1.9 (capped at 96) | readiness score |
| Large title | 32 / 35 | 750 | largeTitle | screen title |
| Call | 28 / 32 (iPad 30) | 750 | title1 | Today's headline |
| Readout numeral | 34 / 36 | 650, w84 | title1 | 2 × 2 readouts |
| Stat numeral | 26 / 29 | 650, w84 | title2 | workout stats |
| Title 3 / value | 22 / 26 | 700 | title2 | band word ("Matig") |
| Takeaway | 17 / 22 | 600 | headline | sentence above each chart |
| Body | 17 / 24 | 400 | body | sentences, rows |
| Subhead | 15 / 20 | 600 / 400 | subheadline | row labels, reasons, section labels |
| Footnote | 13 / 18 | 400-600 | footnote | meta, explanations, chart key |
| Caption | 11-12 / 14-16 | 600 | caption2 / caption1 | axis labels, tab labels (11 pt minimum) |

- **At accessibility sizes (AX1-AX5):** the 2 × 2 readouts become one column, band rows stack the scale under the label,
  stats become 2 × 2 and then 1 column, chart axis labels are capped at 17 pt (the chart height grows instead), the tab
  bar labels stop growing (Apple), and nothing is truncated: lines wrap.
- Units: 0.52 em, weight 500, `ink2`, glued to the number with a no-break space ("46 ms").

## 6. Space, shape, elevation

- **4-point grid**: 4, 8, 12, 16, 20, 24, 32. Screen gutter 16 pt (iPhone), 28 pt (iPad). Gap between sections 20 pt.
  Panel padding 16 pt. Row minimum 48 pt, every touch target ≥ 44 × 44 pt.
- **Radii (concentric):** panel 14, control 10 (inner segment 7 = 10 − 3 padding), chip and tab bar a capsule, metric
  markers 2. Charts and bands use 2-3.
- **Grouping instead of card soup:** one panel holds a group, and its rows are separated by 1 pt hairlines. The four
  readouts are one panel split into quadrants (an instrument cluster), not four cards. A section label sits outside the panel (15 pt `ink2`).
- **Elevation:** none in content. Only the floating tab bar has a soft shadow (`0 6 24 / 10 %`). No glass, no blur, no
  gradients in content.

## 7. Motion

- State changes 150-200 ms ease-out; a chart draws in once (≤ 300 ms, left to right) on first appearance, never on scroll
  or refresh; scrubbing gives light haptics per day.
- The marker of a changed value moves to its new place (≤ 200 ms) so the eye sees what changed.
- **Reduce Motion:** no draw-in, crossfade only. **Reduce Transparency:** already opaque. **Increase Contrast:** the IC
  token columns above. No looping motion, no confetti, no streak animations.

## 8. Chart grammar ("explainable graphs")

Every chart follows these rules, small or large (Apple: the small and expanded versions look the same):

1. **Takeaway sentence** above the chart, 17 pt semibold, written from the data with templates (no LLM), e.g.
   "HRV ligt 3 nachten op rij onder je normaal. Vannacht 46 ms, je laagste in 4 weken." The sentence names a feature
   the chart makes prominent.
2. **Your-normal band** behind the data: `band` fill with dashed `edge` lines and labelled once in the plot ("jouw normaal
   52-71"). The band is the 28-day range from ADR 0011 (Garmin's balanced band for HRV when valid). The safe range for
   load is 0.8-1.3. While a band is still warming up (WARMING_UP), the chart shows "Nog ongeveer 6 nachten tot je
   normaal bekend is" and no band.
3. **Labelled today marker:** today is the only large, full-colour marker, with a ring in `surface` and a leader line to
   a direct label ("vannacht 46 ms"). Earlier days are 50 % dots. Values outside the band get a larger marker.
4. **No legend hunting:** series are labelled in place. The only key is a one-line explanation under the chart, using the
   real marks ("— 7-daggemiddelde · per nacht").
5. **Lines and averages:** the nightly value is shown as dots and the 7-day average as a bold line (the Garmin HRV-status
   pattern). Bars start at zero. Heart rate never starts at zero: 90-195 bpm with zone bands. The Y axis is on the
   trailing side with three ticks at most, put at the band edges when that is meaningful (40 / 52 / 71).
6. **Small multiples instead of a second Y axis:** metrics that belong together are stacked with a shared X axis
   (sleep / resting HR / Body Battery, 14 nights). Each row has its own band and today's value on the right.
7. **Fixed ranges:** a 7 d / 4 w / 3 m / 1 j segmented control. No chart builder.
8. **Scrub:** the whole plot is the touch target. Scrubbing shows a vertical rule plus that day's value and word. The
   takeaway does not change while scrubbing.
9. **Accessibility:** each chart has an accessibility label that holds the takeaway plus the band and today's value
   ("HRV, 28 nachten. Jouw normaal 52 tot 71 milliseconden. Vannacht 46."). Adjustable rotor = per-day values. A data
   table can be reached with "Toon als tabel".
10. **Chart types we use:** band line (trends), band strip (one value against its band, as in BandRow), 3-point "mornings
    after" (before / morning 1 / morning 2), slot bar (readiness contributions), lollipop effect gauge (effect in SD units,
    centred on "your normal"), strip plot (with vs without), and zero-based horizontal bars (time in zones). **Not used:**
    rings, gauges, donuts, area stacks, dual axes, radar.

## 9. Screens

All copy is NL by default, with EN from `frontend/lib/i18n` and the glossary. Data is from the existing REST contracts,
unchanged.

### Vandaag (Today), `mock-instrument/today.html`
First read: **the call**. iPhone order: call → readouts → check-in → last workout → body → journal moment.
iPad: left = call, check-in, journal; right = readouts, last workout, body.
1. **Call panel:** a 4-step level meter (Rustdag, Rustige dag, Gewone dag, Goed om te gaan; filled bars + the word, no
   colour), the headline (ADR 0009 `call`), up to 3 reasons, each with its metric marker and bold value, and one row
   link "Waarom: gereedheid 66 en afgelopen nacht ›" to Dagen.
2. **Readouts:** one panel with 2 × 2 quadrants for sleep, HRV, resting HR and Body Battery. Each has its marker, a big
   number and unit, an arrow and word against the band, and a 7-night mini band chart with today's dot. There is one key
   line under the panel. Tapping a quadrant opens Dagen at that metric. The user can hide or reorder quadrants
   (Settings), but the call stays first.
3. **Jouw ochtend (check-in):** energy as a 5-step segmented control (Leeg/Moe/Oké/Fris/Top), one row per marked spot
   (Beter/Hetzelfde/Slechter/Weg), and ONE ink button whose label counts the answers. "Alles tonen" opens the full
   check-in.
4. **Last workout:** name, date, time, duration, average HR, an HR mini chart with zone 4-5 shaded, and one line about
   the morning after (or "Ochtend 2 volgt morgen").
5. **Body:** a small figure with the marked spots (ink ring = improving, filled = current worst), the count, and the worst
   spot in words. It opens Lichaam.
6. **Journal moment:** the one open moment ("Na basketbal: deed je nog iets voor je herstel?") with toggle chips that
   save on tap, and "Dagboek ›".

### Dagen (Day details), `mock-instrument/day.html`
First read: **the readiness score and why**. A date stepper (‹ ›) in the nav bar; swiping between days is optional.
1. **Readiness panel:** takeaway ("66 van 100: matig. Slaap en HRV kosten de meeste punten…"), the score numeral, the
   band word and its range, and a threshold scale (Rustig aan < 50 · Matig 50-74 · Gereed ≥ 75) with the score marker.
   **Slot bar:** five slots sized by weight (30/25/20/15/10). Each is filled to its contribution in the metric colour, so the
   missing points are visible as gaps. Under it: "19,2/30 …". Then **five band rows**: label, value, points, a band strip
   (the shared ±2.5 SD scale of system.md §4.10) and the word. Tapping a row shows the arithmetic (ADR 0004 sub-score).
   Header note: "onze score, niet die van Garmin".
2. **The explained chart:** HRV for 28 nights, following §8 (takeaway, band, 7-day average, labelled today, range control,
   a "Waarom telt dit?" line in plain words).
3. **Small multiples:** sleep / resting HR / Body Battery at wake, 14 nights, shared X axis, with one combined takeaway.
4. Below (not in the mock, same grammar): Vandaag tot nu toe (steps, stress, Body Battery during the day as a band line),
   Jouw ochtend (check-in next to the sensor's verdict, the USP "gap" in one sentence), trends in words (ADR 0011).
iPad: readiness on the left, charts on the right. A selected band row highlights its chart on the right.

### Training (Workout detail), `mock-instrument/workout.html`
First read: **what it was and how it landed**.
1. **Recap sentence** (template): "Je zwaarste basketbal van de laatste 5: 38 min in zone 4-5, normaal is dat 28. Twee
   ochtenden later was je hersteld."
2. **Stats panel:** duration, average HR, max HR, training effect (4 columns on iPad, 2 × 2 on iPhone). Route map when
   present (ADR 0007): a monochrome base with the route in `load`.
3. **Heart rate:** takeaway, HR line 90-195 bpm with zones 4-5 shaded and labelled Z1-Z5 on the trailing edge, the
   annotated max and the break ("rust"), then **time per zone** as zero-based bars (zones 4-5 in `rhr`, 1-3 in `ink3`)
   with minutes.
4. **De ochtenden erna:** a 3-point plot per metric (HRV, resting HR, sleep, Body Battery): before / morning 1 /
   morning 2 on each metric's own band. Values are labelled at the points, and a large marker means outside the band.
   Takeaway: "Ochtend 1 lagen alle vier buiten je normaal. Ochtend 2 was alles terug binnen je normaal."
5. **Compared with earlier sessions of this type** (ADR 0007): one takeaway and a table (session, duration, average HR,
   Z4-5 minutes, HRV the morning after) with this session highlighted, plus "Alle 18".
iPad: recap and stats across the top; HR + zones on the left; mornings after + comparison on the right.

### Wat werkt (What works), `mock-instrument/whatworks.html`
First read: **the findings that have data**.
1. Filter chips: Alles · Trainingen · Dagboek (plus "Tijdstip" and "Achter elkaar" in the Trainingen kind, ADR 0008).
2. **Effect list** in one panel. Each row: the sentence ("Na alcohol: HRV 7,4 ms lager"), a **lollipop gauge** (centre =
   your normal; the quiet band = "klein", under 0.5 SD; the dot = effect in SD units in the metric's colour), and a meta line:
   kind with marker, size word (duidelijk/klein), valence word (goed teken / teken van belasting / nog geen duidelijk
   effect), N and consistency ("8 van 9 lager"). The ranking follows ADR 0008. Then ONE progress line for items still
   below the minimum.
3. **Detail ("het bewijs")**: takeaway; a **strip plot** of the mornings after the item vs the mornings without, each dot
   one morning (the difference from the 7-day average), your normal variation as a band around 0, and both means marked.
   It also shows a plain explanation of why it counts as "duidelijk" and the line "Samenhang, geen bewijs. Andere dingen
   kunnen meespelen…".
iPad: list on the left and detail on the right (split view). iPhone: tapping a row pushes the detail.

### Dagboek (Journal), no mock
- Pushed from Vandaag or Wat werkt. Segmented control **Vandaag / Gisteren** at the top. The 13 items (ADR 0010) are
  grouped in three panels (Herstelzorg, Leefstijl, Stress en stemming) as toggle rows, each 48 pt. Each saves on tap,
  with a short "Bewaard" note under the row. Items with body parts open a sheet with the body figure to pick parts, and
  the chosen parts are shown in the row ("Massage · kuiten").
- A **calendar strip** of the last 5 weeks per item (filled square = logged) answers "how often do I do this?". It is the
  pattern from the WHOOP Behavior Trends research and leads to the item's effect card in Wat werkt, or to "nog 3 keer
  nodig".

### Lichaam (Body), no mock
- First read: **the figure**. Front/back segmented control, the 70-part map (ADR 0009) drawn in `band` with `edge`
  outlines. Marked parts are ink, and severity is shown by fill: Licht = ring, Matig = half fill, Ernstig = full fill.
  This is shape, not a red ramp, so it works in greyscale. Tapping a part opens a sheet (severity, kind: pijn/spierpijn/
  stijf, Opslaan).
- Under the figure: **Gemarkeerd** list (part, kind, since, last check-in answer, trend as a 7-day mini strip of
  Beter/Hetzelfde/Slechter squares), then follow-ups. iPad: figure on the left, list and part detail on the right.
- A one-time explainer on first open (three short sentences, "Begrepen"), as for effect cards (research-apple §6.10).

### Instellingen (Settings), no mock
- Language (Nederlands / English), server address, connection state, "Nu synchroniseren", hide or reorder the Today
  readouts. The Garmin key is NOT entered in the app: a row "Garmin-sleutel beheren in de webapp ›" (ADR 0012 §3).

## 10. How this avoids the banned looks (user's hard rule)

| Banned | Here instead |
|---|---|
| Warm cream/beige paper + serif headings (Claude look, and our Level 6 web) | Cool neutral grey `#ECEEF1` or near-black `#0B0D10`; Archivo sans only |
| Claude orange/terracotta accent | No accent hue at all: interactive = ink. Yellow is only the `load` metric. |
| Purple-blue AI gradients | No gradients anywhere; flat panels |
| Generic rounded-card soup with emoji | Grouped panels with hairline rows; an instrument-cluster quadrant; custom line icons; no emoji |
| Default shadcn look | Own components: slot bar, band strip, lollipop gauge, level meter, 3-point mornings plot |
| Copying a brand | No rings (Apple), no neon on black or one verdict colour (WHOOP), no soft gradients (Oura), no Garmin gauges or status colours, no Material 3 Expressive shapes; our score is labelled as ours |

## 11. Open questions for the lead / architect

1. **Native tab shell or not** (research-apple §5): Liquid Glass needs a SwiftUI `TabView` shell around the Compose
   screens, which goes against ADR 0012's "thin shell". This concept works either way; the opaque bar is the fallback.
2. **Dynamic Type in Compose** needs a spike at AX5 before we commit to the stacking rules in §5.
3. **Archivo vs the system font:** Archivo is safe to bundle. If the SF licence is confirmed for this use, keep Archivo
   anyway for one look across iOS and web.
4. The **web** could adopt these tokens later (`system.md` would be superseded). That is a separate decision. The
   web's `--c-band-usual` maps to `band` here.
5. **User-reorderable readouts** need a small preferences store on the device (no server change).
