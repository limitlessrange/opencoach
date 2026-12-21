# Retro 060: the check-in and sore-spots build, second UX audit (2026-12-18)

Scope: the plan and the four owner questions of `docs/design/ux/2026-12-17-check-in.md`, web and app: BL-262, BL-260 (part of BL-046),
BL-263 with BL-261 and BL-295, BL-264, BL-265, BL-210, BL-266, parts of BL-268; the machine check that skips waiting shells. On main
199f46f1; the UX check afterwards a47d0cd1. Branch `feat/check-in-sore-spots`.

## Facts
- Every item: a ruling in `docs/design/v5/system.md` §13.5 first, then a build, code review and design review, rulings, a fix round and a re-check.
  BL-263 in the app took three fix rounds, BL-264 one per client; the other items one each.
- The full check on 199f46f1 was green the first time in 23 min: backend 5712, web 4959 and its build, app 6036 incl. the iOS targets.
  The Swift UI tests compiled (`xcodebuild build-for-testing`); they were not run (simulator and stub stack).
- The UX check afterwards (ux-lead, no evaluators, about $eq 8): plan items 1 to 5 and questions 1 to 4 gone; open at severity 4 / 3 is 0 / 0
  (was 0 / 2). Two states have no picture: the web's large-text order (BL-312) and the all-spots row without a Garmin (BL-311).
- Usage since 2026-12-17: $eq 208; mobile-implementer 32 %, lead (opus) 26 % up to 366k with one summary, frontend-implementer 16 %,
  ui-ux-designer 15 % (227 images). The lead session started on 12-16 (BL-233, audit, retro 054, this build).
- Commits 3335abfc, 6e2e13f5, 2d7964b7 and af8026c7 name BL-299 to BL-303; those rows are now BL-306 to BL-310 (main had taken the numbers).
  In order: 299 to 306 (AX5 tick), 300 to 307 (page head at AX5), 301 to 308 (VoiceOver on the row), 302 to 309 (spot names at AX5), 303 to 310 (scroll tests).
- Retro 059 was taken on main by another session while this one ran, so this is 060.

## Findings and decisions
1. Five cells of the save table were ruled after the builds (3335abfc, 6e2e13f5, 7bf003f7, 2d7964b7, d8288280). One "When" line contradicted the
   table's own cell "still there" (a spot page and back with saves held); two were about the room a row keeps at AX5. Nobody read the table against
   its own rules before the first brief. ACCEPTED P2 (`ui-states.md`): a fresh sonnet `reviewer` reads the table at its commit.
2. The branch ran 23 hours behind main's rules and backlog: builders spawned after 09:19 read the CLAUDE.md before retro 057, four Gradle runs
   started on a busy machine (from hand-backs a2f9dc, a6772, a45d9), and five backlog numbers clashed. The rules exist ("merge first", "1 + the
   highest on any branch"); the lead did not run them. ACCEPTED as BL-313 (P5, P9): a one-line warning in `verify.sh --machine` and a built-in
   wait, so the rule has a mechanical prompt. Not built in this retro: it is code with its own test.
3. A reviewer reported "not shown to run" twice: the snapshot XMLs were in `test-results/snapshots/`, not copied with the jvmTest XMLs.
   ACCEPTED P3 (`mobile-implementer.md`).
4. 11 of 31 hand-backs asked for the fixture of a state; a designer ran two fixture servers and five measuring runs to find its states.
   ACCEPTED P1 (`delegation.md` brief "Acceptance"): every UI line names its fixture, the hand-back its PNG.
5. Harness facts were found again each round (no tab bar in the JVM harness; BL-264's scroll measured in the window). ACCEPTED P6
   (`mobile/README.md`, `ui-ux-designer.md` "Read first").
6. `sips --cropOffset` cost six agents re-crops. ACCEPTED P7 (ffmpeg line in `ui-ux-designer.md`, pointer in `mobile-implementer.md`).
7. A revert run read green over a failed compile: its steps were joined with `;`. ACCEPTED P4 (`verification.md`).
8. The lead's own edits went wrong twice (`asksAtStart = levelAtStart == null`; a first web rule for held saves); a test and a revert caught both.
   The pack had AJ1 at 0 and the session as fresh; both were wrong (the specialist counted from the hand-backs). No new rule.

## Experiments
- AE2 (the saving item built apart): met, one fix round per other item. CLOSED; the rule stays.
- AG1 (cells say what the person sees): 5, target 0, missed. CLOSED; AL1 replaces it.
- AH1 (one re-check rule): 0 and 0, met twice in a row. CLOSED; the rule stays.
- AI1 (cell list with reverts): musts that stood in the table 2 (target at most 1), tests that prove nothing 1 (target 0). Better, missed. CLOSED; AL1 takes the table part.
- AJ1 (heavy runs on a busy machine): 4, missed (all under the CLAUDE.md before retro 057). Kept; counted from the hand-backs ("75", "busy").
- AJ2 (full-check reds from a guard no builder ran): 0. CLOSED.
- AK1 (summaries in the lead's session): 1, not a fair test (the session began 12-16; the 058 rule reached the branch only at the merge). Kept.
- AK2 (read counts after the first hand-back): not exercised. Kept.
- AL1 (after P2): cells added or changed in the design doc after a component's first build brief. Baseline 5. Target at most 1.
- AL2 (after P1): hand-backs that ask for a fixture, baseline 11 of 31, target at most 3; acceptance lines without a picture at the check
  afterwards, baseline 2, target 0.
- AL3 (after BL-313): spawns while main had rule or backlog changes the branch lacked, and backlog numbers renumbered at a merge.
  Baseline about 13 and 5. Target 0 and 0.

## Not verified
- VoiceOver on the all-spots row on a phone: BL-308. The native shell's clearance and the iPad scroll: BL-310.
- The Swift UI tests were compiled, not run: they run with the next app build on the simulator.
- The web's large-text order and the row without a Garmin have tests but no picture: BL-312, BL-311.
