# Retro 001: Level 1 (Garmin connection and sync)

- Date: 2026-11-18
- Lead: architect (opus)
- Analysis: `agentic-specialist` (opus)
- Previous experiments: none (first retro)

## Facts
- Delivered:
  - 3 backend modules, the frontend, Docker Compose, and V1 + V2 migrations.
  - ADR 0001.
  - The harness: CLAUDE.md, 18 standards, 6 agents, settings and hooks.
- Tests (`./gradlew build --rerun-tasks`, all executed): garmin-client 68, core 52, app 88. Frontend: 21.
- Delegations:
  - 9 subagent runs: 6 sonnet, 3 opus.
  - The first 4 spawns were rejected because of the `name` parameter.
  - Wave 1 (4 parallel worktrees) merged with zero conflicts.
- Hand-backs: **0 of 9 final responses reached the lead.** The tool reported "SubagentHandback: the agent that spawned you is no longer running". The lead fell back on inspecting worktrees and git status about 9 times.
- Review:
  - Round 1: 3 must fix (403 aborting the run, enrichment starvation, a stalled body blocking the run) and 6 should fix. All fixed in 168b40c.
  - Round 2: 0 must fix and 3 should fix, fixed in 9778f80. 3 nits were deferred to `docs/next-levels.md`.
- False green: the round-1 reviewer's "build passes" came from a fully cached build. No tests ran.
- The user stepped in twice:
  1. To get the findings fixed and the delegation protocol written.
  2. To add this retro process.
  The lead had also sent its "done" report before those instructions were processed.

## Specialist findings (summary)
Full hand-back: `.claude/handbacks/retro-001-specialist.md`. That folder is local and gitignored; the summary below is the durable record.

| # | What went wrong | Root cause |
|---|---|---|
| b1 | Hand-backs were lost. The harness even mandated "final response, never SendMessage", but on this Claude Code version the report is the `SubagentHandback` call's message, and delivery fails once the spawner is gone. | tooling + brief |
| b2 | A cached build was reported as green. | missing standard (fixed before the retro in be289bf) |
| b3 | All 3 must-fix bugs were HTTP or sync failure modes. Two tests locked in wrong behaviour, and two tests didn't reach the code path they claimed to test. | brief + missing standard |
| b4 | "Done" was reported while user instructions were still open. | missing DoD item |
| b5 | Spawns were rejected because of the `name` parameter, and all 4 were sent at once. | tooling, no rule |
| b6 | Briefs of 1–1.5k words restated the ADR instead of pointing to it, yet still missed key facts. | brief |
| b7 | The frontend Dockerfile wasn't covered by verification. The settings allowed `npx tsc` (fails on a clean checkout). BSD `sed` caused trouble. | tooling |

Went well: contract-first design with worktrees, the independent opus review, the `--rerun-tasks` discipline once adopted, and the durable-file fallback (it worked 2 out of 2 times).

## Proposals
All 15 were accepted and applied.

| # | Change | Why accepted |
|---|---|---|
| P1–P3 | Two hooks. The PreToolUse `SubagentHandback` hook saves every hand-back to `.claude/handbacks/<type>-<id>.md`. The SubagentStop hook blocks an agent that stops without one, and is loop-guarded by `stop_hook_active`. Settings: hooks added and `npx tsc` removed; the deny rules are unchanged. | Fixes b1 at the harness level, without relying on agent discipline. **Verified live:** an `Explore` spawn's delivery failed, but the hook saved its hand-back. I added `Explore` to the matcher because the agent type the hook reported was `Explore`. |
| P4, P8, P11–P13 | The hand-back contract becomes "`SubagentHandback`, hook-saved file is the source of truth, and SendMessage a one-line pointer on error" in CLAUDE.md, `delegation.md` and all agent files. This removes the false claim in reviewer.md. | b1 |
| P5 | Briefs point to files instead of pasting them (target ≤ 600 words). No `name` parameter. Send the first spawn alone. | b5, b6 |
| P6 | The level DoD now requires the "done" report to list every user instruction with its status. | b4 |
| P7 | Note in CLAUDE.md commands: on macOS, BSD sed needs `sed -i ''`; prefer the Edit tool. | b7 |
| P8–P10, P15 | Each failure-mode test cites a row in `http-failure-modes.md` or a line in the ADR. Hand-backs include a mutation check ("reverted X -> test Y failed"). Tests assert the ADR or table, never "what the code does". The duplicated line in `delegation.md` was removed. | b3 |
| P14 | The frontend verification builds the Docker image when the Dockerfile, `next.config` or package files change. | b7 |

Rejected: none. Every proposal traced to evidence and was small. The only risk was the SubagentStop gate, which is mitigated by the loop guard and by the experiment E1 revert rule.

Before the retro, as part of the protocol work, I added `garmin/http-failure-modes.md` (the review findings turned into a table) and `process/{delegation,verification,retrospective}.md`.

## Consistency check (done)
- `index.yml` and the standards files match one-to-one, and the index is sorted alphabetically.
- No remaining "final response" wording in CLAUDE.md, the agent files or the standards.
- `settings.json` is valid JSON. Both hooks were dry-run with sample input:
  - require-handback: no file gives exit 2; a saved file gives exit 0; the loop guard gives exit 0.
  - save-handback: also exercised live.

## Experiments for Level 2

| # | Hypothesis | Measure | Keep/revert rule |
|---|---|---|---|
| E1 | Hook-saved files make delivery independent of whether SubagentHandback succeeds. | Target 100% of spawns with a `*-<id>.md` file. Target 0 lead recoveries via worktree or git status. Count pointers sent to the wrong recipient (target 0). Control test: before Level 2, the team-lead session spawns one foreground trivial agent. If it delivers and a teammate spawn doesn't, the hypothesis is confirmed. | Revert the SubagentStop gate if it loops. If the control spawn also fails, the cause is not teammate-specific: drop the "teammate" wording and keep the file-first rule. |
| E2 | Pointer-based briefs of ≤ 600 words, with the first spawn sent alone, lose nothing. | Brief word counts; spawn rejections (L1: 4); "brief lacked" items in self-assessments. | Revert the cap if "brief lacked" items rise. |
| E3 | A mutation check per fix or failure-mode test stops tests that lock in wrong behaviour. | Reviewer findings of the type "test doesn't prove its claim" (L1: 4); round-1 must-fix count (L1: 3). | Keep if both drop; otherwise reconsider. |

## Addendum: hand-back delivery

Addendum (2026-11-18): b1's cause 'lead ended its turn' is disproved: 3 foreground spawns by the teammate lead `architect` also failed. New hypothesis, not yet confirmed: SubagentHandback cannot reach a spawner that is an agent-team teammate. Until a control test runs, the hook-saved file is the delivery channel.

Evidence:
- Foreground spawns (the should-fix implementer, the specialist, Explore) failed `SubagentHandback` just like the background ones.
- Hook-saved files: 3 of 3 since the hook was added.
- Pointers sent to `main` reached the team-lead, not the architect; pointers sent by name (`architect`) arrived.
- Built-in types record their own `agent_type` in the file name (`Explore-<id>.md`).

Applied: specialist addendum proposals P1-P3. Every brief names the lead (`Lead: architect`), the lead reads `.claude/handbacks/*-<agent_id>.md` after every spawn, the fallback pointer goes to the lead by name, and blocking steps run in the foreground. Should-fixes from the 168b40c review were already closed in 9778f80, each verified by a revert check.
