# Retro 052: no outside call in a transaction, and `feedback` by feature (2026-12-17)

Scope: BL-219 (b6a4a4c1, d4918911) and the second feature of BL-216 (70217d0d). Both on main.

## Facts
- Full runs green on both: 5609 tests, 0 failures, 2 skipped. The first took 87 min because the lid closed on battery, the second 6 min 37 s.
- BL-219: one `reviewer`, no must-fix, 2 should-fixes applied. No path broke the rule; beside it a real bug came out (a tapped
  check-in was judged before it was committed).
- `feedback`: only `package` and `import` lines changed. Reviewed only after main (finding 3): no findings.
- Usage up to the last run: $eq 17, lead 84 %.

## Findings and decisions
1. The lead told the owner that the backend's nightly run was green. It took 14 s: `changed` skipped every gate, because no
   backend code had changed. Nothing was lost (the manual run of 24b065ed had published that code), but nothing was tested
   either. In the same night the web was red on a test that had already failed in a manual run the evening before; nobody
   acted on it until the morning. ACCEPTED P1: the first call of a deliverable shows manual runs too, a run under a minute is not green,
   and who starts a run by hand waits for it (`delegation.md`).
2. Two sessions repaired that web test with the same line, one minute apart. `verify.sh` fetches main before it waits for the
   machine, so it tested a tree that was behind by then. PROPOSED P2: fetch again after the wait and stop when main moved. It
   changes the gate: the owner decides, and a reviewer looks at it.
3. The lead skipped the reviewer for `feedback`, while the rule gives no exception. PROPOSED P3: a pure move, shown by a
   command, needs none. It loosens a rule: the owner decides.
   Owner, 2026-12-17: yes to P2 and P3. P2 stops only when main changed files of a check that still has to run: after another
   change the receipt stays valid. Its case and those of retro 049 are now `tools/verify-test.sh` (25 cases, BL-235 closed); on
   the old script the two new ones fail. P3 is dropped after all (owner, same day): the review showed that its command lets a
   swapped import, a blank line in a text and a wrong range through, and a review of a move takes half a minute. Every change
   keeps its reviewer.
4. No change for: the push and `rm -rf` in one denied command (the reason is not known), the closed lid (`verify.sh` asks for
   power already), the test itself (one case, repaired in dd3ee664).

## Experiments
- AA1 (nightly run): exercised. 1 red night, 0 missing paths, 2 of 2 nights too late (11:13 and 04:18, Amsterdam time). Closed; the late
  start is BL-237.
- AC1 (runs refused over a file outside the check): 0 in 3 runs, but no such file changed during them. Kept until the next retro.
- AB2, AD2, AE1 to AE3: not exercised. Kept.
## Not verified
- A push to a real phone, sent after the commit (retro 049): still open.
- The first publish by a nightly run (retro 048): the night of 2026-12-17 to 18 must run the backend's gates, because
  both batches changed `backend/`. The next deliverable checks `publish` and the start time.
- Closed: the owner was asked whether `weight` reads better and raised no objection (2026-12-17), so ADR 0045 goes on.
