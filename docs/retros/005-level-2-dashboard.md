# Retro 005: Level 2 daily dashboard (first three-lead run)

- Date: 2026-11-19
- Lead: architect (opus)
- Analysis: `agentic-specialist` (opus)

## Facts
- **Delivered:**
  - ADR 0004 (dashboard, baselines, readiness, exact REST contract), plus 12 numbered rulings, the R5 and R12
    extensions, and the §5 rule "so far today".
  - Backend: 487f108, ea41e81, 136f59d.
  - Frontend: 310d728 … ee49442.
  - Follow-ups during the level: ADR 0005 (snapshots), ADR 0006 (stub), the `ui-ux-designer` agent and
    `tools/screenshot.mjs`.
- **Integration:** real frontend + real backend on a copy of the real DB.
  - The contract checker found 0 problems over 203 days.
  - 16/16 layout checks passed with no overflow.
  - 0 contract reversals.
- **Final review:** 0 must-fix, 3 should-fix (all fixed or deferred with a reason).
- **Browser check (main):** 1 layout must-fix. All 4 code reviews had missed it. 1 product issue, which led to
  ADR 0004 §5 and ADR 0005.
- **Flaky test:** root cause proven (a wildcard WireMock bind lets another process steal 127.0.0.1 requests). Fixed
  across all 9 classes and proven with 30/30 runs.
- **Hand-back files:** 23 of 23 spawns. Recoveries: 0. Stall-guard nudges: 0.

## Experiments
| # | Result | Decision |
|---|---|---|
| E4: parallel implementers | Frontend: 31 agent-min in 21.5 min wall time. Backend: about 7 min overlap, derived from transcripts. 0 conflicts. 0 lost hand-backs. | **Graduated** (P4b): foundation commit first, disjoint files, all parallel spawns in one message, reviews in detached worktrees. |
| E2'': rulings that rest on facts cite their source | 0 reversals over about 14 rulings plus the b' feasibility check. A stale claim about the user's DB showed a gap. | **Graduated and extended to live state** (P5a): run it now, don't recall it. |

## What went wrong (root causes)
1. **Hand-backs shrank on retry, in 20 of 23 agents.** The final file was shorter than the agent's first report.
   Claude Code re-prompts after the inevitable delivery failure, and agents compress the report each time. The rule
   "resend the full report" failed 20 of 23 times. *Tooling*: fixed in the hook (P1).
2. **Contradicting duplicates.** CLAUDE.md still said "send one spawn first" and "Only the lead merges", while E4
   needs all spawns in one message and there are now three merging leads. *Missing cleanup*: P2 deletes the
   duplicated protocol from CLAUDE.md.
3. **Shared working tree.** The architect's `git add -A` swept up frontend-lead's file. The rule that followed
   wrongly exempted the architect. *Standard scoped too narrowly*: P4a.
4. **Double ruling.** Main sent wording straight to frontend-lead while the architect also ruled. One label changed
   3 times. *Missing standard (main's role)*: P4b.
5. **A stale claim about live state.** The architect said "compose DB unchanged" after main had restarted the user's
   backend. *E2'' too narrow*: P5a.
6. **`pkill -f` denied.** That was correct. Nothing said how to stop your own processes. *Missing standard*: P5b.
7. **`worktree add … HEAD` resolved to main's HEAD.** Agent cwd resets between Bash calls. *Tooling*: P4a uses
   `git -C` and explicit SHAs.
8. **Merges can't be verified in the main copy** (the user's `next dev` runs there). *Ambiguous standard*: P4a.
9. **Layout was judged by CSS arithmetic.** 4 reviews missed a 360 px overflow. *Missing in the agent files*: P6.

## Proposals: all accepted and applied
| # | Change | Where |
|---|---|---|
| P1 | Within 2 minutes, a shorter re-submission is treated as a retry and saved as `.retry.md`. The longest copy stays `<name>.md`. Tested: long, then short, then a resume after 2 minutes. | `.claude/hooks/save-handback.sh` |
| P2 | The duplicated protocol (Brief, Hand-back, Contract-first, Review loop, Worktrees) is deleted from CLAUDE.md and replaced by a pointer plus a short Verification block. | `CLAUDE.md` (-25 lines) |
| P3 | The brief template says "seven sections", the ≤600-word target and no `name` parameter. "Lead decides" now means the lead that owns the area. Retry rule. The 3 idle/E5 bullets are condensed into one. | `process/delegation.md` |
| P4 | Worktrees with `git -C` and explicit SHAs. Merges are verified in a detached worktree, never by building in main. Explicit-path commits for anyone in main. **Main's role: findings go only to the architect, which turns them into rulings.** E4 graduated. The duplicated parallel-work bullet is deleted. | `process/delegation.md` |
| P5 | E2'' is extended to live state. New Integration row: a copy of the DB, own ports, stop processes by PID only, and migrations on the user's DB are the user's call. | `delegation.md`, `verification.md` |
| P6 | Screenshots are part of reviewer and frontend-implementer verification. Without a backend or stub, the report must say "layout NOT verified". The ui-states link is fixed. | `reviewer.md`, `frontend-implementer.md`, `ui-states.md` |

Pending proposals from frontend-lead (6) and main (1) were accepted inside P1–P6. frontend-lead's "read the largest
file" was replaced by P1, which enforces it in the hook. backend-lead's "build-time check against `dynamicPort()`"
was already asked for in its next merge (rule: `testing/test-levels.md`).

Rejected: none.

Consistency check:
- CLAUDE.md went from 152 to 127 lines; delegation.md is now 91 lines.
- There are no remaining "one spawn first", "Only the lead merges", "six sections" or "Any retry" strings.
- Every `index.yml` entry exists.

## Not verified, and the event that closes it
- **b' phase 2 comparison.** Closes when `daily_progress` has at least 7 past days (ADR 0005).
- **Design overhaul.** The current UI matches the anti-patterns. This is the next deliverable, with `ui-ux-designer`
  against the ADR 0006 stub.

## Experiments for the next deliverables
| # | Hypothesis | Measure | Rule |
|---|---|---|---|
| E6 | The hook keeps the full report. | For agents with a `.retry.md`, `<id>.md` is the largest file (target 100%). Reports based on truncated hand-backs: 0. | Revert if a resumed agent's new report lands in `.retry.md`. |
| E7 | One voice for rulings. | Rulings or wording main sends straight to leads (target 0). UI strings changed after their first ruling (target ≤ 1). | Keep if met. |
| E8 | Screenshots in review catch layout bugs. | Layout must-fixes found by main after code review (now 1, target 0). Count of reviews reporting "layout NOT verified". | Keep if met. Revisit once the stub exists. |
