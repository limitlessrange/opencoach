# Retro 010: Level 6, UI/UX overhaul (phone-first, whole app)

Date 2026-11-21 (12:43-~19:40 local, ~7 h wall clock). Spec `agent-os/specs/2026-11-21-1243-ui-ux-overhaul/`.
Design artefacts on `design/l6` (wireframes e4ece6b, look 886ac94, system.md 2f48406/33ea040); build on
`lead/fe-l6` merged to main by fe-l6 as **c8427db** (verified there: lint, typecheck, 801 tests, build green).

## Facts
- Two user review rounds, both approved as is (round 1: + energy in the one-save check-in, bottom tab bar).
- Home at 390 on the worst-case stub (11 open, 10 due): 4,035 px before (5,734 at 1440 on real data) → 1,456-1,475
  in the build; first screen (call + body + last workout) ~612-632 px (rule ≤ 640). Every page within budget except
  Day (+28 px, accepted). No overflow 360-3440. Frontend 793-796 tests green on the fe-l6 tree (fe-l6's runs).
- Single source `docs/design/system.md`; old direction files superseded; 7 anti-pattern entries (per-item blocks,
  page-length budget, not-enough-data rows, pre-picked answers, same box for every tier, numbered unranked reasons,
  two navs at once).
- Final sign-off: design-l6 signed off c8427db on critic-l6's final pass plus fe-l6's report (every listed item done,
  incl. the Workouts filter at 360 and the Today polish; Today 1,497, Day 1,686, Workouts 1,272 at 390). No second
  critic round (the user found it too slow).

## Usage (`tools/usage-report.py --since 2026-11-21T11:43`, before the retro)
**$65eq** (≤ $100), opus **38%** (≤ 55%), main **21%** (target ≤ 10%: missed). Largest: frontend-implementer sonnet
$29 (46%), main $14, design-l6 $9, visual-l6 $4. Max context: frontend-implementer 333k, main 284k (> 200k).

## Experiments
| # | Result |
|---|---|
| E18 unique names | 0 wakes of earlier-level teammates (design-l6/visual-l6/critic-l6/fe-l6 used) — **graduate** |
| E19 scoped compose | 0 default-project containers touched (stacks gc-design-l6, gc-fe-l6) — **graduate** |

## What went wrong (root cause → change)
1. **~7 h for a no-feature redesign; the user called it too slow.** Serial gates (wireframes → user → look → user →
   build → critic → fix → critic) each waited on message round trips. → Next design level: one user round when the
   IA is not in question; critic runs in parallel with the visual/build pass, not after it; the lead batches all
   findings into ONE fix list per round.
2. **fe-l6 idle ~1 h**: its subagent hand-backs reached main instead of fe-l6, so fe-l6 waited for results it never
   saw, and design-l6/main re-sent the same lists (3x "go", 2x the fix list). → Leads poll `.claude/handbacks/`
   for their own subagents' files before waiting; a message to a teammate that says "already sent" must repeat the
   content, not refer to it.
3. **design-l6 had no Agent tool**, so the planned critic/visual subagents were spawned by main as teammates; two
   visual-l6 builds landed on two branches (one reverted, 20a52e3) and the first brief's rulings crossed the build.
   → Briefs state up front who spawns whom; teammates get one branch name in the brief and commit only there.
4. **Main 21%** (target ≤ 10%): relaying, nudges and the spawn work above. Fixing 2-3 removes most of it.

## Went well
Measured budgets (sips heights, first-screen y) instead of "looks shorter"; critic-l6 at sonnet cost $1 for three
passes; no data-contract change; the anti-pattern test caught the wireframe CSS before merge.

## Deferred
"What works" tab wraps at 320; workout tile h2 lost "Last workout"; NOT_YET copy in two places; route direction hint
on the workout page; other should-fixes in `.claude/handbacks/fe-l6-level6.md`.

## Process note
`agentic-specialist` not run (user asked to finish quickly). Changes above are design-l6's, from direct evidence.
