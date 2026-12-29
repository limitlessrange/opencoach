# v4 proposal: data visualisation (charts, marks, colour as data)

- Author: data-viz designer, Level 12. Status: **proposal for the debate**, not binding. Builds on v2 §4/§8 and v3 §6–8.
- Mock: `mock-dataviz/index.html` (three answers + day rail, synthetic), shots `mock-dataviz/shots/answers-{393,1180}-
  {light,dark}.png`, no overflow (tool exit 0). Phone hides the rail by design (§3.5).
- Evidence: app shots `../v3/app-shots/` (today, heal, cijfers, presteren, slaap, verloop, evening), web shots
  `../v3/web-shots/`, the user's real iPad Today (structure only). Research: Tufte (sparklines, data-ink), Few (bullet
  graph, dashboards), [Datawrapper on text/labels](https://blog.datawrapper.de/text-in-data-visualizations), Apple
  Vitals' "typical range" + outlier model ([Apple](https://support.apple.com/120142)): a personal band, out-of-range
  named, no score.
- Constraint kept: **no new data**. Everything below uses fields already in `frontend/lib/api.ts` (ADR 0014):
  `performing.weeks` (9 rolling weeks), `normalWeek`, recovery `last7Days` + band, sleep `last7[].needMinutes`,
  `bodyBattery.today[]`, spot `days[]` + `usual`, Verloop `thenVsNow`.

## 1. What is wrong today (seen in the shots)

| # | Problem | Where | Why it matters (reference) |
|---|---|---|---|
| D1 | **Three minis, three visual weights.** Seven saturated blue slabs (Slaap) vs a 1.5 pt teal hairline (Herstel) vs brown blocks. On iPad the sleep chart is the loudest thing below the verdict, for the least alarming answer. Dark mode makes it worse (`#7AA2FF`, `#F2C84B` slabs glow). | Today, all widths | Ink should follow importance (Tufte, data-ink; Few, *Information Dashboard Design* ch. 6: "even visual weight unless something deserves attention"). |
| D2 | **The grey band has no name on Today.** Captions say the span ("6 weken", "7 nachten") or "- - nodig" in three different places; the reader has to know what the grey is. | Today minis | Direct labels beat keys ([Datawrapper](https://blog.datawrapper.de/text-in-data-visualizations); [EU DataViz guide](https://data.europa.eu/apps/data-visualisation-guide/direct-labelling)). |
| D3 | **Sleep need is drawn as one flat dashed line**, though `last7[].needMinutes` differs per night. And 6 u 21 vs 8 u 00 (79 %) looks "almost full": the shortfall, the actual message, has no mark. | Slaap mini + Slaap page | The chart must make the takeaway's feature prominent (v2 §8.1). |
| D4 | **Healing mini-strip shows one dashed circle + "ma"** floating under a NEW spot, indented, with no band (no `usual`). It says nothing and looks broken. v3 §7 already says "only with typicalDays": the build violates it, and a 1-cell strip is meaningless even with it. | Today Herstel column (user iPad, ipad-dark) | A chart of one point is not a chart. |
| D5 | **Hidden dual axis.** Cijfers/Presteren "LoadTwoLines": daily bars and the 7-day sum share one plot with different, unlabelled scales; the line peak has no relation to the bars. The normal week (340–633) is in a kv row but **not in the chart**, though the takeaway is "boven je normale week". | Cijfers, Presteren page | v2 §8.10 forbids dual axes; band behind data is v2 §8.2. |
| D6 | **Verloop slope rows lie.** Every row's connector has the same tiny slope; VO2 51 → 51 ("gelijk") is drawn rising, pain days 13 → 23 looks like RHR 54 → 52. No shared or per-metric scale. | Verloop | Slope must encode change honestly or not exist (Few, "Now you see it"). |
| D7 | **Evening Body Battery mini is nearly empty**: a short flat line, a grey stub, a ▲. No time axis, so "now" has no place in the day. | Today evening, Slaap | — |
| D8 | **VO2 trend floats**: a flat line in a tall empty box, no ticks (v3 asked 44/47/50), and nothing shows what "gelijk" means (±1 point). | Presteren page, Cijfers | Honest scale + visible threshold. |
| D9 | **Herstel today dot clips** at the plot edge when HRV is far under the band (iPhone shot): the y-domain is fit to the band, not to the data. | Herstel mini | Out-of-band must read as out, not as cut off. |
| D10 | Effect strip: "je normaal" text squeezed inside its own box, the "gem. +13,5" pill floats above unrelated dots, dots r 3 in lime on near-black. | Bij jou gezien | Label collisions; small marks fail at a glance. |
| D11 | Wide columns **stretch** the same 6–7 marks to 420 pt: bars become 40 pt slabs. Space is spent on width, not information. | iPad, web ≥ 900 | Data density: more history, not fatter bars (Tufte, sparklines). |

What already works and stays: zero-based bars, solid marks only, metric shapes on every series, ink = today/now,
no ratio, no rings, the threshold strip in the readiness receipt, BandRow in Cijfers, the healing curve on the spot page.

## 2. Chart grammar v4 (delta on v2 §8 / v3 §8; 12 rules)

1. **One frame for all minis.** Same height, same baseline, same caption row, same today rule. Phone: 112 × 44 pt plot
   + 14 pt caption. Wide (≥ 900): full column × 72 pt plot + caption. The plot never exceeds 360 pt; extra width goes
   to whitespace on the right, never to fatter marks.
2. **Ink budget.** Bars ≤ 8 pt wide on phone, ≤ 14 pt on wide, gap ≥ bar width. Lines 2 pt. A mini's coloured area
   ≤ 30 % of its plot. (Fixes D1; sleep and load stop shouting.)
3. **Wide shows more, not bigger** (D11): Presteren 9 weeks (all of `weeks`), Herstel and Slaap 7 nights with
   weekday letters under each mark. Phone keeps 6 weeks / 7 nights, no letters.
4. **Reference is named in the plot or in the caption, always the same way.** Caption row = span left
   ("6 weken", "7 nachten", "vandaag") + reference key right, drawn with its real mark: `▭ je normaal` (band swatch
   with dashed edge) or `╌ nodig` (short ink tick). On wide the band label sits inside the plot at the band's right
   end ("je normaal"), and the caption drops it.
5. **Band = `band` fill + 1 pt dashed `edge`** (IC: solid 2 pt), unchanged. The y-domain is
   `union(band, data) ± 12 %`, so the band sits in the middle half and an outlier sits clearly outside (D9).
6. **Now = ink, one way per mark type**: bar → 2.5 pt ink cap; line → metric shape r 5 with 2 pt `surface` ring and
   1.5 pt ink outline; pending → dashed hollow ink outline at the expected x, **on the baseline**, never at a guessed y.
7. **Compare to a per-item target by its difference** (new). Where the question is "enough?" (sleep vs that night's
   need), the mini draws **bars diverging from a 1.5 pt ink "nodig" rule** (zero = need; down = short, up = extra, in
   minutes). Tried and rejected in the mock: zero-based duration bars with gap boxes: at 44–72 pt a 99-minute
   shortfall is a 13 px sliver; the message disappears. Detail pages keep absolute zero-based bars + gap box (§3.3).
8. **Colour = identity, never verdict.** The domain's metric hue on its own data only; band, edges, ticks, labels
   neutral; "now" ink. Nothing turns red/green by state. Shape still on every series (CVD rule v2 §4).
9. **Minis carry no numbers** (v3 §8b holds); detail charts label **ends**, not axes: the last value at the line end,
   in the series colour for text ≥ 4.5:1 (all metric hues pass on `surface`).
10. **≤ 3 y-ticks, only meaningful ones** (band edges, thresholds, 0). No gridlines except the baseline.
11. **No chart below 3 points.** Fewer → text only ("De 1e keer dat we dit volgen."). Learning → marks without band,
    caption "nog geen normaal (5 van 14)".
12. **Motion**: on first paint, bars grow / line draws 250 ms ease-out, once per session; `prefers-reduced-motion`
    → none. Never animate on refresh (it reads as change).

## 3. Per chart

**3.1 Presteren mini (WeekBars).** 6 (phone) / 9 (wide) rolling weekly load bars, `load`, zero-based, band = normal
week (low–high). This week: ink cap + bar in `load`. Above `high`: no colour change (rule 8); the word does it. Caption
"6 weken · ▭ je normaal". Wide: band label in plot, week labels "okt · nov · deze week" under first-of-month + last bar.
Empty (no workouts 28 d): baseline + band absent + caption "nog geen trainingen". Learning: bars, no band.

**3.2 Herstel mini (BandLine).** 7 nights HRV, 2 pt `hrv` line, **no per-night dots** (they were noise at 96 pt), only
today's ● (rule 6). Band = 28-day HRV normal. Domain per rule 5. Pending night: line ends at last night, dashed hollow
ring on the baseline at tonight's x, caption "vannacht komt nog". Wide: weekday letters; "je normaal" in-plot.
Open question for the debate: Herstel is three metrics but the mini shows one. I keep HRV (the leading mover most
days) and **do not** add RHR/BB lines: three lines at 44 pt is a hairball. The line under the word names all three.

**3.3 Slaap mini (ShortBars).** 7 nights, `sleep` bars **diverging from each night's need** (`last7[].needMinutes`):
ink rule = nodig, bar down = minutes short, up = extra; y-span ≥ 120 min down / 30 min up so an ordinary 20-minute
miss looks small and a 99-minute miss looks big. Last night: ink cap at the bar's end. Caption "7 nachten" +
"— nodig" (wide adds "↓ korter"). Night without need: hollow 1 pt `edge` tick on the rule. Good week = a quiet row of
stubs (fixes D1 for sleep by construction). **Slaap page** (160 pt): absolute zero-based bars, a per-night need tick
(ink, 1.5 pt) and a **gap box** (`band` fill + dashed `edge`) from bar top to the tick; end label "6 u 21 van 8 u 00".

**3.4 Evening Slaap mini (BbDay).** Fixed x = 06:00–24:00, fixed y = 0–100 (no zoom: "29" must look low). `bb` 2 pt
line from wake to now, ▲ now (ink-outlined), workout blocks as `band` columns, the rest of the day empty but the axis
continues to 24:00 so "now" sits at its time. Ticks "6 · 12 · 18" in caption. < 3 samples → no chart, only the line.

**3.5 HealingLine + HealMini (D4).** Shown **only if** `usual != null` **and** `days.length ≥ 2`; otherwise nothing,
the spot's sentence carries it. Placement: **right of the spot text on the same row** (wide), never on its own
indented line. Form: a **day rail**, one 14 pt cell per day 1…max(day, usual.high + 1): answered days = SeverityMark
(ink), today = dashed hollow ink ring (or its mark when answered), future days = empty, `usual.low…usual.high` = `band`
with dashed `edge` start and the label "meestal weg" above it. No weekday letters (they made "ma" look like data);
the day number under today only ("dag 4"). Phone: never (≤ 2 spots stay one text line, v3 fold rule).

**3.6 Stair glyph.** Keep shape and rule (word always beside). Refine: 36 × 18, four steps at 25/50/75/100 %, filled
`ink` to the level, the rest `band` fill + `edge` 1 pt; drop the baseline overhang (it read as an underline). Level 0
"Advies volgt" = all outline. It is a glyph, not a chart: no colour.

**3.7 Effect strip (Bij jou gezien).** Dots = metric shape r 4 (▲ for Body Battery), "other days" as `ink3` r 3 hollow.
"geen duidelijk verschil" band labelled **above** the plot, left-aligned to the band; mean = 2 pt ink rule with its
value label at the rule's top ("gem. +13,5") on the same baseline as the band label (no floating pill). Axis words
"← lager · hoger →" stay.

**3.8 LoadTwoLines → two small multiples (D5).** Top (120 pt): rolling 7-day sum, 2.25 pt ink, on the **normal-week
band** (340–633, labelled "je normale week" in plot), 4-week average week as 1.5 pt `ink2` dashed; end labels
"7 dagen 748" / "gem. week 809" at the line ends. Bottom (40 pt, shared x): daily load bars `load`, own zero-based
scale, caption "per dag". One unit per plot, no dual axis. The kv rows stay.

**3.9 VO2Trend (D8).** 12 weekly points, ink line, today's point big. y-ticks only at first value ± 1 and the current
value; a `band` strip **first value ± 1** labelled "gelijk" makes the takeaway literal: inside = gelijk. Plot 96 pt
high, not 160 (it was mostly air). Fitness age stays a kv row.

**3.10 Verloop "jij nu vs 4 weken" (D6).** Replace the free-floating connector with a **per-row band track** (the
BandRow track from Cijfers, 160 pt): `band` = that metric's normal, hollow ○ = then, metric shape = now, 1.5 pt ink
arrow between them; equal values → one mark, no arrow. Values left/right, direction word stays. Pain days has no band:
track 0…max(then, now, 28) per 4 weeks. Now the arrow length means something per metric and "gelijk" looks gelijk.

**3.11 Sleep / readiness / BandRow on Cijfers.** BandRow and receipt keep v3. Slot bar: add 2 pt `surface` gaps
(already rule) and shape labels; no change.

## 4. Colour roles for data (for the debate with visual design)

| Role | Token | Never |
|---|---|---|
| Metric identity (data of that metric, its mark in labels) | `sleep` `hrv` `rhr` `bb` `load` | backgrounds, buttons, state, decoration, tints |
| Now / today / selection in a chart | `ink` | a sixth hue, red, accent colour |
| Your normal | `band` + `edge` | coloured bands |
| Reference that is not your normal (need, target, avg week) | `ink2` tick or dashed line | metric colour |
| Body (pain/stiffness) | `ink` SeverityMarks | any hue |
| Axes, captions, past-but-not-data | `ink3` | opacity |

If visual design introduces a brand accent, it must not appear inside a plot: an accent in a chart reads as data.

## 5. Accessibility and checks

- Every mini keeps its spoken sentence (v3 §11) and gets a chart summary: "Slaap, 7 nachten: 5 van 7 korter dan
  nodig, vannacht 6 u 21 van 8 u 00."
- Grayscale test per mini (to add to the final mock): word + caption + shape + ink-now must still read.
- Contrast: gap-box/band edge `edge` on `surface` 3.80 / 4.83; "nodig" rule and caps `ink` ≥ 15:1; `sleep` bar vs
  `surface` 5.93 / 7.08. All graphical ≥ 3:1 (WCAG 2.2 SC 1.4.11). Band fill alone carries nothing (v2 rule).
- IC: edges solid 2 pt, gap box solid. Dynamic Type AX1+: mini moves under the line (v3) at the wide size.

## 6. Debate positions (opinionated)

1. **Sleep is the loudest chart on Today and it should be the quietest when the night was fine.** Ink budget (rule 2)
   is non-negotiable for me.
2. The healing strip as built must go; as a day rail it earns its place only on wide with a known usual.
3. No dual axis anywhere, including "just for the load chart".
4. Wide = more history, not bigger marks.
5. Any brand/accent colour stays out of plots.
