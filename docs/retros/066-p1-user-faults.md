# Retro 066: five faults a user meets (#276, #277, #278, #295, #303)

Scope: the five issues, with #296 and part of #215 (ADR 0048 R36 to R40). The same session did the VoiceOver faults #83, #299
and #304 just before; they are in here lightly. What was built: `docs/next-levels.md`.

## Facts
- The night of 2026-12-23 to 24, the owner asleep. 57 files, about 1,100 added lines, 57 $eq, the lead 76% of it with 5 summaries. No builder.
- Three reviews and one design review. The first found seven musts, the second none (two should-fixes), the third nothing.
- Full check: 6362 backend tests (2 skipped, the standing measurement), 7618 of the app, 5531 of the web, 0 failures. One red run before it (finding 2).

## Findings and decisions
1. **R36 took three passes.** It says that no sentence blames the watch, but the places were never listed. The evening and the row on the Slaap
   page came out of the second review. **Accepted P2** (`delegation.md`): a ruling with "every", "no" or "only" lists its places.
2. **Six test names the iPhone compiler refuses** turned the full check red after 12 minutes. The rule stood in a text, for commas only.
   **Accepted P1**: `TestNameLintTest`, seconds instead of minutes; the text goes.
3. **The reviews read an uncommitted tree without logs**, so both raised "not shown to run", and the last three fixes were on main before their
   re-check (clean, afterwards). **Accepted P3** (`delegation.md`): commit per issue before the first review.
4. **The lead built everything in one long session**; a summary fell in the middle of an edit. The rules are clear; no new text, but AR2.
5. A needless `cat >` in a command was refused by the rules. No harm, not done another way.

## Experiments
- AP1 (rulings changed after the build began): 2 of 5, target 1 in 5, and again no list before the ruling. CLOSED: the rule goes, P2 replaces it.
- AP2 (rounds per app task): no app builder again. RETIRED.
- AQ1 (a builder does the next big move): not exercised, and such moves are rare. REPLACED by AR2.
- AQ2 (tests red in the full check that a targeted run could show): 1, target 0. KEPT, with P1.
- AR1 (P2): places a review finds that the list of the ruling lacked. Baseline 4 for R36, target at most 1 per ruling.
- AR2: with three or more separate issues the app part goes to `mobile-implementer`. Baseline: lead 76%, 5 summaries. Target: below 50%, at most 1,
  no extra review round.

## Not verified
- The keyboard ring on a real iPad: the first time the owner uses one with a TestFlight build closes it.
- What the sender of #303 saw: the issue stays open until the owner has looked at the screenshot.
- From retro 065: tonight's build (#107), the speed check in `tools/release.sh`.
