# Retro 086: something small at a very low score

Scope: #362, server, web and app, 2026-12-28, ADR 0035 §12, V75. Commits: `2518803be` up to the merge `29fccb4ba`, without the other session's #340, #370 and #371 between them.

## Facts
The owner's yes 16:54, all three parts reviewed and fixed 19:38, the app seen in the simulator 19:42. 73 $eq (#340: 46, for a sentence without a save).

| Time | What |
|---|---|
| 16:54-17:12 | table and words written, read by a reviewer, signed by the designer |
| 17:10-17:44, 18:29-18:42 | server, two rounds; no fault in the rules, the second round was about tests that did not prove their claim |
| 17:15-18:10 | web, four rounds |
| 17:44-18:28, 18:43-19:20 | app, two rounds; 48 of those minutes were waiting for another session's runs |
| 19:30-19:42 | the lead's last fix in the app, and the look in the simulator |

## Findings
1. **Four commits about one thing: what scrolls the page.** The rule was not missing. `docs/design/v5/system.md` has said since 2026-12-24 that a tap that opens something moves the page until it stands above the tab bar. The sign-off, the table and the table's
   review all missed it; it came in after the web's first build, without the condition that stood one bullet higher under "Focus" (on show, nothing open over it).
2. **The web's repair reached the app 41 minutes late.** The page scrolled under an open check; repaired on the web at 18:02, and the app was built with the same fault, because its builder was not told.
3. **The page that is hidden** was in the first app review and in our own standard (a hidden tab is not composed), and still the brief asked for a check at the moment of drawing. It took a third fix.
4. A picture of the whole page cannot show what the tab bar covers (#375).
5. The one must of the app's design review stood in a picture that the builder had listed as "not opened". The list was honest and the designer started there.
6. The review of the web called a fault at midnight that cannot happen. The lead told the owner before checking and had to take it back; the guard was built and removed again.
7. `e2c518eff` holds a second change that its message does not name: "Liever iets anders" scrolls first and then moves the focus. No test starts with that row off the screen (#375).

## Decided and applied (the lead)
- `ui-states.md`: a fifth rule above every state table, what scrolls the page or moves the focus.
- `delegation.md`: a lead fix is one change, and when its rule holds for the other client too, that builder hears it first.

Rejected: nothing. No rule for finding 6: one case, and the review loop caught it.

## Experiments
- **BF4** (yeses taken back because the question left out a fact, target 0): 0. Goes on until the owner has used the sentence of #340.
- **BG1** (minutes waiting for disk space or a simulator, at most 3): 0. Met since the margin of 25 GiB: stops, the rule stays.
- **BG3** (design musts about a state no picture showed before the first brief, target 0): 0, one should beside it (the text behind the tab bar). Stops, the rule stays.
- **BH1** (faults around a save found after the first review, at most 2 per client): web 2, app 0. Goes on once more.
- **BH2** (briefs without a table or sign-off, target 0): 0 of 3, now with a save. Stops, the rule stays.
- **BH3** (lead fix commits with more than 10 added lines of main code, target 0): 1 of 2 (`8dc639ebc` 3, `e2c518eff` 12, seven without comments). Missed, goes on.
- **BI1** (client builders' commits that change generated word lines, target 0): 2 of 2, both by the tool and none by hand. The briefs were older than the rule: no fair test, goes on.
- **BJ1**, new: commits after a client's first build that change what scrolls or takes the focus. Baseline 4, target at most 1, in the next deliverable where something opens or saves on a page.

## Not verified, with what closes it
- VoiceOver on a phone: the owner listens in the next TestFlight build.
- The `--profile app` stack with migration V75: the nightly run builds the images, and the next deliverable checks that run.
- Whether one of the twelve texts is too close to the book: only the owner can say; one that is goes out.
- Still open from before: #365, #367, #368, #373, #374.
