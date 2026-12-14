# Retro 043: cleanup batch 1 and the ordered backlog (2026-12-14)

## Facts
- Owner: "Opruimen. Zorg er ook voor dat er een geordende backlog is die we kunnen raadplegen." Then "Doe maar".
- `docs/backlog.md`: one ordered list (P0 launch, P1 bugs, P2 cleanup, P3 owner checks, P4 should-fixes/tests, P5
  polish, P6 later, Dropped), IDs `BL-n`, built from every open item in `next-levels.md` (Explore extraction of 205
  items) plus the launch plan. CLAUDE.md "Next work" and next-levels point at it.
- Rulings: `docs/proposals/cleanup-1-rulings.md` (opus architect): 21 items, 14 IN, 5 OUT, 1 CLOSED, 2 lead.
- Lead: ADR sentences 0043 C8, 0022 F35.5b/c, 0042 N23; `nova` on the fixed-meal fixture; `backend/buildSrc/.gradle`
  untracked; the flaky `CoachEnvironment*PriceTest` (public CI: "7.5" matched the log timestamp) checks the message only.
- Builders: backend (items 2-4), frontend (11, 14, 17, 18, 20), mobile (6-11, 16-18; item 7 = debug start routes
  gated with `#if DEBUG` in Swift). Every ruled revert check failed as it should (revert.log, 19 rows).
- Reviews: backend+web+docs APPROVE (one point on the lead's own fix, applied); mobile APPROVE (KDoc fixed; Kotlin-side
  launch reads -> BL-183; three deviations ruled acceptable).
- Verification on the merged tree: backend `build test --rerun` 5277 tests (app 2188 + 2 skipped, core 2700,
  garmin-client 167, garmin-stub 217, app scenario 5), 0 failures, 6m14s, on the third attempt (two runs killed while
  the Mac slept). Frontend lint, typecheck, 4253 tests, build: green. Mobile `build --rerun-tasks --max-workers=1`:
  green in 13m59s (shared jvm 1902, shared iOS simulator 1848, ui jvm 887, 0 failures). The Swift Release branch of
  item 7 compiled: `xcodebuild -configuration Release -destination 'generic/platform=iOS Simulator'
  CODE_SIGNING_ALLOWED=NO build` BUILD SUCCEEDED (GarminCoachApp.swift compiled).
- Not verified: the Swift Debug branch is unchanged code and compiles at the next phone install.

## Previous experiments
- 042 E1 (builder-runnable failures in the lead's first full run + "not shown to run"; target <= 1): 1 (the lead's
  own test fix had no XML at review time). Met; kept for one more deliverable with real main code (this one removed 9 lines).
- 042 E2 (`cat >` file writes): not exercised; P7 still waits on the owner. 042 E3 (two backend agents in sequence): not
  exercised; carried to the next feature.
- 041 Y1 (fact check of lead-written rulings): not exercised (an architect wrote them); its metric (3 fact corrections:
  items 6, 8, 9) is replaced by X2. Y2 (stale PNG/XML; target 0): builders 0, lead 1 (counted under E1); retired.
  Y3: retired, X1 takes the sleep part.

## Findings and decisions
1. Log-absence assertions over a whole line are flaky by construction (O1). ACCEPTED P1: `test-levels.md` rule
   (message only, guard " : "; raw output only long unique tokens). Two latent cases found by reading: BL-186.
2. Sleep killed two long runs (~2 h; first one read as a possible hang) (O2). ACCEPTED P2: `verification.md` "Sleep"
   (AC power, `caffeinate -dims`, "clock leap" = sleep, re-run). The exit-code pass-through was checked (`caffeinate -i
   false` -> 1).
3. Three ruled test steps or reverts were impossible as written (O4: unspoken placeholder, `gates` holds the GET too,
   `Int = 0` revert cannot compile). ACCEPTED P3 (`delegation.md` Contract clause). P4 (the `Snapshots.kt` gate KDoc) is
   a mobile test file and the full mobile build was running: recorded as BL-187 instead of an edit during the run.
4. The backlog landed without its referrers (O9). ACCEPTED P5 (`delegation.md` picks rows from `origin/main:docs/backlog.md`,
   should-fixes deferred as BL rows; `retrospective.md` step 4 adds BL rows) and P6 (CLAUDE.md done-rule word swap, no
   growth; the owner asked for the consultable backlog, this makes it the place deferred work goes).
5. No change: O3 (the ps check caught another session's xcodebuild; light steps meanwhile, 0 min wait), O4d (the
   ruling's own fallback worked), O5 (the `*SourceHygieneTest` filter was meant to hit all three modules), O6
   (`revert.log` at the worktree root is the agent files' rule and is git-ignored), O7 (one replace_all slip, caught by grep).

## Experiments
- X1 sleep-proof long runs: full runs killed or stalled by sleep, and runs started on battery. Baseline 2 (~2 h); target 0.
- X2 ruled tests that work as written: builder deviations from a ruled test step, hold mechanism or revert (not a
  ruling's own fallback). Baseline 3; target <= 1.
- X3 the backlog holds open work: at the next retro, deferred/OUT/unverified items without a BL row (target 0), landed
  IDs whose row stayed (target 0), and picked rows a code check found already done or obsolete (> 1 -> one Explore pass
  re-checks P1 and P4).
