# Level 4: What works for you + morning check-in — Shaping Notes

## Scope

Turn GarminCoach from "prettier Garmin Connect" into something that tells the user what works for *their* body
(USP, `agent-os/product/mission.md`). Two parts:

1. **What works for you**: ranked personal effect cards aggregated from the ADR 0007 per-session response over the
   full synced history. Works on day one, no new habit needed.
2. **Morning check-in** (small, shipped early to start collecting data): energy, soreness and stiff/sore areas,
   shown next to Garmin's readiness ("you vs. Garmin").

## Decisions (user, 2026-11-20)

- Placement: top 3 cards as a strip on the daily dashboard, plus an `/insights` page with all cards, including
  "not enough data yet (n of m)". Cards link to the sessions behind them (ADR 0007 pages).
- Comparison: next-morning value vs. the personal 7-day baseline, sized in 28-day SD units (ADR 0004 P1/R22).
  Show N. Minimum about 5 sessions.
- Card kinds, all four: per session type; recovery duration (morning 1 + 2); time of day (morning vs. evening, only
  when both groups reach minimum N); back-to-back days.
- Check-in: energy 1–5, soreness 1–5, area chips (list fixed by the architect). Today only, editable all day, no
  back-fill. Prompt on the dashboard until done. Local DB write (V6), never a Garmin write.
- You vs. Garmin: today's pair in one line plus a 14-day two-row strip (rating vs. readiness). Agreement stats later
  (about 20 entries).
- Guardrails: associations, "in your data", N shown; no medical claims; below minimum N say so, never guess.
- Budget (retro 007): ≤ $110eq, Opus ≤ 62%, main ≤ 20%.

## Context

- **Visuals:** none; extend the Morning edition look (`docs/design/direction.md`), 360 / 1440 / 3440, light/dark.
- **References:** see `references.md`.
- **Product alignment:** roadmap "Next: Level 4"; research `docs/product/usp-and-next.md` §3 (#1, #2), §4,
  Guardrails.

## Standards Applied

- global/module-boundaries: new core service + port; web DTOs never expose core types.
- backend/rest-api: new endpoints, additive dashboard fields, PUT within the ADR 0002 §6 filter.
- backend/time-and-clock: "today", morning/evening split and back-to-back days in `garmincoach.sync.zone`.
- backend/kotlin-style: core/app code.
- database/migrations: V6 check-in table.
- frontend/api-layer, ui-states, design-anti-patterns: new dashboard parts, `/insights`, check-in form states.
- testing/test-levels: fakes in core, Testcontainers in app, Vitest in frontend.
- process/delegation, verification, retrospective: team setup, merge checklist, retro 008.
