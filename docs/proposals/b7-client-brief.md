# B7 client brief (lead, 2026-12-02): what the backend now answers

Binding: ADR 0022 F23 incl. notes 1-6 + design D77 (`docs/design/v4/food-goal.md` §2-§6) + the ADR 0022 §10 / ADR 0021
§10 word rows (removed: `target.deficitPlain`, `target.deficit.atGoal` → `target.goalReached`, `profile.pace.value` →
`profile.direction.LOSE`, `profile.pace.hold` → `profile.direction.HOLD`, `profile.pace.holdShort` →
`profile.direction.short.HOLD`; changed: `target.deficit.hold`, `target.paceLink`, `profile.pace`; new: see the tables).

## REST (implemented on food/goal-direction, commit 0ac938bf; additive)
- `GET /api/coach/profile` and the PUT response: `weightDirection: "LOSE"|"HOLD"|"GAIN"|null`; `weightPaceKgPerWeek`
  is the magnitude (0 when null or HOLD). PUT: send `weightDirection` (an explicit null allowed) with the pace; valid
  pairs LOSE 0.25/0.5/0.75, HOLD 0, GAIN 0.25/0.5, null 0; invalid → 400 `INVALID_PROFILE` field `weightPace`.
- `GET /api/food` `target` gains `direction` (string|null), `paceKgPerWeek` (magnitude), `surplusKcal` (int ≥ 0),
  `paceCap` ("WEIGHT"|"KCAL"|null). `deficitKcal` ≥ 0 as before; at most one of deficit/surplus is non-zero. Goal
  reached = direction LOSE/GAIN with deficit and surplus 0 (show `target.goalReached`, 0 kcal). Ledger floor row:
  `kcal − (expenditureKcal − deficitKcal − longSpreadKcal + surplusKcal + trainingAdjustKcal)`.
- `GET /api/food` day gains `weekBalance: { kcal:int, countedDays:int, through:"YYYY-MM-DD" } | null`; `kcal` signed
  (negative = under), rounded to 10; client: |kcal| < 100 → `food.week.even`, < 0 → `food.week.under` (abs value),
  > 0 → `food.week.over`; + " " + `food.week.days` when countedDays < 7, then ".". Show exactly when non-null (D77 §4
  placement: one sentence under the Eten meter; Vandaag unchanged).
- `GET /api/setup`: new step `GOAL` right after `GARMIN_KEY`, done when `weightDirection != null` (`setup.step.GOAL`).

## Client work (D77)
Settings › Coach: the direction control [Afvallen | Houden | Aankomen] + "Hoe snel" (paces per direction), read row
`profile.direction.*`, notes `profile.paceNote*`, `profile.goalReached`; the setup step GOAL (the same control) for
people with the coach off; Dagdoel ledger per direction (`target.how.*`, `target.surplus` row "+ {n} kcal", cap notes
`target.paceCap.*`, `target.direction.unset`, `target.goalReached`, `target.medical` / `target.medical.GAIN`), the door
"Afvallen of aankomen"; the Gewicht page door; the 7-day line under the Eten meter; spoken/AX per D77 §5.
