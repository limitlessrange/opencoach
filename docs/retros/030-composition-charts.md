# Retro 030: composition charts and the app's goal (ADR 0037), web and app, 2026-12-07

## Facts
- Deliverable: the owner's wish (2026-12-07, screenshot of Gewicht): graphs for the other measurements; "Vet spieren
  and vocht is ok. Separate is ok. We should take the goal set in the app". ADR 0037: three charts (Vet, Spieren,
  Vocht) under the readout lines, Vet and Spieren on one kg scale (D10), a Vocht line, body water stored per weigh-in
  (V54), and the profile goal wins over Garmin's everywhere (G1).
- Commits d23933f2..7748e3f6 on `t3/weight-trend-all-variables`.
- Flow: W0 words; W1 backend (opus review: no must/should, 3 nits, lead fixed 1 in 2c0eb8cc); lead fixture re-copy
  (3dab79c2); W2 web and W3 app IN PARALLEL in one worktree (W3 the only heavy job); W2 review (must-fix: tests did not
  pin numbers; 7 claims without revert evidence) and fix round 9cd1545c; W3 review (x domain against C10, y unpinned,
  D14 untested, revert.log recorded intent) and fix round a1005a23; design review signed off (D14 gap 8 -> 12 and the
  no-water profile, lead fix ceddaf56); revert.log untracked (c6475553, 5637b4a8).
- Verification on the merged tree, serial:
  - Backend `./gradlew build test --rerun`: 4937 tests + 67 scenario tests green (5m42s).
  - Web: lint, typecheck, 214 files and 3746 tests, `next build`. Green.
  - Mobile `./gradlew build --rerun-tasks --max-workers=1`: green in 13m30s (shared jvm 1663, ui jvm 624, iOS sim 1617).
- Usage: no usage-report table in the pack.
- Analysis: `agentic-specialist`; hand-back in `.claude/handbacks/`.

## Retro 029 experiments
- Z1 (fixed `ps` gate): keep, graduated. W3 waited for the lead's backend build on the gate; overlaps 0.
- Z2 (targeted run covers every pinned body): keep, graduated. Full-build failures in classes the builder did not run:
  0 (was 1).
- Z3 (briefs and evidence): wrong module names 0; reviews taking a run "as stated" 0; intent-only revert rows 1 (W3);
  cross-client test-gap repeats 2 (pinned numbers, revert coverage; W2 and W3 finished 3 min apart, so the class rule
  could not act). The open parts move to A2 and A3.

## What went well
- Two clients in parallel in one worktree: 0 conflicts, explicit-path commits, one heavy job at a time.
- The full backend build was green the first time; W1 had no must-fix or should-fix.
- Every fix round closed in one pass; the web's pinned numbers became the app's reference (1e-3).
- Reviewers audited real runs (result XMLs, their own vitest run at the reviewed SHA).

## What went wrong (root cause)
1. Both builders committed their revert.log (`frontend/`, `mobile/`): `.gitignore` ignored only `/revert.log` at the
   root (tooling).
2. W3 sent "Placeholder: not final." as its SubagentHandback while it waited for a build; that ended the run and the
   lead had to resume it (tooling).
3. Geometry tests were property-style (inside bounds, equal spans): PAD_SHARE 0.12 -> 0.10 and INSET_Y 6 -> 4 passed
   every web test; the app pinned no y values. The ADR said "the same numbers" but gave none (missing standard, brief).
4. The app's x domain used weight and composition dates against C10; no fixture told the two readings apart
   (missing standard).
5. The lead's fixture copy gave the no-water scenario food-capped's LOSE profile (ADR §5: food-hold); the app
   string-replaced its goal into a profile; web and app shots used different profiles. Retro 029 had the same HOLD
   mismatch (missing standard).
6. The W1 reviewer spent most of its time ruling out unrun scenario and seed tests for the G1 goal rule (brief).
7. W3's first revert.log rows named the tests that should fail, not what failed (missing standard).
8. `git add -N .` in mobile/ cost W3 its `git diff` revert check (agent slip; CLAUDE.md already forbids `.`).
9. The lead's D14 fix (ceddaf56) had no test; the W3 review caught it (existing rule not followed).

## Proposals: accepted / rejected
- P1 accepted (`.gitignore`: `revert.log` at any depth; `git check-ignore` confirms frontend/ and mobile/).
- P2 accepted (`save-handback.sh`: a project agent's hand-back without "Self-assessment" is blocked with exit 2 and not
  saved; the lead ran the hook on a placeholder (exit 2), a full report (exit 0, saved) and a general-purpose draft
  (exit 0, exempt) before committing).
- P3 accepted (delegation.md Rules: numbers both clients derive get hand-derived reference values in the ADR, plus one
  case per domain ruling; both clients pin them; property checks never alone).
- P4 accepted (delegation.md fixture inventory: also every other read shown with the screen, such as the profile; one
  file in the ADR fixture dir, byte copies with `cmp` in the commit, never hand-edited).
- P5 accepted (delegation.md brief template: a rule that changes which input wins lists the test classes and stub
  seeds that set that input; the review brief repeats the list).
- P6 accepted (implementer agent files: revert.log rows record the observed failure and count, right after the run).
- Rejected by the specialist: a rule or deny against `git add -N` (CLAUDE.md "never `.`" covers it; the harm stayed
  inside the agent's own check); banning parallel client builds (0 conflicts; P3 covers its cost).

## Experiments (next deliverable)
- A1, hand-back gate: placeholder or progress hand-backs 1 to 0; no real hand-back blocked.
- A2, reference numbers: client review findings "numbers not pinned" or "clients differ on a derived number" 2 to 0.
- A3, fixtures and evidence: fixture or profile mismatches found in design or code review 1 to 0, a `cmp` line in
  every copy commit; intent-only revert rows 1 to 0; committed revert.log files 2 to 0.

## Not verified (closing event)
- Web shows a Garmin-only goal as a Streefgewicht row; the app shows that row only with a profile goal. A ruling is
  needed (in `docs/next-levels.md`). Closes at that ruling.
- The app caption's `maxLines = 1`/`softWrap = false` (D12) and regular weight (D14) are checked by snapshots only; the
  web x-domain fallback without weight points is untested. Closes at the next change to these charts.
- Carried over from retro 029: the `WeightConfiguration` profile-direction wiring test (in next-levels); the stub
  LOSS_MOSTLY_FAT check at the first stub-stack design review; the owner's live verdict after the deploy; VoiceOver on
  a device, the iPad sidebar, "answers stay in place" at AX3/AX5, the Dockwatch deploy, the amount-field focus.
- Still open at this commit: CI on main through `publish`; install and launch on both paired iPhones.
