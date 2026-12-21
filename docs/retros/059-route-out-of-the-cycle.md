# Retro 059: `route` out of the core cycle (2026-12-18)

Scope: BL-216 step 6 (ADR 0045 §6 step 1): 01cab6cd (the moves), 8a0c3662 (ADR note, backlog, next-levels), merged with main
as ad2d4b64.

## Facts
- The feature was chosen by calculation before any brief: a script over the imports of `core` gave today's 18 packages and 85
  dependencies, as the test, and showed per dependency the types that make it. Only `route` could leave by moves alone: it
  needed one type of `workout` (`HeartRateZoneRow`). `fitness`, `strength`, `energy`, `sync` and `notify` are tied in through
  `status`, `call`, `onboarding` or the hub.
- `HeartRateZoneRow` went to `core/model` next to `HeartRateZones`; the two ports of the route backfill went to
  `core/sync/port`, their only user. 18 to 17 packages, 85 to 83 dependencies, as calculated; two lines fewer in
  `core-port-types.txt`.
- One builder round (14 min, of which 11 waiting for another session's full check), no must-fix. The reviewer's should-fix
  (rule 2b needs three features; the row has two) is answered in ADR 0045 §6, which now says that 2b is stretched over the
  zone types and why not 2a.
- Usage since 11:00: $eq 9; lead (opus) 60 %, agentic-specialist 30 %, backend-implementer 7 %, reviewer 3 %. Summaries in
  the lead's session: 0.

## Findings and decisions
1. The pack said "1 summary" for AK1; the transcript has none, and `usage-report.py` did not count them, although
   `retrospective.md` asks for that number. ACCEPTED P1: the report gets a `summ` column (compact_boundary records).
2. The reviewer saw only one of four removed list lines mutated and called the others unproven. The ratchet fails on a line
   too many as on one too few, so a green run proves the whole list; the suspicion was not checked against `Ratchet`.
   ACCEPTED P2 (`module-boundaries.md`): that fact, and that one line put back is the list's revert check (it also answers the
   builder's "where does the mutation go").
3. Each BL-216 step wrote its own cycle script. ACCEPTED P3: `tools/core-cycles.py`, read-only, with moves to simulate and a
   comparison with the list. It shows two known differences with equal counts (a `const` the compiler inlines, a type used
   without an import); the test decides.
4. The builder had no limit on its wait for the machine; the 50 minutes stood only in `delegation.md`. ACCEPTED P4
   (CLAUDE.md): repeat at most 50 minutes in all, then hand back.
5. The scratch copies of the result XMLs carried the copy time, so the reviewer audited the originals. ACCEPTED P5: `cp -p` in
   both implementer files.
6. No change: the builder's mutation Edit that missed its anchor (found by itself, first time); the commit without a body (the
   docs commit carries the numbers).

## Experiments
- AH1 (one re-check rule): met in 056, 058 and 059. CLOSED, the rule stays.
- AI1 (056): not exercised. Kept for its own kind of work.
- AJ1 (heavy runs on a busy machine): met in 058 and 059 (the lead got 75, the builder waited). CLOSED.
- AJ2 (full-check reds from a guard nobody ran): met in 058 and 059 (`verify.sh` green the first time on ad2d4b64: backend
  5712 tests, 2 skipped by design). CLOSED.
- AK1 (summaries per deliverable, target 0): met, 0. Kept one more deliverable, now counted by P1.
- AK2 (read-count changes after the first hand-back): not exercised. Kept.
- AL1 (after P3): in the next BL-216 step or the `planner` ADR, cycle scripts written in a scratchpad: target 0; the predicted
  counts equal the test's.
- AL2 (after P2): review findings the lead rejects as a misreading of a test or helper. Baseline 1; target 0 over the next two
  backend deliverables.

## Not verified
- The speed on the owner's server: BL-270. A push on a real phone: BL-272. A publish before the servers' update: BL-237.
