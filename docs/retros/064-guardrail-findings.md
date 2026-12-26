# Retro 064: the findings of the guardrail retro (#289 to #294, plus #217)

Scope: the six findings that came out of the look back at the P1 night, filed and built the same day (owner, 2026-12-22:
"Ok. Dan fixen we dat gelijk"). Rulings: ADR 0048 R34 and R35. What was built: `docs/next-levels.md`.

## Facts
- One lead, at most two agents, one heavy job at a time. First commit 13:14.
- Tools (#289, by the lead), backend (#290, #291, #294), web and app (#292): at most one fix round each.
- The app part of #293 with #217 took four rounds and about half of the cost; rounds 2 to 4 were 70% of that builder's use.
- Full check: public, repo, words, frontend and backend green the first time.

## Findings and decisions
1. **Both new rulings changed after the build.** R34 (plain http only at home) forgot an address written as one number; R35 (distance to the
   goal) rounded otherwise than the screens. The lead wrote both cases himself in the review brief, 27 minutes after the build brief.
   **Accepted P1** (`delegation.md`): that list is written before the ruling is committed. Rule P3 of retro 063 was skipped the same day; it stays.
2. **A focus ring designed by the lead.** The brief went against the design line that was already there (v5: a ring with a gap), the builder asked for a
   design review after round 1, and the lead ruled the shape again. The review took 4 minutes, building its answer 45. **Accepted P2**
   (`delegation.md`): the fix round waits for the design review; the exception for two agents is gone. **Accepted P3** (`mobile-implementer.md` read v4, now v5).
   The last round corrected the designer: a ring was compared with the fill of the button and not with the page. One extra look was fair.
3. **What VoiceOver reads was guessed three times.** Each review found one more kind of row. The answer stands in the source of the Compose version we use.
   **Accepted P4** (`mobile-implementer.md`). Read, not heard: #299 asks for one row on a real iPhone.
4. **Three versions of one error sentence.** The lead's first text broke a word rule of the owner (nothing that sounds as if data stays at home); the builder
   made an exception in the test, the lead changed the text and took the exception out; then the designer made it say what to do. No new rule.
5. Two tests of the app builder stayed green with the fix taken out; the revert runs found both. No new rule.
6. A few shell commands were denied (an experiment with a broken workflow, empty heredocs, a measuring script). Nobody tried another way.

## Experiments
- AO1 (red full checks on a guard test): 0 for this batch. CLOSED.
- AO2 (rulings changed after the first brief): no fair test, the read was skipped. Replaced by AP1.
- AO3 (minutes waited per minute of own Gradle): 0.2, target below 1. CLOSED: two agents works.
- AN2 (owner messages for a step the lead could do): 0. CLOSED.
- AN3 (tools code through a builder): not exercised again. RETIRED.
- AP1 (P1): new rulings changed after their first build brief, and whether the point was on the list. Baseline 2 of 2, target at most 1 in 5.
- AP2 (P2, P4): rounds per app task, and musts first raised in round 3 or later. Baseline 4 rounds with 2 such musts, target 2 with 0.

## Not verified
- The focus ring with a real keyboard on an iPad, and the speech of the changed rows on a real iPhone: #83 and #299.
- `docker compose --profile app up` smoke test: not run.
- Left as issues: #295 to #299.
