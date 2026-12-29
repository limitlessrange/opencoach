# Slice 2: Food log + adaptive calorie target (ADR 0022) — and a real test run now

## Context
The user lost MyFitnessPal (now paid) and wants GarminCoach to replace it, so the coach can also coach eating and
weight. Shaping answers (2026-11-29): food log v1 = ate-my-planned-meal + Open Food Facts search/barcode + LLM
"describe it" estimate + quick kcal; daily target = **adaptive** (start from Garmin's burned calories, after 2–3 weeks
learn real expenditure from intake vs weight trend); pace **0.5 kg/week** with a hard safety floor; **import the
Garmin food log** (MFP may have synced there); **mainline again** (commit + ff main, never push).
In parallel, at the user's request (the lead runs it while the user is on the phone; the app goes over Wi-Fi): run slice 1 on the Mac
with the real key and install the iOS app on the user's iPhone over Wi-Fi.

Groundwork found: Garmin daily summary kcal (`totalKilocalories`/`activeKilocalories`/`bmrKilocalories`) is only in
`daily_summary.raw` (V1 has no columns); `/nutrition-service/food/logs/{date}` (`DailyNutritionSummaryDTO`) exists in
the spec, unused; `mealie_recipe` keeps only `kcal_per_serving` (protein/macros in `raw`); weight trend in
`core/weight/WeightTrend.kt`; single structured model call pattern in `WeekPlannerService.modelDraft` + `PlanParser`;
latest migration V18; no camera/barcode code in mobile.

## Task 0 (now, parallel): real test run of slice 1
- `tools/run-local.sh --rebuild` in `<repo>` (main) — uses the user's key file as the
  app does; agents never read it. Mac LAN address so the phone reaches backend :8080 / web :3000.
- Build the iOS app and install it on the user's iPhone over Wi-Fi (Xcode wireless device; device tools / xcodebuild
  with the paired device), server URL `http://<Mac-IP>:8080`. If signing/pairing needs the user (trust prompt, team),
  say exactly what to tap.
- Then the ADR 0021 §13 real-data check as the user sets things up (counts only): weight unit, Mealie entryType +
  calories coverage, ICS parse, one Gemini draft. Findings → ADR 0021 rulings / spec-deviations if observed.

## Task 1: tools first (retro 022 P11/X3)
`tools/fixture-server.mjs` (scenarios, echo PUT/POST, pinned `now`), `tools/screenshot.mjs --eval/--measure`,
`tools/words.mjs` (ADR §10 → both clients' dictionaries); fix mobile/README.md fixture-server pointer.

## Task 2: ADR 0022 (architect) incl. safety invariants up front (test-levels.md "Safety invariants")
- **Target predicate (one function `TargetCalculator`, used by API, coach context and the planner):**
  target = expenditure − deficit(0.5 kg/week ≈ 550 kcal/day), clamped to: ≥ floor = max(1200, Garmin BMR of the day),
  deficit ≤ 1 % body weight/week, ≤ 1000 kcal/day; training days add back part of Garmin active kcal. Protein target
  1.8 g/kg (goal weight). Expenditure: day 1–14 Garmin total kcal (7-day mean); from ≥ 14 days with "complete" logs,
  adaptive estimate = mean intake − 7700 × Δ(7-day avg weight)/days, smoothed, bounded to ±25 % of Garmin's. Property
  test with an independent oracle: target never below floor, never a deficit above caps, monotone in pace.
- **Estimate predicate (one `NutritionValidator` for LLM estimates AND manual entries):** kcal 0–3000 per item,
  macros ≥ 0, |4p+4c+9f − kcal| ≤ 15 % (+20 kcal), grams 1–3000; LLM estimates are never saved without the user's
  confirm; invalid → ask to adjust.
- Data: `food_entry` (date, slot, source OFF|MEALIE|PLANNED|ESTIMATE|QUICK|GARMIN, name, amount + unit, kcal, protein,
  carbs, fat, barcode, product ref, raw), `food_product` cache (OFF, ODbL attribution), daily summary kcal columns,
  Garmin food-log stream (read-only), Mealie macros parsed. Privacy: OFF gets only barcodes/search text with a generic
  User-Agent; the LLM gets the food description only.
- REST contract + words table (frozen and designer-signed before clients, P3).

## Tasks 3–6 (backend, one task per brief, fresh agents per task, P4/P7)
3. Garmin: daily-summary kcal columns (new migration + mapping) and the food-log stream from the official spec
   (generated DTO, fixtures, contract test); Mealie macros.
4. Food log core + persistence + REST; Open Food Facts adapter (barcode + search, cache, timeouts, WireMock).
5. TargetCalculator + adaptive expenditure + property test; coach context gains intake/target (data minimisation).
6. LLM describe-estimate through the existing `LanguageModel` port + NutritionValidator.

## Tasks 7–8 (clients, after words sign-off)
7. Web: Vandaag "Eten" row (kcal left, protein), food log page per day (slots), add flows: planned meal one tap, search,
   describe, quick add; target explanation page.
8. App: same + barcode scanning (VisionKit DataScanner via the Swift shell) feeding the search/barcode endpoint.

## Task 9: stub stack smoke, real-data check, docs, retro 023 (+ experiments X1–X3 evaluated)

## Task 10 (next deliverable, user 2026-11-29): UI/UX redesign for the coach
When slice 1, slice 2 and R32 are on main: shaping round with the user (how a day with GarminCoach looks now), update
mission.md, then a UI/UX team (several designer proposals + debate, like Level 12 v4) → one binding direction for web
and app: IA/tabs, what Vandaag leads with, daily flows, the place of the old dashboard/insight screens.

## Verification
Backend `./gradlew build test --rerun`, frontend lint/typecheck/test/build, mobile `build --rerun-tasks -Xmx6g`;
property tests for both predicates; stub stack smoke (log a planned meal, an OFF product via fixture, an estimate,
target shown); real check with the user's data (Garmin food log import count, adaptive target after logging).
