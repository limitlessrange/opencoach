# Retro 007: Level 3, workout response view (ADR 0007)

- Date: 2026-11-20
- Lead: architect (opus); backend-lead and frontend-lead on sonnet, fresh for this level (retro 006 P1/P6)
- Analysis: `agentic-specialist` (opus)
- Range: d0fcedc..450acef, 36 commits, 63 files, +5795/-72. Usage measured with
  `python3 -I tools/usage-report.py <session> --since 2026-11-19T15:59:44+01:00`.

## Usage (all targets but opus share met)
| Measure | Target (retro 006) | Level 3 |
|---|---|---|
| Total $eq | ≤ $250 | **$71** incl. the retro (post-L2 round: $490) |
| Idle cache re-write tokens | ≤ 3M | **1.6M** (33M) |
| Max context of any teammate | ≤ 250k | **195k** (designer); main 299k (817k) |
| Opus share | ≤ 65% | **67%** incl. the retro, missed (main 26%, designer 18%, architect 15%) |
| PNGs read by main, architect or leads | ≤ 3 | **3** (main) |
| 1-hour cache share (new column) | | **100%** for every role |

`tools/usage-report.py` gained `--since` (level-scoped reports in a long session) and a `1h %` column.

## Deliverables (facts)
- ADR 0007 contract committed first (ebdaa56); rulings W1–W10 and W8a all committed before they were announced.
  The plan's "night 1 = same day for morning sessions" was corrected in §1 (that sleep is the night *before*).
- Backend: core `WorkoutResponseService` reusing `DashboardService`, three endpoints, stub scenarios (ADR 0006 rows
  -2/-1). 701 tests on the final tree.
- Frontend: `/workouts`, `/workouts/[id]`, dashboard day links, shared verdict helper. 436 tests.
- Final review (opus): 1 must-fix (detail crash on `comparison.typical: null`). Fix round with the user's U10
  (morning headings, not-yet copy, `response.before` starting point), VO2 max label, Intensity no-wrap.
- Verified on the merged tree ea56056: backend `build --rerun-tasks` fresh XML, frontend at load 5.3, own stub smoke
  (55 workouts; overlap, NOT_YET, drops and after-midnight cases present), 0 overflow at 360/1024/1440/3440.
- Real data (main, counts only): 0 null `type_key`, 0 null `start_time`, `recovery_heart_rate` on 2/92,
  Body Battery "—" on one basketball = real absence.

## Incidents
1. **Rulings crossed with a merge.** W1 sat in the ADR about 1 h before ba3042f merged without it; W2–W4 landed 19 s
   before. The lead's own questions were also numbered W1–W3. Cost: 2 follow-up merges.
2. **Branch tree built instead of the merge SHA,** twice (ccedfce, 826eced). The final run on the merged tree found
   nothing extra, but the rule existed and wasn't followed.
3. **The plan's @SpringBootTest e2e test** was missing from the first merge and needed two asks.
4. **Contract nullability:** `typical` typed non-null in `lib/api.ts`, the fixture hid it, and the page crashed.
5. **frontend-lead stalled about 25 min, twice,** after ending its turn to wait for a background event.
6. **The architect nudged 5 subagents needlessly:** "ended without SubagentHandback" is the teammate quirk; the
   files were in `.claude/handbacks/`.
7. **The architect's overflow grep used a wrong field** (always 0); caught and rerun.
8. **Copy took two rounds** (W8, W8a): "tomorrow" is wrong when NOT_YET is today's unsynced morning. No rule change;
   noted for the architect.
9. **Frontend flake = machine load** (3/20 failing runs at load 12–25 on 12 cores, all timeouts) → W5.

## Experiments
| # | Result | Decision |
|---|---|---|
| E9: leads on sonnet | 1 final-review must-fix traced to a lead (frontend types). Process misses (incidents 1–3) broke existing rules. | **Keep**; graduate after Level 4 if ≤ 1 again and the merge checklist is complete in every hand-off |
| E10: 1-hour teammate cache | 100% 1 h writes; idle re-writes 1.6M vs 33M | **Graduated**: the 270 s wait rule is removed (P1) |
| E11: fresh teammates per deliverable | $71 vs $490; max teammate context 195k vs 817k | **Graduated** |

## Proposals
| # | Change | Decision |
|---|---|---|
| P1 | delegation.md: every wait is foreground, never end a turn on a background event; `timeout 590` steps, check after 50 min; the 270 s/5-min cache text replaced by the 1 h cache fact | Accepted |
| P2 | delegation.md: "ended without SubagentHandback" = teammate quirk; `ls .claude/handbacks/*-<id>*` before any nudge | Accepted |
| P3 | delegation.md: merge checklist (ack rulings seen, merge, verify AT the merge SHA with `rev-parse` quoted, map plan acceptance to tests); only the architect numbers rulings, leads use Q<n>; "hold merge" before a pending ruling | Accepted |
| P4 | verification.md: load rule (W5); screenshot overflow by exit code, a grep must match a known positive | Accepted |
| P5 | api-layer.md: nullable fields stay `| null`, one fixture per null/enum branch, rendered by a test; reviewer.md checks it | Accepted |
| P6 | design-anti-patterns.md: the designer's 4 entries (scaling SVG chart labels, misaligned side-by-side rows, ragged list stats, single-accent ordered bars) | Accepted |
| P7 | ui-ux-designer.md: proposes standard entries in its hand-back; the architect adds them (fixes the scope conflict with CLAUDE.md) | Accepted |
| P8 | CLAUDE.md reviewer model | Rejected: already "sonnet (opus for risky diffs)" |

## New experiments (Level 4)
| # | Hypothesis | Check | Rule |
|---|---|---|---|
| E12 | The merge checklist removes merge races | Follow-up merges caused by a ruling that existed before the merge (target 0); hand-offs quoting the merge-SHA `rev-parse` (target 100%) | Revert if a lead waits > 10 min on an ack |
| E13 | Foreground waits end stalls | Lead gaps > 10 min ended by a nudge (target 0); needless subagent nudges (target 0) | |
| E14 | The nullability rule closes the contract-type class | Final-review must-fixes on nullability/enum coverage (target 0); ADR-nullable fields with a null fixture (target 100%) | |

## Level 4 usage targets
Two features (effect cards, morning check-in): total ≤ $110eq; opus ≤ 62%; main ≤ 20% share and ≤ 200k context;
max teammate context ≤ 200k; idle re-writes ≤ 2M; PNGs read by main, architect or leads ≤ 3; lead stalls needing a
nudge: 0.

## Not verified
- Both mornings `NOT_YET` on screen: no stub workout is in that state (unit tests only). Closing event: a stub
  scenario with a session after today's wake, in the Level 4 stub work.
