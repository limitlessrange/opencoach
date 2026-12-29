# B5: carb target and fuelling (proposal for an ADR 0022 extension, ruling F22)

- Status: **proposal** (architect, 2026-12-02). Becomes ADR 0022 F22 + one ADR 0021 ruling once accepted.
- Input: persona backlog B5 and claims C9, C24, C26 (`docs/user-tests/2026-12-02-persona-test-decisions.md`); Pieter
  G5 ("6-8 g/kg for long runs, the coach must state grams"), Emma G3 (Sunday 100 km ride, nothing on fuelling, "minutes
  are the only size measure"), Ahmed (type 2 diabetes, counts carbs, distrusts "advice"); D74 (`food-macros.md` §5:
  carbs join the Vandaag row only with a carb target); ADR 0025 A20 / ADR 0022 F17.2 (medical rule).
- Code read: `core/food/TargetCalculator.kt` (S2), `TargetService.kt` (`intensityOn` reads ONLY the accepted plan),
  `planner/PlanSessions.effective` (plan + fixed + one-offs, what Vandaag/Week show), `CoachContext.nutrition`,
  `status/Fits.intensity` (Garmin training effect → LIGHT/MODERATE/HARD), `Guardrails.MAX_MINUTES = 120`.

## 1. Decisions in one table

| # | Decision |
|---|---|
| D1 | A **carb guideline in g/kg per day by training-day class** (REST 3, LIGHT 4, MODERATE 5, HARD 6, LONG 7, LONG ≥ 180 min 8), the low end of the ACSM/IOC ranges. |
| D2 | It lives **inside** the kcal target: protein first (S2, unchanged), a fat floor of 20 % of the kcal, carbs = the guideline capped by what is left. Never a second budget next to kcal. |
| D3 | A **long session** (run, ride or swim of ≥ 90 min) gets a kcal training add for its length, **spread back over the week** so the weekly deficit stays as chosen (S2 amendment). Without it the cap of D2 starves exactly the long day. |
| D4 | **Fuelling advice** (before / during g per hour / after) for each long session, in Week's expanded workout and in the coach context; worded as a guideline. |
| D5 | **Opt-in** per person: `carbGuide` in the coach profile, **default off**. Offered once on Dagdoel when the week holds a run, ride or swim. |
| D6 | **No keyword detection of diabetes.** The doctor line is shown with every carb number and fuelling block; the coach's A20 rule gains a carb clause. A structured health field (B14) later turns the guide off deterministically. |
| D7 | Fixed sessions and one-offs of RUN, CYCLING, SWIM, WALK may be **up to 300 min** (ADR 0021 ruling); model-placed workouts stay 10–120 (G9). |

## 2. The training day (core `TrainingDay.classify`, pure)

Inputs: the day's items from `PlanSessions.effective` (accepted plan, fixed sessions, one-offs) and the day's Garmin
activities. **The target now reads the same list Vandaag and Week show** (today `intensityOn` ignores fixed sessions
without an accepted plan: a bug for the training add too).
- A counted session: status ≠ SKIPPED, intensity ≠ REST. Minutes = the matched activity's duration when DONE with an
  `activityId`, else the planned minutes. An activity matched to no session counts as its own session: kind
  `PlannedKind.ofTypeKey` (null → OTHER), intensity from `Fits.intensity` (LIGHT → EASY, MODERATE → NORMAL, HARD →
  HARD, UNKNOWN → EASY for WALK/YOGA/MOBILITY, else NORMAL).
- Weighted minutes `w = Σ minutes × f`, f = EASY 0.5, NORMAL 1.0, HARD 1.5; MOBILITY counts 0.
- `long` = a counted RUN, CYCLING or SWIM session of ≥ 90 min. `M` = total minutes of counted non-MOBILITY sessions.
- Class: LONG if `long`; else REST if w = 0; LIGHT if w < 30; MODERATE if w < 75; HARD otherwise.
  (40 min easy run = LIGHT; 60 min normal run = MODERATE, ACSM "~1 h/day"; 60 min hard or two 60 min sessions = HARD.)

## 3. The carb guide (S3, core `CarbGuide`, one function; API, coach context, planner call it)

| class | g/kg | ACSM/AND/DC 2016 range (training load) |
|---|---|---|
| REST | 3 | light, low intensity or skill: 3–5 |
| LIGHT | 4 | light: 3–5 |
| MODERATE | 5 | moderate, ~1 h/day: 5–7 |
| HARD | 6 | high, 1–3 h/day moderate–high: 6–10 |
| LONG (< 180 min) / LONG (≥ 180 min) | 7 / 8 | high 6–10 / very high (> 4–5 h/day) 8–12 |

Why the low end: our people are recreational (ranges scale with volume), and the number sits inside a weight target.
Reference weight `refKg = goalKg ?: W`, the same as protein (S2): the ranges assume lean athletic mass, and it keeps
one rule and one note.

```
guideG   = gPerKg(class) · refKg
fatFloor = ceil(0.20 · kcal / 9)                       ACSM: fat not below 20 % of energy
roomG    = (kcal − 4 · proteinG − 9 · fatFloor) / 4
carbsG   = floor5(min(guideG, roomG)), raised to 130 when guideG < 130 ≤ roomG
null when: carbGuide off, kcal null, refKg null, or roomG < 130   (130 g = IOM/EFSA minimum; below it we show nothing)
capped   = guideG > roomG
```
**Property test (independent oracle), written with the function:** null exactly in the four cases; `130 ≤ carbsG ≤
max(130, guideG)`; `4·proteinG + 4·carbsG + 9·fatFloor ≤ kcal` (carbs never push kcal over); `carbsG % 5 = 0`;
non-decreasing in the class (fixed kcal) and in kcal (fixed class); gPerKg ∈ its ACSM range. `TrainingDay`: the class
never drops when a session is added or its minutes/intensity rise; SKIPPED, REST and MOBILITY never raise it.

Why inside the kcal and not a separate guideline: a separate g/kg shown next to kcal contradicts it on any loss day
(Ahmed: 3 g/kg × 94 kg = 282 g = 1128 kcal of a 2050 target, plus 169 g protein); one budget is the only version where
every number on the page can be met at once. The fat floor is internal; we show no fat target (fewer numbers).

## 4. S2 amendment: the long day (ADR 0022 §2)

`E` is the mean of the last 7 days, so it already holds the long session divided by 7; today's +100/200/300 cannot
pay for a 3.5 h ride, and simply adding the ride would count it twice. So:
```
tLong(day) = 0 unless class LONG; else min(1000, 5 · max(0, M − 60))        5 kcal/min: below the real cost of
spread     = (Σ tLong of the 7 days before today, from done activities) / 7   running/cycling at 60–80 kg (8–12)
cut        = min(1000, deficit + spread)
target     = max(floor, round10(E − cut + t + tLong))
```
Properties added to S2's test: tLong = 0 off LONG days and ≤ 1000; cut ≤ 1000 (so target ≥ E − 1000 still); target ≥
floor; non-increasing in p; on a repeating weekly schedule Σ(tLong − spread) over 7 days = 0 (±70 rounding). People
without a session ≥ 90 min see no change. Examples (pace, E as the 7-day mean that includes the long session):
- **Pieter** 70 kg, pace 0, E 2700, Thursday run 120 min NORMAL: t 200, tLong 300, spread 43 → **3160 kcal**; carbs
  LONG 7 × 70 = **490 g**, room 504 → not capped. His rest day: 2660 kcal, 210 g.
- **Emma** 65 kg, pace 0.25 (deficit 275), E 2300, Sunday ride 210 min NORMAL: t 200, tLong 750, spread 107 →
  **2870 kcal**; guide 8 × 65 = 520 g, room 456 → **455 g, capped** ("so it fits your daily target"). Weekdays −107.
- **Sanne** 85 kg, goal 70, pace 0.5, E 2100, rest day → 1550 kcal; guide 210 g, room 182 → 180 g (only if she turns
  it on; default off).

## 5. Fuelling around a long session (core `FuelAdvice.of(session, refKg)`, pure)

Only for a counted RUN/CYCLING/SWIM session ≥ 90 min with `carbGuide` on and refKg known; else null.

| part | rule | source |
|---|---|---|
| before | a meal 2–3 h ahead with `round10(1.0 · refKg)` g carbs | ACSM 2016: 1–4 g/kg, 1–4 h before > 60 min |
| during | 90–150 min: 30–60 g/h; > 150 min: 60–90 g/h, the top only "if your stomach is used to it" | ACSM 2016; Jeukendrup 2014 |
| after | within 2 h a meal with `round10(1.0 · refKg)` g carbs and `round5(0.3 · refKg)` g protein | ACSM 2016 (1.0–1.2 g/kg); ISSN 2017 (0.25–0.4 g/kg protein) |

**Where it shows:** Week, the expanded block of that workout (today's workouts start expanded, so on the day it is
visible without a tap); the coach context `sessions[].fuel`, so the MORNING daily note (ADR 0027) and the chat can
state the grams without inventing them. **Not** a new Vandaag block (B6: Vandaag is already too long); Vandaag gets
the carb part in the Eten row (§7). Fuelling g/h never counts into the day log (no in-ride logging).

## 6. Safety (A20, F17.2) and who sees it

- **Default off** (`coach_profile.carb_guide false`). Turned on in Settings › Coach (app and web, settings parity) or
  by the coach's `update_profile` card (the person confirms). Works with the coach off (deterministic, no model).
- **Offer:** when off, Dagdoel shows one door row `target.carbsOffer` → Settings › Coach, only when this ISO week holds
  a counted RUN/CYCLING/SWIM session. Sanne and Fatima (walks, weight loss) never see a carb number unless they ask.
- **The doctor line** `carbs.medical` stands under the Dagdoel carb row and at the end of every fuelling block, for
  everyone with the guide on. It is a sport-nutrition guideline, not a blood-glucose plan.
- **No keyword scan of the notes.** "diabetes", "suikerziekte", "DM2", "metformine", "insuline", EN and typos: a
  deterministic match would miss cases and suggest a protection that is not there. The model reads the notes already
  (A20); the structured health field (B14) is the place for a hard rule ("diabetes with insulin or sulfonylurea →
  guide off and locked, doctor line"). Recorded as B14's first acceptance criterion.
- **Coach prompt (A20 carb clause, chat + daily note + planner):** state carb grams only from `nutrition.carbTargetG`
  and `sessions[].fuel`, as a guideline for sport; with the guide off give no carb target (may point to the setting);
  with a condition or medication mentioned, say once to discuss eating around training with their doctor or diabetes
  nurse; never advise on blood glucose, hypos, insulin or medication timing.

## 7. Contract, context, schema

**`GET /api/food`** `target` gains (all additive; old clients ignore them):
```json
"target": { "kcal": 3160, "proteinG": 126, "source": "GARMIN", "expenditureKcal": 2700, "deficitKcal": 0,
            "trainingAdjustKcal": 500, "trainingMinutes": 120, "longSpreadKcal": 43, "floorApplied": false,
            "carbGuide": "ON",
            "carbs": { "g": 490, "gPerKg": 7, "guideG": 490, "capped": false, "dayClass": "LONG", "refKg": "WEIGHT" },
            "carbsNone": null },
"remaining": { "kcal": 820, "proteinG": 48, "carbsG": 210 }
```
`trainingAdjustKcal` = t + tLong; the ledger's floor row is now `kcal − (E − deficit − longSpread + training)`.
`carbGuide`: OFF | OFFER | ON. `carbs` null unless ON; then `carbsNone`: NO_WEIGHT | NO_ROOM | null. `refKg`: GOAL |
WEIGHT. `remaining.carbsG` only with `carbs`. Past dates read the stored row (null when it has no carbs).
**`GET /api/food/target/history`** days gain `carbTargetG|null`. **`GET /api/week`** `days[].workouts[]` and
`acceptedToday[]` gain `fuel: { beforeCarbsG, duringMinGPerHour, duringMaxGPerHour, afterCarbsG, afterProteinG } |
null`. **`GET/PUT /api/coach/profile`** gain `carbGuide: boolean`; fixed-session `minutes` 10–300 for RUN, CYCLING,
SWIM, WALK, else 10–120 (400 `INVALID_PROFILE` field `fixedSessions` as today); one-offs the same.
**CoachContext** `nutrition` gains `carbGuide`, `carbTargetG`, `carbGPerKg`, `carbCapped`, `dayClass`,
`todayCarbsG`, `trainingMinutesToday` (carb fields null when off); `sessions[]` gain `fuel` (same shape). Numbers
only; `optin.sends` needs no change (daily totals of an already-consented category, F1.7).
**Schema** `V34__carb_guide.sql`: `coach_profile.carb_guide boolean NOT NULL DEFAULT false`; `food_target_day` +
`carb_target_g int`, `carb_g_per_kg int`, `carb_day_class text CHECK (…5 values)`, `training_minutes int`,
`long_spread_kcal int` (all nullable; stored always, shown only when on). No new table, RLS unchanged.

## 8. Clients (app first, web follows; designer signs placement and words before build)

- **Vandaag Eten row** (food.md §2, D74 §5): with `target.carbs` the value gains a third part:
  "Nog 820 kcal · nog 90 g eiwit · nog 210 g koolhydraten" (wraps to 2 lines at 393, never truncates). Per state:
  nothing logged `food.row.carbs` (target), remaining > 0 `food.row.carbsLeft`, ≤ 0 `food.row.carbsDone`. No colour.
- **Eten day line:** carbs become `food.macros.carbsOfTarget` ("koolhydraten 150 van 490 g"), protein stays first.
- **Dagdoel ledger:** training row note `target.training.minutes` when `trainingMinutes` > 0; a spread row
  `target.spread` / `target.spread.note` when `longSpreadKcal` > 0 (before the rule); after Eiwit a row
  `target.carbs` with note `target.carbsNote.goal|weight`, + `target.carbsCapped` when capped, then `carbs.medical`.
  ON with `carbsNone` → the row shows `target.carbsNoWeight` / `target.carbsNoRoom`. OFFER → the door row.
- **Week workout row (week-coach.md §4)**, expanded block, after `why`, for a workout with `fuel`: `fuel.title`, then
  `fuel.before`, `fuel.during` (+ `fuel.during.gut` when max = 90), `fuel.after`, `fuel.note`, `carbs.medical`
  (sub 15 ink2, notes foot ink3). A workout with `fuel` always has content, so D50 holds.
- **Settings › Coach:** a switch `profile.carbGuide` with `profile.carbGuideNote` under the pace row; the fixed-session
  minutes stepper goes to 300 for run, ride, swim, walk.

## 9. Words (ADR 0022 §10; clients copy verbatim + parity)

| key | NL | EN |
|---|---|---|
| food.row.line | {kcal}[ · {protein}][ · {carbs}] | {kcal}[ · {protein}][ · {carbs}] |
| food.row.carbs | {g} g koolhydraten | {g} g carbs |
| food.row.carbsLeft | nog {g} g koolhydraten | {g} g carbs to go |
| food.row.carbsDone | genoeg koolhydraten | enough carbs |
| food.macros.carbsOfTarget | koolhydraten {g} van {target} g | carbs {g} of {target} g |
| target.carbs | Koolhydraten | Carbs |
| target.carbsNote.goal | {n} g per kilo van je streefgewicht op een {day} | {n} g per kilo of your goal weight on a {day} |
| target.carbsNote.weight | {n} g per kilo van je gewicht op een {day} | {n} g per kilo of your weight on a {day} |
| target.day.REST | rustdag | rest day |
| target.day.LIGHT | lichte trainingsdag | light training day |
| target.day.MODERATE | gewone trainingsdag | normal training day |
| target.day.HARD | zware trainingsdag | hard training day |
| target.day.LONG | dag met een lange training | day with a long session |
| target.carbsCapped | minder dan de {g} g voor deze dag, zodat het binnen je dagdoel past | less than the {g} g for this day, so it fits your daily target |
| target.carbsNoWeight | Daarvoor is je gewicht nodig. | This needs your weight. |
| target.carbsNoRoom | Je dagdoel laat vandaag te weinig ruimte voor een richtlijn. | Your daily target leaves too little room for a guideline today. |
| target.carbsOffer | Sport je veel? Zet koolhydraten voor je training aan | Do you train a lot? Turn on carbs for your training |
| target.training.minutes | {n} min training, uit je weekplan en Garmin | {n} min of training, from your week plan and Garmin |
| target.spread | Lange trainingen, over de week verdeeld | Long sessions, spread over the week |
| target.spread.note | zo blijft je weekdoel gelijk | so your week stays on target |
| carbs.medical | Heb je diabetes of gebruik je medicijnen voor je bloedsuiker? Bespreek eten rond het sporten dan eerst met je arts of diabetesverpleegkundige. | Do you have diabetes or take medication for your blood sugar? Then check eating around exercise with your doctor or diabetes nurse first. |
| fuel.title | Eten rond deze training | Food around this session |
| fuel.before | Vooraf: 2 tot 3 uur ervoor een maaltijd met ongeveer {g} g koolhydraten. | Before: a meal with about {g} g carbs 2 to 3 hours ahead. |
| fuel.during | Tijdens: {min} tot {max} g koolhydraten per uur, vanaf het eerste half uur. | During: {min} to {max} g carbs an hour, from the first half hour. |
| fuel.during.gut | Meer dan 60 g per uur alleen als je maag dat gewend is. | More than 60 g an hour only if your stomach is used to it. |
| fuel.after | Erna: binnen 2 uur een maaltijd met ongeveer {carbs} g koolhydraten en {protein} g eiwit. | After: within 2 hours a meal with about {carbs} g carbs and {protein} g protein. |
| fuel.note | Een richtlijn voor sporters, geen voorschrift. | A guideline for athletes, not a prescription. |
| profile.carbGuide | Koolhydraten voor je training | Carbs for your training |
| profile.carbGuideNote | Een dagrichtlijn in grammen die meegaat met je training, en tips voor eten rond trainingen van anderhalf uur of langer. Voor sporters, niet om je bloedsuiker te regelen. | A daily amount in grams that follows your training, and tips for food around sessions of 90 minutes or more. For athletes, not for managing blood sugar. |

## 10. Tests

- core: `CarbGuide` property test (S3 oracle, §3); `TrainingDay` cases (each class boundary 30/75 w, 89/90 min,
  SKIPPED, REST, MOBILITY, DONE with longer activity than planned, unplanned activity per Fits level) + monotone
  property; S2 property test extended (§4, incl. week neutrality over a generated weekly schedule); `FuelAdvice` table
  (89/90/150/151 min, kinds, null refKg); `TargetService` with fakes: fixed session without a plan now counts, guide
  off → carbs null + OFFER/OFF rule, stored row carries carbs; CoachContext JSON has the carb fields only when on.
- app: V34 migration; `FoodController` JSON (ON/OFF/OFFER, NO_WEIGHT, NO_ROOM, `remaining.carbsG`); `WeekController`
  `fuel`; profile PUT/GET `carbGuide` and 300-min fixed run accepted / 300-min fixed STRENGTH refused; prompt tests:
  the A20 carb clause is in the chat, daily-note and planner prompts.
- stub: a LONG-day scenario (Sunday 210 min ride fixed session, done activity with training effect) and a REST day.
- clients: Vandaag row three states + AX5; Dagdoel ledger ON capped / ON NO_ROOM / OFFER; Week expanded long ride
  (60–90 g/h with the gut line) light + dark; settings switch; words parity both clients.

## 11. Not in B5

Carb loading (10–12 g/kg, 36–48 h), race-day mode, "train low"; per-meal carb targets; a personal carb budget from a
doctor (Ahmed's ask: medical management, B14); glucose, hypo or medication logic; fluids, sodium, caffeine, gel or
product advice; logging food during a session; a fat target on screen; distance or a "long ride" label on sessions
(minutes and kind decide); `alcoholG` (B15); a notes keyword scan; changing D74's per-meal lines.

## 12. Build plan

0. **Architect:** ADR 0022 F22 (this text, §2–§9) + ADR 0021 ruling (D7); designer signs §8 placement and §9 words.
1. **backend-implementer** (M/L): `TrainingDay`, `CarbGuide` (S3), S2 amendment, `FuelAdvice`, `TargetService` on
   `PlanSessions.effective` + activities, V34, REST (§7), CoachContext + A20 carb clause, profile limits, stub
   scenario; reviewer (opus: safety invariant change).
2. **mobile-implementer** (M), after 1 merges: settings switch + 300-min stepper, Vandaag row, Eten day line, Dagdoel
   rows, Week fuel block, snapshots; ui-ux-designer review.
3. **frontend-implementer** (M), follows the app: the same five surfaces; designer review.
4. Smoke on the stub stack (`--profile stub`): LONG Sunday and a REST day, guide on and off.

Sources: Thomas DT, Erdman KA, Burke LM. *Position of the Academy of Nutrition and Dietetics, Dietitians of Canada, and
the American College of Sports Medicine: Nutrition and Athletic Performance.* J Acad Nutr Diet 2016;116(3):501–528
(Med Sci Sports Exerc 2016;48(3):543–568). Burke LM, Hawley JA, Wong SH, Jeukendrup AE. *Carbohydrates for training
and competition.* J Sports Sci 2011;29(S1):S17–S27. Jeukendrup A. *A step towards personalized sports nutrition:
carbohydrate intake during exercise.* Sports Med 2014;44(S1):S25–S33. Jäger R et al. *ISSN position stand: protein and
exercise.* JISSN 2017;14:20. Institute of Medicine, *Dietary Reference Intakes for Energy, Carbohydrate…* 2005 (RDA
130 g/day carbohydrate). Herrmann SD et al. *2024 Adult Compendium of Physical Activities.* J Sport Health Sci 2024.
