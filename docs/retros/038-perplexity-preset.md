# Retro 038: Perplexity as a coach model kind (ADR 0021 R48)

## Facts
- Owner, 2026-12-12: "Can my friend add perplexity in the app?", then research first, "my friend is not in IT, this
  should be easy", "build and test afterwards", "merge and deploy". One session, lead = main, 19:15Z to 22:09Z.
- Research (two haiku fetch agents): Sonar chat completions sunset 2026-09-27 and never took custom tools; the
  Orchestrator API (`https://api.perplexity.ai/orchestrator/v1/`) is OpenAI Chat Completions compatible, so the existing
  adapter fits. No server or REST change.
- Commits: dc0f505e (R48 + words), 8c78edeb (web + app, 14 files; tests: web 19, app 12 + 4 + 3 snapshot cases).
  Main ff 819529e5..8c78edeb; backend, frontend and secrets runs green through publish (runs 49026333378,
  49026333299, 49026333256).
- Verification by the lead on the merged tree: frontend 226 files / 4020 tests + build; mobile full build 12m55s,
  4252 tests, 0 failures, Perplexity XMLs fresh on jvm and iosSimulatorArm64. Backend covered by CI (no change).
- One review round: reviewer (1 must-fix, 4 should-fix, 4 nits), designer (2 must-fixes fixed, 1 proposal ruled as
  R48.6.2). One fix round by resuming the same builders. Usage $eq 25 (main opus 56%, max ctx 276k).
- Owner instructions: research first (done); easy for a non-IT friend (done, R48 + R48.6); build, test afterwards
  (built; real-key test open); free disk (done: simulators, DerivedData, 536 K/N leftovers); merge and deploy (done,
  live); ask the homelab agent (done: runner rebuilt by the owner's approval in its thread); "do the rest" (this retro;
  homelab `stacks.yml` asked of the homelab agent; phones and the real-key test wait for the owner).

## Not verified (with the event that closes it)
- Real Perplexity key: default and backup models through a link, a week draft, a chat tool round, an empty-balance
  call; photos (R48.5, next-levels). Closes at the owner's real-key test.
- App on both household iPhones: owner away. Closes at the next install.
- `tools/ci-wait.sh` exit 3 (offline) path: dry-run only on finished runs (exit 0 green, exit 1 cancelled). Closes at
  the next offline runner or preflight hit.

## Previous experiments (retro 037)
- E1 consumers a brief or ruling missed: 1 (R48 hid the Address row without saying where its error codes go; also the
  stale "deploy/README.md CI runner" pointer from phase 3). Target 0 missed: kept, widened into E2.
- E2 mechanical sweep on sonnet: not exercised.
- E3 minutes from a job queued on an offline runner to the lead's report: ~36 (target 10): FAILED. The rule sat in a
  nested parenthesis with a "queued after 5 min" trigger nothing measured; the lead's watcher was a `gh run watch`
  loop without the runner check. Replaced by a script (E1 below).

## Findings (agentic-specialist) and decisions
1. Offline runner found 36 min late, only when the owner asked; down since <= Dec 11, so a session-start check would
   have caught it an hour before the push. ACCEPTED P1 (To-main bullet rewritten around `tools/ci-wait.sh`, stale
   pointer fixed), P2 (`tools/ci-wait.sh`, dry-run on 8c78edeb), P4a (runner preflight before the first brief of a
   pushing deliverable). DEFERRED P3 (deny `gh run watch` in `.claude/settings.json`): a permission-settings change
   is the owner's call, not taken on an agent's proposal; the prose rule says "never a hand-made loop" meanwhile.
2. Disk gate stopped the app builder after it had written its code; CLAUDE.md told builders to prune the K/N
   leftovers while verification.md gives them to the lead. ACCEPTED P4b (`df` before every build brief), P5 (the
   up-front question names simulators and DerivedData), P6 (CLAUDE.md: leftovers are the lead's; a builder checks in
   its first call and hands back before writing code).
3. Both clients sent errors to a hidden row. ACCEPTED P4c (Contract line: the visible row per error code), P7
   (ui-states.md rule; mobile-implementer reads the whole 26-line file).
4. Re-tap behaviour unruled; the web test pinning it cannot fail. ACCEPTED in P4c ("re-selecting the current option").
5. App/web error precedence differed (KEY_REQUIRED vs keyNeeded). Covered by the existing "error-check order" line;
   no new text.
6. Link in hint text invisible on web (reset). ACCEPTED P8 (design-anti-patterns entry; `.settingsHint a` named for
   the next Garmin-card round).
7. Relayed approvals into the homelab agent's thread refused twice (correctly). ACCEPTED P9 (delegation.md server-
   config bullet).

## Experiments (next deliverable)
- E1: CI waits only through `tools/ci-wait.sh` plus the runner preflight. Measure minutes from an offline runner (or
  the preflight) to the owner being told, target <= 10; hand-made watch loops, target 0.
- E2: consumers, hidden rows or unruled re-selects a review finds that the brief did not name. Baseline 1, target 0.
- E3: builder hand-backs "not run" because of disk, Docker or a busy `ps`. Baseline 1, target 0; record GiB free at
  each brief.
- Parked (not counted): the retro 037 sonnet-sweep experiment, until the next mechanical sweep.
