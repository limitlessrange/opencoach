# Retro 072: large text on the web, the pain map, login and the wide pages, in three groups

Scope: 2026-12-24, web only. What was built: `docs/next-levels.md`. Ruling changed: ADR 0028 item 12 (what a mark on the pain map says).

## Facts
- 7 issues built and closed: #319, #314 (group 1), #210, #200, #219 (group 2), #180, #181 (group 3). #197 closed without building, with the reason in the issue.
- About 45 $eq, about 6 per issue (retro 071: about 10). The lead built everything itself and used 73 %; reviews 27 %; no builder.
- Musts per first design review: group 1 four, group 2 two, group 3 none. No code review found a must. Every fix was re-reviewed.

## Findings and decisions
1. **Text that sticks out of its own button, track or card is invisible to the measurement.** The page is not wider, nothing overlaps, no word is broken. Four places in two groups, all found by a
   reviewer's eye. **Accepted P1** (`tools/screenshot.mjs`): the WORDS line gets `out=…`. Tried on a known fault: with the old rule put back it names "English" on `/settings`; without it 0, and no
   false line on 12 pages at 320 and 1440 with 200 % text and at 360 with 100 %.
2. **Findings now come from states nobody photographed**, no longer from pages: a mild mark, a marked neighbour in a zoomed region, the loading weight card. **Accepted P2** (`delegation.md`): a picture
   of every state the diff can draw, in a fix round too. **Accepted P4**: the fixture scenario `body-three-marks`, one spot of each severity.
3. **The lead's fix for the loading weight card was itself wrong**: it looked at the window (1300 px) while the card looks at its own width, so at three ranges of windows the page jumped more
   than before. Nine measured widths had missed it; the re-review found it by calculation. Third time in two days for the same mistake. **Accepted P3** (`design-anti-patterns.md`): the rule now also names
   a block and its loading stand-in, and says to shoot both sides of the step.
4. What worked: pictures of every state at 200 % and at 320 px, taken by the lead before the review of group 2, found two faults that the 100 % pictures hid.

## Experiments
- AW1 (broken or cut words a review finds and no WORDS line names, target 0): 0 in three groups, at most 1 false line a page. CLOSED, the line stays.
- AW2 (design findings in round 2 or later on a page or state without an "after" picture, target 0): MISSED, 4 (group 2 three, group 3 one). All were states or widths, none a page. Replaced by AX2.
- **AX1** (P1): text outside its own box that a review finds and no `out=` names. Baseline 4, target 0. More than 2 false lines on a page: tighten the rule.
- **AX2** (P2, P4): design findings in round 2 or later on a state or width without a picture. Baseline 4, target 0. Count the pictures per group too, so the cost shows.

## The full check
Green at the first try on ef6a0d87c (2 min: only the web and the words changed). After it only this text, the standards, `tools/screenshot.mjs` and one fixture scenario changed.

## Not verified
- Nothing was seen on a real phone; the owner's site gets it at night. The lines that are now read aloud (password changed, map) were not tried with a screen reader.
- Long words on `/week` and `/insights` at 320 px with 200 % text are hyphenated ("Krachttrai-ning"): judged as fine.
- Waiting for the owner: seven taste questions, in the report of this session.
