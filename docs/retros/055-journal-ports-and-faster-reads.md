# Retro 055: `journal` by feature, and faster reads (2026-12-17)

Scope: the third feature of BL-216 (ae9bc085, c5c54041, 181a7e51) and BL-215 (c1a052bd, 4b95a063, 9dfb1834, 80101147). Both on main (82081bdd).

## Facts
- BL-215 was measured before it was built. One connection per read request would save 2 to 5 ms: not built. The probe found the time in two
  reads of raw samples; the owner approved those. Home 36 to 22 ms, dashboard 29 to 16, journal 16 to 6, on stub data, same answers.
- Full check on the merged tree green the first time: 5639 tests, 0 failures, 2 skipped (a check that is started by hand). Backend 6 min 50 s.
- One `reviewer` per part, no must-fix. The order between the sessions came from the coordinating session; nobody repaired the same thing twice.
- Usage: $eq 31, lead 86 % (context up to 365k, two summaries within an hour).

## Findings and decisions
1. 80101147, the fix after the review, went to main without a second look, and two halves of findings were neither fixed nor rejected. Two rules in
   `delegation.md` disagreed on it. ACCEPTED P2, stricter than proposed: one rule, every fix after a review gets a re-check before main. The proposal
   kept an exception for 10 lines; the owner said the same day that every change keeps its reviewer (retro 052). The re-check was done afterwards: no must.
   Of the open halves, the test now has two samples in both windows; a fraction of a millisecond in Garmin's epoch is REJECTED (the spec and the
   fixtures have whole ones, the KDoc says so).
2. A wait loop started in the wrong folder, did not find the script and would have waited for ever. The waiting line that retro 054 proposes (P2, on
   `feat/check-in-sore-spots`) has the same hole: "not found" reads as "busy". ACCEPTED P1 (owner, same day; `CLAUDE.md`): the line stops on any
   exit code other than 75. The session of that branch was asked to change it there, before it goes to main.
3. The lead told the owner that a separate database login did not exist; it is an option in `deploy/README.md`. Corrected the same day. No new rule.
4. A result was read from an old report after a compile error. `verification.md` already says to read the exit code first. No new rule.
5. Four pieces of work and two retros in one session. `retrospective.md` already asks for a fresh session per deliverable: the next feature starts in one.

## Experiments
- AC1 and AD2 were closed in 053, AB2 in 050, AE1 in 053 and AE3 in 054. Where 052 still says "kept", this line replaces it.
- AE2 and AG1: wait for BL-263. AF2: waits for BL-238. AG2: waits for the branch of 054. All kept.
- AG3, widened to the next deliverable of any session: the lead's highest context. Baseline 365k and two summaries, target at most 250k and none.
- AH1, one re-check rule: findings neither fixed, filed nor rejected, plus fixes on main without a re-check. Baseline 2 and 1, target 0 and 0.
- AH2, a waiting line that stops on errors (only after P1): waits that hide a broken check. Baseline 1, target 0.

## Not verified
- The speed on the owner's server: BL-270.
- The first nightly run that really tests and publishes the backend (night of 17 to 18): the next deliverable checks it, with the start time (BL-237).
- A push to a real phone, sent after the commit (retro 049): still open.
