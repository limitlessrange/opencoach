# ADR 0038: Composition charts that explain themselves

Status: Accepted, built 2026-12-08 (web bd2cfa39..7212c171, app f342cb11, cc0c516e). Amends ADR 0037 §4 (C8, C9, C12, C14) and §7. The owner approved the direction
from a mock-up (2026-12-08: "Waay better, nice!"). Fixtures: `docs/adr/0037-fixtures/` (unchanged, no REST change).

## Context
- The owner, looking at Gewicht on his phone (2026-12-08): "Why no line?" and "The bolletjes make it a little bit
  unclear for me. What can we do to make the graphs more self explainable or visually better?"
- Today each chart is hollow ink3 dots, a 28-day line only when the verdict has grip (ADR 0037 C8), and a range caption
  ("21,7–24,2 kg") under it. With the owner's UNCLEAR verdict there is no line at all: a cloud of dots, no direction, no
  time axis, and a caption that describes the axis, not what happened.
- The lead showed a mock-up (left: today; right: a line through the data, the latest value at the top right, the change
  "+1,3 kg in 90 dagen", a dashed start level, the dates under the plot, a legend, one colour per chart). The owner
  approved it.
- Since ADR 0037, main adopted the v5 colour system (`docs/design/v5/system.md`): **metric colour = identity** (§6.8), a
  domain's trend line is its hue `<m>` (§5), no gradients in content. Gewicht's hue is `weight`.
- ADR 0037 C8 rejected a 7-day average: it needs 3 values in 7 days (`WeightTrend.kt:36`), and a sparse weigher (the
  owner: about every 5 days, K1) would rarely get one. That objection still holds for a plain 7-day mean.

## Decision

### 1. The line: a running average that works for sparse weighers (E1)
- **E1** Each chart draws a **running average** (exponential, time-weighted) through all its values, from the first
  value to the last. Series `v_0 … v_n` on days `d_0 … d_n` (oldest first; Vocht only the non-null values, as C7):
  - `t_0 = v_0`;
  - `t_i = t_{i-1} + (1 − e^(−(d_i − d_{i-1}) / 7)) × (v_i − t_{i-1})` (days as whole calendar days; `TAU_DAYS = 7`).
  - It exists from the second value on, for every weigher; a long gap lets the next value count almost fully; a run of
    close weigh-ins is smoothed over about a week. It is the "trend" line used by weight-trend apps, and needs no grip.
- **E2** It replaces the 28-day line in the charts (C8). `fatLine` / `muscleLine` stay in the REST body, unused by the
  clients (next-levels: drop them at the next `/api/weight` change). The readout's change per week (the 28-day verdict)
  stays the only judged change on the page.
- **E3 Gaps.** A segment between two values more than **14 days** apart (`GAP_DAYS = 14`, strictly more) is drawn
  dashed: nothing was measured in between.
- Computed in each client (pure functions, as ADR 0037 §4), not in the backend: no REST change, no fixture change.
  Both clients pin the §5 reference numbers (delegation.md "Rules": reference values both clients derive).

### 2. Marks and colour (E4, replaces C9)
Per chart, back to front:
1. **Start level:** a horizontal 1 pt line in `edge`, **solid** (F1), across the plot at `y(t_0)`.
2. **Values:** filled dots r 1.5 in `ink3`, thinned to ≥ 6 px apart (as today).
3. **The running average:** a 2 pt line in `weight` (v5 §5 "a trend line is `<m>`"), round joins and caps; gap
   segments (E3) in the same 2 pt `weight` stroke, dashed `4 3` with **butt caps** (web `stroke-linecap: butt`, app
   `StrokeCap.Butt`; F1: round caps add 2 pt to every dash and close the gaps).
4. **Now mark:** at `(x(d_n), y(t_n))`, a circle **r 5** (F1) filled `weight` with a 1.5 pt `ink` outline (as the app's
   `WeightMini` after v5).
- All three charts use `weight`: they are one domain. The mock's three colours are not taken (v5 §6.8: colour =
  identity; three hues would claim three domains). No area fill (v5: no gradients in content; ink budget).
- y-domain: C11 unchanged, over the values only (the running average always lies between the values, so it never
  widens the domain; line ends no longer count).

### 3. Header, change and axis (E5-E8, replaces C14)
- **E5 Header row** (above the plot, one row as wide as the plot: web `max-width: 360px`, app 320 dp; F2): the title
  (`composition.chart.*`) left, the **change** (E6) right. The latest value is not repeated here: the readout line
  three lines above says it (F2).
  - Title as today: web `--fs-cap`, 560, `ink2`, no wrap; app `Gc.type.chart`, `ink2`, `maxLines = 1`.
  - Change: `ink`, 600, tabular numerals, right-aligned; web `--fs-cap`, app `Gc.type.chart` with
    `FontWeight.SemiBold`. It takes the rest of the row and wraps inside its own column, right-aligned, when it does not
    fit (large text sizes): web `.gw-chart-head { display: flex; align-items: baseline; column-gap: var(--sp-3) }`,
    title `flex: none`, change `flex: 1 1 0; min-width: 0; text-align: right`; app `Row` with the title, a 12 dp gap and
    the change in `Modifier.weight(1f)`, `textAlign = TextAlign.End`. Never an ellipsis, never horizontal overflow.
- **E6 Change** (the header's right part): the change of the running
  average over the whole chart, `c = t_n − t_0`, rounded HALF_UP to one decimal:
  - `|round1(c)| = 0.0` → `composition.chart.same`;
  - else `composition.chart.changeKg` / `changePct` with `{sign}` `+` or `−` (U+2212 MINUS SIGN) and the absolute value;
  - `{date}` = the short day of `d_0` (web `shortDay`, app `formatDayShort`).
  - Why the running average and not `v_n − v_0`: one odd weigh-in at either end does not set the number; the number is
    the line's own start-to-end height, so words and picture agree.
- **E7 Dates.** The x-domain stays C10 (the weight points' first to last date). Its two ends are written once, **under
  the last chart only** (the three charts share one x-axis): the short day of the first date left, of the last date
  right, in a row as wide as the plot, `ink3`, regular weight (400), `--fs-cap` / `Gc.type.chart` with
  `FontWeight.Normal`, one line each (`white-space: nowrap` / `maxLines = 1, softWrap = false`).
- **E8 Legend** under the dates, once, `ink3`, regular weight, `--fs-cap` / `Gc.type.chart` `FontWeight.Normal`. Each
  swatch is drawn with the plot's own stroke (same width, colour, dash and caps), so the key matches what it names:
  1. a 16 × 2 `weight` line swatch + `composition.chart.legendLine`;
  2. a r 1.5 `ink3` dot + `composition.chart.legendDot`;
  3. **only when at least one chart draws a dashed segment** (F3): a 16 × 2 `weight` swatch dashed `4 3`, butt caps, +
     `composition.chart.legendGap`.
  Swatch-to-word gap 6, item gap 16 (web `--sp-4`); the items wrap between items only, never inside one (web each item
  `white-space: nowrap`, the row `flex-wrap: wrap; row-gap: var(--sp-1)`; app `FlowRow`).
- The range caption (C14) is removed, with its keys. The start level (E4.1) has no legend item: the line starts on it
  and the change names its date (F1).
- Order inside the block: heading, sentence, fat, muscle, water lines, the charts (Vet, Spieren, Vocht: header row,
  plot), dates, legend, the foot. Gaps: 12 between charts (D14), 4 between the header row and the plot, 4 above the
  dates, 8 above the legend, **16 above the foot** (F4: the legend must read as the charts' key, not as the note's
  first line).

### 4. Words and speech (E9)
New rows in ADR 0036 §8 (`composition.chart.rangeKg` and `rangePct` are removed there):

| key | NL | EN |
|---|---|---|
| composition.chart.changeKg | {sign}{kg} kg sinds {date} | {sign}{kg} kg since {date} |
| composition.chart.changePct | {sign}{pct} procentpunt sinds {date} | {sign}{pct} percentage points since {date} |
| composition.chart.same | even hoog als op {date} | same as on {date} |
| composition.chart.legendLine | lopend gemiddelde | running average |
| composition.chart.legendDot | weegmoment | weigh-in |
| composition.chart.legendGap | niet gemeten (was "niet gewogen", ADR 0048 R42) | not measured |

- The visible short `{date}` is one unbroken run: day and month joined by a no-break space (web `shortDay` already
  does; app joins with `NBSP`), so "14 sep" never wraps inside the header (W3 review, lead ruling 2026-12-08). The
  spoken long date keeps a plain space. English short months are the clients' existing "Sept" form.
- Units join through the clients' no-break join (web `joinUnit`, app `NBSP`), as every `{kg} kg`. `{sign}{kg}` and
  `{sign}{pct}` have no space between sign and number.
- `same` starts lower case on purpose (F3): it reads as the right half of the header row and as the second half of the
  spoken ` {title} {change}.` ("Vet even hoog als op 20 oktober."), as `composition.change.steady` ("blijft gelijk").
- No `valueKg` / `valuePct` keys: the header carries no value (F2).
- **E9 Speech.** The plots, dates and legend stay hidden (web `aria-hidden`, app `clearAndSetSemantics {}`). The change
  is new information, so the spoken text (ADR 0036 §9, web `ui-sr`, app merged TEXT node) gains, per drawn chart in
  order, ` {title} {change}.`, where the spoken `{date}` is the **long** day (web `formatDayMonth`, app
  `formatDayMonth`: "14 september"; F6), so a screen reader never says "sep": "… Vocht 52,5%. Vet +1,1 kg sinds 14
  september. Spieren +0,3 kg sinds 14 september. Vocht −0,5 procentpunt sinds 14 september." The visible header keeps
  the short day.

### 5. Reference numbers (both clients pin these to 1e-3; lead-computed 2026-12-08 from the fixtures)
Web width 360, x inset 5, pad 0.1; app width 320, x inset 6, pad 0.2; height 48, y inset 6 (C11 unchanged).

| fixture · chart | domain | `t_1` · `t_n` | change text (NL) | start-level y | 2nd line point (web) | now (web) | now (app) | dashed segments |
|---|---|---|---|---|---|---|---|---|
| owner-sparse · Vet | 23.125..25.125 | 23.7177 · 24.6228 | +1,1 kg sinds 14 sep | 34.35 | (68.2530, 31.3312) | (355, 15.0403) | (314, 15.0403) | 09-14→09-29, 10-12→10-27, 11-09→11-25 |
| owner-sparse · Spieren | 37.25..39.25 | 38.0559 · 38.4084 | +0,3 kg sinds 14 sep | 26.70 | (68.2530, 27.4944) | (355, 21.1491) | (314, 21.1491) | same three |
| owner-sparse · Vocht | 51.8..53.8 | 53.0117 · 52.5517 | −0,5 procentpunt sinds 14 sep | 18.60 | (68.2530, 20.1888) | (355, 28.4694) | (314, 28.4694) | 09-14→09-29, 10-12→10-27, 11-09→12-01 |
| dense · Vet | 18.0852..21.5448 | 21.0566 · 18.6712 | −2,5 kg sinds 9 sep | 9.4839 | (17.0690, 11.0798) | (355, 35.9022) | (314, 35.9022) | none |
| dense · Spieren | 33.1752..36.6348 | 35.0417 · 34.7814 | −0,3 kg sinds 9 sep | 22.1790 | (17.0690, 22.5780) | (355, 25.2858) | (314, 25.2858) | none |
| dense · Vocht | 55.072..57.428 | 55.5000 · 56.8325 | +1,3 procentpunt sinds 9 sep | 35.4601 | (17.0690, 35.4601) | (355, 15.0991) | (314, 15.0991) | none |
| no-water · Vet | 16.935..18.935 | 17.8362 · 17.9067 | even hoog als op 20 okt | 23.91 | (116.3636, 25.7777) | (355, 24.5091) | (314, 24.5091) | none |
| no-water · Spieren | 33.88..35.88 | 34.8932 · 34.8918 | even hoog als op 20 okt | 24.54 | (116.3636, 23.7618) | (355, 23.7882) | (314, 23.7882) | none |

- App x of the 2nd point: owner-sparse 61.6627, dense 16.6207, no-water 104.0000 (y as in the table; the app pins these).
- Dates (E7, the weight points' ends): owner-sparse "14 sep" … "6 dec"; dense "9 sep" … "5 dec"; no-water "20 okt" …
  "3 dec".
- Legend gap item (E8.3): owner-sparse yes; dense and no-water no.
- Spoken additions (E9, NL): owner-sparse " Vet +1,1 kg sinds 14 september. Spieren +0,3 kg sinds 14 september. Vocht
  −0,5 procentpunt sinds 14 september."; no-water " Vet even hoog als op 20 oktober. Spieren even hoog als op 20
  oktober."
- Case rulings: (a) `c` rounding to 0.0 from both sides (no-water fat −0.0333, muscle +0.0418) → `same`; (b) a
  segment of exactly 14 days is solid, 15 is dashed; (c) a chart with exactly 2 values draws one segment and its change.

### 6. Tests (both clients)
- Pure geometry (web `tests/lib/compositionChart.test.ts`, app `CompositionChartTest`): every §5 number and string;
  the running average of a 2-value series by hand; the gap rule at 14 and 15 days; `same` from both signs; no range
  caption anywhere. Property checks never alone (retro 030 P3).
- Rendering (web `tests/weight/compositionCharts.test.tsx`, app `WeightCompositionUiTest`): per fixture the line per
  chart in the `weight` colour, dashed segments counted with butt caps, the change text in the header row to the right
  of the title (no value there), the dates and the legend once (under the last chart), the legend gap item only for
  owner-sparse, the solid start level, the spoken text with the change sentences (long dates), nothing of the chart
  group in the accessibility tree; placement: dates and legend below the last plot and above the foot (bounds / DOM
  order), 16 above the foot.
- Snapshots: owner-sparse, dense, no-water (as ADR 0037).
- Revert checks per item: TAU, GAP_DAYS, the change rounding, the minus sign, dates-once, the colour, butt caps, the
  conditional legend gap item, the long spoken date.
- F7 (lead ruling: taken in W2): the web `WeightMini` line and now mark move to `weight` as the app's (`.wk-avg` stroke
  `var(--weight)`, `.wk-nowmark` fill `var(--weight)` with the ink outline); its tests follow. The same classes draw
  the weight line of the Eten history chart (`components/food/HistoryChart.tsx:178-179`): it follows the weight hue too
  (v5 §5, §6.8: a weight line is `weight` wherever it appears; W2 review, lead ruling 2026-12-08). The design review
  checks the Eten chart in light and dark.

### 7. Tasks
- **W0 (lead)**: this ADR; the words into ADR 0036 §8 (rows above, range rows removed), the spoken template into ADR
  0036 §9; `node tools/words.mjs` for the composition dict on both clients; parity tests.
- **W2 web** (`frontend-implementer`): `lib/compositionChart.ts`, `lib/composition.ts` (spoken), `components/weight/
  CompositionCharts.tsx`, `components/weight/weight.css`, the tests of §6.
- **W3 app** (`mobile-implementer`): `shared/.../text/CompositionChart.kt`, `shared/.../text/CompositionText.kt`
  (spoken), `ui/.../screens/today/WeightCompositionCharts.kt`, the tests and snapshots of §6.
- **Design review** (`ui-ux-designer`) on both, with owner-sparse and dense, light and dark. Then the phones.

## Consequences
- Every chart has a line, also for a sparse weigher and an UNCLEAR verdict; the page says the 90-day change in words.
- The 28-day judged change stays in the readout; the chart shows the running average. They can differ (different
  windows); the readout is the judged one.
- `fatLine` / `muscleLine` become unused by the clients until removed.

## Rejected
- **A plain 7-day mean** (the mock's legend): missing for weigh-ins more than a few days apart (ADR 0037 C8).
- **One colour per chart** (the mock): against v5 §6.8; the titles already tell the charts apart.
- **An area fill under the line**: v5 forbids gradients in content; it adds ink without information.
- **The range caption next to the change**: two numbers under one plot; the change is what the owner asked for.
- **Backend-computed averages**: a REST change and every pinned body again (ADR 0037 §6) for a 5-line formula.

## Amendments
Design sign-off 2026-12-08 (ui-ux-designer, docs only; **signed off with changes**). §2-§4 are edited in place where a
ruling changes them. No plot geometry changes: every §5 position, domain and dashed-segment count stays. Two §5/§6
follow-ups are the lead's, named in F2 and F3.

- **F1 Marks (E4).** Signed off with three changes.
  - The filled r 1.5 `ink3` dots under a 2 pt `weight` line read as "the measurements" once the line carries the
    direction: the line is the first read, the dots the scatter around it. The hollow r 2 dots looked like a row of
    "o" characters in the owner's screenshot. The legend names them ("weegmoment"). `ink3` on `bg` is 7.38 dark,
    5.46 light (graphics need 3).
  - **Start level solid, not dashed.** On this page a grey dashed horizontal line already means "doel" (the
    `WeightMini` goal rule just above, dashed 4 3 with "doel 90"); a dashed start level would read as a fat or muscle
    goal. Three dash meanings on one screen (goal, start, no weigh-in) is too many. With a solid start level the
    grammar is: solid grey = where you started, dashed grey with a label = goal, dashed `weight` = not measured. 1 pt
    `edge` is 5.22 dark and 3.60 light on `bg`, which is quieter than the `ink3` dots in both modes.
  - **Dashed segments need butt caps.** With round caps, a 2 pt `4 3` dash draws 6 on and 1 off, so it reads as
    solid. Butt caps keep 4 on and 3 off.
  - **Now mark r 5, not 4.5**, the same as `WeightMini` on the same page (one now mark per page). 5 + 0.75 stroke
    fits the 6 inset (D11). It stays a **circle**, not the `weight` ▼ of v5 §6.6: on a weight chart a down-triangle
    reads as "going down". This is a v5 exception for weight now marks; the lead may record it in v5 §6.
  - Ink budget (v5 §6.2): a 2 pt line, 3 px dots and one mark, far under 30 %. No area fill, as ruled.
- **F2 Header (E5): the value is dropped from the header and the change moves up into its place.** The readout lines
  ("Vet 23,1 kg (24,2%)", "Spieren 38,3 kg", "Vocht 55,3%") sit right above the charts. On the owner's phone,
  "23,1 kg" would then appear twice within one thumb height, and the second copy adds nothing. That is the "every field
  with the same prominence" anti-pattern. The owner's mock had no readout lines above it. What he liked was a number in
  the top right that tells you what happened: the change does that, and it ends above the now mark it describes.
  - One row instead of two saves 20 per chart (60 for the block).
  - The readout lines stay: they hold the fat %, the judged change per week, and the spoken text (ADR 0036).
  - Hierarchy: title `ink2` 560, change `ink` 600, so each chart reads change first and label second.
  - The change is one run in `ink`, not the domain hue. The hue stays on the data marks, and the key stays a single
    template with no styling of a substring.
  - Lead follow-ups: §5 "Header values" and the §6 rendering test "the header value" no longer apply. The test checks
    instead that the change is in the header row, to the right of the title.
  - If the owner wants the value back, the choice is either/or: then the readout lines go. Never both.
- **F3 Words (§4).**
  - "+1,1 kg sinds 14 sep" is natural Dutch and short. At 320 the longest header ("Vocht" plus "−0,5 procentpunt sinds
    14 sep") is about 240 px at 12 px, and EN ("Water" plus "−0.5 percentage points since 14 Sept") about 280 px. Both
    fit on one row. E5's wrap rule covers large text.
  - **"procentpunt" stays.** It is the everyday word in Dutch news ("steeg 0,3 procentpunt"), and it is correct. "−0,5%"
    would read as a relative change. Singular after a number, as "kg".
  - **"Gelijk sinds {date}" becomes "even hoog als op {date}"** (EN "same as on {date}"), for two reasons:
    - "gelijk sinds" claims the line has been flat the whole time, but the rule only compares the start with the end.
    - "Gelijk" is a verdict word next to the readout's judged "blijft gelijk" / "stijgt", which could contradict it.
    The new words are a fact tied to a date. They are lower case (see §4).
  - **"weging" becomes "weegmoment"**: the glossary (`docs/design/glossary-nl.md`, "Weight / weigh-in") and the page
    ("Nog te weinig weegmomenten", the note's "één weegmoment") already use it. "weging" also means "weighting".
  - "lopend gemiddelde" stays. "trend" would clash with the readout's 28-day trend, and "gemiddelde" alone suggests one
    flat mean.
  - **New `composition.chart.legendGap` "niet gewogen" / "not weighed"**, shown only when a dashed segment is drawn.
    The owner's own data draws three gaps per chart, and the owner asked for charts that explain themselves; an
    unexplained dash is exactly what he asked about.
  - Lead follow-ups:
    - the §5 change-text cells "Gelijk sinds 20 okt" become "even hoog als op 20 okt";
    - W0 moves the new rows into ADR 0036 §8 (`valueKg`/`valuePct` are not added; `legendGap` is);
    - §6 adds "legend gap item present for owner-sparse, absent for dense and no-water" and "dashed segments butt caps"
      as revert checks.
- **F4 Dates and legend once (E7, E8): signed off.**
  - The three charts share one x-axis (small multiples), and each header already names its own start date, so dates
    under every chart would repeat one fact three times and cost 3 × 20.
  - Dates and legend are regular weight (400), so they sit below the 560 title (D14's caption rule).
  - The rows are as wide as the plot, so the last date sits under the now mark.
  - 16 above the foot (was 8 implicit): the legend is the charts' key, and the foot is a paragraph about the scale.
- **F5 Modes and contrast.**
  - `weight` on `bg`: 11.08 dark, 5.64 light, 13.04 dark IC, 8.37 light IC.
  - Change text in `ink`, dates and legend in `ink3`: all ≥ 5.46 (light `ink3`/`bg`), and ≥ 7 in IC.
  - Dark: the now mark is the light blue fill with an `ink` ring, as the app's mini. Light: dark blue with a near-black
    ring. It still stands apart from the line by size.
  - IC: the gap dashes stay dashed (they carry meaning; only v5 band edges go solid). The start level is solid in
    every mode.
  - Grayscale and deuteranopia: grey dots and the blue line differ in lightness in both modes, and the legend words
    carry the meaning.
  - No motion.
- **F6 Speech (E9): signed off with the long date.**
  - The change is the one new fact, so it is spoken; the dates, legend and plot are not.
  - The spoken `{date}` uses the long month ("14 september") so a screen reader does not say "sep" or "okt" as a
    syllable.
  - With `same` in lower case, the template ` {title} {change}.` reads as one sentence in both forms.
- **F7 (should; lead's call, outside this ADR's files).**
  - The **web** `WeightMini` on Gewicht still draws ink (`week.css` `.wk-avg`, `.wk-nowmark`), while the app's draws
    `weight` (`WeightRow.kt:140-145`). With E4, the web page would show an ink mini above three `weight` charts. Bring
    the web mini to v5 §5 in W2, or record it as a v5 web gap.
  - Later, the `WeightMini` dots can follow F1 (filled r 1.5), so the page has one dot grammar.
- **Risk to watch (not blocking; ADR 0036 wording).** With UNCLEAR, the sentence "Nog niet te zien hoe vet en spieren
  veranderen." now sits above "Vet +1,1 kg sinds 14 sep". The two are not in conflict: one is the judged 4-week rate,
  the other a dated fact over 90 days. The owner may still read them as a contradiction. Ask him on the phones; if he
  does, the UNCLEAR sentence should name its 4 weeks.
- **F8 (design review of W2/W3, 2026-12-08; lead rulings).** Signed off on both clients, no must-fix. Taken:
  - one dot grammar per page: the `WeightMini` weigh-ins become filled r 1.5 `ink3` (web `.wk-dot`, app `WeightRow.kt`);
  - the 8-week chart's weight key is a 16 × 2 swatch drawn with `.wk-avg`, not a grey "—" character (web
    `HistoryChart.tsx`);
  - the app's 8-week weight line (`FoodTarget.kt` WeightPlot) moves to `weight` with the r 5 now mark, as the web.
  - Deferred (next-levels): web `vector-effect: non-scaling-stroke` for narrow phones; a dark variant of the
    weight-charts snapshots.
  - The running average lags a falling series (dense Vet: dots just under the line). Expected; the legend names it.
- **F9 (fix-commit review, 2026-12-08; lead).** E6 rounding is one HALF_UP step with the app's nudge in both clients
  (`floor(|c| × 10 + 0.5 + 1e-9)`), and `same` and the text come from that one value: 20.0 → 20.15 reads "+0,2" on both
  (the web read "+0,1" through Intl). The web mini's filled dot (`.wk-dot` fill) is CSS only: its radius is tested, the
  fill is checked by the design review's shots, not by a test.
