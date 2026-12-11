# Retro 023: backlog batches 1-7 (2026-12-02 → 2026-12-04)

## Facts
- Owner directive 2026-12-02: empty the backlog before new features. Plan `docs/user-tests/2026-12-02-backlog-plan.md`
  (58 items, batches 1-5), then the owner's real-use items B23 (batch 5), B24/B25 (batch 6) and a new feature B26
  (batch 7, feedback as a GitHub issue). Git 4dee3b27..4445d8e4: 148 commits, 659 files, +35.8k / -2.1k; V39-V45; ADR
  amendments in 0001, 0014, 0015, 0019, 0021, 0022, 0027, 0029-0031, new ADR 0032; design D81-D88.
- Per batch: an opus architect wrote rulings + a brief; three builders in worktrees; opus code review (security review
  for B26); design review for visual items (skipped in batch 3); lead rulings recorded as numbered ADR amendments; fresh
  fix agents; full verification; ff main; push; CI; Dockwatch; device install.
- Reviews found must-fixes in every batch (2, 2, 2, 3+1, 0, 1); all fixed with tests and revert evidence.
- CI after merge failed four times (OOM, a hang with no log, a too-tight timeout, a flaky focus test); each was found
  only after pushing to main, twice by the owner first.
- Usage (whole session, incl. work since 11-29): 2967 $eq, opus 64% / sonnet 36%; main max context 965k.
- Retros were skipped for batches 1-6; this retro covers all seven.

## Previous experiments (retro 022)
- X1 context cap: median met (sonnet implementers 133-198k), 16 of 60 agents above 300k. Kept; the frontmatter part is
  applied now (E3).
- X2 invariant-first: graduated (already in test-levels.md "Safety invariants"; B26 escaping had 0 must-fixes).
- X3 UI tooling: the words part graduated (`node tools/words.mjs` + parity tests, in delegation.md); the designer image
  cap and "≤ 2 design rounds" dropped (no effect on cost; the one miss, B24, came from data, not tooling).

## Findings (agentic-specialist; evidence in the analysis)
- W1/W2 CI failures first seen on main, owner first: no CI on branches; no rule that the lead watches CI.
- W3 the same bug in both clients (B4 barcode erase; B5 fixed sessions): per-client reviews, class rule too narrow.
- W4 ADR premises not checked against code (scheduler pool 1 vs 4; a Hairline on rows that had one; R44 vs G8).
- W5 batch 3's required design review skipped: done-definition named only reviewer must-fixes.
- W6 B24 designed without the owner's real data shape: no fixture reproducing a real-use report; "no words" never
  signed off by the designer.
- W7/W8 reviewers could not run tests and reviewed in live worktrees; Gradle runs collided; review briefs lacked
  hand-backs and builder worktrees; reviewer.md contradicted the briefs.
- W9/W10 Edit after `cat` fails; typed NBSP; no fast gate before the 9-minute mobile build.
- W11 Kotlin/Native temp files filled the disk; the memory note advised `./gradlew --stop` against verification.md.
- W12 retro debt (plan batches were not "deliverables"); W13 a flake's evidence lost; W14 builders left servers
  running; W15 internal codes in messages to the owner.

## Decisions (all proposals accepted; owner approved the three that touch settings, CI and roles)
- P1 accepted (owner approved pushing branches): both workflows run on every pushed branch; publish stays main-only;
  `cancel-in-progress` for non-main refs.
- P2 accepted: delegation.md "To main" (branch run in the foreground, ff main only on green, watch main through publish,
  report with run URLs; build/CI config changes take a branch run and a reviewer).
- P3 accepted: CLAUDE.md done-definition names design-review must-fixes and CI green on branch and main; plain words
  for internal codes.
- P4 accepted: a behaviour finding in one client is a class: the other client's code is named and fixed or cleared.
- P5 accepted: rulings that rest on current code cite file:line.
- P6 accepted: an owner real-use item gets a reproducing fixture before its rulings are final; the designer signs off
  "no words" rulings too.
- P7 accepted: reviewer.md reviews in a detached worktree, runs no builds, audits the builder's test results instead;
  review briefs name both worktrees.
- P8 accepted: CLAUDE.md edit line (Read-tool read first; NBSP/soft hyphen as escapes; no heredoc edits).
- P9 accepted: mobile-implementer fast gates (parity + lint tests) before the full build.
- P10 accepted: verification.md K/N temp cleanup (60 min, no `--stop`), a new log name per run, stop own servers before
  hand-back; the memory note corrected.
- P11 accepted (X3 graduation).
- P12 accepted: retros also after plan batches (at most 3 per retro), `--since` in the usage report, fresh main session
  per deliverable.
- P13 accepted as experiment E3: `autoCompactWindow: 300000` on the four implementer agents (documented field,
  Claude Code ≥ 2.1.296; installed 2.1.332; plain integer).
- P14 accepted (owner approved): read-only `gh run list/view/watch` in `.claude/settings.json` allow; no deny or
  ask change.
- P15 accepted (owner asked to rewrite it to the actual setup): CLAUDE.md "Roles" describes the main-session lead with an architect per
  batch; the three-lead setup stays in delegation.md. CLAUDE.md "Never push" names the lead's exception (main and
  integration branches, never force).

## Not verified (closing event)
- Server runs batches 5-7: when the server's build SHA equals main's (server unreachable from the Mac on 12-04).
- The ⚙ long-press "Feedback geven" on a device: at U9 (the owner's GitHub token).
- Simulator walk for the app parts of B24 and B26: at the next app check.
- Root cause of the batch 6 CI hang: when a timeout's thread dump names it.
- GarminClientDataSourceTest flake: when it recurs with its log kept.

## Experiments for the next deliverable
- E1 CI gate on the branch: CI failures first seen on main 0 (baseline 4); owner messages about CI 0 (baseline 2);
  branch-run minutes per batch ≤ 25.
- E2 one code review per feature across web and app, plus an owner-case fixture: findings fixed in one client and found
  later in the other 0 (baseline ≥ 2); design reversals after the build 0 (baseline 1); reviewer max context < 300k.
- E3 `autoCompactWindow: 300000`: implementers above ~330k 0 (baseline 16 of 60); "forgot an earlier ruling" findings
  0; "Edit without a Read" self-assessments not more than now (else revert the field).
