# Retro 058: insights reads, and two more features out of the core cycle (2026-12-18)

Scope: BL-271 (8cb70e5f to 31ac9600), BL-216 step 4 `insights` (f0f98ece, ab1c2969) and step 5 `journal` (7186d698). All on main.

## Facts
- BL-271 was measured before it was built: three extra indexes gave at most 5 ms, so none were added. A port with the six values used and one read
  for insights and journal: insights 96 to 47 ms on five years of made-up data, 18 pages byte-identical.
- BL-216: 21 to 19 to 18 packages in the cycle, 111 to 91 to 85 dependencies, as the import script had calculated. Only moves: `InsightsQueries` to
  `core/insights/port`, `EffectMetric` and `Mornings` to `core/dashboard`, the body-part catalogue to `core/model` (ADR 0045 §2 rules 2a and 2b).
- Three full checks green the first time (5663, 5669, 5712 tests, 2 skipped by design). Reviews: no must-fix from the code, no should-fix.
- Before step 5 the lead checked the other open branch (`feat/check-in-sore-spots`): one line of backend code, so the wait in the backlog row was not needed.
- The nightly run of 17 to 18 December tested and published: scenarios 22 min, verify 24 min. It published from 04:24 to 04:30, after the servers'
  update at 04:00: BL-237 stays open, with this night added.
- Usage since 2026-12-17 13:00: $eq 17; lead (opus) 56 %, context up to 361k with one summary; backend-implementer 37 %, reviewer 7 %.

## Findings and decisions
1. The lead's session ran on to the summary point a third time (055, 056, 058). The rule "a fresh session per deliverable" gives the lead an
   action only the owner can take. ACCEPTED P1 (`retrospective.md`): the report after main ends with the next item as a prompt for a new session and
   does not offer to go on; the retro pack counts summaries instead of the highest context, which stops near 367k by itself.
2. The first version of BL-271 still read twice when the journal starts before the first workout. The statement count of the read endpoints runs on
   one shape of stub data and did not see it; the lead's measurement did, before main. ACCEPTED P3 (`test-levels.md`): a change that cuts reads also
   pins the count in `core` with a counting fake, once per input that sets the read's range.
3. The owner answered "Ja" to a question with two options, and the lead took the first. ACCEPTED P2 (`delegation.md`): a question to the owner can be
   answered with "Ja".
4. The lead reported the nightly run as fine, though its publish came after the servers' update. Corrected in this retro and BL-237. No new rule.
5. A push on a real phone has been carried as "not verified" since retro 049 without a backlog row: BL-272.
6. No change: the lead's KDoc edit after the implementer's test run (covered since retro 056); 58 small reads for 58 one-line imports (the cost of
   Edit-only changes); the reviewer's nits on import order (it was unsorted before) and "eight features" (it counts `body` itself, which is right).

## Experiments
- AG3 (the lead's highest context): CLOSED. It missed a third time, and the number is the point where Claude Code summarises, not a measure of the
  lead. AK1 replaces it.
- AH1 (one re-check rule): met, 0 and 0. Kept for one more deliverable.
- AH2 (a waiting line that stops on errors): met, 0. CLOSED: `verify.sh --wait` replaced the loops.
- AI1 (056): not exercised. AJ1 and AJ2 (057): met once (a builder waited 8 minutes; no red full check). Kept by their own lines of work.
- AK1 (after P1): summaries in the lead's session per deliverable. Baseline 1 for 3 deliverables. Target 0.
- AK2 (after P3): read-count changes found only after the first builder hand-back, in work about reads. Baseline 1 (BL-271). Target 0.

## Not verified
- The speed on the owner's server: BL-270.
- A push on a real phone: BL-272.
- A publish before the servers' update: BL-237.
