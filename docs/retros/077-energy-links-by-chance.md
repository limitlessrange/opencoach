# Retro 077: links on the Energie page that are more than chance

Scope: #336, 2026-12-26 evening to 2026-12-27, server, web and app. ADR 0034 §19 (0035 §6 amended). What was built: `docs/next-levels.md` "Energie, more to go by". Commits: `git log --oneline ee08e38c1..06c4c95bc`.

## Facts
- About 35 $eq: the lead 17 (2 summaries), the backend builder 9 (1 summary), the rest 1 to 2 each.
- Reviews: one of the ruling before any code, two of the code, two short second looks, one of the design. No must on code. Design: two musts, both about words.
- No corrections by the owner.

## Findings and decisions
1. **The words were read by the designer after both clients were built.** All four points (M1, M2, S1, S2) were words, and the words stood in the dictionaries an hour earlier. The rule existed in the middle of a long
   paragraph; the brief template had no place for it. **Accepted P1** (`delegation.md`, template "UI wording"; two old anecdotes out of "Words").
2. **Sentences already on the page became untrue.** The "since" sentence hung on the 8-week field while it now speaks of 26 weeks (both clients, 64e84138a), and the page asked somebody who logs a lot to log more. No brief listed the
   existing sentences and what they hang on. In P1.
3. **The gate did not guard its rule.** The chance test stayed green with the correction for blocks of days taken out; another test went red and hid that. The builder measured it and said so. It took three commits. **Accepted P2** (`test-levels.md`,
   "Safety invariants" 3).
4. Existing rules not followed, no new text: the lead's own repairs 64e84138a and 08ed81531 had no revert check until the retro asked (done then on the web: both tests go red; the app's not run). A piped gradle call hid that the machine was busy.
   Stray `cat >`, `tee` and heredocs were refused again, by the lead too; none was needed.
5. What worked: the read of the ruling before the build found the false links from blocks of days; its repair was simulated first, did not work, and another was chosen.

## Experiments
- BB1 (faults only iOS shows; target 0): not exercised, goes on.
- BB2 (whole picture runs by builders 0; summaries per builder at most 0.5): 0 and 0.33. CLOSED, the rules stay.
- BB3 (places with the same cause found after its fix commit; target 0 with, at most 5 without a walking test): 1, M1 after the "since" sentence. Goes on.
- P4 of retro 076 (minutes lost to a frozen simulator; target at most 5): not exercised, goes on.
- **BC1** (P1): must and should findings on words, or on a sentence with the wrong condition, after the first client commit. Baseline 5, target 0 must and at most 1 in all.
- **BC2** (P2): gates found green with their rule taken out, after the builder's first hand-back. Baseline 1, target 0.

## The full check
Green on 06c4c95bc, the first time (29 minutes): backend 6,501 tests (2 skipped, the measuring aid `StatusDistributionCheck`), the app 8,301 (JVM and iOS), none failed; the web's own tests, lint and build.

## Not verified
- An old app against the new server: read from the code, not run (it shows no line of names and still says 8 weeks). Ends with the next app build.
- How many links the real users keep. Simulated only; most of the present ones are expected to go.
- The page on a real iPhone or in the simulator: shared parts only, seen in the Mac's pictures.
