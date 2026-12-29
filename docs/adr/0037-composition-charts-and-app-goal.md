# ADR 0037: Composition charts on Gewicht, and the app's weight goal wins

Status: **Accepted, built** 2026-12-07 (backend, web, app; words and charts signed off, see Amendments). Proposed by the
architect 2026-12-07; the owner decided the scope (2026-12-07, after seeing ADR 0036 live). Builds on ADR 0036 (body composition, `GET /api/weight` `composition`),
ADR 0021 §7 and §10 (weight goal, words), ADR 0022 F23/F24 (targets, the 28-day line and its grip). Fixtures:
`docs/adr/0037-fixtures/`.

## Context
The owner (2026-12-07, paraphrased from Dutch), after ADR 0036 went live:
- The "Vet en spieren" block shows only "Nog niet te zien hoe vet en spieren veranderen." (UNCLEAR). "I would have
  expected graphs as well for all the other measurements."
- The weight chart shows Garmin's goal while Streefgewicht (the owner's profile) holds a different, lower goal. The
  owner wants the app's goal to win.

Facts about the current code (each one read):
- **Goal order.** `WeightTrend.compute` lets Garmin's goal win: KDoc `core/weight/WeightTrend.kt:44-47`, the `when` at
  `:65-69` (`garminGoalGrams != null` first). `WeightService.kt:19` documents the profile goal as "used when Garmin has
  no goal". ADR 0021 §7 (`0021-week-planner-coach.md:252`) said "goal = Garmin goal, else `coach_profile.weight_goal_kg`".
- **Every backend goal reader goes through `WeightTrendResult.goalKg`** (grep of `goalKg|goalSource|garminGoalGrams` in
  `backend/*/src/main`): `food/TargetService.kt:255` (into `TargetCalculator`: protein `:105`, carb-guide reference
  `:135-136`, the energy row's "goal reached" `:159-164`); `planner/PlannerContexts.kt:139` into `WeightFacts`, which the
  model sees as `weight.goalKg` (`CoachContext.kt:64`, also `get_weight_trend`, `ChatTools.kt:326`) and which sets the
  fuel reference `refKg` (`CoachContext.kt:183`); `planner/WeekViewService.kt:137` (fuel `refKg`). No notification and no
  Energie code reads a goal (grep of `core/notify`, `core/energy`: none). The only other Garmin-goal reader is
  `JdbcWeightQueries.garminGoalGrams` (`app/persistence/JdbcWeightQueries.kt:57-60`).
- **Composition data.** `BodyComposition.compute` (`core/weight/BodyComposition.kt:52-91`) already builds one
  composition day per date (fat, lean, muscle) over the 90-day window and the three 28-day Theil-Sen lines. It keeps only
  the latest day and the slopes (`:80-90`). `WeightSlope` (`WeightSlope.kt:28`) has the slope but not the line's level:
  the intercept is computed at `:85` and dropped.
- **Body water** is stored only in `weight_entry.raw` (ADR 0036 L5; `V14__weight.sql:15-16` has no column;
  `JdbcWellnessRepository.kt:393-418` upserts fat and muscle only; `WeightEntry`, `core/model/Wellness.kt:183-191`, has no
  field). The spec has `bodyWater: number(double)` (`docs/garmin/personal-api-schemas.txt:1335`), described as "Body
  water measurement." on `DateWeightDTO` and "Average body water percentage over the date range." on the range totals
  (`backend/garmin-client/src/main/openapi/garmin-personal-api.json:10325,10471`): a **percentage**. The app's WireMock
  fixture agrees (`app/src/test/resources/garmin/weight-range.json:10`: `bodyWater` 55.2 next to `bodyFat` 20.1). ADR
  0036 counted `bodyWater` in 67/68 of the owner's raw rows. The stub sends none (`garmin-stub/.../Weights.kt:57-68`).
  The latest migration is `V53__energy_batteries.sql`.
- **The mini charts today.** Web `WeightMini` (`frontend/components/week/WeightRow.tsx:37-74`): `avg7Kg` as a 2 pt ink
  line, hollow ink3 dots r 2 thinned to 6 px apart, the now mark r 5, the goal as a dashed rule with the caption
  "doel {goal}", no colour, `aria-hidden`; on Gewicht `wide` (viewBox 360×72, `week.css:211-212`). App `WeightMini`
  (`mobile/ui/.../screens/plan/WeightRow.kt:100-145`): the same grammar, 320×72 dp on Gewicht (`:79`), no semantics
  node (`clearAndSetSemantics { }`, `:107`).
- **The block today.** Web `WeightView.tsx:207-222` (`section.gw-comp`: heading, `ui-sr` spoken, sentence, fat line,
  muscle line, foot). App `screens/today/WeightComposition.kt:35-51` (heading node, one merged TEXT node, foot).

**Not verified (Docker was not running; no stack was started, per the brief):** the owner's current composition-day
counts, the range and spread of the owner's `bodyWater`. See §9 and "Open".

## Decision

### 1. Goal: the app's goal wins (G)
- **G1** The weight goal is `coach_profile.weight_goal_kg` when set, else Garmin's goal, else none. `goalSource` is
  `PROFILE`, `GARMIN` or null by that same order. Change only `WeightTrend.compute` (`WeightTrend.kt:65-69`: swap the two
  branches) and its KDoc (`:44-47`), and the `WeightService.kt:19` KDoc ("the goal when set; Garmin's goal is the
  fallback"). **ADR 0037 G1 replaces ADR 0021 §7 goal order** (rewritten in place there).
- **G2 Consumers** (each follows by construction, no code change unless named):

| Consumer | file:line | Behaviour under G1 |
|---|---|---|
| Food target: protein | `TargetCalculator.kt:105` | `goalKg ?: weight` now uses the profile goal when both exist |
| Food target: carb guide reference | `TargetCalculator.kt:135-136` | same |
| Food target: energy row "goal reached" | `TargetCalculator.kt:159-164` | judged against the profile goal when both exist |
| Coach context `weight.goalKg`, `get_weight_trend` | `CoachContext.kt:64`, `ChatTools.kt:326` | the profile goal; now equals the profile's own `weightGoalKg` key (`CoachContext.kt:232`) when set |
| Fuel advice reference | `CoachContext.kt:183`, `WeekViewService.kt:137` | the profile goal when both exist |
| `GET /api/weight` `goalKg`, `goalSource` | `WeightResponse.kt:19-21,58-59` | values follow G1; no shape change |
| Web: weight sentence "Nog {kg} kg tot {goal} kg." | `frontend/lib/planWeek.ts:290-293` | reads `goalKg`: follows |
| Web: Today goal row | `frontend/lib/todayGoal.ts:28-32` | follows |
| Web: mini chart goal rule and "doel {goal}" | `frontend/components/week/WeightRow.tsx:45,64,71` | follows (the owner's caption moves from Garmin's goal to the profile goal) |
| Web: Gewicht Streefgewicht door | `frontend/components/weight/WeightView.tsx:140-146,231` | follows |
| Web: Eten "goal known" | `frontend/components/food/TargetView.tsx:187` | follows |
| Web: settings note under Streefgewicht | `frontend/components/settings/CoachSettings.tsx:587,330-333,487` | `goalSource === "GARMIN"` now means "the profile has no goal": the note shows only then, with the new words (G3). `:375-377,499` already read `profile ?? garmin` (G1's order): unchanged |
| App: weight sentence | `mobile/shared/.../text/PlanText.kt:568-570` | follows |
| App: Today goal row | `mobile/ui/.../screens/today/TodayGoal.kt:43-54` | follows |
| App: mini chart "doel {goal}" | `mobile/ui/.../screens/plan/WeightRow.kt:104-105` | follows |
| App: settings note | `mobile/ui/.../screens/settings/CoachSettings.kt:223,269,704,866` | as web: shows only without a profile goal, new words (G3). `:712` already profile first |
| App: Eten "goal known" | `mobile/ui/.../screens/food/FoodTarget.kt:96,105` | `profile != null || garmin != null`: unchanged meaning |
| App: Gewicht Streefgewicht row | `WeightPage.kt` (`profile?.weightGoalKg != null`) | unchanged (reads the profile) |

- **G3** `profile.weightGoalGarmin` (ADR 0021 §10, `0021-week-planner-coach.md:533`) says Garmin "gaat voor". It becomes
  the §7 row below. W0 rewrites the ADR 0021 row in place after sign-off and runs `tools/words.mjs` for section 10.
- **G4** No REST field is added for the goal. When the profile has a goal, Garmin's goal is not shown anywhere (it no
  longer counts). Rejected: a `garminGoalKg` field (see "Rejected"). **Superseded by ADR 0040 R1** (2026-12-09: the
  field exists so the clients can say "change it in Garmin too").
- **G5 This changes targets.** When a person has both goals and they differ, protein, the carb-guide reference, the
  energy row's goal-reached test and the fuel reference move to the profile goal. Composition still changes nothing
  (ADR 0036 L1 holds, §8). For the owner: 1.8 g/kg (`TargetCalculator.kt:95`) × the lower profile goal, a few grams of
  protein less per day. The energy row stays the same as long as the 7-day average is above both goals (not checked on
  the server).

### 2. Body water as a column (C1)
- **C1** New migration `V54__weight_body_water.sql` (verify that V53 is still the latest on the merged tree; if not,
  take the next number):
  ```sql
  -- ADR 0037 C1: Garmin's bodyWater (a percentage) as a parsed column; raw keeps the untouched value.
  ALTER TABLE weight_entry ADD COLUMN body_water_pct numeric;
  UPDATE weight_entry SET body_water_pct = (raw->>'bodyWater')::numeric WHERE jsonb_typeof(raw->'bodyWater') = 'number';
  ```
  `WeightEntry` (`Wellness.kt:183-191`) gets `val bodyWaterPct: Double? = null` after `raw` (callers keep compiling).
  `GarminClientDataSource.weight` (`:269-277`) maps `bodyWaterPct = d.bodyWater`. The upsert
  (`JdbcWellnessRepository.kt:396-417`) writes `body_water_pct` and sets it in `DO UPDATE`. **ADR 0037 C1 replaces ADR
  0036 L5 for body water** (bone stays in raw). Reading `raw->>'bodyWater'` in the query was rejected: parsed columns +
  raw is the convention (CLAUDE.md).
- **C2** `WeightReading` (`core/port/WeightQueries.kt:14-23`) gets `val waterPct: Double? = null` last.
  `JdbcWeightQueries.readings` and `latest` (`:18-25,33-38`) select `body_water_pct` from `weight_entry` and
  `NULL::numeric AS body_water_pct` from `manual_weigh_in`; `reading` (`:48-55`) maps it.
- **C3 Stub** (`Weights.kt`, stub only): `bodyWater = round1(WATER_SHARE_OF_LEAN × (100 − bodyFat) + WATER_SPREAD_PCT ×
  noise.signed(date, "water"))`, `WATER_SHARE_OF_LEAN = 0.73`, `WATER_SPREAD_PCT = 0.3` (about 57 % at 22 % fat; the
  same for both weigh-ins of a day, like `bodyFat`). `StubWeightTest` adds: bodyWater is a percentage between 45 and 65
  on every weigh-in. If `StubDeterminismTest` or a scenario gate pins stub weight output, regenerate it in W1 and name it.

### 3. Domain (core) and REST
**`WeightSlope`** (`WeightSlope.kt:28`) gets two defaulted fields, set only on the full path (`:102`):
`val firstDay: LocalDate? = null, val interceptKg: Double? = null` (the line's value on `firstDay`, the `median` at
`:85`). Every early SPARSE return (`:79`) keeps nulls, so the existing `isEqualTo(WeightSlope(null, null, SPARSE, n))`
assertions (`WeightSlopeTest.kt:122-125`) still hold. `kgPerDay`, `seKgPerDay`, `grip` and `weighIns` do not change.

**`Composition`** (`BodyComposition.kt:22-32`) gets four fields with defaults, last:
```kotlin
data class CompositionPoint(val date: LocalDate, val fatKg: Double, val muscleKg: Double, val waterPct: Double?)
data class TrendLine(val fromDate: LocalDate, val fromKg: Double, val toDate: LocalDate, val toKg: Double)
// in Composition:
val waterPct: Double? = null,                        // the latest composition day's reading
val points: List<CompositionPoint> = emptyList(),    // every composition day in the 90-day window, oldest first
val fatLine: TrendLine? = null, val muscleLine: TrendLine? = null,
```
- **C4** A composition day is ADR 0036's (latest GARMIN reading of the date with fat and muscle). Its `waterPct` comes
  from **that same reading** and may be null (a later reading with water does not replace it).
- **C5 Lines.** `fatLine` is non-null **exactly when `fatChangePerWeekKg` is non-null** (verdict ≠ UNCLEAR); `muscleLine`
  likewise. From the §2 series' `WeightSlopes.through` result `s`: `fromDate = s.firstDay`, `fromKg = s.interceptKg`,
  `toDate` = the last composition day in the 28-day window, `toKg = interceptKg + kgPerDay × days(fromDate, toDate)`.
  So `(toKg − fromKg) / days × 7` equals the change the readout states. There is no water line and no water slope (C8).
- **C6** The coach map (`CoachContext.kt:67-77`) does **not** change: no `waterPct`, `points` or lines reach the model.
  No new model-facing name, so the forbidden-word grep of delegation.md "Rules" has nothing to check; the values in
  `weight-range.json` that `DataMinimisationEndToEndTest` reads (water 55.2) never reach the model.

**REST** (`WeightResponse.kt`): `WeightCompositionResponse` (`:35-46`) gains four properties **after `course`**, in this
order. Every number through `kg2()` (`:78`).
```
"composition" : null | {
  ... the eight ADR 0036 fields, unchanged ...,
  "waterPct" : number | null,                 // the latest composition day's body water %, kg2; null when that reading had none
  "points" : [ { "date" : "YYYY-MM-DD", "fatKg" : number, "muscleKg" : number, "waterPct" : number | null } ],
                                              // every composition day in the last 90 days, oldest first; never empty
  "fatLine" : null | { "fromDate" : "YYYY-MM-DD", "fromKg" : number, "toDate" : "YYYY-MM-DD", "toKg" : number },
  "muscleLine" : null | { same }
}
```
- **`fatLine` and `muscleLine` are gone (#244, 2026-12-26)**, with C5, `TrendLine` and `WeightTrendLineResponse`: ADR 0038 E2
  replaced the line and no release draws them (ADR 0044 §4: no raise of `api`).
- New types `WeightCompositionPointResponse` and `WeightTrendLineResponse`, each with `toString()` =
  `"<Type>(redacted)"` (ADR 0033 E28).
- The top-level body does not change (same nine keys). `composition: null` keeps meaning "no composition day in 90 days".
- **Old clients**: the app parses with `ignoreUnknownKeys = true` (`mobile/shared/.../api/OpenCoachApi.kt:38`), the web
  ignores unknown keys. **New clients, old server**: absent keys read as `waterPct = null`, `points = []`, lines null:
  web `waterPct?: number | null; points?: WeightCompositionPoint[]; fatLine?: WeightTrendLine | null; muscleLine?: …`
  in `frontend/lib/api.ts`; app defaults `= null` / `= emptyList()` in `PlanDto.kt` `WeightComposition` (`:110-119`).

### 4. Charts (C7-C12)
- **C7 Which.** Three small charts in this order: **Vet** (`points[].fatKg`, kg), **Spieren** (`points[].muscleKg`, kg),
  **Vocht** (`points[].waterPct`, %, null values skipped). Not bone, not BMI, not fat %. A chart is drawn when its series
  has **at least 2 values**; otherwise that chart is left out with no words. With `composition` null there is no block
  (ADR 0036 §7), so no charts.
- **C8 Line: the 28-day trend line, not a 7-day average.** Vet draws `fatLine`, Spieren `muscleLine`, when non-null
  (C5). Vocht never has a line. Why:
  - it is the same Theil-Sen line the readout's "stijgt 0,2 kg per week" comes from, so chart and words cannot disagree;
  - it exists only when the verdict has grip, so the chart never draws a trend the sentence calls unclear (the owner's
    UNCLEAR window gets points only, which is honest);
  - a 7-day average needs 3 composition days in 7 days (`WeightTrend.kt:36`); a sparse or weekly weigher never has that,
    so it would be missing exactly for the owner, and no rule judges it;
  - water has no judged trend (no floor or grip was calibrated for it), so a water line would claim more than the page
    says.
  The cost: the line covers only the last 28 days of a 90-day chart. Accepted: that is the window the verdict judges.
- **C9 Marks** (both clients, the `WeightMini` grammar): the values as hollow ink3 dots r 2, thinned to ≥ 6 px apart
  (web `WeightRow.tsx:53-60`, app `WeightRow.kt:124-132`); the line as the 2 pt ink stroke (`wk-avg`); the now mark r 5
  (`wk-nowmark`) on the last value, at `toKg` of the line when there is one (as `WeightMini` puts it on `avg7Kg`, `:69`).
  No goal rule. Neutral ink only: no colour, no icon, no weight change by verdict.
- **C10 x-axis.** The weight points' first to last date (`weight.points`), the same domain as the weight mini above
  (composition dates are a subset of the weight point dates: each is a date with a GARMIN reading in the same 90 days),
  so the four charts line up. Same insets as each client's `WeightMini` (web 5 px, app 6 dp).
- **C11 y-axis, honest with small changes.** Domain = min..max of the drawn values (points and line ends), padded by
  `max(span × 0.12, pad)` with the client's `WeightMini` pad (web 0.1, app 0.2); then, if the padded span is below the
  minimum span of its unit, widen it equally on both sides to that span: **kg 2.0 (Vet and Spieren), Vocht 2.0
  %-points**. **Vet and Spieren share one kg-per-height scale** (D10): both use span = max(padded Vet span, padded
  Spieren span, 2.0), each centred on its own drawn values, so the same kg change has the same height in both charts.
  Vocht (%) keeps its own scale. Why: one minimum span per unit (design direction §1.5.1), and the verdict compares fat
  with muscle, so the two kg charts must not draw 0.1 kg/week of muscle as steep as 0.2 kg/week of fat. ADR 0036 §2
  measured the owner's median residual SD at 0.28 kg (fat) and 0.15 kg (muscle): ±2 SD of ordinary scatter then fills
  at most about 56 % and 30 % of the height. Vocht 2.0 confirmed by K1. Vertical inset 6 (web px, app dp) at the top and
  bottom of each 48-high plot, so the now mark (r 5 + 1.5 stroke) never crosses into the title row (D11).
- **C12 Size and place.** Inside the "Vet en spieren" block, **after the readout lines and before the foot** (the
  foot's date and note then cover both). Order in the block: heading, sentence, fat line, muscle line, water line
  (C13), the charts (Vet, Spieren, Vocht, stacked), the foot.
  - Web: in `section.gw-comp` (`WeightView.tsx:208`) after the last `gw-line`, one `<div className="gw-comp-charts"
    aria-hidden="true">`; each chart is a title (`composition.chart.*`), the SVG (viewBox 360×48, `width: 100%;
    max-width: 360px; aspect-ratio: 360 / 48`, as `.wk-mini-wide`, `week.css:211-212`) and the range caption under it,
    right-aligned (C14). Gap `var(--sp-3)` above the group, `var(--sp-3)` between charts (D14). Title and caption are HTML,
    never SVG `<text>` (D13): title `font-size: var(--fs-cap); font-weight: 560; color: var(--ink2)`, caption
    `font-size: var(--fs-cap); color: var(--ink3); font-variant-numeric: tabular-nums; text-align: right`, both at
    normal width (no `.num` condensing; retro 029), mirroring the app's `Gc.type.chart`.
  - App: in `WeightCompositionBlock` (`WeightComposition.kt:42-50`) after the TEXT node and before `Foot`, a `Column`
    with `clearAndSetSemantics { }` and `testTag("weight.composition.charts")`; each chart 320×48 dp with
    `testTag("weight.composition.chart.fat|muscle|water")`; 12 dp above the group, 12 dp between charts (D14). Title and caption
    in `Gc.type.chart`, title ink2, caption ink3 (as the "doel 80" caption, `WeightRow.kt:146`).
  - The designer may change sizes, gaps and the title style at sign-off (amend here, numbered).
- **C13 Water readout line.** The latest composition day's `waterPct`, when non-null, gets its own line after the muscle
  line (same `gw-line num` style; app the TEXT node's line style), `{water}` alone (no change part: C8). It is part of
  the spoken text (§7). Without `waterPct` there is no water line.
- **C14 Range caption.** Under each chart: the min and max of that chart's **values** (not the padded axis), one decimal,
  `composition.chart.rangeKg` / `rangePct`. Left out when both round to the same text. The caption is one unbroken run:
  web `white-space: nowrap`, app `maxLines = 1, softWrap = false` (D12; a browser may break after the en dash).
- **Pure geometry** goes in one tested function per client: web `frontend/lib/compositionChart.ts`
  (`compositionCharts(weight): CompChart[]`: per series the dots, the thinned dots for a given width, the line, the now
  mark, the y-domain and the caption), app `mobile/shared/src/commonMain/kotlin/dev/opencoach/mobile/text/CompositionChart.kt`
  (the same, same numbers). The drawing components are web `frontend/components/weight/CompositionCharts.tsx` and app
  `mobile/ui/src/commonMain/kotlin/dev/opencoach/mobile/ui/screens/today/WeightCompositionCharts.kt`.
- **No control is added**: no focus table. Loading and error come from the one weight read (ADR 0036 §7).

### 5. Fixtures (`docs/adr/0037-fixtures/`, draft; W1 regenerates byte for byte)
Clock 2026-12-07T12:00:00Z, zone Europe/Amsterdam, `canEnter` false, every reading GARMIN at 07:00 local. The architect
computed them with a port of `WeightTrend.compute`, `WeightSlopes.of` and `BodyComposition` that reproduces the three
ADR 0036 composition fixtures byte for byte, plus G1 and §3. W1 writes them from a strict shape test
`WeightChartsJsonShapeTest` (as `WeightCompositionJsonShapeTest`, with Garmin goal, profile goal and water inputs) and
overwrites the drafts; the clients start only from W1's committed versions. Inputs: `MM-DD kg fat% muscle-g water%`
(`-` = no water; two fields = a reading without composition).

| fixture | direction | Garmin goal (g) | profile goal | inputs | expected |
|---|---|---|---|---|---|
| `weight-charts-owner-sparse.json` (**a realistic case**) | LOSE | 93000 | 90.0 | 09-14 94.2 25.0 38100 53.1; 09-29 94.6 25.1 38050 53.0; 10-12 95.1 25.3 38200 52.8; 10-27 95.0 25.2 38300 52.9; 11-09 95.4 25.4 38250 52.7; 11-25 95.9 25.5 38400 -; 12-01 96.2 25.6 38350 52.6; 12-06 96.5 25.6 38450 52.5 | UNCLEAR (3 days in 28); goal 90.0 PROFILE; 8 points, Vocht 7 values; no lines |
| `weight-charts-dense.json` | LOSE | 80000 | none | every 3 days 09-09..12-05 (30 readings, list below) | LOSS_MOSTLY_FAT / FITS; goal 80.0 GARMIN; 30 points; fatLine 11-11 19.19 → 12-05 18.47; muscleLine 11-11 34.82 → 12-05 34.78 |
| `weight-charts-no-water.json` | HOLD | none | none | 10-20 80.1 22.4 34850 -; 11-03 79.9 22.3 34900 -; 11-12 80.0 22.4 34880 -; 11-19 80.2 22.5 34860 -; 11-26 79.9 22.3 34910 -; 12-03 80.0 22.4 34890 - | STEADY / FITS; weekly weigher with lines; no Vocht chart, no water line |
| `weight-charts-one-day.json` | none | none | none | 11-20 82.4; 11-27 82.1; 12-04 81.9 23.8 35200 54.9 | UNCLEAR; 1 point: the block without charts |
| `weight-charts-none.json` | LOSE | 80000 | 78.0 | 11-20 82.4; 11-27 82.1; 12-02 81.8; 12-06 81.9 | `composition: null`; goal 78.0 PROFILE |

Dense inputs (`kg = round1(84.0 − rel × 0.035 + nk)`, `fat = round1(22.0 − rel × 0.025 + nf)`, `muscle = round((kg ×
(1 − fat/100) × 0.53 + nm) × 1000)`, `water = round1(0.73 × (100 − fat) + nw)`, `rel` = days before 12-07, noise cycling
`nk [0.2,−0.1,0.3,−0.2,0]`, `nf [0.1,−0.2,0.2,0,−0.1]`, `nm [0.05,−0.08,0,0.1,−0.04]`, `nw [0.2,−0.1,0,0.3,−0.2]`):
09-09 87.3 24.3 35076 55.5; 09-12 86.9 23.9 34969 55.5; 09-15 87.2 24.3 34986 55.3; 09-18 86.6 24.0 34982 55.8; 09-21
86.7 23.8 34975 55.4; 09-24 86.8 24.0 35013 55.7; 09-27 86.4 23.6 34905 55.7; 09-30 86.7 23.9 34969 55.6; 10-03 86.1
23.6 34964 56.1; 10-06 86.2 23.4 34955 55.7; 10-09 86.3 23.6 34995 56.0; 10-12 85.9 23.2 34885 56.0; 10-15 86.2 23.5
34950 55.8; 10-18 85.5 23.2 34902 56.4; 10-21 85.6 23.1 34848 55.9; 10-24 85.7 23.2 34933 56.3; 10-27 85.3 22.8 34821
56.3; 10-30 85.6 23.1 34888 56.1; 11-02 85.0 22.9 34834 56.6; 11-05 85.1 22.7 34825 56.2; 11-08 85.2 22.8 34910 56.6;
11-11 84.8 22.4 34797 56.5; 11-14 85.1 22.8 34820 56.4; 11-17 84.5 22.5 34808 56.9; 11-20 84.6 22.3 34799 56.5; 11-23
84.7 22.5 34841 56.8; 11-26 84.3 22.1 34725 56.8; 11-29 84.6 22.4 34794 56.6; 12-02 84.0 22.1 34781 57.2; 12-05 84.1 21.9
34772 56.8.

Slopes (kg/week, unrounded): dense w −0.233, f −0.209, l −0.039, m −0.013; no-water w −0.025, f −0.026, l −0.001,
m 0.009.

**Goal cases**: both set → PROFILE (owner-sparse, none); only Garmin → GARMIN (dense); neither → null (no-water,
one-day). **Owner-data scenario** (delegation.md "Rules"): owner-sparse reproduces both reported states: the UNCLEAR
block with few points, and a profile goal that differs from Garmin's. Before: the chart captions Garmin's goal and the
block has no charts. After: the caption shows the profile goal, and three charts with points only. Acceptance and the design review show both.

**Copies.** App: `mobile/shared/src/commonTest/fixtures/adr37-<name>.json`. Web reads `docs/adr/0037-fixtures/`
directly (as `frontend/tests/weight/composition.test.tsx` reads 0036). Screenshots: the lead adds `tools/fixtures/`
scenarios `weight-charts-owner-sparse` (profile from `food-capped` with `weightGoalKg` 90.0), `weight-charts-dense`
(profile from `food-capped` with `weightGoalKg` null), `weight-charts-no-water` (profile from `food-hold`), each
`GET_weight.json` a byte copy.

**ADR 0036 fixtures change too.** The four non-null `docs/adr/0036-fixtures/weight-composition-*.json` gain the four §3
keys (`waterPct` null: their inputs have no water). W1 regenerates them with `WeightCompositionJsonShapeTest`; the lead
re-copies `mobile/shared/src/commonTest/fixtures/adr36-*.json` and `tools/fixtures/weight-composition-*/GET_weight.json`
in ONE batched round after W1's review (delegation.md "Rules").

### 6. Every pinned `/api/weight` body (a REST body change is a fixture change; retro 029)
W1 runs **every** class below (backend: `grep -rl '/api/weight' backend/app/src/test` plus the goal pins):
- `app/weight/WeightEndToEndTest` (exact-key map incl. `composition`; `:124` `goalSource` GARMIN with no profile goal:
  stays), `app/week/WeekEndToEndTest` (`:419-432`, the test "Garmin's goal wins": rewrite to "the profile's goal stays
  when Garmin also has one"; rename it), `app/web/ManualWeightEndToEndTest`, `app/web/WeightCompositionJsonShapeTest`
  (exact composition keys `:178-180`: add the four), `app/web/CrossUserIsolationTest` (`:1003` expects Garmin 80.0, but A
  also has profile goal 79.0, `:2126`: becomes `"goalKg":79.0`, `"goalSource":"PROFILE"`; check every A target number in
  the class), `app/web/BodyTargetEndToEndTest`, `app/web/ManualEntriesLogPrivacyEndToEndTest`, new
  `app/web/WeightChartsJsonShapeTest`; core `weight/WeightTrendTest` (`:184-187` flips to PROFILE),
  `weight/WeightServiceCompositionTest`, `weight/BodyCompositionTest`, `weight/WeightSlopeTest`, `food/TargetServiceTest`,
  `planner/WeekViewServiceTest`, `planner/CoachCompositionContextTest`, `planner/CoachWeightContextTest`;
  `app/persistence/WeightPersistenceTest`, `WeightMultiUserTest`, `app/garmin/GarminClientDataSourceTest`;
  `garmin-stub` `StubWeightTest`, `StubDeterminismTest`; `BodyDataPrivacyEndToEndTest`, `DataMinimisationEndToEndTest`.
- Fixture copies: `docs/adr/0036-fixtures/*` (4 change), `docs/adr/0037-fixtures/*` (new),
  `mobile/shared/src/commonTest/fixtures/adr36-*` (4), `adr37-*` (new), `tools/fixtures/weight-composition-*/GET_weight.json`
  (4), `tools/fixtures/_base/GET_weight.json` (`goalSource` "GARMIN" with profile goal 80.0 in `_base/GET_coach_profile.json`:
  under G1 the server says "PROFILE"; the lead sets it in W0, same 80.0). Unchanged (composition null, goal pins fine):
  `docs/adr/0033-fixtures/weight-manual-points.json`, `adr33-weight-manual-points.json`, `adr21-weight.json`,
  `plan-weight.json`, the other `tools/fixtures/*/GET_weight.json`.
- Web tests that read weight bodies: `tests/weight/{composition,WeightView,TodayWeightRow}.test.tsx`,
  `tests/week/{fixtures.ts,planWeek.test.tsx,Settings.test.tsx}` (`:66` pins the old note with profile 80 and
  `goalSource` GARMIN, a state G1 no longer produces: W0 changes it to profile goal null + the new words),
  `tests/status/TodayGoal.test.tsx`, `tests/food/{Carbs,FoodTarget}.test.tsx`, `tests/nogarmin/Weight.test.tsx`.
- App tests: `shared` `PlanDecodeTest`, `CompositionTextTest`; `ui` `WeightCompositionUiTest`, `TodayGoalTest`,
  `NoGarmin{,Fix,Fix2}UiTest`; snapshots `WeightCompositionSnapshotTest`, `PlanSnapshotTest`, `NoGarminSnapshotTest`
  (run only under `:mobile-ui:snapshots`).

### 7. Words (NL / EN; signed off 2026-12-07 with D10-D13; W0 moves the rows into ADR 0036 §8 and ADR 0021 §10)
`{pct}`, `{lo}`, `{hi}` have one decimal (`formatNumber(x, 1)`); units join through the clients' no-break join (web
`joinUnit`, app `NBSP`), so "kg" never wraps alone. The en dash has no spaces.

| key | NL | EN | goes to |
|---|---|---|---|
| composition.water | Vocht {pct}% | Water {pct}% | ADR 0036 §8 |
| composition.chart.fat | Vet | Fat | ADR 0036 §8 |
| composition.chart.muscle | Spieren | Muscle | ADR 0036 §8 |
| composition.chart.water | Vocht | Water | ADR 0036 §8 |
| composition.chart.rangeKg | {lo}–{hi} kg | {lo}–{hi} kg | ADR 0036 §8 |
| composition.chart.rangePct | {lo}–{hi}% | {lo}–{hi}% | ADR 0036 §8 |
| profile.weightGoalGarmin | Je streefgewicht in Garmin is {kg} kg. Dat telt tot je hier zelf een streefgewicht invult. | Your goal weight in Garmin is {kg} kg. It counts until you enter your own here. | ADR 0021 §10 (replaces the row) |

Composed and spoken (ADR 0036 §9 is amended in place by W0):
| line | template | example (NL, `weight-charts-dense`) |
|---|---|---|
| water line (visible) | `{water}` alone; none when `waterPct` is null | Vocht 56,8% |
| spoken (web `ui-sr`, app merged TEXT node) | ADR 0036's `{sentence} {fat}[, {change}]. {muscle}[, {change}].` + ` {water}.` when `waterPct` is non-null | … Spieren 34,8 kg, blijft gelijk. Vocht 56,8%. |
| chart (visible, `aria-hidden` / no semantics) | title above, `{range}` caption under the plot, right | title "Vet", caption "18,4–21,2 kg" |
| empty state | a series with fewer than 2 values: that chart is left out, no words; `composition` null: no block | |

- **The charts have no spoken words.** They repeat what the readout lines say (the latest value and, with grip, the
  change), like `WeightMini`. The designer signs off this "no words" ruling.
- **Heading.** "Vet en spieren" stays (ADR 0036, signed off). The designer may propose "Vet, spieren en vocht" at
  sign-off; default: unchanged.
- Rounding: HALF_UP on the response value in both clients (ADR 0036 §9). The W2 and W3 tests use the same strings.

### 8. Safety invariants
- **S1 (ADR 0036 L1 holds).** Water, points and lines never feed a target or the expenditure estimate. The new
  `WeightSlope` fields are read only by `BodyComposition`. `WeightServiceCompositionTest` "composition never changes the
  weight slope, the expenditure estimate or the target (L1)" (`:64`) gets water in its readings and stays green.
- **S2 (the goal change DOES change targets, G5).** Proven by: `TargetServiceTest` new case "with both goals the
  profile goal sets protein and the goal-reached energy row" (profile 90, Garmin 93, LOSE, avg7 92: Garmin-first says
  reached and deficit 0; G1 says not reached and a deficit > 0; protein 162 g, not 167); `WeekViewServiceTest` new
  case (fuel `refKg` = the profile goal); `WeightTrendTest` (both set → PROFILE; only Garmin → GARMIN; neither → null);
  `WeekEndToEndTest` and `CrossUserIsolationTest` through the real stack. Revert check: swap the branches back in
  `WeightTrend.compute` → those tests fail (name each in the hand-back).
- **S3** No new value in a log: the two new response types are redacted; core logs nothing.
- **S4** A chart never draws a line the readout does not state (C5, C8); a test per client: UNCLEAR fixtures have no
  line element.
- **S5** Garmin stays read-only; V54 only adds a nullable column and backfills it from `raw`; no applied migration is
  edited.

### 9. Calibration check (lead, before the client briefs; an open ruling until done)
On the owner's data (local container `garmincoach-postgres-1` or the server, read-only SELECTs, counts and spreads only):
1. `bodyWater`: count present, min, max. All between 30 and 75 → percent, as ruled. Else stop and report.
2. Day-to-day water SD (weigh-ins ≤ 3 days apart). If above 0.5 %-points, set the Vocht minimum span (C11) to 4 × SD
   rounded up to 0.5 and amend C11; else keep 2.0.
3. Composition days in the last 90 and 28 days, and the span: if the owner's 28-day window has ≥ 4 days over ≥ 14 days
   (so UNCLEAR is from scatter or disagreeing lines, not sparseness), add that to the owner-sparse row's note; the
   fixture still shows the reported state (UNCLEAR, points only).

### 10. Tests per layer
- **core**: `WeightTrendTest` (G1, three cases); `WeightSlopeTest` (`firstDay`/`interceptKg` set on a line, null on each
  SPARSE return; the existing cases unchanged); `BodyCompositionTest` (points: every composition day oldest first, water
  from the same reading, a null water kept; `waterPct` of the latest day; lines non-null iff the change is non-null;
  `fromKg`/`toKg` from intercept and slope; `(toKg − fromKg) / days × 7` = the unrounded change); `TargetServiceTest`
  and `WeekViewServiceTest` (S2); `CoachCompositionContextTest` (the composition keys are exactly ADR 0036 §6's: no
  water, points or lines); `WeightServiceCompositionTest` (S1 with water).
- **app (backend)**: `WeightChartsJsonShapeTest` (strict, writes/compares `docs/adr/0037-fixtures/*` from the §5 inputs
  through the real controller); `WeightCompositionJsonShapeTest` (regenerates 0036, exact keys); new
  `WeightBodyWaterMigrationTest` (Flyway `target("53")` as `EnergyLowPushMigrationTest.kt:27`, rows with a numeric,
  absent, null and string `bodyWater`, then migrate: numeric → the column, the rest null); `WeightPersistenceTest` (the
  upsert writes and updates `body_water_pct`; `JdbcWeightQueries` reads it; manual rows null);
  `GarminClientDataSourceTest` (`bodyWater` 55.2 from `weight-range.json` mapped); the §6 classes green;
  `StubWeightTest` (C3).
- **web** (Vitest): `tests/weight/compositionCharts.test.tsx` (new; per 0037 fixture: which charts exist, dot counts,
  line present only for dense and no-water, now mark, captions as exact strings, the charts after the last readout line
  and before the foot inside `section.gw-comp`, `aria-hidden`); `tests/lib/compositionChart.test.ts` (new; the y-domain
  with the minimum span, thinning, caption omitted when equal); `tests/weight/composition.test.tsx` (water line and the
  spoken text; no-water has neither); `tests/weight/WeightView.test.tsx` (owner-sparse: the mini's caption "doel 90");
  `tests/week/Settings.test.tsx` (the note only without a profile goal, new words); the parity tests
  (`compositionWordsParity`, `weekWordsParity`, `appWordsParity`, `onboardingWordsParity`).
- **app**: `shared` `CompositionChartTest` (new, commonTest; the same numbers and captions as web, string for string),
  `CompositionTextTest` (water line, spoken), `PlanDecodeTest` (an old composition without the four keys parses to
  `points` empty and nulls; the 0037 fixtures parse), `CompositionWordsParityTest`, `OnboardingWordsParityTest`; `ui`
  `WeightCompositionUiTest` (charts node and each chart tag per fixture, none for one-day and none; the charts node has
  no content description in the merged tree; the TEXT node's spoken text includes the water line; placement by bounds:
  charts below TEXT and above FOOT); `:mobile-ui:snapshots` `WeightCompositionSnapshotTest` (owner-sparse, dense,
  no-water; phone and iPad; standard and the largest text size the existing weight snapshots use).

### 11. Tasks
- **W0 (lead, after the design sign-off of §4 and §7, before the client briefs).** §9 calibration. Move the §7 rows into
  ADR 0036 §8 (a line under the table: "rows composition.water, composition.chart.* added by ADR 0037") and the
  templates into ADR 0036 §9 in place; rewrite the ADR 0021 §10 `profile.weightGoalGarmin` row ("ADR 0037 G3 replaces
  this row"). Run `node tools/words.mjs docs/adr/0036-body-composition-weight.md --section 8 --web frontend/lib/i18n
  --web-file composition --app mobile/shared/src/commonMain/kotlin/dev/opencoach/mobile/i18n/CompositionDict.kt` and
  `node tools/words.mjs docs/adr/0021-week-planner-coach.md --section 10 --web frontend/lib/i18n --web-file week --app
  mobile/shared/src/commonMain/kotlin/dev/opencoach/mobile/i18n/PlanDict.kt`. Update `frontend/tests/week/Settings.test.tsx:66`
  (state + words) and `tools/fixtures/_base/GET_weight.json` `goalSource`. Run the parity tests of both clients. Commit.
- **W1 backend** (`backend-implementer`):
  - `core/weight/{WeightTrend.kt, WeightService.kt, WeightSlope.kt, BodyComposition.kt}`, `core/port/WeightQueries.kt`,
    `core/model/Wellness.kt`
  - `app/persistence/{JdbcWeightQueries.kt, JdbcWellnessRepository.kt}`, `app/garmin/GarminClientDataSource.kt`,
    `app/web/WeightResponse.kt`, `app/src/main/resources/db/migration/V54__weight_body_water.sql` (new)
  - `garmin-stub/src/main/kotlin/dev/opencoach/stub/Weights.kt`
  - the core and backend tests of §10 and every class of §6; writes `docs/adr/0036-fixtures/*` and
    `docs/adr/0037-fixtures/*` (the only docs it writes)
- **W2 web** (`frontend-implementer`, after W1 is reviewed and the fixtures re-copied):
  - `lib/api.ts` (types), `lib/composition.ts` (water line, spoken), `lib/compositionChart.ts` (new),
    `components/weight/CompositionCharts.tsx` (new), `components/weight/WeightView.tsx`, `components/weight/weight.css`
  - `components/settings/CoachSettings.tsx` needs no code change (G2); its test changed in W0
  - the web tests of §10
- **W3 app** (`mobile-implementer`, after W1 is reviewed; after or beside W2 under the machine-resource rule; module
  `:mobile-ui`, dir `mobile/ui/`):
  - `shared/src/commonMain/kotlin/dev/opencoach/mobile/api/PlanDto.kt`, `shared/.../text/CompositionText.kt`,
    `shared/.../text/CompositionChart.kt` (new)
  - `ui/src/commonMain/kotlin/dev/opencoach/mobile/ui/screens/today/{WeightComposition.kt, WeightCompositionCharts.kt (new)}`
  - `shared/src/commonTest/fixtures/adr37-*.json` (copies) and the app tests of §10
- **Design review** (`ui-ux-designer`) on W2 and W3 with owner-sparse before and after, dense and no-water. After main:
  install and launch on the owner's paired iPhones (CLAUDE.md "Definition of done").

## Consequences
- Gewicht shows where each part has been over 90 days, also when the verdict is unclear; the line appears only when the
  page can say the change.
- One weight goal everywhere: the one the person set in the app. A Garmin goal still counts for someone who never set
  one. Targets of people with two different goals move to the app's goal (G5).
- `weight_entry` has a parsed `body_water_pct`; `WeightSlope` exposes its line's level.
- `GET /api/weight` grows by four keys inside `composition`; every pinned body is named in §6.

## Rejected
- **A 7-day average line** for the parts: missing for sparse weighers, judged nowhere (C8).
- **A water trend and its own grip**: no calibration; nothing in the words claims a water change.
- **Per-point fields on `points[]`** (top-level weight points): the weight point is the day's winning reading, which may be
  manual or a later reading without composition (ADR 0036 §2); the composition day is picked separately. A separate list
  inside `composition` keeps both rules intact and keeps `composition: null` meaning "no charts".
- **`raw->>'bodyWater'` in the read query**: against the parsed-columns convention.
- **A `garminGoalKg` field** to keep showing Garmin's goal next to a profile goal: it no longer counts (G1), and one more
  top-level key would touch every pinned body again.
- **Bone mass, BMI, fat % charts**: not asked; fat % stays in the readout line.
- **Colour by direction or verdict**: praise or blame (ADR 0036).

## Open questions for the owner (defaults apply without an answer)
1. A Vocht readout line ("Vocht 56,8%") is added next to the chart, since the % appears nowhere else. Default: yes.
2. Garmin's goal disappears from the settings page once you set your own. Default: yes (it no longer counts).
3. The heading stays "Vet en spieren" with a Vocht chart under it. Default: yes, unless the designer proposes otherwise.

## Amendments
- K1 (lead, §9 calibration, 2026-12-07). Done from the owner's local copy read earlier today (the newest weigh-ins
  of about two months; read-only SELECT on `garmincoach-postgres-1`, values not recorded here): `bodyWater` present on
  every weigh-in that carries fat and muscle, all well inside 30-75 → percent, as ruled (1). The largest step between
  neighbouring weigh-ins is below 1 %-point and the whole 2-month range spans under 2 %-points, so the day-to-day SD is
  well under 0.5: the Vocht minimum span stays 2.0 (C11; 2). Item 3 could not be re-run (Docker down, the server DB is
  not readable from this session); the owner's live page shows UNCLEAR with sparse weigh-ins (screenshot 2026-12-07,
  "Nog te weinig weegmomenten voor een trend" on the weight trend too), which is the owner-sparse fixture's state.
- Design sign-off 2026-12-07 (ui-ux-designer, signed off with changes; applied by the lead): D10 (must) Vet and Spieren
  share one kg-per-height scale (C11; tests: `tests/lib/compositionChart.test.ts` and the app `CompositionChartTest`
  assert equal Vet and Spieren y-spans, and the dense fixture's muscle chart is not stretched to its own range); D11
  vertical inset 6 (C11); D12 caption never wraps (C14); D13 web title/caption are HTML with the named tokens (C12);
  the `profile.weightGoalGarmin` row names the action ("tot je hier zelf een streefgewicht invult"). Everything else in
  §4 and §7 signed off as written, incl. "the charts have no spoken words" and the heading "Vet en spieren".
- K2 (owner defaults, 2026-12-07): the three open questions take their defaults (Vocht readout line yes; Garmin's goal
  leaves settings once a profile goal exists; heading unchanged unless the designer proposes otherwise).
- D14 (design review of W2/W3, 2026-12-07; applied by the lead): the gap between two charts is 12 (web `--sp-3`, app
  12 dp), not 8, so a range caption reads as its own chart's and not the next title's (C12). The app caption is regular
  weight under the 560 title, as on web (D13).
