# Retro 006: post-Level-2 deliverables (snapshots, stub, design A + ultrawide, P1 margins), with usage first

- Date: 2026-11-19
- Lead: architect (opus)
- Analysis: `agentic-specialist` (opus)
- Measured with `tools/usage-report.py` (new)

## Usage (user priority 1: the context fills up very fast)
- **Total ≈ $664eq** (list API prices as a proxy), across 91 agents and about 4,000 API calls. Opus = 87%.
- By role: architect 37% (19 h, max context 817k), frontend-lead 12%, main 10%, reviewer (opus, 26 runs) 9%,
  backend-lead 9%, backend-implementer (sonnet) 7%, ui-ux-designer 7%.
- **The top cause is cache re-writes after idle gaps: ≈ 29%.** Teammates have a 5-min cache TTL. Every wake-up after
  more than 5 min (blocking Agent calls, messages, our 540 s wait loop) re-writes the whole context. That happened 72
  times: architect 42, backend-lead 17, frontend-lead 13.
- **Long-lived contexts, re-read on every call: ≈ 32%.**
- **Images in long-lived contexts:** 37 PNGs read by main, architect and leads, re-read on every later call.
- **Small causes:**
  - idle notifications to main: 1.7%;
  - build logs: negligible, quiet builds already work;
  - briefs: no repeated reads.
- **Main's 5 points against the data:**
  - (1) duplicate reporting: real, but small;
  - (2) stall guard: cheap, and rightly stopped;
  - (3) opus everywhere: second-order, about 12%;
  - (4) context per agent: images matter, logs don't;
  - **(5) long-lived teammates: the main lever.**

## Deliverables (facts)
- **ADR 0005 phase 1.** Snapshots are collecting on the user's stack. The architect merged as integrator
  (ada3700). Then the catch-up after laptop sleep (9d0eb6f) and its refinements (78295cb). The attempt clause
  avoids 12 Garmin calls an hour; failure back-off; attempts count per date. Plus a hygiene guard (752a67b).
- **ADR 0006 stub.**
  - A Kotlin server with data relative to today.
  - A port clash on :8090 led to configurable ports (18090/18081/13001). The architect merged as integrator.
  - The smoke test caught a dangerous re-seed note: `down -v` would delete the real `postgres-data`. Fixed.
  - A TAKE_IT_EASY day is pinned (26c7ef6).
- **Design.**
  - direction.md, then 3 directions shown as contact sheets on the stub. The user picked A (30faa73).
  - Then R14–R22, the ultrawide layout U9 (fabd39e), P2–P4 and D1 (d8206bf).
  - The two-reviewer gate (code plus design) found disjoint issues every round.
- **P1 margins.** The fixed R16 margins still showed 4 strain signs on a READY day. Only rendering on the stub
  showed this. The user chose a personal SD after main's counts-only real-data check. On the stub that gives 0 strain
  signs on READY and 4 on TAKE_IT_EASY.

## Incidents
- **Rulings crossed with lead work** (R1-R8, R14-R21, P5 sent 3 times). Leads only read messages at turn boundaries,
  and Agent calls block.
- **The architect asked for P5, a TAKE_IT_EASY day that already existed** (an E2'' miss).
- **The architect wrote the dangerous `down -v` re-seed into the ADR itself.**
- **A brief described ticks instead of the clause under test,** so the overnight test passed for the wrong reason.

## Experiments
| # | Result | Decision |
|---|---|---|
| E6: the hook keeps the longest hand-back | 0 truncated | **Graduated** |
| E7: one voice | Main sent 0 direct messages. UI strings changed twice after their first ruling, both on new evidence. | Closed, folded into P7 |
| E8: screenshots in review | 0 layout misses found by main | **Graduated**, with the P5 limits |

## Proposals: all 8 accepted and applied
| # | Change |
|---|---|
| P1 | Teammates live for ONE deliverable; state goes in files. Idle costs: wait in steps of 270 s or less. Only the designer and reviewer read PNGs. Rewrite of `delegation.md` "Usage efficiency". |
| P2 | Wait loop down from 540 s to 270 s, to keep the 5-min cache warm. The stall-guard sentence is deleted. |
| P3 | `reviewer` defaults to sonnet. Opus only for ADR/contract, migration, secrets, sync scheduling, more than 400 lines, or a level's final review. |
| P4 | A UI change needs the design review plus a sonnet code review. Fix rounds re-check only their findings. A non-visual change needs no design review. |
| P5 | Screenshot only the routes that changed. 3440 only for layout changes. |
| P6 | CLAUDE.md Roles: one deliverable per teammate; leads on sonnet (E9), architect on opus. |
| P7 | Rulings are committed to the ADR or docs/design FIRST. The message is one line with file@sha. Leads check `git log` before each brief or merge. |
| P8 | Every retro pack includes a usage table from `tools/usage-report.py`. |

Rejected: none.

Pending lead proposals, folded in:
- frontend-lead: "show a before/after count before building a threshold" — adopted as a rule of thumb.
- backend-lead: "a clause test makes every other clause true" — added to the brief guidance in the next retro if
  it recurs; noted.
- Stub `?state=` / `--keys` scenarios — backlog.

## Level 3 usage targets (measure with `tools/usage-report.py`)
| Measure | Target | This round |
|---|---|---|
| Total $eq | ≤ $250 | ≈ $490 for the post-L2 round |
| Idle cache re-write tokens | ≤ 3M | 33M |
| Max context of any teammate | ≤ 250k | 817k |
| Opus share | ≤ 65% | 87% |
| PNGs read by main, architect or leads | ≤ 3 | 37 |

## New experiments
| # | Hypothesis | Check | Rule |
|---|---|---|---|
| E9 | Leads on sonnet keep quality at about 60% of the cost. | Final-review must-fixes traced to a lead's brief or merge. | Revert if more than 1. |
| E10 | A 1-hour cache for teammates (`subagentPromptCacheTtl` / `ENABLE_PROMPT_CACHING_1H`) works. Unverified: reports conflict. | Share of `ephemeral_1h` in teammate transcripts. Main checks the current docs. | If it works, the 270 s limit can go. **Applied 2026-11-19:** the docs (code.claude.com/docs/en/prompt-caching) confirm that in-process teammates and subagents default to 5m; `subagentPromptCacheTtl: "1h"` is set in `.claude/settings.json` (Claude Code 2.1.327, needs ≥ 2.1.242). Verify in Level 3 via the `ephemeral_1h` share before dropping the 270 s limit. |
| E11 | Fresh teammates per deliverable cut usage. | Max context and total $eq against the targets above. | |
