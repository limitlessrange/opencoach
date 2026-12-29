# Retro 009: Level 5, the "experience" home (ADR 0009)

Date 2026-11-20/21. Scope: home at `/` (70-part body map with zoom, follow-ups, pain patterns, today's call, last
workout with a local route), dashboard at `/day`, V7. Commits 5146622..c63bb5b (170 files, +16.0k/-0.5k).

## Facts
- Contract 5146622 (15:03), Q1 → B11/B12 ruled 15:26 (file mtime 15:26:40, same minute). Backend merged 27df824
  (15:58), frontend 273cdd0 (17:26). Final review: opus (core body/call) + sonnet (adapters, V7, privacy): **0
  must-fix**; ADR gaps → rulings B13-B19 (17:29), fixes merged a9367f5 / c63bb5b.
- Verification on the merged tree c63bb5b (architect, real runs): backend `build --rerun-tasks` 28/28 executed,
  core 411, garmin-client 114, app 361, stub 152 = 1038 tests, 0 fail/skip (Docker up). Frontend lint, typecheck,
  770 tests (load 3.8 < 12), build: green.
- Stub smoke (`-p gc-architect`, default ports): sync SUCCEEDED, seed applied; `/api/home` = call EASY (2 sleep/strain
  signs + readiness), open lower-back + left calf, follow-up lower-back, last workout walk with 120-point route,
  headline worse=basketball/better=strength. `/`, `/day`, `/workouts/<run>` at 360/1440/3440 light+dark: no
  overflow. Body-map zoom at 360 (keyboard activation of the Back region): opens, no overflow; chips 62 px high,
  smallest zoomed shape 38 px (≥ 24 px WCAG 2.5.8; chips are the ≥ 44 px targets). Screenshots in the architect
  scratchpad (not committed).
- Real data (main): V7 applied after a pg_dump, 10 body_log rows migrated from V6, 46 routes backfilled from stored
  FIT files, `/api/home` 200.

## Usage (`tools/usage-report.py --since 2026-11-20T13:54`, before the retro)
Total **$121eq** (target ≤ $120; the window includes part of the design round), opus **52%** (≤ 60%), main **8%**
(≤ 15%). Largest: backend-implementer sonnet $31 (25%), ui-ux-designer opus $20 (body-map pass + reviews, 42 images),
reviewer opus $17, architect $12. Max context: ui-ux-designer 264k, backend-lead 246k (> 200k target).
Duplicate work by a woken Level 4 backend-lead (4 implementer branches, unmerged) is inside these numbers.

## Experiments from retro 008
| # | Result | Decision |
|---|---|---|
| E15 lead→architect files | Q1 file → ruling commit < 1 min; 0 questions first seen in a final hand-off; merging files used | **Graduated** |
| E16 contract semantics | 0 must-fixes from missing derived-field inputs/fallbacks; final review raised ADR-gap should-fixes (SUPPORTS wording vs level, contrast with < 3 other days, tagged "day after") — P3-class, ruled before merge-done | **Graduated**; the remaining class is copy-vs-semantics, covered by P3 |
| E17 per-role stacks | 0 cross-stack hits; frontend-lead used 13101/18181/18190; but the user's real `garmincoach-postgres-1` container was removed by an unscoped compose command | **Graduated** with the rule below |

## What went wrong (root cause → change)
1. **Name reuse woke ended teammates (5 times).** The architect messaged `backend-lead`/`frontend-lead` (the Level 4
   names) instead of `backend-lead-2`/`frontend-lead-2`; the brief from main did not list exact names. Effects: a
   duplicate backend build (unmerged, then deleted), and the B13/B16/B17 fix round merged by an ended lead (green,
   accepted). → delegation.md "Teammate names": unique per-level names, listed in every brief; leads check their
   branch/worktrees before briefing.
2. **Real postgres container removed** (volume intact; main recreated it) by an unscoped `docker compose
   down/rm` in the main checkout. → verification.md: never down/rm/stop/restart default-project services; always
   `-p gc-<role>`.
3. ADR gaps surfaced only at final review (B13-B16): the ADR fixed rules but not every copy-vs-level combination.
   Cheap to fix (one ruling commit, one fix round each side); no change beyond P3.

## Went well
Contract-first with machine-readable companions (`0009-body-parts.json`, `0009-verdict-cases.json`) gave zero
catalogue or verdict drift between backend and frontend. Route backfill from the FIT bytes already stored needed no
Garmin call. Privacy held: the API carries relative metres only (tests assert no lat/lon in JSON).

## Deferred
In `docs/next-levels.md` Level 5: body-map key when nothing is marked, zone-1 time-in-zones copy, INSUFFICIENT_DATA
reason, pattern grouping by name, short walks as "last workout", designer's anti-pattern proposals; backend: REST
case for reasons size, one clock idiom in BodyService, ADR 0006 note on the test-only app → garmin-stub edge.

## Process note
`agentic-specialist` was not run: main asked to close the retro quickly (user waiting). The two changes above are the
architect's, from direct evidence. Next retro evaluates them.

## New experiments (Level 6)
| # | Hypothesis | Check |
|---|---|---|
| E18 | Unique per-level names stop wakes of ended teammates | Wakes of a teammate from an earlier level: 0 |
| E19 | Scoped compose rule stops damage to the user's stack | Default-project containers stopped/removed by the team: 0 |
