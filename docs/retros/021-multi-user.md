# Retro 021: Multi-user data (ADR 0019, 2026-11-24 to 2026-11-26)

## What happened
- User: "Start directly", "I want it to main as fast as possible", "Backup is not needed". Gap review before the first
  brief (E2) gave rulings U1-U14; the lead added U15-U18 during the level.
- E1: one lead subagent (lead-l14) ran the level and spawned its own implementers, reviewers and designer (nested
  spawning worked; 16 agents). It stopped before the fix rounds were done; main took over from its hand-back.
- Two fix-round agents (backend, mobile) died on "OAuth token revoked" with uncommitted work. Resuming them by
  SendMessage kept their context and worktrees; both finished without rework.
- Re-reviews of every fix round: mobile 0 must-fix (gate test + word joiner fixed by main, b1393e2); backend 1 must-fix:
  a key save in flight during an admin DELETE could leave the deleted user's key file (U18). The implementer had
  listed it as a residual risk; the reviewer was asked to judge each listed risk and confirmed it. Fixed by main with
  one lock + an existence check (bda3ce4), mutation-checked, re-reviewed (0 must-fix).
- Final verification on bda3ce4/564a71d: backend core 906, garmin-client 124, stub 227, app 744 (+2 skips); web 1386 +
  lint/typecheck/build; mobile shared 293+292, ui 17+3. Two-user check on deploy/compose.yml with local images and
  the stub: 24/24 (on 9557904, before the lock fix). PR #7.

## Experiments (retro 019)
- E1 lead subagent: worked for briefs, spawning and merging slices; main's context stayed small until the takeover.
  It did not survive to the end (stopped mid fix rounds), so main still needed the hand-back file to continue. Keep
  for large levels, with the rule that the lead writes its state to the hand-back after every merge.
- E2 gap review before the first brief: 18 rulings, 0 contract reversals after implementation started. Graduate.
- E3 words table (NL/EN) in the ADR: both clients matched it word for word in review (web and app parity). Graduate.

## Findings
- F1: residual risks an implementer reports are where the real bugs were. Passing them to the reviewer verbatim
  ("judge each one") found the only must-fix. -> Proposal: review briefs always list the implementer's residual risks.
- F2: the disk filled up (parallel Gradle/iOS builds in many agent worktrees, 7 GB of build output) and stopped every
  tool, Docker Desktop included. -> Proposal: remove `build/` in merged agent worktrees after each merge; check
  `df -h /` before a full mobile build.
- F3: under load (> 100) long builds hit the 30 min background limit twice. -> Proposal: run the full mobile build
  alone, not next to backend Testcontainers runs.
- F4 (main's own slips): a stale scratch folder named `verify` made the first frontend run check an old tree; a zsh
  variable holding a command does not split (exit 127, the stack was not reset). Both were caught by reading the
  output, not by the result line. Use a new folder per SHA and `bash -c` for scripted compose commands.
- F5: the Edit tool turns a `⁠` escape into the literal character; `Char(0x2060)` keeps it visible in source.

## Not verified
- V13 on the user's real database: runs when Dockwatch pulls the merged images.
- The two-user check did not rerun after the U18 lock fix (unit + Spring tests cover it).
- Simulator tap-through of the must-change screen against the stub.

## Proposals
F1-F3 are proposals for `agent-os/standards/process/delegation.md` and `verification.md`; not applied in this PR
(the user asked for speed to main). The agentic-specialist did not run for this retro.
