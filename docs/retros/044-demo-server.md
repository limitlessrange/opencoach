# Retro 044: demo server (2026-12-15)

## Facts
- Deliverable: the demo server of ADR 0044 §5 (rulings §5.1 D1-D17, words §5.2), branch `t3/demo-server`, started
  2026-12-14 17:36. Backend demo mode (start guard, `DEMO_READ_ONLY` refusals, wipe at start, nightly exit 04:30,
  session `demo` block), `deploy/demo/`, CI image `opencoach-stub`, the app's empty server field + "Probeer de demo",
  the web login demo notice and button, refusal words in every refused flow of both clients. BL-007 and BL-008
  landed; the owner's steps to put it live are BL-188, later extras BL-189.
- Agents: backend-implementer (1 task + 2 fix rounds), frontend-implementer (1 + 3), mobile-implementer (1 + 3;
  cut off once by an API 403 "organization has disabled Claude subscription access", resumed), reviewer opus ×5,
  ui-ux-designer opus ×2, agentic-specialist. Usage: $eq 88 (main 35 %, reviewer 22 %, mobile 21 %, frontend 11 %,
  backend 6 %, designer 4 %); main context reached 351k before a compaction.
- Verification on the tree with main (184e4d4a) merged: backend 5363 tests + 67 scenario, 0 failures; frontend lint
  0 errors, typecheck, 4281 tests, build; mobile full build incl. iOS 3821 + 915 tests, 0 failures (second run; the
  first failed, item 4). Local demo stack from the branch's images: start wipe logged, session `demo` block, demo
  login 204, `PUT /api/auth/password` and `PUT /api/garmin/key` 403 `DEMO_READ_ONLY`, reads 200 with stub data, a
  browser click on "Probeer de demo" lands on Vandaag; memory after start backend 476 MiB / 1.5 GiB, stub
  215 / 512, postgres 63 / 384, frontend 51 / 384. The browser login needed the local origin allowed (plain http on
  127.0.0.1); the real host sends `https://demo.opencoach.nl`, which the compose allows.
- Not verified: the stack on the real host (DNS, NPM, TLS, the first 04:30 restart and wipe, memory after a day):
  BL-188. CI on the branch, including the "Upload the stub distribution" step and the `opencoach-stub` publish:
  closes at this branch's CI run and main's publish. Swift: unchanged, compiles at the next phone install.

## Previous experiments (retro 043)
- X1 sleep-proof long runs (target 0): met. The rule arrived with the merge of main; the three full runs after it
  used `caffeinate` on AC power; no run slept. One builder snapshot run was killed by the 2 h background limit under
  machine load (not sleep); Y2 takes that over. Retired, the rule stays.
- X2 ruled tests that work as written (target ≤ 1): 3, not met (refusal rows ruled from the ADR hit routes that do not
  exist; "both orders" ruled where one order passes with the guard removed; `showUsername` ruled in a branch where it
  was always false). Replaced by Y3 (rule behaviour, never steps).
- X3 the backlog holds open work: met on landing (BL-007/008 rows removed, BL-188/189 added); two open items had no
  row until this retro: BL-190, BL-191. Retired, the rule in retrospective.md step 4 covers it.

## Findings and decisions
1. The login-flow race came back three times through different entry points: D17 (Inloggen + demo), D17d (retry and a
   superseded demo), then a round-3 regression (a username typed during the run overwritten) plus five untested
   resets. test-levels.md "Safety invariants" already asks for one predicate and every entry point, but its heading
   named only untrusted output. ACCEPTED P1: the heading covers order-independent rules (where typed credentials go,
   one busy guard), a store gets an action × state table, and the property test covers every ordered pair plus an edit
   during the run. ACCEPTED P2: a design review of a screen with a store gets the same table (both designer re-check
   should-fixes were state paths, not pixels).
2. `@ConditionalOnProperty(havingValue)` beside a typed Boolean flag made `OPENCOACH_DEMO_ENABLED=1` announce the
   password without the guard, refusals or wipe (second time after retro 019; secrets.md forbids it). Prose failed
   twice; a SourceHygieneTest rule is the cheap mechanical fix. ACCEPTED as BL-190 (P4 code; `SchedulingConfiguration`
   moves to a typed flag first), not reopened in this deliverable. P8 (a secrets.md line in backend-implementer.md)
   REJECTED in favour of BL-190.
3. Ruled test steps failed as written again (X2). ACCEPTED P3: delegation.md rules the behaviour only (a reviewer's
   "the test must prove" passes on as behaviour); the builder picks test and mutation and logs them. This deletes the
   retro 043 step-citation text.
4. The lead's first full mobile build failed: `CheckingUnreachableTest` held the old `invalidUrl` example after D16
   changed the word; builders run only the classes they change. ACCEPTED (lead): delegation.md, a brief that changes a
   word names every test class holding its old text (`grep -rln`).
5. `tools/screenshot.mjs` waited a fixed 500 ms; the login's entry animation ends at ~1370 ms, so the first shots
   against `next start` showed a half-faded form (`next dev` hid it with slow hydration). ACCEPTED P5: the tool waits
   for finite animations (cap 5 s). Checked on the local demo stack: the login shot came out complete without a wait.
6. Another session's screenshot loop loaded the Mac to 130-170 while the heavy-job `ps` check matched nothing;
   builder runs took 24-47 min, one hit the 2 h limit. ACCEPTED by the owner (P6, CLAUDE.md, 2026-12-15): the check
   also matches `[s]creenshot\.mjs|[c]hrome.*--headless`, and a heavy job starts only below load `hw.ncpu`.
7. The designer's two anti-patterns, backed in both reviews. ACCEPTED P7: the busy entry is widened (progress shown
   on another button) and a placeholder entry is added.
8. No change: the designer brief named the superseded `docs/design/system.md` (that file says so in its header);
   relaxed binding of an `@Scheduled` placeholder differs from `@ConfigurationProperties` (the restart cron stays at
   its code default); test-JVM system properties leaking into a Binder (fixed in the test with an allowlist).

## Experiments
- Y1 state table before the first brief (P1, P2): for the next deliverable whose store has at least two server-call
  actions, count code-review fix rounds for one invariant class and findings on an entry point missing from the
  table. Baseline 3 rounds, 3 new entry points; target ≤ 1 round, 0 missing entry points.
- Y2 load start gate (P6): heavy jobs started at 1-min load ≥ ncpu
  and runs killed by the background limit. Baseline 24-47 min targeted runs, 1 kill; target 0 and 0. Each hand-back
  records the load at start.
- Y3 rule behaviour, not steps (P3): builder deviations from a ruled test step (target 0, as none are ruled), and every
  ruled behaviour has a revert.log row. Baseline 3 per deliverable (retros 043, 044).
