# Retro 056: "Ik heb alles ingevuld" (2026-12-17)

Scope: ADR 0022 F38, issue 11, branch `fix/complete-food-day` from 96c1fda2: a fairer limit for a complete food day, the person's word wins, and
on Gewicht the reason with one button. Server, web and app.

## Facts
- It came from the owner's first look at 053: a day logged in full said "niet volledig". The limit was older; 053 made it visible and offered nothing to do about it.
- Reviews: server no defect, one test and one fixture missing. Web 2 musts, app 2 musts, design 2 musts (both clients at once). Every fix was re-checked.
- Two full checks were red: one line of CSS by the lead, against a rule that has a test; and a new long word in the app that broke anywhere at
  the largest letters (finding 6).
- Usage: $eq 46, lead 32 %, highest context 363k, one summary. Both builders stopped 26 minutes on the usage limit; nothing was lost.

## Findings and decisions
1. All three behaviour musts stood in the state table, in cells the builders had counted as covered. Two tests of the app stayed green without the
   calls they claimed to prove, because the request was answered before the page came back. The revert rule would have caught it; the calls were
   missing from the list of reverts and nobody asked. ACCEPTED P2 (both agent files): the hand-back lists every cell with test and revert.
   ACCEPTED P1 (`ui-states.md`): an outside event is also tested by coming back from it.
2. The reviewer and the lead ruled "another tab = page left" for the app, from `App.kt`. That is the chrome of the snapshots; the app that ships
   keeps a stack per tab, so Gewicht stays. Found by the retro, put right before main. ACCEPTED in P1: such a ruling cites the host that ships.
   The built code was right either way.
3. The lead changed CSS and ran only the tests beside it. ACCEPTED P3 (`delegation.md`): a lead that builds follows the module's agent file. The
   line itself (another radius for one button) is dropped: a button has the same shape everywhere.
4. The design said "ink words" and named a class that is not ink; the two clients each followed one half. `delegation.md` already asks for
   values and not "as another element"; the lead did not hold its own table to it. No new rule.
5. 80 minutes of waiting in the foreground came from the brief (`sleep 240`). P4 (replace the waiting rule of teammate leads) REJECTED here: the branch of
   054 already brings one waiting line, and two edits of the same rule would cross.
6. The new sentence on Dagdoel has the word "opgeschreven". `TodayFoldTest` guards long words at AX5, but no brief or agent file names it for a changed
   string, so it showed after 14 minutes in the full build. Fixed in `SoftHyphens`; ACCEPTED (lead): one line in `mobile-implementer.md`.
7. Re-check of the lead's CSS: the advice to rename its test is REJECTED, the name starts with "the CSS:" like its neighbours and the result is in
   the pictures.
8. `next dev` writes instructions for agents into `frontend/AGENTS.md`. Not followed, kept out of every commit, BL-299.

## Experiments
- AE2, AF2, AG1, AG2: not exercised (BL-263, BL-238, the branch of 054). Kept.
- AF1, closed in 054 at 0: came back with 3. AI1 replaces it.
- AG3 (lead context): 363k and one summary, target 250k and none, missed. The session began the day before with issue 9. Closed; the rule stands in
  `retrospective.md`, the next deliverable starts in a fresh session.
- AH1 (one re-check rule): every fix re-checked before main; one half-open finding (the live region on opening) now in §8 and BL-242. Kept for one more.
- AH2 (waiting line): no hang, but two briefs still used a loop that reads an error as "busy". Kept.
- AI1, the cell list with reverts: review musts that stood in the table, baseline 3, target at most 1; tests that prove nothing, baseline 2, target 0.
- AI2, a lead's fix follows the agent file: full checks made red by it, baseline 1, target 0.

## Not verified
- The app on a phone: comes with build 5 (BL-242 has the VoiceOver and keyboard checks). Then also: Gewicht keeps its week after a change of tab (053).
- The owner's Tuesday on the server: at the first update that has this version; issue 11 closes when the owner says so.
- Still open: "wacht op Garmin" with real data, the first publish by a nightly run (night of 17 to 18).
