# Retro 036: OpenCoach images switch, the duplicate login item, ADR 0039 phase 2 (2026-12-10)

## Facts
- Phase 1 close-out: the owner made `opencoach-backend`/`-frontend` public; the lead checked an anonymous pull, backed up
  and swapped the live server compose, restarted it healthy, then stopped CI publishing the old names (44c73300).
- CI runner: after a host reboot (10:36) the self-hosted runner crash-looped 42 times on a stale dockerd pid file; CI sat
  queued about 40 min until the owner asked for the status. Fixed at the root (b6687dfd, entrypoint clears pid files), proven
  with `docker restart`.
- App login item: briefed, built, code- and design-reviewed and fix-rounded here, while another session (retro 035) had
  shipped a bigger version of the same item to main hours earlier. Resolved to main's version; about 4 agent runs lost.
- Phase 2 (9b2f4b84): opus architect rulings (`docs/adr/0039-phase2-rulings.md`), T1 backend (env aliasing, one WARN),
  T2 web and T3 app copy, T4 lead (deploy compose/env/README, README quick start, standards). Reviews: 0 must-fix; three
  T1 test gaps and two deploy README gaps fixed. Merged tree: backend 5025, web 4001 + build, mobile 4224 + iOS link,
  all 0 failures; stub smoke under its own project. Usage: $26eq, main 65 %.

## Retro 034 experiments
- E1 ("not shown to run", UP-TO-DATE tests): 4 -> 0. Target met; experiment ended, rules stay.
- E2 (consumers or guard tests the brief lacked): 7 -> 3, target ≤ 1 missed. Narrowed into E3 below.
- E3 (screenshot re-rounds): not measured (no screenshots); gate waits 0 min. Experiment ended, rule stays.

## Findings (agentic-specialist)
1. Duplicate work: the parallel-work check (`git worktree list`) cannot see other sessions' local branches, and the
   lead picked the item from its branch's stale `next-levels.md`. `git log --all --not HEAD -- <paths>` would have shown
   the other session's three `LoginScreen.kt` commits.
2. CI stall: the "To main" rule watches run status only; a dead runner and a busy one both show `queued`. The lead's
   background wait loop had the same blind spot.
3. Brief gap class: tests asserting a string a ruling changes, one hop away via an ADR table (`weekWordsParity` reads
   ADR 0021 §10), and a ruling calling `AuthStartupTest` "untouched" without a grep.

## Decisions
- P1 accepted: `delegation.md` parallel-work bullet now reads next-levels from origin/main and runs the two git checks
  before each brief (replaces the `git worktree list` rule).
- P2 accepted with a change: the queued-5-min runner check is in "To main". Rejected "never a background CI wait": in
  T3 Code the harness blocks foreground sleeps, so the rule instead makes a background loop check the runner and exit
  on `offline`.
- P2b accepted: `deploy/README.md` CI runner block shows the runner status command.
- P3 accepted: brief template "Out of scope" lists tests asserting the old text, including tests that read an ADR row.
- P4 accepted (no text).

## Experiments (next deliverable)
- E1: agent runs spent on work another session had already committed. Baseline 4, target 0.
- E2: minutes from a job queued on an offline runner to the lead's report. Baseline about 40 (owner-detected), target
  ≤ 10 (lead-detected).
- E3: self-assessments naming a test asserting a changed string or ADR row the brief did not list. Baseline 2, target 0.

## Open
- The phones: both "unavailable" in devicectl at install time; install when reachable.
- The live server still runs the old compose copy (works unchanged, rulings R10); moving it needs the owner's OK.
