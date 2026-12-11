# Retro 033: show the app's goal, hint when Garmin still has another (ADR 0040)

## Facts
- Owner 2026-12-09: (1) the composition sentence is fine; (2) show the profile goal, and tell the user to update it in
  Garmin as well. Part 1 closed the composition-sentence question without a change. Part 2 became ADR 0040.
- Tasks:
  - W0 lead: ADR and words;
  - W1 backend: `garminGoalKg` in `GET /api/weight`;
  - W2 web;
  - W3 app.
- Then a code review per client, one design review, one fix round per client, and the lead's own fixes.
- Commits abaa9702..78c3319b, merged with main as 5f1d382b; main was fast-forwarded to 5f1d382b.
- Wall time: about 09:00 to 11:30, including CI and the installs.
- Verification on the merged tree:
  - backend `build test --rerun`: 5012 tests, 0 failures (Docker up);
  - frontend: lint, typecheck, 3970 tests; the build ran with `--webpack` because of the symlinked `node_modules`, and
    CI ran the real build;
  - mobile full build: 4165 tests, 0 failures, iOS included.
- CI: green on the branch (backend verify + scenarios, frontend). The run on main started from the merge SHA.
- Installed and launched on both iPhones.

## Retro 032 experiments
- C1 (one-client catch-up rounds): 0. Keep.
- C2 (failures only the lead's full build finds): 0. Partly unmeasured, because W1's 5 Testcontainers classes did not
  run (Docker was down). Keep.
- C3 (heavy jobs stopped): 1, because a 600000 ms background timeout killed the full mobile build. Not met.

## Went well
- The reviewer diffed the fixture folders against the hand-back file lists. It found 17 `tools/fixtures` weight bodies
  without the key, and the old-server `undefined` -> "NaN kg" risk, both before main.
- The design gate found two real must-fixes: the web hairline order and the app inset at the AX5 text size. Its
  `GcListNote` proposal stops that class of mistake.
- The revert checks held, including declining a mutation of the rounding nudge that could not fail.

## Went wrong (root causes)
1. The consumer grep missed `tools/fixtures`: a NEW key matches nothing, so the retro 031 grep found no copies (missing
   standard).
2. A key added to an existing response was typed as required on the web, although web and backend deploy separately
   (missing standard).
3. Docker was down during W1 and a worktree had no `node_modules`. No preflight existed for either (missing standard).
4. A UI test matched its value as a substring of the whole tree (missing standard).
5. The design placement mistakes: a fixed inset, and a note on the wrong side of a divider (missing standard for
   builders).
6. A background `timeout` killed the full mobile build, and the killed JVM left an `hs_err` log (tooling).
7. A merge push to the branch started no CI: the paths filter compares against the previous push. A CI watch ended on a
   connection error and was read as done (tooling).

## Accepted proposals (applied in this commit)
- P1 `agent-os/standards/frontend/api-layer.md`: a key added to an existing response is optional, `undefined` is
  treated as `null`, and there is a test with the key missing.
- P2 `process/delegation.md` "Out of scope": for a new key, grep a sibling key across all fixture homes.
- P3 `process/delegation.md`: a worktree preflight (Docker, `npm ci`) before the first brief.
- P4 `.claude/agents/mobile-implementer.md`: assert a value on its node, wait for a different string, use
  `GcListNote` for text under a list row.
- P5 `process/verification.md`: run the full mobile build in the background with `timeout: 3600000` (the proposal said
  1800000; the lead chose an hour for margin), and delete `hs_err` logs. `.gitignore` ignores `hs_err_pid*.log`.
- P6 `process/delegation.md` "To main": a merge of main that brings only mobile or docs changes needs
  `gh workflow run` at once; a watch that exits on a connection error is not a result.

## Rejected
- A standard line for the untestable rounding nudge: it was a one-off. It is noted in ADR 0040's amendments instead.

## Experiments
- D1: review findings about an unnamed fixture copy or a key missing on an older server, 2 -> 0 (measured on the next
  deliverable that adds a key).
- D2: environment losses (test classes not run because Docker was down, missing-dependency detours, jobs killed by a
  timeout), 3 -> 0.
- D3: design must-fixes of the class "fixed inset" or "note on the wrong side of a divider", 2 -> 0.
