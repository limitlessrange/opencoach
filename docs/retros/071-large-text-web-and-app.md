# Retro 071: large text on the web and the app, and small faults, in three groups

Scope: 2026-12-24 14:01 to about 16:20, web and app. What was built: `docs/next-levels.md`. Rulings changed: ADR 0021 §10 (`model.urlRequired`), ADR 0022
(`target.learn.weight`), v5 `system.md` "A bigger browser text".

## Facts
- 7 issues built and closed: #311 (P1), #318 (P1, found by the check of other places in #311 and built at once), #312, #317, #313, #297, #281.
- About 75 $eq, about 10 per issue: the lead 60 % (4 summaries, 367k at most), two builders 13 $eq, reviews and retro the rest. #318 (27 pages) cost most.
- Four review rounds. Musts: round 2 four, round 3 one, round 4 none.

## Findings and decisions
1. **The names of logged food stood in pieces ("Ha / ver / mo / ut") and nobody saw it for two rounds.** The page had passed "not wider, no overlap", so it was not in the pictures for the
   review. The lead's own picture showed it, 122 px wide on the screen. **Accepted P2** (`delegation.md`): the design review gets an "after" picture of every page, client and state the
   issue claims, also those the measurement passed.
2. **The measurement could not see a broken or a hidden word**, which are the worst things large text does. **Accepted P1** (`tools/screenshot.mjs`): each run prints
   `WORDS … broken=… cut=…`. Tried on a known fault: with the old rule put back it names 19 broken words and the cut "Eten" on `/food`; now 0. On 15 pages at 200 % it names 3 more, all judged.
3. **The step "narrower than 18rem" looked at the window and was wrong in every column of a wide page** (four places). `design-anti-patterns.md` said so since retro 020;
   the new line in `system.md` said the opposite. **Accepted P3**: `system.md` now says when the page steps and when a block does.
4. **The app's Week had the same fault as the web's** (a past day's name, one letter a line), found only because the lead drew that page for another reason. Covered by P2 ("client").
5. **Accepted P4** (`delegation.md`): small P5 fixes the lead builds itself.
6. The last code review expected broken names with "Grote letters" on (from code). **Rejected with a measurement**: `/food` at 320 and 360 px with "Grote letters" has no broken word.

## Experiments
- AV1 (state faults first found in a second or later reading, target 0): 0, one in the first reading. Only one form that saves changed, so it was barely exercised: KEPT.
- AV2 (a group side by side to a web and an app builder): CLOSED, the cut is dropped for small issues. The builders alone cost 13 $eq for two issues, above 5 each before any review. It did save
  time (25 minutes, estimated 40 one after another), and their work came through review with three small findings.
- AU2 (product commits on main that no review names, target 0): 0. CLOSED, target met twice; the note in `verify.sh` stays.
- **AW1** (P1): broken or cut words on the web that a review finds and no WORDS line named, target 0. Also count false lines: above 5 on a page, tighten the rule.
- **AW2** (P2): design findings in round 2 or later on a page or state that had no "after" picture in round 1. Baseline 5 of 6, target 0.

## The full check
Green at the first try on 9e1003a85 (19 min; the backend is the same as main). After it only this text, the standards and `tools/screenshot.mjs` changed.

## Not verified
- Nothing was seen on a phone; it comes with the next app build. The healing chart's words, now read aloud on a narrow drawing, were not tried with a screen reader.
- Small finds: #319 (web), #283 and #315 (app). Still open from before: #108, #303, #314, the keyboard ring on a real iPad, the speed check in `tools/release.sh`.
