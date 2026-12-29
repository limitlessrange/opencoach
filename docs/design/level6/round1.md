# Level 6 review round 1: wireframes

- Date: 2026-11-21. Owner: design-l6. Spec: `agent-os/specs/2026-11-21-1243-ui-ux-overhaul/`.
- Artefact: low-fi static routes `frontend/app/wire/*` (index `/wire`: budgets + "what moved where"), stub-shaped mock
  stretched to the real worst case (11 open spots, 10 follow-ups due; the stub seed itself has 2).
- Critique: heuristic pass by design-l6 (critic-l6 could not be spawned at that point): first screen, ≥ 44 px targets,
  page-length budgets, one primary action per card, wording. Fixed before review: no pre-picked "Same" (a default would
  write fake answers into the patterns), tally "5 of 7" no-wrap, duplicate check-in title.

## Measured (390 px, full page)
| Page | Before (stub) | Wireframe | Budget |
|---|---|---|---|
| Home | 4,035 | 1,632 (first screen: call, body card, last workout) | ≤ 1,690 |
| Check-in, all 10 spots | 10 blocks / 10 saves | 1,168, one save | ≤ 1,100 (1.3 screens) |
| Day details | 3,727 | 1,365 | ≤ 1,690 |
| What works | 3,239 | 1,062 | ≤ 1,690 |
| Workouts (20 rows) | 3,314 | ≤ 1 screen per page | ≤ 1,300 |
| Settings | 2,831 | ≤ 1 screen | ≤ 844 |
Home at 1440: 925 px (one screen). No horizontal overflow at 360/390/1440.

## User feedback (via main, 2026-11-21)
- **Approved as is.**
- (a) Energy moves into the morning check-in and is saved with its single Save (no longer saved on tap): **yes**.
- (b) Phone navigation = bottom tab bar Today · Days · Workouts · What works · Settings; wide = one top bar: **yes**.

## Carried into round 2
- Wide home: body figure larger, check-in shows all due spots (room exists); disclosures need a visible affordance.
- Look: Morning edition faces and tokens continue; boxes must not become a uniform card grid (anti-pattern).
