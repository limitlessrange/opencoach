# ADR 0036: Body composition on Gewicht (where the weight change sits)

Status: **Proposed** (architect, 2026-12-07). The owner approved the scope (2026-12-07). The words table (§8, §9) is
**pending design sign-off**. Builds on ADR 0021 (weight page, `GET /api/weight`), ADR 0022 F23/F24 (direction, the
28-day slope and its grip) and ADR 0033 §5.3 (manual weigh-ins). Fixtures: `docs/adr/0036-fixtures/`.

## Context
The owner (2026-12-07, paraphrased) asked that weight take all the measurements into account: a gain always looks bad,
but Garmin logs much more, and a scale can show muscle going up with a little water and fat while the total rises. Is
that good or bad? Gewicht now shows only the total: the latest kg, the 28-day change per week and the distance to
the goal (`frontend/lib/planWeek.ts:284-298`, `mobile/shared/.../text/PlanText.kt:557-593`). A rise reads the same
whether it is fat or not.

Facts about the current code and data (each one checked):
- **Stored already.** `weight_entry` has `body_fat_pct` and `muscle_mass` (`V14__weight.sql:15-16`). The adapter stores
  Garmin's `bodyFat` as it is and `muscleMass` as it is (`app/garmin/GarminClientDataSource.kt:274-275`); only `weight`
  is turned from grams into kg (`:264-265`, deviation D8, `agent-os/standards/garmin/spec-deviations.md:24`). The core
  record keeps both (`core/model/Wellness.kt:181,188-189`).
- **Not read yet.** The read port has only `weightKg` (`core/port/WeightQueries.kt:14`). Its JDBC side selects
  `weight_kg` from `weight_entry` and from `manual_weigh_in` only (`app/persistence/JdbcWeightQueries.kt:18-25,48-53`).
- **The muscle unit is grams.** The spec gives no unit: `muscleMass` is an `int32` described as "Muscle mass
  measurement." (`backend/garmin-client/src/main/openapi/garmin-personal-api.json` `muscleMass`,
  `docs/garmin/personal-api-schemas.txt:1337`). V14 and V19 say "stored as reported, unit unverified"
  (`V14__weight.sql:8`, `V19__weight_grams_to_kg.sql:4`). The owner's local data (container `garmincoach-postgres-1`,
  read-only SELECTs on 2026-12-07) has 68 rows. 67 have both `body_fat_pct` and `muscle_mass`, and in all 67 the muscle
  value divided by 1000 is between 30 % and 50 % of `weight_kg`. Read as kg it would be about 1000 times the body weight.
  So the unit is **grams**. The app test fixture agrees (`app/src/test/resources/garmin/weight-range.json:10`:
  `muscleMass` 39000 next to `weight` 84900 g). All 67 `body_fat_pct` values lie between 5 and 60, so they are a
  percentage. This is not a spec deviation (the spec names no unit), so `spec-deviations.md` gets no entry.
- **What else is reported.** `bodyWater` is in 67/68 raw rows. `visceralFat` and `metabolicAge` are present as keys but
  null in 68/68. `boneMass` is in the raw JSON.
- **The stub is unrealistic.** `garmin-stub/.../Weights.kt:52-53,110-111` sends a constant `bodyFat` 19.5 and a constant
  `muscleMass` 38. In grams, 38 is 38 g (§10).
- **The local DB is a stale copy**: Flyway V33, last reading 2026-11-30. The server's newer data was not checked.

## Decision

### 1. Lead rulings (fixed)
- **L1** The adaptive expenditure estimate keeps 7,700 kcal/kg on the **total** weight. `WeightSlope.kt:49`
  (`KCAL_PER_KG`), `WeightSlopes.before` (`:53-54`) and `TargetCalculator.KCAL_PER_KG` (`core/food/TargetCalculator.kt:89`)
  do not change. Composition never feeds a target.
- **L2** Only the 28-day trend is judged, never two single weigh-ins. The words say once, plainly, that a scale's
  muscle reading follows body water (`composition.note`, §8). No "metabolic age" and no visceral fat: the owner's scale
  does not report them (see Context).
- **L3** Short-term explanations (a jump after hard training, carbohydrates, salt or poor sleep) are out of scope. They
  are deferred in `docs/next-levels.md`.
- **L4** Manual weigh-ins carry no composition (`manual_weigh_in` has no such columns). Only Garmin readings with both
  `body_fat_pct` and `muscle_mass` count for composition.
- **L5** No migration. Muscle is `muscle_mass / 1000` kg (grams, see Context). Bone stays in `raw` only. Body water
  gets the column `body_water_pct` (V54); ADR 0037 C1 replaces L5 for body water.

### 2. Domain (core, `core/weight/`)
**Port.** `WeightReading` (`core/port/WeightQueries.kt:14`) gets two nullable fields with defaults, so every existing
caller and fake still compiles:
`data class WeightReading(timestamp, date, weightKg, source = GARMIN, val fatPct: Double? = null, val muscleGrams: Double? = null)`.
`JdbcWeightQueries.readings` and `latest` select `body_fat_pct, muscle_mass` from `weight_entry` and
`NULL, NULL` from `manual_weigh_in`. No new query and no new port method.

**Composition day.** For each calendar date, take the **latest GARMIN reading of that date with both `fatPct` and
`muscleGrams` non-null**. This is picked separately from `WeightTrend.dailyReadings` (`WeightTrend.kt:91-95`), so a later
weigh-in without composition on the same day does not hide an earlier one with it. On a composition day:
- weight `w` = that reading's `weightKg`
- fat mass `fat = w × fatPct / 100`
- lean mass `lean = w − fat` (everything that is not fat: muscle, water, bone)
- muscle `muscle = muscleGrams / 1000`

All four come from the **same** reading, so fat + lean = weight on every day.

**New file `core/weight/BodyComposition.kt`** (pure, no I/O):
```kotlin
enum class CompositionVerdict { GAIN_MOSTLY_LEAN, GAIN_MIXED, GAIN_MOSTLY_FAT, LOSS_MOSTLY_FAT, LOSS_MIXED, LOSS_MOSTLY_LEAN,
                                STEADY, STEADY_FAT_DOWN, STEADY_FAT_UP, UNCLEAR }
enum class CompositionCourse { FITS, PARTLY, DIFFERS }
data class Composition(
    val latestDate: LocalDate, val fatKg: Double, val fatPct: Double, val muscleKg: Double,   // the latest composition day
    val fatChangePerWeekKg: Double?, val leanChangePerWeekKg: Double?, val muscleChangePerWeekKg: Double?, // null unless verdict != UNCLEAR
    val verdict: CompositionVerdict, val course: CompositionCourse?,                          // course null: UNCLEAR or no direction
)
object BodyComposition {
    fun compute(readings: List<WeightReading>, today: LocalDate, direction: WeightDirection?): Composition?
    fun course(verdict: CompositionVerdict, direction: WeightDirection?): CompositionCourse?   // the §4 table
}
```
- `compute` returns null when there is no composition day in the last `WeightTrend.POINT_DAYS` (90) days up to `today`
  (`WeightTrend.kt:32,57`). The readings `WeightService` already loads cover that window (`WeightTrend.earliestNeeded`,
  `:39-40`). Readings after `today` are ignored.
- `WeightTrendResult` (`WeightTrend.kt:12-28`) gets `val composition: Composition? = null`. `WeightTrend.compute` does
  not change.
- `WeightService` (`WeightService.kt:12-26`) gets `private val direction: (UserId) -> WeightDirection? = { null }`, after
  `profileGoalKg`. `trend()` sets `composition = BodyComposition.compute(readings, today, direction(userId))`.
  `WeightConfiguration` (`app/config/WeightConfiguration.kt:18-19`) passes `{ profiles.find(it)?.weightDirection }`
  (`core/planner/CoachProfile.kt:43`). `core.weight` importing `core.planner.WeightDirection` matches
  `core/food/TargetCalculator.kt:4`.

**Slopes.** These reuse the Theil-Sen line and grip of `WeightSlopes.of` (`WeightSlope.kt:61-89`) over
`WeightSlopes.through` (today and the 27 days before it, `:57-58`). Each series is the composition days' values in that
window. `of` gets two parameters with defaults that keep weight exactly as it is today:
`of(daily, from, to, sigmaFloorKg: Double = SIGMA_FLOOR_KG, maxSeKgPerWeek: Double? = null)`. With `null`, the existing
test `KCAL_PER_KG * se > NOISY_ABOVE_KCAL_PER_DAY` (`:80`) stays word for word. Otherwise "wide" means
`se * 7 > maxSeKgPerWeek`. `through` gets the same two defaulted parameters.

| Series | Values | `sigmaFloorKg` | `maxSeKgPerWeek` | Used for |
|---|---|---|---|---|
| weight of the composition days | `w` | 0.6 (as weight) | null (weight's kcal rule) | steady or moving, sign |
| fat | `fat` | **0.3** | **0.16** | the verdict, `fatChangePerWeekKg` |
| lean | `lean` | 0.6 | null | the share (§3), coach only; its grip is not judged |
| muscle | `muscle` | **0.15** | **0.16** | `muscleChangePerWeekKg` |

How the floors and the limit were chosen, from the owner's data (spreads only; 68 windows of 28 days, one ending on
each weigh-in date):
- The median residual SD around the Theil-Sen line is 0.62 kg for weight, 0.28 kg for fat mass and 0.15 kg for muscle.
  The 90th percentile is 0.87 / 0.39 / 0.21 kg.
- Day-to-day differences (weigh-ins at most 3 days apart, n = 41) have an SD of 0.83 kg for weight, 0.42 kg for fat and
  0.20 kg for muscle.
- So each floor is set at that component's median residual SD. Weight's own 0.6 floor sits at its median too.
- The weight rule `7700 × se ≤ 350` means se ≤ 0.318 kg/week. The components get half of that, 0.16 kg/week, because
  their changes are smaller. The owner's median component se is 0.10-0.12 kg/week for fat and 0.08-0.09 for muscle, so
  a normal window has grip and a sparse or noisy one does not.

The weight trend shown on the page (`changePerWeekKg`, all days including manual ones, `WeightTrend.kt:74`) is
unchanged. The verdict uses the weight of the composition days only, so that fat and lean add up to it.

### 3. The verdict (exact rules, checked in this order)
All slopes are in kg per week (`kgPerDay × 7`) and compared **unrounded**. `BAND = 0.1` is the steady threshold the
clients already use for weight (`PlanText.kt:563`, `frontend/lib/planWeek.ts:288`). `w`, `f`, `l` are the slopes of
weight (composition days), fat and lean.
1. **UNCLEAR** unless the grip of the weight series, the fat series and the muscle series is `WeightGrip.OK`. This
   covers fewer than 4 composition days in the 28 days, a span under 14 days, and scatter beyond the limit. With
   UNCLEAR, all three `*ChangePerWeekKg` values are null.
2. **Steady weight**, `|w| < BAND`:
   - `f ≥ +BAND` → **STEADY_FAT_UP** (recomposition the wrong way)
   - `f ≤ −BAND` → **STEADY_FAT_DOWN**
   - otherwise **STEADY**
3. **Moving weight.** Let `d = f + l`. If `|d| < BAND` or the sign of `d` differs from the sign of `w`, the verdict is
   **UNCLEAR**: the two lines do not agree. Otherwise the fat share is `s = f / d`:
   - `s ≥ 0.75` → `*_MOSTLY_FAT`. This includes `s > 1`, where lean mass moves the other way.
   - `s ≤ 0.25` → `*_MOSTLY_LEAN`. This includes `s < 0`, where fat moves the other way.
   - otherwise `*_MIXED`.
   The prefix is `GAIN_` when `w > 0` and `LOSS_` when `w < 0`.

On the owner's 68 windows this gives: GAIN_MIXED 5, GAIN_MOSTLY_LEAN 5, GAIN_MOSTLY_FAT 0, LOSS_MIXED 19, LOSS_MOSTLY_FAT
2, LOSS_MOSTLY_LEAN 4, STEADY 7, STEADY_FAT_UP 2, UNCLEAR 24 (20 on grip, 4 on sign). The steady-weight case with fat up
and lean down is really in the data, so it has its own code. No window says "mostly fat" for a gain.

**Code-set consumers** (new types, no value is added to an existing set; `WeightGrip` is reused unchanged): backend
`WeightResponse` (§5), `CoachContext.toMap` and `ChatTools.weightTrend` (§6); web `frontend/lib/composition.ts`
`compositionWords` (new); app `mobile/shared/.../text/CompositionText.kt` `CompositionText.view` (new). No push, receipt,
count or Week/Today row reads them. `WeightRow`/`WeightMini` stay as they are.

### 4. Course: how the verdict reads per direction
Direction comes from `WeightDirection` (`core/planner/WeightDirection.kt:8-12`). `null` means not chosen, and then there
is no course. The idea: **FITS** when the weight moves the way of the goal *and* the change sits where the goal wants it
(LOSE: not mostly lean; HOLD: fat not rising; GAIN: not mostly fat). **PARTLY** when only one of the two holds.
**DIFFERS** when neither holds. UNCLEAR always gives no course.

| verdict | LOSE | HOLD | GAIN | null |
|---|---|---|---|---|
| GAIN_MOSTLY_LEAN | DIFFERS | PARTLY | **FITS** | - |
| GAIN_MIXED | DIFFERS | DIFFERS | **FITS** | - |
| GAIN_MOSTLY_FAT | DIFFERS | DIFFERS | PARTLY | - |
| LOSS_MOSTLY_FAT | **FITS** | PARTLY | DIFFERS | - |
| LOSS_MIXED | **FITS** | PARTLY | DIFFERS | - |
| LOSS_MOSTLY_LEAN | PARTLY | PARTLY | DIFFERS | - |
| STEADY | DIFFERS | **FITS** | DIFFERS | - |
| STEADY_FAT_DOWN | PARTLY | **FITS** | PARTLY | - |
| STEADY_FAT_UP | DIFFERS | PARTLY | DIFFERS | - |
| UNCLEAR | - | - | - | - |

Gaining with GAIN and mostly lean is FITS ("on course"). The words (§8) never praise or blame. FITS and PARTLY say "Dat
past (deels) bij …". DIFFERS only states the goal ("Je doel is afvallen."). No colour carries the verdict: no red, no
green, no warning ink.

### 5. REST: `GET /api/weight` (and the PUT that answers its body)
`WeightResponse` (`app/web/WeightResponse.kt:13-26`) gains one last property, `composition`, which is an object or an
explicit `null`. No other field changes. ADR 0037 §3 adds `waterPct`, `points`, `fatLine`, `muscleLine` after `course`. Every number goes through `kg2()` (`:46`, two decimals, HALF_UP).

```
"composition" : null | {
  "latestDate" : "YYYY-MM-DD",          // date of the latest composition day (may be older than latestDate)
  "fatKg" : number,                      // that day's fat mass, kg2
  "fatPct" : number,                     // that day's body fat %, kg2 (two decimals, as stored)
  "muscleKg" : number,                   // that day's muscle_mass / 1000, kg2
  "fatChangePerWeekKg" : number | null,  // §2 fat slope × 7, kg2; null when verdict = UNCLEAR
  "muscleChangePerWeekKg" : number | null,
  "verdict" : "GAIN_MOSTLY_LEAN" | "GAIN_MIXED" | "GAIN_MOSTLY_FAT" | "LOSS_MOSTLY_FAT" | "LOSS_MIXED" | "LOSS_MOSTLY_LEAN" | "STEADY" | "STEADY_FAT_DOWN" | "STEADY_FAT_UP" | "UNCLEAR",
  "course" : "FITS" | "PARTLY" | "DIFFERS" | null
}
```
- `composition` is null when there was no composition day in the last 90 days: manual-only, an old scale, a scale
  without fat/muscle, or nothing at all.
- The lean slope is **not** in REST. The clients do not show it; the coach gets it (§6).
- The new type is `WeightCompositionResponse`. Like the others it overrides `toString()` to print no value
  (`"WeightCompositionResponse(redacted)"`; ADR 0033 E28, compare `WeightResponse.kt:25`).
- The clients read only these fields. Web `Weight` in `frontend/lib/api.ts` gets `composition: WeightComposition | null`.
  App `WeightResponse` (`mobile/shared/.../api/PlanDto.kt:84-94`) gets `val composition: WeightComposition? = null`, so
  an older server still parses. Unknown verdict or course strings: the web shows no composition block, and the app's
  enum parse falls back to the same.

### 6. Coach
- `WeightFacts` (`core/planner/CoachContext.kt:53`) gets `val composition: Composition? = null`. `PlannerContexts`
  (`PlannerContexts.kt:139`) passes `trend.composition`.
- `CoachContext.toMap` (`CoachContext.kt:119`) and `ChatTools.weightTrend` (`ChatTools.kt:326-328`) add the key
  **`composition`** inside `weight` **only when it is non-null**:
  `{"latestDate", "fatKg", "fatPct", "muscleKg", "fatChangePerWeekKg", "leanChangePerWeekKg", "muscleChangePerWeekKg", "verdict", "course"}`.
  Numbers are rounded in core to two decimals (`Math.round(x * 100) / 100.0`). The codes use their enum names.
  `weightDirection` is already in the context (`:132`).
- With WEIGHT off, `map.remove("weight")` (`CoachContext.kt:178-180`) drops the key too. No extra rule is needed.
- The tool description (`ChatTools.kt:747`) becomes: "The weight: latest, 7-day average, change per week, goal, and
  where the 28-day change sits (fat or lean mass)."
- **Prompt.** A new `PlannerPrompts.COMPOSITION_RULE`, appended to the chat system prompt next to `FEEL_RULE`
  (`CoachChatService.kt:616`) and to the daily note's (`DailyNoteService.kt:249`):
  "When weight.composition is in the context, read a weight change through it: verdict says where the 28-day change sits
  (fat or lean mass, lean = everything that is not fat) and course whether that fits the person's weightDirection. A
  gain that is mostly lean is not fat gain; say so plainly, without praise or blame. Never compare two single
  weigh-ins. A scale's muscle reading follows body water: after strength training or carbohydrates water reads as
  muscle. Do not mention metabolic age or visceral fat. In Dutch, say 'spieren en vocht', never 'vetvrije massa'." (D9)
  The week planner and adjuster do not get it: they write no
  weight text.
- **Forbidden-word grep** (delegation.md "Rules"). The new names are `composition`, `latestDate`, `fatKg`, `fatPct`,
  `muscleKg`, `fatChangePerWeekKg`, `leanChangePerWeekKg`, `muscleChangePerWeekKg`, `verdict`, `course`, the ten verdict
  codes and `FITS|PARTLY|DIFFERS`. They were checked against:
  - `BodyDataPrivacyEndToEndTest.kt:135-137` (`FEMALE`, `HEAVY`, `LYING`, `heightCm`, `birthYear`, `height_cm`,
    `birth_year`, `body_profile`, `"sex"`, `"activity"`, and the numbers `\b187\b`, `\b1953\b`)
  - `DataMinimisationEndToEndTest.kt:325-330` (incl. `"typeKey"`, `"trainingLoad"`, `"activityId"`, `alcohol_g`,
    `ALCOHOL_SENTINEL` `23.7`)
  - `ManualEntriesLogPrivacyEndToEndTest.kt:106` (`87.3`, `286.45`, `86.9`, `85.7`, `84.6`) and `:134` (titles)

  **No name contains any of them.** Values:
  - BodyData seeds one weigh-in without composition (`BodyDataPrivacyEndToEndTest.kt:99`), so there is no key.
  - DataMinimisation reads the WireMock `weight-range.json` (`GarminStubs.kt:33`; fat 20.1/19.8 %, muscle 39000/38900 g).
    Its composition values (fatKg 16.69, fatPct 19.8, muscleKg 38.9 for the latest reading) do not contain `23.7`. If
    the backend task changes that fixture, re-check.
  - ManualEntriesLog weighs in manually only, so `composition` is null. The new nested `toString` is redacted (§5).

### 7. Layout (web and app)
- **Where.** A composition block on Gewicht only, after the readout group and after the source/manual parts. Web:
  in `WeightView.tsx` after `<OwnWeights …/>` (`:201`) and before the `saved` notice (`:202`), so it comes before
  the goal/pace/weigh-day doors (`:207`). App: in `WeightPage.kt` after
  `WeightResultLine(env.manual, connectedSlot = false)` (`:107`) and before the `profile.saved` `ResultLine` (`:108`).
  For a CONNECTED person (no form) it sits right under the trend, the goal and the mini chart, with only the one source
  line in between.
- **What, top to bottom**:
  1. section heading `composition.head` (web `h2.ft-sechead` as "De laatste 8 weken", `WeightView.tsx:213`; app
     `Gc.type.takeaway` in ink with `semantics { heading() }`, as the "De laatste 8 weken" heading in
     `screens/food/FoodTarget.kt:352`). Web wraps the block in `<section aria-labelledby="gw-comp-h">` with
     `<h2 id="gw-comp-h" className="ft-sechead">`, like `gw-hist`. App: the heading is its own node with `heading()`,
     outside the merged node (D6).
  2. one sentence paragraph `{verdict}[ {course}]` (web `gw-sent` style, numbers not bolded: there are none)
  3. the fat line and the muscle line, `{part} · {change}`, each its own line in the `gw-sent` size, ink colour (not
     ink2), not bold, tabular numerals (`num`); app the same style as the weight row's sentence. Top padding 16.dp on
     the app, as `OwnWeightList` (D7).
  4. the foot `[{measured} ]{composition.note}`, `{measured}` when `composition.latestDate` ≠ `latestDate`, in the
     source line's size and ink (`gw-source`, `weight.css:8`; app `Foot`); readable text, not in the spoken text (D5).
- **When not drawn.** Composition null: no block, no heading, the page is exactly as today. With UNCLEAR: heading,
  verdict sentence, both lines with the value only (no change part; D1), and the note. There is no course sentence.
- **Loading and error** come from the one weight read: no own skeleton and no own error.
- **Chart.** `WeightMini`/`HistoryChart` do not change. Three small charts (Vet, Spieren, Vocht) go inside this block,
  after the readout lines and before the foot: ADR 0037 §4 (C7-C14) replaces "no change this round".
- **No control is added**, so there is no focus table (a readout only). Screen readers: web keeps the existing pattern
  (`<p className="ui-sr">` spoken text plus `aria-hidden` visible lines, `WeightView.tsx:117-128`). The app merges the
  sentence and the two lines into one semantics node with the spoken text (§9). The heading and the foot stay separate
  nodes.
- **Neutral ink.** All text in the existing ink tokens. Verdict and course change no colour, icon or weight.

### 8. Words (NL / EN; pending design sign-off; clients copy verbatim; parity tests parse this table and fail when it is missing)
`{kg}` has one decimal (`formatNumber(x, 1)`), followed by the unit through the clients' existing no-break joining
(web `joinUnit`, app `NBSP`). `{pct}` has one decimal. `{change}` is a `composition.change.*` value. `{date}` is the
short day of `weight.latest` (web `shortDay`, app `formatDayShort`). The change word uses the response value: `null` →
no change part (the line is `{part}` alone; D1); `|x| < 0.1` → `steady`; `x < 0` → `down` with `{kg}` = `|x|`; else `up`.
Design sign-off (2026-12-07, D1-D8 in "Amendments"): signed off with the rows below.

| key | NL | EN |
|---|---|---|
| composition.head | Vet en spieren | Fat and muscle |
| composition.verdict.GAIN_MOSTLY_LEAN | Wat je aankomt, is vooral spieren en vocht. | What you're gaining is mostly muscle and water. |
| composition.verdict.GAIN_MIXED | Wat je aankomt, is deels vet en deels spieren en vocht. | What you're gaining is partly fat, partly muscle and water. |
| composition.verdict.GAIN_MOSTLY_FAT | Wat je aankomt, is vooral vet. | What you're gaining is mostly fat. |
| composition.verdict.LOSS_MOSTLY_FAT | Wat je afvalt, is vooral vet. | What you're losing is mostly fat. |
| composition.verdict.LOSS_MIXED | Wat je afvalt, is deels vet en deels spieren en vocht. | What you're losing is partly fat, partly muscle and water. |
| composition.verdict.LOSS_MOSTLY_LEAN | Wat je afvalt, is vooral spieren en vocht. | What you're losing is mostly muscle and water. |
| composition.verdict.STEADY | Vet, spieren en vocht blijven gelijk. | Fat, muscle and water are holding steady. |
| composition.verdict.STEADY_NO_WATER | Vet en spieren blijven gelijk. | Fat and muscle are holding steady. |
| composition.verdict.STEADY_FAT_DOWN | Je gewicht blijft gelijk, maar vet daalt en spieren en vocht stijgen. | Your weight is steady, but fat is going down and muscle and water are going up. |
| composition.verdict.STEADY_FAT_UP | Je gewicht blijft gelijk, maar vet stijgt en spieren en vocht dalen. | Your weight is steady, but fat is going up and muscle and water are going down. |
| composition.verdict.UNCLEAR | Nog niet te zien hoe vet en spieren veranderen. | It's not clear yet how fat and muscle are changing. |
| composition.course.FITS.LOSE | Dat past bij afvallen. | That fits losing weight. |
| composition.course.FITS.HOLD | Dat past bij gewicht houden. | That fits maintaining your weight. |
| composition.course.FITS.GAIN | Dat past bij aankomen. | That fits gaining weight. |
| composition.course.PARTLY.LOSE | Dat past deels bij afvallen. | That partly fits losing weight. |
| composition.course.PARTLY.HOLD | Dat past deels bij gewicht houden. | That partly fits maintaining your weight. |
| composition.course.PARTLY.GAIN | Dat past deels bij aankomen. | That partly fits gaining weight. |
| composition.course.DIFFERS.LOSE | Dat past niet bij afvallen. | That doesn't fit losing weight. |
| composition.course.DIFFERS.HOLD | Dat past niet bij gewicht houden. | That doesn't fit maintaining your weight. |
| composition.course.DIFFERS.GAIN | Dat past niet bij aankomen. | That doesn't fit gaining weight. |
| composition.fat | Vet {kg} kg ({pct}%) | Fat {kg} kg ({pct}%) |
| composition.muscle | Spieren {kg} kg | Muscle {kg} kg |
| composition.change.up | stijgt {kg} kg per week | up {kg} kg per week |
| composition.change.down | daalt {kg} kg per week | down {kg} kg per week |
| composition.change.steady | blijft gelijk | holding steady |
| composition.note | Je weegschaal schat spieren via het vocht in je lichaam. Na krachttraining of veel koolhydraten telt extra vocht even als spier mee. Daarom kijken we naar de laatste 4 weken, niet naar één weegmoment. | Your scale estimates muscle from the water in your body. After strength training or a lot of carbohydrates, extra water briefly counts as muscle. That is why we look at the last 4 weeks, not at a single weigh-in. |
| composition.measured | Vet en spieren gemeten {date}. | Fat and muscle measured {date}. |
| composition.water | Vocht {pct}% | Water {pct}% |
| composition.chart.fat | Vet | Fat |
| composition.chart.muscle | Spieren | Muscle |
| composition.chart.water | Vocht | Water |
| composition.chart.changeKg | {sign}{kg} kg sinds {date} | {sign}{kg} kg since {date} |
| composition.chart.changePct | {sign}{pct} procentpunt sinds {date} | {sign}{pct} percentage points since {date} |
| composition.chart.same | even hoog als op {date} | same as on {date} |
| composition.chart.legendLine | lopend gemiddelde | running average |
| composition.chart.legendDot | weegmoment | weigh-in |
| composition.chart.legendGap | niet gemeten | not measured |

Rows `composition.water` and `composition.chart.*` added by ADR 0037 §7 (signed off with D10-D13). ADR 0038 §4 removed
`composition.chart.rangeKg` / `rangePct` and added `changeKg`, `changePct`, `same` and the three `legend*` rows (design
sign-off F1-F6, 2026-12-08).

### 9. Composed and spoken lines (separators and case exact)
| line | template | example (NL, fixture `weight-composition-gain-mixed`) |
|---|---|---|
| sentence | `{verdict}` or `{verdict} {course}` (one space; no course when `course` is null or the direction is unknown) | Wat je aankomt, is deels vet en deels spieren en vocht. Dat past niet bij afvallen. |
| fat line (visible) | `{fat}` + no-break space + `· ` + `{change}`; with a null change only `{fat}`; the change word stays lower case | Vet 24,7 kg (25,6%) · stijgt 0,2 kg per week |
| muscle line (visible) | `{muscle}` + no-break space + `· ` + `{change}`; with a null change only `{muscle}` | Spieren 38,4 kg · stijgt 0,1 kg per week |
| foot | `{note}` or `{measured} {note}` (one space; the date first, under the numbers it dates) | Vet en spieren gemeten 2 dec. Je weegschaal schat … niet naar één weegmoment. |
| water line (visible; ADR 0037 C13) | `{water}` alone; none when `waterPct` is null | Vocht 56,8% |
| spoken (web `ui-sr`, app merged node) | `{sentence} {fat}, {change}. {muscle}, {change}.`; with a null change `{sentence} {fat}. {muscle}.`; then ` {water}.` when `waterPct` is non-null (ADR 0037); then per drawn chart, in order, ` {title} {change}.` with the long `{date}` (ADR 0038 E9: "Vet +1,1 kg sinds 14 september."). The plots, dates and legend are not spoken. Not spoken: the heading (its own heading node) and the foot (readable text, `{measured}` included) | Wat je aankomt, is deels vet en deels spieren en vocht. Dat past niet bij afvallen. Vet 24,7 kg (25,6%), stijgt 0,2 kg per week. Spieren 38,4 kg, stijgt 0,1 kg per week. |

The `·` of the two lines is joined as no-break space, `·`, plain space (web `String.fromCharCode(0xa0)`, app `NBSP`), so a
wrapped line never starts with the dot (design-anti-patterns 2026-12-03; as `WeightView.tsx:122`). `{kg} kg` stays
together through the no-break join. Rounding: both clients round a one-decimal value the same way (HALF_UP on the
response value; 0.15 → "0,2"); the W2 and W3 string tests use the same expected strings. **Dictionaries:** web
`frontend/lib/i18n/{nl,en}/composition.ts` (new, export `composition`, registered like `batteries`). App
`mobile/shared/src/commonMain/kotlin/dev/opencoach/mobile/i18n/CompositionDict.kt` (new, registered like
`BatteriesDict`). Both are filled by
`node tools/words.mjs docs/adr/0036-body-composition-weight.md --section 8 --web frontend/lib/i18n --web-file composition --app mobile/shared/src/commonMain/kotlin/dev/opencoach/mobile/i18n/CompositionDict.kt`.
Parity tests: `frontend/tests/compositionWordsParity.test.ts` and
`mobile/shared/src/jvmTest/kotlin/dev/opencoach/mobile/CompositionWordsParityTest.kt` parse "### 8. Words" up to
"### 9." and fail (never skip) when the file or the rows are missing. Code to words: web `compositionWords(w, weight)`
in `frontend/lib/composition.ts`; app `CompositionText.view(r: WeightResponse, lang: Lang): CompositionView?` (null when
`composition` is null). Verdict key: `composition.verdict.<verdict>`. Course key: `composition.course.<course>.<direction>`,
where the direction comes from the profile the page already reads (web `directionOf(prof)`, `WeightView.tsx:146`; app
`profile?.weightDirection`). With no direction known on the client, the course sentence is left out even if `course` is
set.

### 10. Garmin stub (ADR 0006)
Today the stub sends a constant `bodyFat` 19.5 and `muscleMass` 38 (`Weights.kt:52-53,110-111`). Read as grams that is
38 g, so the synthetic stack would show "Spieren 0,0 kg". Change `Weights.metrics` (stub module only, no Spring):
- `bodyFat = round1(FAT_PCT_TODAY − rel × FAT_PCT_FALL_PER_DAY + FAT_SPREAD_PCT × noise.signed(date, "fat"))`, with
  `FAT_PCT_TODAY = 22.0`, `FAT_PCT_FALL_PER_DAY = 0.025` and `FAT_SPREAD_PCT = 0.4`. `rel` is the existing day offset,
  negative in the past.
- `muscleMass = round((leanKg × MUSCLE_SHARE_OF_LEAN + MUSCLE_SPREAD_KG × noise.signed(date, "muscle")) × 1000)`, an
  int, in grams. `leanKg = kg × (1 − bodyFat / 100)`, `MUSCLE_SHARE_OF_LEAN = 0.53`, `MUSCLE_SPREAD_KG = 0.15`.
- The second weigh-in of a day (`reweigh`) uses its own `kg` with the same day's percentages.

Expected over the stub's 28 days: weight −0.245 kg/week (`FALL_KG_PER_DAY`, `:102`), fat about −0.20 and lean about
−0.045 kg/week, so a share of about 0.8: **LOSS_MOSTLY_FAT**, and muscle "blijft gelijk". `StubWeightTest` gets
"muscleMass is grams (between 30 % and 50 % of the weight in grams), bodyFat is a percentage between 10 and 35 and falls
over the 90 days". If a determinism or scenario gate pins stub weight output, regenerate it in the same task and name it
in the hand-back.

### 11. Fixtures and the owner-data scenario
`docs/adr/0036-fixtures/` holds five `GET /api/weight` bodies. The clock is 2026-12-07T12:00:00Z and the zone
Europe/Amsterdam. There is no goal, and `canEnter` is false unless stated. The architect computed them with the §2-§4
rules; the backend task (W1) regenerates them **byte for byte** from a strict shape test with these inputs and
overwrites them. Clients start only from W1's committed versions. Inputs are listed as `MM-DD kg fat% muscle-g`, all
GARMIN unless stated:

| fixture | direction | inputs | verdict / course |
|---|---|---|---|
| `weight-composition-gain-mixed.json` (**a realistic case**: weight up, fat up, muscle up a little) | LOSE | 11-12 95.15 25.3 37950; 11-16 95.03 25.3 38119; 11-20 95.51 25.3 38137; 11-24 95.89 25.4 38156; 11-28 95.81 25.6 38324; 12-02 95.99 25.5 38343; 12-06 96.47 25.6 38411 | GAIN_MIXED / DIFFERS |
| `weight-composition-gain-lean.json` | GAIN | 11-12 72.15 16.8 32950; 11-16 71.97 16.6 33136; 11-20 72.39 16.5 33171; 11-24 72.71 16.6 33207; 11-28 72.59 16.8 33393; 12-02 72.71 16.6 33429; 12-06 73.13 16.5 33514 | GAIN_MOSTLY_LEAN / FITS |
| `weight-composition-steady-fat-up.json` (a steady case) | HOLD | 11-12 80.15 22.6 34950; 11-16 79.8 22.6 34981; 11-20 80.05 22.6 34863; 11-24 80.2 22.9 34744; 11-28 79.9 23.2 34776; 12-02 79.85 23.2 34657; 12-06 80.1 23.3 34589 | STEADY_FAT_UP / PARTLY |
| `weight-composition-none.json` (manual only, `canEnter` true) | LOSE | MANUAL 11-20 81.4; 11-27 81.2; 12-02 80.9; 12-06 80.8 | `composition: null` |
| `weight-composition-unclear.json` (sparse) | LOSE | 11-25 88.6 27.4 35100; 12-01 88.9 27.6 35150; 12-06 88.7 27.5 35100 | UNCLEAR / null |

Slopes used (kg/week, unrounded):
- gain-mixed: w 0.385, f 0.198, l 0.203, m 0.120
- gain-lean: w 0.286, f 0.000, l 0.270, m 0.150
- steady-fat-up: w −0.015, f 0.185, l −0.218, m −0.120

The gain-mixed scenario reproduces the reported state, with direction LOSE: the reporting profile has a pace > 0, which
V35 turned into LOSE (`V35__weight_direction.sql`). **Acceptance and the design review show it before and after.**
Before, Gewicht says only "Je gewicht stijgt: 0,4 kg per week." After, the same page also says where the gain sits and
that the goal is afvallen, with no judgement. An "old scale" case (Garmin readings without fat/muscle) gives the same
`composition: null` as `none`. W1 tests it but needs no fixture. The app copies the fixtures as
`mobile/shared/src/commonTest/fixtures/adr36-<name>.json`. The web reads them from `docs/adr/0036-fixtures/`, as
`frontend/tests/energy/dayFixtures.ts:14` does. For screenshots, the lead adds `tools/fixtures/` scenarios
`weight-composition-*` with `GET_weight.json` copied byte for byte.

### 12. Tests per layer
- **core** (unit, in-memory fakes):
  - `BodyCompositionTest`: every verdict code from series built for it; each boundary exactly at `BAND`, 0.25 and
    0.75 (the share rule with `≥`/`≤` as written); the sign-mismatch UNCLEAR; grip failing on each series alone; a
    manual reading on a day never counts; a later Garmin reading without composition does not hide an earlier one with
    it; null with no composition day in 90 days; readings after today ignored; the §4 table cell by cell
    (`course(v, d)` for all 10 × 4).
  - `WeightSlopesTest` additions: the defaulted `of` gives the same `WeightSlope` as before for the existing cases;
    the component floor and limit.
  - `WeightServiceCompositionTest`: the direction lambda reaches `course`.
  - `CoachWeightContextTest`: `composition` appears with the keys of §6 and is absent when null or with WEIGHT off.
  - A prompt test: `COMPOSITION_RULE` is in the chat and daily-note system prompts and not in the planner's.
- **app (backend)**:
  - `WeightCompositionJsonShapeTest` (strict; writes or compares `docs/adr/0036-fixtures/*` from the §11 inputs through
    the real controller and Jackson)
  - `JdbcWeightQueries` test: the two columns are read, manual rows give null
  - `ManualEntriesLogPrivacyEndToEndTest` still green (the nested response is redacted)
  - `BodyDataPrivacyEndToEndTest` and `DataMinimisationEndToEndTest` still green
  - `StubWeightTest` additions (§10)
- **web** (Vitest):
  - `tests/weight/composition.test.tsx`: each fixture renders the §9 lines exactly, including the spoken text; `none`
    renders no block and no heading; UNCLEAR has no course sentence; a missing direction drops the course; an unknown
    code renders no block
  - `tests/compositionWordsParity.test.ts`
  - `WeightView.test.tsx` gains the position check (after the source line, before the doors)
- **app**:
  - `:shared:jvmTest` `CompositionTextTest` on the copied fixtures (the same expectations as web, string for string)
  - `CompositionWordsParityTest`
  - `PlanDto` parse of an old body without `composition`
  - `:ui` `WeightCompositionSnapshotTest` under `jvmTest` (gain-mixed, steady-fat-up, unclear; phone and iPad width,
    standard and the largest text size the existing weight snapshots use)

### 13. Tasks
- **W0 (lead, after design sign-off of §8-§9, before the client briefs).** Create the two dictionary files with the
  BEGIN/END markers and register them. Run `node tools/words.mjs …` (§9). Add both parity tests. Commit, so both
  clients start green.
- **W1 backend** (`backend-implementer`):
  - `core/port/WeightQueries.kt`
  - `core/weight/{BodyComposition.kt (new), WeightSlope.kt, WeightTrend.kt, WeightService.kt}`
  - `core/planner/{CoachContext.kt, ChatTools.kt, PlannerContexts.kt, PlannerPrompts.kt, CoachChatService.kt, DailyNoteService.kt}`
  - `app/persistence/JdbcWeightQueries.kt`, `app/web/WeightResponse.kt`, `app/config/WeightConfiguration.kt`
  - `garmin-stub/.../Weights.kt`
  - the tests of §12 for core and backend
  - regenerates `docs/adr/0036-fixtures/*` (the only docs it writes)
  - no migration
- **W2 web** (`frontend-implementer`, after W1 is reviewed):
  - `lib/api.ts` (type), `lib/composition.ts` (new), `components/weight/WeightView.tsx`, `components/weight/weight.css`
    (only if a class is needed)
  - the tests of §12 for web
- **W3 app** (`mobile-implementer`, after W1 is reviewed; may run in parallel with W2 under the machine-resource rule):
  - `shared/.../api/PlanDto.kt`, `shared/.../text/CompositionText.kt` (new)
  - `ui/.../screens/today/WeightPage.kt`
  - the copied fixtures and the tests of §12 for the app
- **Design review** (`ui-ux-designer`) on W2 and W3 with the gain-mixed fixture before and after.

### 14. Safety invariants
- Composition never changes a target or the expenditure estimate (L1). A test holds `WeightSlopes.before` and
  `TargetCalculator` output equal with and without composition in the readings.
- The verdict is a pure function of the stored readings and the direction. The model never computes or overrides it;
  the coach only reads it.
- No fat, muscle or percentage value appears in a log line: the response types are redacted, and core logs nothing.

## Consequences
- A gain or a loss now reads with where it sits. A rise that is mostly lean no longer looks like failure. A steady weight
  with fat going up becomes visible.
- Readings without composition (manual, old scale) keep today's page exactly.
- The verdict rests on scale estimates (bioimpedance). The note says so once, and only the 4-week trend is judged.
- `WeightSlopes.of` gets two defaulted parameters; weight behaviour is unchanged by construction and by test.

## Rejected
- **Judging two weigh-ins** (the change between two readings the owner reported): too noisy. The owner's day-to-day spread is 0.8 kg for weight (L2).
- **Fat share as `f / w`.** `w` comes from a separate Theil-Sen line and does not equal `f + l`; on the owner's data it
  made 3 rising windows look "mostly fat" that `f / (f + l)` does not call mostly fat. `f / (f + l)` keeps
  fat + lean = weight.
- **Verdict on muscle instead of lean.** Muscle is a subset of lean. On the owner's data it carries about 0.4 of the lean
  change; the rest is water and bone. Muscle is shown as its own line, and the verdict uses fat versus everything else.
- **A converting migration for `muscle_mass`.** Not needed (L5); core divides by 1000.
- **Fat and muscle lines in the weight chart.** Still rejected; ADR 0037 gives them their own small charts instead.
- **Red/green or a score.** It would praise or blame (owner scope).

## Open questions for the owner
1. Is your direction on the server LOSE? The local copy suggests it (pace > 0 → LOSE via V35). If it is, your current
   gain reads "Dat past niet bij afvallen." after the verdict. If you are building muscle on purpose, choosing "Aankomen" or
   "Gewicht houden" changes that sentence. Default: no change, the app reads the profile as it is.
2. Should the fat line show the percentage, "Vet 24,7 kg (25,6%)"? Default: yes, since the scale shows it too.

## Amendments
Design sign-off 2026-12-07 (ui-ux-designer, signed off with changes; applied by the lead):
- D1 (S3) No `composition.change.none` row: a null change leaves the change part out; UNCLEAR lines show the value only.
- D2 (M1) Copy says "spieren en vocht", never "vetvrije massa" (B1 Dutch); verdicts use the direction verbs aankomen/afvallen.
- D3 (M2) DIFFERS reads "Dat past niet bij …", the same scale as FITS/PARTLY.
- D4 (M3) UNCLEAR names no cause (it also covers scatter and lines that disagree, §3).
- D5 (M4b, S1, S2) The note is two sentences shorter; `{measured}` comes first in the foot and is not spoken.
- D6 (M4a) The heading is its own heading node and is not in the spoken text.
- D7 (S4) The fat and muscle lines are data: ink, `gw-sent` size, tabular numerals.
- D8 (M4c) The line dot is joined with a no-break space before it.
- R1 (lead, W2 review) An absent `composition` key (an older server, hand-built test bodies) is read as null by both
  clients (web `composition?: WeightComposition | null`, app `= null` default).
- R2 (lead, W2 review) `{date}` of `composition.measured` is the short day of `composition.latestDate` (the day the fat
  and muscle numbers come from), not of `latestDate`; §8 "short day of `weight.latest`" means only its format.
- R3 (lead, W2 review) While the profile read is still loading, the block draws without the course sentence, which
  appears once the profile answers. Accepted: the verdict never waits on a second read.
- D9 (lead, from the design review) `COMPOSITION_RULE` (§6) adds: "In Dutch, say 'spieren en vocht', never 'vetvrije
  massa'." so the coach and the page use one language.
- D10 (lead, 2026-12-24, #183) STEADY with `waterPct` null reads `composition.verdict.STEADY_NO_WATER`, "Vet en spieren
  blijven gelijk.": without a water measurement the sentence does not say that the water holds steady. The server's
  verdict stays STEADY; both clients pick the row. The other verdicts keep "spieren en vocht": there it is the name of
  what the scale calls muscle (D2), not a measurement of its own.
