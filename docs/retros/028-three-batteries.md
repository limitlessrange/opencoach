# Retro 028: Lichaam, Gevoel, Hoofd in Energie (ADR 0035), web and app, 2026-12-07

## Facts
- Deliverable: the owner's wish for the three parts (body, feeling, mind) in Energie. ADR 0035 replaces the 1-5 fatigue check with a daily mix of
  nine statements, plus the over-limit question; there is a 0-100 score per part. The insights and the old-day line move with
  it, and consent moves to `energie-2`. The spec is `agent-os/specs/2026-12-07-three-batteries/` (BT0-BT5).
- Commits 485fc5c0..b9c504bb (30; 366 files, +14586 / -938).
  - M1 (server + web) went to main as 681ca293, with CI green through `publish`.
  - M2 (app, BT5) went to main as b9c504bb.
- Flow:
  - Shaping: owner decisions; items v1, then v2 after "meer vragen, een mix"; approved.
  - BT0: words via `tools/words.mjs` into both clients.
  - BT1: design, with rulings B1-B6.
  - BT2: backend. The review found the wipe race; it was fixed as a class (EB3).
  - BT3: insights.
  - BT4a-c: web. The review led to B7-B9.
  - BT5: the app, in two phases, with a code review, a design review and two fix rounds. B10 was added for both clients.
- Verification on the merged tree, one job at a time:
  - M1: backend 4873 tests and 67 scenario gates; web 3689 tests and the build.
  - M2: mobile full build at one worker in 13m30s: shared jvm 1630 and iOS 1586, ui jvm 605 and iOS 6, 0 failed. Web 3691 tests, lint, typecheck and build.
  - Device: xcodebuild, then installed on the owner's iPhone and launched.
- Analysis: `agentic-specialist` (pack in the session scratchpad; hand-back in `.claude/handbacks/`).

## Retro 027 experiments
- X1 (heavy-job lock): its revisit trigger is met, because a second overlap between sessions happened. See Y1.
- X2 (focus table): keep. Focus findings after client start went from 3 to 1. The remaining one was the day rolling over
  while the flow is open (c3af71da), so it is added to the table list (P9).
- X3 (run evidence): keep. There was one "not shown to run" (the gates log had no command, and a later filtered run
  overwrote its XMLs) and one ambiguous ordering (web lint vs revert). Its measures move into Y3.

## What went well
- Contract first held. The wipe-race must-fix was fixed for every write path (lock before consent). The numbered rulings
  B7, B8 and B10 reached both clients; B10 was fixed in web and app in one round.
- Words were one commit, and parity was green from the start on both sides.
- The new snapshot states (saved, failed, pending, two-line, three-line) turned the design re-review into measurement.
- The full mobile build passed first time at one worker; retro 027 P2 worked. Two T3 restarts lost no work.

## What went wrong (root cause)
1. **Main was pushed before the branch run was green** (missing standard).
   - The lead pushed during a slow scenarios job, reasoning "backend unchanged since 681ca293".
   - That missed a change in `docs/adr/0035` (+4/-1), which is a backend test input in the workflow `paths`.
   - The branch run turned green one second before main's `reuse` job looked for it. `reuse` sees only finished runs,
     so main re-ran every backend gate (about 40 min), and the web publish queued behind it. Waiting would have cost
     3.5 min.
2. **The app drew the pending answer wrong twice** (brief).
   - The web fix (design §2.2 "stored look without the check") amended the design doc with no ruling number, so it did
     not travel into the BT5 brief.
   - In round 1 the combined fix list held two fixes for one element. The code reviewer's "a separate, non-check look"
     won over the designer's line.
3. **Large-text layout took two design rounds** (missing standard).
   - "Answers stay in place" was tested at default size and Grote letters only; AX5 rested on PNGs.
   - The slot reserved the hint's height, not the taller of the hint and the failure block.
4. **A snapshot of the wrong tab passed as green** (tooling). The harness never asserted which screen it shot.
   Fixed with `onScreenTag` in 29d861be.
5. **Audit gaps** (tooling/standard). A log without its command line, gate XMLs overwritten, and a lint log ending in
   the revert's second.
6. **A commit swept in another builder's file** (standard). The BT3 commit a4ddf7d3 deleted the web builder's
   `CheckCard.tsx`. The explicit-paths rule named only "the main copy".
7. **A second heavy-job race between sessions** (tooling). The `ps` check was empty a moment before; check-then-start
   always leaves this window.
8. **The pack skipped retro 027's open "Not verified" items** (standard).

## Proposals: accepted
All are applied in this commit.
- P1, delegation "To main": ff main only when EVERY job of the branch run is green. The reason is in the text.
  - Answer to the lead's question: no "unchanged tree = skip the wait" rule. On this runner the shortcut is slower.
- P2, delegation Rules: a design-review finding is a class, like a behaviour finding. It is numbered even when it only
  amends the design doc, and a client not yet built gets the number in its brief.
- P3, delegation UI/UX: a code finding and a design finding on the same element become one fix that quotes the design
  line.
- P4, reviewer: a finding on a look cites the line it breaks; the new look is the designer's.
- P5, verification, delegation, mobile- and frontend-implementer: `(set -x; <cmd>) > log 2>&1`, so the log starts with
  the command. Tested under zsh: exit 0, and the log starts with `+(eval):1> <cmd>`.
- P6, mobile-implementer: the final run includes the Parity and Lint gates, so no XMLs are overwritten after it.
- P7, frontend-implementer: the order is fixes, then revert checks, then the final lint, typecheck and vitest.
- P8, mobile-implementer:
  - `onScreenTag` for every flow, sheet or overlay shot.
  - "X stays in place" is a `boundsInRoot.top` test at the default size and at AX5.
- P9, delegation Words: the focus table lists "the day rolling over while it is open".
- P10, CLAUDE.md and delegation: explicit paths for every commit, a lead's or a builder's.
- P11, verification Mobile: 6-14 min. "it can pass 600 s".
- P12, retrospective: the pack lists the previous retro's open "Not verified" items too.
- P13, design-anti-patterns: one entry, "content that moves when a state changes at accessibility sizes". It merges the
  designer's three proposals.

## Proposals: rejected or deferred
- None rejected.
- Y1 (the heavy-job lock script) is accepted as the next deliverable's first harness task. `tools/heavy.sh` will take an
  atomic `mkdir` lock with a stale-pid takeover, then run the existing `ps` check, and is reviewed before use. It is not
  written in this retro, because a lock script that every session must run needs its own review and an auto-mode
  classifier check.

## Experiments (next deliverable)
- **Y1, heavy-job lock.** Overlaps between sessions go from 1 to 0. Count stale-lock blocks and auto-mode denials.
- **Y2, design lessons travel and layout holds** (P2, P3, P4, P8, P13). Each count goes from 1 to 0:
  - second-client findings that repeat a first-client design finding;
  - app layout must-fixes after the first design review;
  - snapshots that pass on the wrong screen.
- **Y3, evidence and CI** (P1, P5, P6, P7, P10):
  - reviewer audit gaps go from 2 to 0;
  - commits that sweep in another agent's file go from 1 to 0;
  - main runs that re-run the gates instead of `reuse` go from 1 to 0.

## Not verified (closing event)
- VoiceOver for the app on a device, and the iPad sidebar hidden while the flow is open. Closes at the owner's or a
  tester's first VoiceOver use, or a device a11y pass in the next app batch.
- "Answers stay in place" at AX3/AX5 rests on PNGs. Closes with the P8 test the next time this flow changes.
- The server deploy by Dockwatch was not checked by the lead. Closes at the owner's next web visit.
- From retro 027, the amount-field focus on a device. The app is now on the owner's phone; closes at the owner's next
  fixed-meal edit.

## Watch item
- This deliverable committed 108 PNGs (12 MB) under `docs/design/energy/batteries/`, and `docs/design` is now 117 MB.
  Not proposed yet; revisit if the repo size starts to cost CI time.
