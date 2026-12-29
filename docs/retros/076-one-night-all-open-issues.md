# Retro 076: one night, all open issues

Scope: 2026-12-25 22:47 to 2026-12-26, server, web, app and tools. Owner's words: "ga alle issues af". What was built: `docs/next-levels.md`. ADRs: sixteen amended, most of all 0022 (F26.9, F40), 0015, 0034 §18, 0042 and 0043 (`git diff --stat da3ace724..674f0be4a -- docs/adr`).

## Facts
- About 75 issues closed, 34 open. Those need the owner, a real phone, money, a date or a shaping round, and say so in a comment where that was not clear.
- About 325 $eq for all sessions, about 4.3 per issue (retros 070 to 074: 5 to 17). The lead 96 with 8 summaries; 14 builders with 13 summaries, four of them in one (A3).
- Seven reviews. No must on product code in R3 to R7; R4's one must was missing evidence that tests had run. R7 (the last): none, two nits. The repair of the picture tool came after R7 and had no review.
- Nothing went to main during the night: one push at the end.

## Findings and decisions
1. **What only iOS shows was looked at last.** #145 (the focus after a save) was built, reviewed twice and in the changelog, and did nothing on an iPad: after a touch iOS refuses the focus on a row or button, the Mac's Java
   version never does. The native time picker stood on a white or black box with its value at the wrong side; the pictures draw a stand-in for it. Five reports had said "not seen on iOS"; nothing made that a point of work. The look that
   showed it took four minutes, the repairs three more sessions. **Accepted P1** (`verification.md` "Mobile", `mobile-implementer.md`): the look comes at the end of the builder's round, before the review, the closing commit and the changelog.
2. **Whole picture runs by builders.** Four, about 4 h 55 of the machine's one heavy slot; three of them in A3, where nothing was committed between 02:42 and 07:31. Our own text said 8 to 11 minutes, it is 75 to 90.
   **Accepted P2** (`mobile-implementer.md`, `delegation.md`): the touched pages only; the whole run is the lead's, at most once.
3. **A brief of 12 numbers held 21 issues.** The limit of 8 stood for fix rounds only. Rounds of 4 to 10 points had no summary. **Accepted P3** (`delegation.md`): every brief, counted by what it holds; a point "the same everywhere" names the
   test that walks every place.
4. **The debugger froze the simulator.** Stopping it hard while it held the app cost ten minutes, waiting for the device tool's own runner eleven more. **Accepted P4** (`verification.md`).
5. **The picture tool handed over an old picture.** On the stub stack Eten had "Zoeken" chosen with the white ground still under "Beschrijven", and the picture stayed the same after a click while the page itself had moved on. Repaired; checked on
   that page before and after. **P5 (a test for it) rejected after trying**: on two small test pages the old tool passes too, so the test would prove nothing. Whether earlier design reviews judged such a picture is not known.
6. Refused calls: about seven stray `cat >`, `tee`, `sed -i` and heredocs, by the lead and four builders. None was needed.
7. What worked: a revert check per rule; A6 stopped at its limit and handed back a table of 17 places, which made the next round eleven minutes; `FocusRuleTest` now fails on a new place without the helper.

Rejected, besides P5: a rule about the lead's summaries, the reviewer doing the simulator look, a committed debugger script, taking all earlier web pictures again.

## Experiments
- BA1 (places with the same cause found after its fix commit; target at most 5): missed, 29. Goes on as BB3, split by whether a test walks every place.
- BA2 (points or pictures left out and not named; target 0; summaries per builder at most 0.5): 0 in the eight hand-backs read, and 0.93. CLOSED, the rule stays; the summaries go on in BB2.
- BA3 (pages found broken that had no picture; target 0): 2, both native parts drawn as a stand-in. CLOSED, the rule stays; native parts go on in BB1.
- **BB1** (P1): faults that only iOS shows, found after the review brief or the changelog line. Baseline 3 causes, target 0. A look takes at most 15 minutes.
- **BB2** (P2, P3): whole picture runs by builders: baseline 4, target 0. Summaries per builder: baseline 0.93, target at most 0.5.
- **BB3** (P3): places with the same cause found after its fix commit, with and without a walking test. Baseline 0 and 29, target 0 and at most 5.
- P4: minutes lost to a frozen simulator or a busy runner. Baseline 21, target at most 5.

## The full check
Green on 674f0be4a, the first time (28 minutes): backend 6,493 tests, the app's shared part 6,072 (JVM and iOS), its screens 2,026, none failed. The synthetic stack ran with and without a login; signing in and out worked.

## Not verified
- A real iPhone or iPad; VoiceOver by ear (the focus lands, what is said was not heard); the new app parts at iPhone width in a simulator (iPad only).
- A new app against a 0.2.0 server and the other way round: read from the code, not run.
