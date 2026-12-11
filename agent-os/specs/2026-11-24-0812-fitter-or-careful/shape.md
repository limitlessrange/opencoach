# Fitter or careful, with evidence — Shaping Notes

## Scope
Roadmap "Later" 2 (approved 2026-11-24, "I like it. Go"). One weekly verdict sentence — getting fitter / stable /
watch yourself — with its evidence, from data that is already synced: VO2max, resting HR and HRV trends, fitness age,
acute vs chronic load (strength included). It feeds today's call (roadmap 3) and the strength coach (the
recovery-aware hold that ADR 0015 K3 deferred). It replaces the "separate trend-charts page" idea.

## Spike (constraint check before preference questions; live DB, read-only transaction, counts only, consent 2026-11-24)
- VO2max GENERIC 35 rows / 21 ISO weeks (2026-05-23 → 11-22), 22 distinct values; CYCLING 0.
- Fitness age 5 rows / 2 weeks (from 2026-11-19), 2 distinct values. `FITNESS_AGE` is a SNAPSHOT stream (once per
  run, no backfill) → context only until a snapshot exists about 84 days back. A history backfill is not built: it would
  rest on an unverified API assumption (ADR 0003, "trust upstream spec").
- HRV and resting HR 185 days / 28 weeks. Activities 93 / 26 weeks, 91 with a Garmin load (2 yoga sessions without).
- Strength: 28 sessions, all with `training_load` > 0 → Garmin's load already includes strength. No load is
  computed from sets and no new endpoint is needed.
- No schema change: the verdict is computed on read (like ADR 0014).

## Decisions (user, AskUserQuestion 2026-11-24)
1. Cadence: settled week + early warning. The last full Mon–Sun week is judged and changes on Monday; WATCH may appear
   midweek when the rolling 7 days already meet the WATCH rule. FITTER only settles weekly.
2. Placement: Presteren + own page. One sentence on Today's Presteren answer, › to a "Fitter of voorzichtig" page with
   the evidence and recent weeks; the Verloop week rows show the word.
3. Strength: while the effective verdict is WATCH, all ADD_WEIGHT / UPDATE_WORKOUT advice becomes HOLD with the reason
   WEEK_CAREFUL (pain holds keep PART_* and their spot).
4. Today's call: WATCH adds WEEK_CAREFUL (LIMITS, caps at NORMAL); settled FITTER adds WEEK_FITTER (SUPPORTS only);
   STABLE adds nothing.

## Context
- Visuals: none (design v4 "Steen en inkt" is binding; the designer places it).
- References: see references.md.
- Product alignment: "so what" first (roadmap); no LLM, fixed templates; associations, not medical claims; read-only API.

## Standards applied
global/module-boundaries (new core package, web DTOs), backend/kotlin-style, backend/rest-api (additive contract),
backend/time-and-clock (one `now`, settled-week edges), testing/test-levels (core tables, app scenarios + STRICT shape),
frontend/api-layer, frontend/ui-states (learning/no-data/early states), frontend/design-anti-patterns,
process/delegation (retro 018 P1 fixtures from the backend), process/verification (no pipes, simulator tap-through),
process/retrospective (retro 020, X1–X3).
