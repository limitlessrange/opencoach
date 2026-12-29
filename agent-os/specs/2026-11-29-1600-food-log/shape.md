# Food log + adaptive target — Shaping Notes

## Scope
MyFitnessPal replacement (slice 2 of the week planner + coach work). Contract and rules: ADR 0022.

## Decisions (AskUserQuestion, 2026-11-29)
- Food log v1 (asked during slice 1 shaping): ate my planned meal, search + barcode, quick add / describe, daily target.
- Daily target: **Adaptive** (start from Garmin's burned calories; learn real expenditure from intake vs weight trend).
- Pace: **0.5 kg/week** (safety floor always applies).
- MFP history: **Yes, try to import** (Garmin food log, read-only).
- Commits: **Yes, mainline again**.

## Spikes
- Open Food Facts staging (no personal data): v3 product read shape and nutriment names; `product_not_found` on a miss;
  search-a-licious `GET /search` parameters (`q`, `langs`, `page_size`, `page`, `fields`). Limits 15 product reads/min,
  10 searches/min per IP; ODbL attribution.
- Garmin food-log DTO fields in the official spec; daily-summary kcal only in `raw` today.

## Context
- Visuals: none. References: ADR 0021 code (planner, Mealie, LanguageModel port, weight trend, CoachContext).
- Retro 022 experiments in play: X1 (fresh agent per task), X2 (invariant-first: S1/S2), X3 (tools first).
