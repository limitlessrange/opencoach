# Retro 029: Vet en spieren on Gewicht (ADR 0036), web and app, 2026-12-07

## Facts
- Deliverable: the owner's wish "weight must take all variables into account; gaining always looks bad, but is it?".
  ADR 0036 adds `composition` to GET /api/weight: a verdict on the 28-day fat line against the lean line, a course
  against the chosen direction (fits, partly, differs), the coach context and rule, and a realistic stub. The block
  shows on Gewicht in web and app.
- Commits 9b73a227..6197da57 on `t3/weight-trend-all-variables`.
- Flow: ADR with 5 draft fixtures (the architect's Python copy of the rules matched the Kotlin shape test byte for
  byte); words sign-off (4 must-fixes, applied as D1-D9); W0 words in both clients; W1 backend (no must-fix); W2 web
  (review gave rulings R1-R3, ae6c7f83, and a fix round); W3 app (R1-R3 sent mid-task; review and fix round); design
  review of web and app (one web should-fix, `.num` condensed whole lines; lead CSS fix d604ac53); fix-round review.
- Verification on the merged tree, serial:
  - Backend `./gradlew build test --rerun`: red on `WeightEndToEndTest` (exact-key map without `composition`; 4915
    tests, 1 failed, 62 scenario tests green). Fixed in 6197da57; that class then 6/6.
  - Web: lint, typecheck, 212 files and 3713 tests, `next build`. Green.
  - Mobile `./gradlew build --rerun-tasks --max-workers=1`: BUILD SUCCESSFUL in 12m 52s, 276 suites, 3865 tests, 0
    failures (iOS targets included).
- Usage: architect 228k, backend 197k, mobile 161k (no usage-report table in the pack).
- Analysis: `agentic-specialist`; hand-back in `.claude/handbacks/`.

## Retro 028 experiments
- Y1 (heavy-job lock): not built. While the lead's full mobile build ran, the CLAUDE.md `ps` gate printed nothing:
  the wrapper runs as `java -jar …/gradle-wrapper.jar`, so `GradleWrapperMain` never matched. The lead confirmed it
  live (old regex: no line; new regex: the wrapper line). That most likely explains the races in retros 027 and 028.
  The regex is fixed (P1) and Y1 is dropped (P2).
- Y2 (design lessons travel): keep. Second-client design repeats 0, app layout must-fixes after the design review 0,
  wrong-screen snapshots 0. A test-gap class did repeat (P8).
- Y3 (evidence and CI): sweeps 0. Audit gaps still 2: both web reviews took vitest "as stated", and the vitest logs had
  no command line (P6, P7). Main re-runs: measured at this push.

## What went well
- Words were signed off and committed before the clients started; parity was green from the start.
- The fixtures came from the backend strict shape test with no diff. W1 had no must-fix; every revert check is named.
- R1-R3 were numbered and committed, and the app got them right first time.
- No raw NBSP; the dot never starts a wrapped line at any measured width.
- The full runs were serial; `set -x` logs for Gradle and lint.

## What went wrong (root cause)
1. The full backend build was red on `WeightEndToEndTest`. W1 ran 4 of the 6 test classes that call /api/weight. A new
   response field was not treated as a fixture change (missing standard, brief).
2. The W3 brief said `:ui` and `mobile-ui/` paths again (retro 027), and did not say snapshots run only under
   `:mobile-ui:snapshots` (brief).
3. No `build` or CI gate checked the app block's place on the page; snapshots are outside `jvmTest` (missing standard).
4. The reviewer's `useUnmergedTree = true` fix was wrong and reached the fix brief (model, brief).
5. The web's test-gap findings (position-test revert, explicit code set) came back in the app review (missing standard).
6. Web run evidence could not be audited: no log path in the hand-backs, no command line in the vitest logs (tooling,
   standard).
7. Two mutations were stacked, and one revert line was written by hand (missing standard).
8. The designer lost a shot set: the README pinned the real date, and a refused `/__set` kept the old scenario (brief,
   tooling).
9. The owner had to ask for the app install on his and a family member's iPhones (missing standard).

## Proposals: accepted / rejected
- P1 accepted (CLAUDE.md `ps` gate matches `gradle-wrapper.jar`; verified live during the mobile build).
- P2 accepted (next-levels: Y1 dropped unless an overlap recurs with the fixed gate).
- P3 accepted (backend-implementer: a changed response body adds every test class that calls the route).
- P4 accepted (delegation.md: a REST body change counts as a fixture change; implementers get "your agent file's
  Verification", never retyped commands).
- P5 accepted (mobile-implementer: `:mobile-ui`, snapshots outside `build`/CI so placement is a page-level UI test;
  merged tree proves `clearAndSetSemantics`; clean-file check between mutations).
- P6 accepted (frontend-implementer hand-back names the `set -x` log path of each run).
- P7 accepted (reviewer: "taken as stated" = not shown to run; a Fix names a test API only with a repo file:line).
- P8 accepted (delegation.md: test-gap findings are a cross-client class too).
- P9 accepted (fixtures README: `curl -fsS` on `/__set`, pin `now` to the fixture day; the duplicate sentence removed).
- P10 accepted, reworded neutrally (CLAUDE.md done: an app change is installed and launched on the owner's paired
  iPhones after main; also a memory note).

## Experiments (next deliverable)
- Z1, gate fixed: the lead's check during its own full build shows the wrapper line; overlaps between sessions stay at
  0 without a lock.
- Z2, the targeted run covers every pinned body: full-build failures in classes the builder did not run go from 1 to 0.
- Z3, briefs and evidence: wrong module names or commands in a brief 2 to 0; reviews taking a run "as stated" 2 to 0;
  stacked or hand-written revert lines 1 to 0; cross-client test-gap repeats 2 to 0.

## Not verified (closing event)
- `WeightConfiguration` passes the real profile direction, but no test covers that wiring (W1 review should-fix,
  deferred in `docs/next-levels.md`). Closes with one Spring end-to-end case: a LOSE profile gives DIFFERS.
- The stub is meant to give LOSS_MOSTLY_FAT (§10), but no test pins it. Closes at the first stub-stack design review of
  this block.
- The owner's live verdict: the architect's data was a stale local copy (last reading 2026-11-30). Closes at the owner's
  first look after the deploy.
- Carried over from retro 028: VoiceOver on a device and the iPad sidebar; "answers stay in place" at AX3/AX5; the
  Dockwatch deploy; the amount-field focus.
