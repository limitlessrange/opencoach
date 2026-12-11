# Lose, maintain or gain: the weight direction, and the 7-day line after an over day (persona backlog B7; D77)

- Status: **proposal for the architect** (designer, 2026-12-02). The rules in §1 and the contract in §7 need an ADR 0022
  ruling; the placement and words are binding for both clients once ruled. Amends `food.md` §3.1, §8.1, §8.3, §10,
  §12, the D61/D64 words, and B5 (`docs/proposals/b5-carb-target.md` §4 formula) only where named.
- Input: `docs/user-tests/2026-12-02-persona-test-decisions.md` B7, C21, cluster 2; Emma G4 ("I didn't ask to lose
  weight"; "after an over-day there is no suggestion at all"; "Hold" unclear), Lars ("is that maintenance or a bulk
  target? Not clear that it adapts to a surplus"; lean bulk), Sanne ("Tempo aanpassen", "Afvaltempo" not understood;
  three goal words).
- Code read: `core/food/TargetCalculator.kt` (S2), `TargetService.kt`, `planner/CoachProfile.kt` (`PACES`,
  `DEFAULT_PACE` 0.5), `ProfileFields`, `ChatTools` (update_profile whitelist), `CoachChatService` (intake prompt),
  `coach/ActionCards.pace`, `CoachActionWords`, `app/coach/ServerSetup.kt` (`SetupStepId`), V22 (pace CHECK); app
  `FoodTarget.kt` (`LedgerPart`, `PaceDoor`, `showsMedicalLine`), `CoachSettings.kt` (`PaceField`); web
  `TargetView.tsx` (`Ledger`), `CoachSettings.tsx` (pace segmented), `WeightView.tsx` (pace door + link).

## 1. The goal model (S2 amendment)

A **direction** plus a **pace** (kg per week, a magnitude, never signed in the UI):

| direction | paces (kg/week) | energy row | caps (one function, S2) |
|---|---|---|---|
| LOSE | 0,25 · 0,5 · 0,75 | deficit `d = min(p·1100, 1000, 0,01·W·1100)` | unchanged |
| HOLD | 0 | 0 | — |
| GAIN | 0,25 · 0,5 | surplus `s = min(p·1100, 500, 0,005·W·1100)` | **≤ 500 kcal a day and ≤ 0,5 % of body weight a week** |
| *not chosen* (`null`) | 0 | computed as HOLD | — |

(1100 = 7700 / 7; W = 7-day average, else latest; no W → the weight cap is skipped, as F7.3.)

- **Why these GAIN numbers.** Iraki et al. 2019 (off-season review): a surplus of about 10–20 % above maintenance and
  a gain of about 0,25–0,5 % of body weight a week for novice/intermediate lifters; trained athletes nearer 200–300
  kcal; "an aggressive surplus can result in an unnecessary gain of body fat". 0,25 kg/week = 275 kcal (Lars at 80 kg:
  0,31 %/week); 0,5 kg/week hits the 0,5 % cap below 91 kg (80 kg → 440 kcal). No 0,75: it is above the range for
  every body weight under 150 kg. 7700 kcal/kg stays symmetric on purpose: the adaptive estimate (§3) uses the same
  factor for a weight change, so a gain week teaches `E_a` with the number the target used.
- **Formula** (B5 terms kept): `cut = min(1000, d + spread)`; `target = max(floor, round10(E − cut + s + t + tLong))`.
  Exactly one of `d`, `s` is non-zero. The floor stays (it only binds when E is tiny); `target ≥ E − 1000` stays.
- **Goal weight per direction.** LOSE: reached when `avg7 ≤ goal` (unchanged). GAIN: reached when `avg7 ≥ goal`.
  Reached → energy 0, label `target.goalReached`. A goal on the far side of the chosen direction (LOSE with a goal
  above you, GAIN with one below) counts as reached: we never push the "other way". HOLD: the goal weight only feeds
  protein (`1,8 · (goal ?: W)`, unchanged) and the Gewicht "Nog x kg tot y kg" line.
- **Carb guide (B5 S3) unchanged.** Carbs stay `min(guide, room)` inside the kcal; a surplus only widens the room, so
  GAIN days are rarely capped. Protein first, fat floor 20 %, unchanged.
- **Property test additions (independent oracle):** `s ≤ 500`, `s ≤ 0,005·W·1100` when W known; `d = 0` unless LOSE,
  `s = 0` unless GAIN; target non-decreasing in the signed pace (−0,75 … +0,5) for fixed inputs (replaces
  "non-increasing in p"); `target ≤ max(floor, round10(E + 500 + t + tLong))`; reached goal → `d = s = 0`.
- **Cap honesty (both directions).** When a cap binds, the label keeps the chosen pace and a note says the cap
  (`target.paceCap.*`); today a LOSE 0,75 at 70 kg silently shows − 770 under "0,75 kg per week".

## 2. Where it is chosen

1. **Intake (coach on).** The intake prompt's list gains, before the pace: "whether they want to lose weight,
   maintain it or gain it, and how fast". Rule added to the chat prompt: *never assume weight loss; ask*. Tool:
   `update_profile` field `weightDirection` (LOSE | HOLD | GAIN). Applying it keeps the pace when it is allowed for
   the new direction, else sets that direction's default (LOSE 0,5, GAIN 0,25, HOLD 0); the card shows the combined
   result ("Afvallen of aankomen: Aankomen, 0,25 kg per week"); a following `weightPaceKgPerWeek` card adjusts the
   pace. The coach never picks a direction the person did not say.
2. **Setup checklist (coach off too).** New step `GOAL` after `GARMIN_KEY`, done when `weightDirection` is not null;
   "Instellen" opens Settings › Coach at the direction control. People with the coach off never get an intake, and a
   target that silently assumes a deficit is the finding.
3. **Settings › Coach** (read row + form; the row replaces "Afvaltempo"):

```
Wat de coach van je weet
Streefgewicht                         80,0 kg vóór 1 mei
Afvallen of aankomen          Aankomen, 0,25 kg per week      <- profile.pace (label) + profile.direction.*
Koolhydraten voor je training                         Uit

form:
Afvallen of aankomen                                          <- legend, subhead ink2 (radio group)
[ Afvallen | Houden | Aankomen ]                              <- settings segmented (D51/D72), 3 segments
Hoe snel                                                      <- profile.paceHow, only when not Houden
[ 0,25 | 0,5 ]  kg per week                                   <- GAIN: 2 segments; LOSE: 0,25 | 0,5 | 0,75
Hoe snel je wilt aankomen. Rustig aankomen geeft minder       <- profile.paceNote.GAIN (per direction)
vet erbij. Je dagdoel gaat nooit meer dan 500 kcal boven
wat je verbrandt.
(Met 85,0 kg als streefgewicht ben je daar al: je dagdoel     <- profile.goalReached, only when the goal is
 blijft op wat je verbrandt.)                                    on the reached side of avg7 (§1)
```
   - Houden hides "Hoe snel" (not disabled: there is nothing to choose). Switching direction pre-selects that
     direction's default pace, visibly, before Opslaan (the server's rule, so the form shows what will be saved).
   - Not chosen: no segment selected, read value `profile.direction.unset`. Saved with Opslaan as today.
4. **Dagdoel door** (`food.md` §8.1): label `target.paceLink` "Afvallen of aankomen", value the read value, ›. Same
   deep link (`?edit=pace` / `coach/coach-edit:pace`), focus on the direction control. **Gewicht:** the door row
   (label `profile.pace`) stays; the duplicate "Tempo aanpassen" link under it goes (two targets, one destination).

## 3. Dagdoel ledger per direction

```
3.340 kcal is je doel voor vandaag.
Wat je verbrandt, plus wat je wilt aankomen, plus je training.   <- target.how.GAIN
┌──────────────────────────────────────────────────────────┐
│ Wat je verbrandt                              2.700 kcal │
│ gemiddelde van je laatste 7 dagen in Garmin              │
├──────────────────────────────────────────────────────────┤
│ Aankomen, 0,5 kg per week                     + 440 kcal │ <- target.surplus; value target.plus
│ begrensd op 0,5 % van je gewicht per week                │ <- target.paceCap.WEIGHT (only when capped)
├──────────────────────────────────────────────────────────┤
│ Je training vandaag                           + 200 kcal │
╞══════════════════════════════════════════════════════════╡
│ Dagdoel                                       3.340 kcal │
…
Afvallen of aankomen          Aankomen, 0,5 kg per week ›    <- door (target.paceLink)
```

| state | how-line | energy row label | value | note |
|---|---|---|---|---|
| LOSE | `target.how` | `target.deficit` | − d | `target.paceCap.*` when capped |
| GAIN | `target.how.GAIN` | `target.surplus` | + s | same |
| HOLD | `target.how.HOLD` | `target.deficit.hold` | 0 kcal | — |
| not chosen | `target.how.HOLD` | `target.deficit.hold` | 0 kcal | `target.direction.unset` |
| goal reached (LOSE/GAIN) | `target.how.HOLD` | `target.goalReached` | 0 kcal | — |

- The row stays in place for every state (the ledger's order is fixed, D61). The label comes from the **target**
  (`direction`, `paceKgPerWeek`, §7), no longer from the profile fetch, so `target.deficitPlain` (the loading label) is
  removed and a past day shows the direction it was computed with.
- `target.medical` shows under the door when `deficitKcal > 0`; `target.medical.GAIN` when `surplusKcal > 0`.
- Eten "Je dagdoel" row, Vandaag "Eten" row, the lede and the meter: **unchanged**. "Nog 820 kcal", "190 kcal boven je
  doel" and "Op je doel" are direction-neutral already (D63).

## 4. The 7-day line after an over-target day (Emma)

Emma's weekend: the day says "190 kcal boven je doel." and nothing else. A number about one day, with the week out of
sight, reads as a verdict on the day. The line puts the day in its week, in numbers, without advice.

- **Where:** Eten day page, one sentence directly under the meter caption, before the macro line (sub 15 ink2,
  numbers 640 ink, tabular; the macro line's grammar). Not on Vandaag (B6: no new Vandaag content), not a card, no
  meter, no colour, no icon.
- **When (server rule, §7 `weekBalance`):** the shown date is over its target (`remaining.kcal < 0`), window = the 7
  days ending at it; **or** the date is today, today is not over, and yesterday was over, window = the 7 days ending
  yesterday (Emma's Monday morning). Counted days = days in the window with a stored target that are complete (§3
  rule). Hidden with fewer than 4 counted days (three days say nothing about a week).
- **Words:** sum = Σ(intake − target) over counted days, rounded to 10. |sum| < 100 → `food.week.even`; sum < 0 →
  `food.week.under`; sum > 0 → `food.week.over` (both with {kcal} = |sum|). Fewer than 7 counted days → the tail
  `food.week.days`. Facts both ways: hiding an over week would make the under line flattery.

```
190 kcal boven je doel. Je at 2.440 kcal.
▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇│▇▇
2.440 gegeten                                    doel 2.250
De laatste 7 dagen at je 1.060 kcal minder dan je dagdoelen   <- food.week.under + food.week.days
samen (6 van de 7 dagen volledig ingevuld).
Eiwit 96 van 144 g · koolhydraten 260 g · vet 90 g
```

- **Tone (D63 extended):** never "inhalen", "compenseren", "goedmaken", "op schema", "goed bezig", or a suggestion to
  eat less tomorrow. Compensating after an over day is the restrict–overeat loop a food app must not start. The coach
  gets the same rule in its prompt (it already has `avg7IntakeKcal`, `avg7TargetKcal`, `completeDays7`): after an
  over day it may speak of the week, never of making up for the day.

## 5. Spoken forms, large text, parity

- **Direction control:** a radio group named by its legend "Afvallen of aankomen"; options "Afvallen", "Houden",
  "Aankomen". Pace control: radio group "Hoe snel, kg per week", options "0,25 kg per week" etc. (the visible segment
  shows the number only; the spoken option carries the unit). Notes are the group's description.
- **Ledger row:** "{label}: {value}[, {note}]" as today, e.g. "Aankomen, 0,5 kg per week: plus 440 kcal, begrensd op
  0,5 % van je gewicht per week".
- **7-day line:** plain text read after the meter's spoken summary, before the macro line; no live region (it changes
  only on reload).
- **AX sizes:** the 3-segment control keeps one row to AX2; from AX3 the segments wrap inside themselves (never mid-word;
  "Aankomen" is the longest at 8 letters); the pace control follows the same rule. The 7-day line wraps; a number never
  leaves its unit (NBSP). The read row value wraps under its label at AX sizes as every settings row does.
- **Parity:** one table of words (§6), both clients copy verbatim; same states, same visibility rules (the server
  decides `weekBalance`, so neither client computes it). App first, web follows (ADR 0028).

## 6. Words

**ADR 0022 §10** (food dictionaries of both clients):

| key | NL | EN |
|---|---|---|
| target.how | Wat je verbrandt, min wat je wilt afvallen, plus je training. *(unchanged; LOSE)* | What you burn, minus what you want to lose, plus your training. |
| target.how.HOLD | Wat je verbrandt, plus je training. | What you burn, plus your training. |
| target.how.GAIN | Wat je verbrandt, plus wat je wilt aankomen, plus je training. | What you burn, plus what you want to gain, plus your training. |
| target.deficit | Afvallen, {kg} kg per week *(unchanged)* | Losing {kg} kg a week |
| target.surplus | Aankomen, {kg} kg per week | Gaining {kg} kg a week |
| target.deficit.hold | Gewicht houden *(was "Gewicht vasthouden")* | Maintaining your weight *(was "Holding your weight")* |
| target.goalReached | Streefgewicht bereikt *(replaces target.deficit.atGoal "Op je streefgewicht")* | Goal weight reached |
| target.direction.unset | tot je kiest: afvallen, houden of aankomen | until you choose: lose, maintain or gain |
| target.paceCap.WEIGHT | begrensd op {pct} % van je gewicht per week | capped at {pct}% of your weight a week |
| target.paceCap.KCAL | begrensd op {kcal} kcal per dag | capped at {kcal} kcal a day |
| target.deficitPlain | *(removed: the target carries the direction)* | |
| target.paceLink | Afvallen of aankomen *(was "Tempo aanpassen")* | Lose or gain *(was "Change pace")* |
| target.medical.GAIN | Heb je een aandoening of gebruik je medicijnen, bijvoorbeeld voor diabetes? Overleg dan eerst met je huisarts hoe snel je aankomt. | Do you have a condition or take medication, for example for diabetes? Check with your doctor first how fast you gain weight. |
| profile.pace | Afvallen of aankomen *(was "Afvaltempo")* | Lose or gain *(was "Weight-loss pace")* |
| profile.direction.LOSE | Afvallen, {kg} kg per week *(replaces profile.pace.value)* | Lose {kg} kg a week |
| profile.direction.HOLD | Gewicht houden *(replaces profile.pace.hold)* | Maintain weight |
| profile.direction.GAIN | Aankomen, {kg} kg per week | Gain {kg} kg a week |
| profile.direction.unset | Nog niet gekozen | Not chosen yet |
| profile.direction.short.LOSE | Afvallen | Lose |
| profile.direction.short.HOLD | Houden *(replaces profile.pace.holdShort)* | Maintain |
| profile.direction.short.GAIN | Aankomen | Gain |
| profile.paceHow | Hoe snel | How fast |
| profile.pace.unit | kg per week *(unchanged)* | kg a week |
| profile.pace.spoken | {kg} kg per week | {kg} kg a week |
| profile.paceNote | Hoe snel je wilt afvallen. Je dagdoel gaat nooit onder je ondergrens. *(unchanged; LOSE)* | How fast you want to lose weight. Your daily target never goes below your minimum. |
| profile.paceNote.HOLD | Je dagdoel is wat je verbrandt, plus je training. | Your daily target is what you burn, plus your training. |
| profile.paceNote.GAIN | Hoe snel je wilt aankomen. Rustig aankomen geeft minder vet erbij. Je dagdoel gaat nooit meer dan 500 kcal boven wat je verbrandt. | How fast you want to gain. Gaining slowly adds less fat. Your daily target never goes more than 500 kcal above what you burn. |
| profile.goalReached | Met {goal} kg als streefgewicht ben je daar al: je dagdoel blijft op wat je verbrandt. | With {goal} kg as your goal weight you're already there: your daily target stays at what you burn. |
| food.week.under | De laatste 7 dagen at je {kcal} kcal minder dan je dagdoelen samen | Over the last 7 days you ate {kcal} kcal less than your targets added up |
| food.week.over | De laatste 7 dagen at je {kcal} kcal meer dan je dagdoelen samen | Over the last 7 days you ate {kcal} kcal more than your targets added up |
| food.week.even | De laatste 7 dagen at je ongeveer wat je dagdoelen samen waren | Over the last 7 days you ate about what your targets added up to |
| food.week.days | ({n} van de 7 dagen volledig ingevuld) | ({n} of the 7 days fully logged) |

`food.week.*` take " " + the optional `food.week.days` + "." (one sentence). `{pct}`: "1" for LOSE, "0,5" / "0.5" for
GAIN; `{kcal}` in `paceCap.KCAL`: 1.000 (LOSE) or 500 (GAIN).

**ADR 0021 §10:** `setup.step.GOAL` | Afvallen, houden of aankomen | Lose, maintain or gain |

**Server words** (`CoachActionWords`, `ActionCards.pace`): `weightDirection` label "Afvallen of aankomen" / "Lose or
gain"; `weightPaceKgPerWeek` label "Afvaltempo" → "Hoe snel" / "How fast"; the card value uses `profile.direction.*`
(so "Gewicht vasthouden" → "Gewicht houden").

## 7. Backend proposal (for the architect)

- **Profile** `GET/PUT /api/coach/profile` gains `weightDirection: "LOSE" | "HOLD" | "GAIN" | null` (null = not
  chosen, computed as HOLD). Valid pairs: LOSE + {0.25, 0.5, 0.75}, HOLD + 0, GAIN + {0.25, 0.5}, null + 0; else 400
  `INVALID_PROFILE` field `weightPace`. PUT: omitted = keep. **Old clients** (pace without direction): pace 0 → HOLD;
  pace > 0 keeps a stored LOSE/GAIN when allowed for it, else LOSE (the only meaning an old client knew).
- **Schema** `V35__weight_direction.sql`: `coach_profile.weight_direction text NULL CHECK (IN ('LOSE','HOLD','GAIN'))`;
  `UPDATE … SET weight_direction = CASE WHEN weight_pace_kg_per_week = 0 THEN 'HOLD' ELSE 'LOSE' END` (every existing
  user keeps LOSE with their pace, or HOLD); the pace column default 0.5 → 0 for new rows (new people start at HOLD,
  not chosen); a CHECK tying the pairs above. `food_target_day` + `direction text`, `pace_kg_per_week numeric(3,2)`,
  `surplus_kcal int`, `pace_cap text` (nullable; a past day shows what was shown then).
- **Core:** `CoachProfile.weightDirection`, `PACES_BY_DIRECTION`, default pace per direction; `TargetInput.direction`;
  `TargetCalculator` per §1 (`MAX_SURPLUS_KCAL = 500`, `MAX_SURPLUS_FRACTION_OF_WEIGHT = 0.005`); `ProfileFields` +
  the update_profile whitelist gain `weightDirection` (rule of §2.1); intake prompt + "never assume weight loss" + the
  §4 tone rule; `SetupStepId.GOAL` after `GARMIN_KEY`.
- **`GET /api/food?date=`** `target` gains (additive): `direction` (LOSE | HOLD | GAIN | null), `paceKgPerWeek`,
  `surplusKcal` (≥ 0; `deficitKcal` keeps its meaning, ≥ 0), `paceCap` (WEIGHT | KCAL | null). The ledger floor row
  becomes `kcal − (E − deficit − longSpread + surplus + training)`. The day gains `weekBalance: { kcal, countedDays,
  through } | null` (§4 rule, one core function `WeekBalance`, non-null exactly when the client shows the line).
- **CoachContext** `nutrition` gains `weightDirection`, `paceKgPerWeek`, `surplusKcal` (numbers and enums only; no
  consent change). History days: no change needed (`targetKcal` already reflects the surplus).
- **Release note:** a GAIN user on an old app sees "Afvallen, … − 0 kcal" and a ledger whose sum is off by the
  surplus until the update; clients ship together with the backend.

## 8. Not in B7

A protein target of the person's own (Lars: 180 g, separate setting), a goal-progress line on Vandaag (B6), the week
line on an under-target day for GAIN people (wait for a real request), body composition or "lean" claims, a 0,1
kg/week gain step for advanced lifters (add if asked: it fits the caps).

Sources: Iraki J, Fitschen P, Espinar S, Helms E. *Nutrition Recommendations for Bodybuilders in the Off-Season: A
Narrative Review.* Sports 2019;7(7):154, https://www.mdpi.com/2075-4663/7/7/154 (abstract: "~10–20%" surplus,
"~0.25–0.5% of bodyweight/week"; "a 200–300 kcal per day surplus in highly trained athletes might be more
appropriate than 500 kcal").
