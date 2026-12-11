# Retro 027: backlog batch 10, the fixed meal's items get their macros from the coach (ADR 0022 F34), 2026-12-07

## Facts
- Deliverable: "Laat de coach schatten" for a fixed-meal item; stateless `POST /api/food/estimate-macros`; web and app
  editors. Commits 6f33cfa2..c2e428e0 on usage/b10, ff main, CI green (backend, frontend), stub smoke OK (v52, health
  UP, the new route answers `COACH_DISABLED` on the stub, as its check order says).
- Flow: architect (opus): F34 + brief; owner Q1 (a), Q2 (a) (recommendations); designer words sign-off with a placement
  change (marker joins the item line); `tools/words.mjs` for both clients; B-food, opus review (no must-fix, 3 contract
  rulings, 4bfcd491), fix round; W; A next to W's review; A review (2 must-fix) and web design review (2 must-fix);
  F34.6e ruled (dfd9738c); one fix round per client; app design review from PNGs (no must-fix).
- Verification on the merged tree, one job at a time: backend core 2509, garmin-client 155, stub 212 + 62, app 1929 + 5;
  web 3637 + lint, typecheck, build; mobile shared jvm 1573 + iOS 1531, ui jvm 592 + iOS 6. The mobile build ran out of
  heap at 2 workers and passed at `--max-workers=1` (6 min).
- Analysis: `agentic-specialist` (hand-back in `.claude/handbacks/`).

## Retro 026 experiments
- Y1 contract before clients: met (0 contract changes after client start; web 1 fix round vs 2.7). Keep.
- Y2 run evidence: partly (0 overwritten XMLs; 1 "not shown to run"; 1 ambiguous run; behaviour tests without a revert
  line in 6 of 6 final hand-backs). Keep, with P5/P6.
- Y3 guards: partly (0 raw U+00A0, 0 snapshot-only logic, 0 timeouts; 1 heavy-job race; 1 mobile OOM). Keep, with P2.

## What went well
- The B-food review's 3 rulings landed before W started: no contract rework in either client.
- The words were one commit; parity was green from the start. One F34.6e ruling fixed both clients (class rule).
- Reviews caught removeItem clearing busy, an untrue "vulde aan" line, a link read twice, duplicate reads.
- Two T3 restarts lost nothing (commits, revert.log, resume by SendMessage).
- The heavy-job clash with the Energie session was solved in one message each (the peer stopped its run).

## What went wrong (root cause)
1. The web worktree was made from main's HEAD (`git -C <main> worktree add … HEAD`), as in retro 005 (missing standard).
2. The brief rewrote the verify commands: `:ui:`, a snapshot class under jvmTest, no `--rerun`, `vitest run` (brief).
3. The full mobile build ran out of heap at 2 workers, the second deliverable in a row (tooling, stale standard).
4. F34.6e had no focus target for a silent removal; 3 reviews found it after both clients were built (missing standard).
5. Revert checks skipped focus, availability and unmount, exactly what the reviews hit (missing standard).
6. Run evidence was ambiguous (B-food XMLs 5 s after an edit) or missing (no vitest log in the web review) (tooling, brief).
7. Heavy-job race between two sessions: both `ps` checks were empty (tooling).
8. The app builder committed its `revert.log` at the repo root; it reached main (no ignore rule).
9. One heredoc append (self-corrected; the rule exists).

## Proposals
- P1 accepted: CLAUDE.md, `worktree add` names the start branch or SHA, never HEAD.
- P2 accepted: CLAUDE.md + verification.md, the full mobile build runs with `--max-workers=1`.
- P3 accepted: delegation.md, verify commands are copied from the agent file; logs to the scratchpad.
- P4 accepted: delegation.md Words, the designer also signs off a focus table.
- P5 accepted: frontend-/mobile-implementer.md, focus, availability and late answers get revert lines.
- P6 accepted: delegation.md hand-back, commit, then the final run with a SHA + clean-status header; the review brief
  names the log.
- Lead addition: `.gitignore` `/revert.log`; the committed copy is removed from main.
- X1 (a `mkdir` heavy-job lock) rejected for now: one race in 027, solved by the start/done messages in minutes; a lock
  adds a stale-lock failure mode to every heavy command. Revisit on a second overlap.

## Not verified (closing event)
- The app simulator walk of `fixed-meal-gap` (both app hand-backs "Not verified", as in retros 025 and 026).
- The amount-field focus and the link's single semantics node on a device: the owner's iPhone check.
- The owner's fixed-meal items with a null macro, before and 7 days after the deploy (counts only, consent).

## Experiments
- X2 focus table: focus/words findings on states the ADR left open after client start 3 → 0; fix rounds from a UI
  ruling 2 → 0.
- X3 evidence: "not shown to run" 1 → 0; ambiguous final runs 1 → 0; hand-backs with untested behaviour 6 → ≤ 2; mobile
  full-build retries 1 → 0.

## User instructions during this deliverable
1. "Begin maar met 5" (the fixed-meal macros): done, on main c2e428e0.
2. Q1 (a) leave logged entries; Q2 (a) no macro fields now: done, F34 as ruled.
3. (Before the batch) U8 flag off and the iPhone app: done by the owner, both confirmed on the server.
