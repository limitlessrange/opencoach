# Retro 088: looking back in Energie, seven days and twelve weeks

Scope: #241, server, web and app, 2026-12-28, ADR 0034 §23 and §12.16, no migration. Commits: `07675662b` up to `14bb70be0`, without the merges of main.

## Facts
The rules 18:37, the last fix 21:41, the app seen in the simulator 21:46. 122 $eq since 17:20, the end of #340 partly in it (#362: 73, #340: 46).

| Time | What |
|---|---|
| 18:37-18:51 | rules read by a reviewer before any brief (4 musts), final design, words committed in both clients by the lead |
| 18:51-20:28 | server, three rounds; no fault in the rules, all findings were about examples and tests |
| 20:14-21:06 | web, three rounds |
| 20:28-21:41 | app, three rounds |
| 21:32-21:46 | the lead walks the app on an iPhone simulator, before and after the last round |

## Findings
1. **The app's look needed a second round: 6 musts.** The approved pictures were drawings of the web, none for the iPad, and the gaps and weights stood only in an HTML mock that the app's builder never opened. The builder compared one picture and listed its
   differences instead of repairing them, as the brief asked. Four came back as findings.
2. **The hidden page came through again on iOS**, although the fifth rule, the brief and a message named it. The iOS sentence stood in a standard that no mobile builder of the last five days read; the brief said "Swift only the route's line"; the test passed
   the word itself, which nobody on the phone did; and a default of `true` let the iOS host forget it.
3. **The repair of 2 lost the read on return.** Three words come in an unknown order, the tests moved two. The reviewer found it by reading, the simulator showed it: 35 seconds away and back, no request. After the last round there is one.
4. What the clients do with values of a newer server was in neither the rules nor the briefs; written after the web's first review, too late for the app's first round.
5. Web: two tests stayed green without the code they name, and the pictures were older than the last CSS. The second round named the time of the build.
6. The designer's own list held two faults (a cell with no margin, a size without a value): seven lines in the last round.
7. The server's examples were found unbelievable twice; what a believable week looks like was not in the first brief.

## Decided and applied (the lead)
- `mobile-implementer.md`: the shell's word stands in the builder's own file, with the three orders; `ui-states.md` points there.
- `mobile-implementer.md`: before the hand-back the builder repairs each difference with the designer's pictures instead of listing it.
- `delegation.md`: a new look gets values in dp and a picture at iPad width before the app's brief; a web mock does not count.

Rejected: nothing. No rule for findings 4 and 7: one case each.

## Experiments
- **BF4** (yeses taken back because the question left out a fact, target 0): 0. Goes on until the owner has used the sentence of #340.
- **BH1** (faults around a save found after the first review, at most 2 per client): no save, not exercised. Goes on to the next save.
- **BH3** (lead fix commits with more than 10 added lines of main code, target 0): 0, the lead fixed no main code; findings went to the resumed builders. Stops, the rule stays.
- **BI1** (client builders' commits that change generated word lines, target 0): 0 of 2, the first fair test. Stops, the rule stays.
- **BJ1** (commits after a client's first build that change what scrolls or takes the focus, target at most 1): 3 (web 1, app 2). Missed, goes on once more, now with the rule in the builder's file.
- **BK1**, new: musts in the first design review of the app's part of a new page or block. Baseline 6, target at most 1.

## Not verified, with what closes it
- VoiceOver on a phone, above all whether the new period is heard after "Eerder": the owner listens in the next TestFlight build.
- Printing in Safari and Firefox, and two small leftovers: #377.
- The page on an iPad in a simulator (only the drawn pictures): the next TestFlight build.
- The nightly run with V75 (open from retro 086): tonight, the next deliverable checks it.
