# Retro 068: one tap under the coach's note (#118)

Scope: the owner's answers to two P3 questions on 2026-12-24. #118 built (ADR 0027 N8: backend, web and app, by the lead alone); #122 built,
taken back before main and closed as out of date. What was built: `docs/next-levels.md`.

## Facts
- Two implementation rounds and one with tests only; three reviews and two design reviews. About 14 $eq before the retro, the lead 57% of it, 2 summaries.
- The targeted tests were green per round. The first full check was red: two new test names held a comma, which Kotlin Native refuses. It runs again
  on the commit that carries this line; without a green one nothing goes to main. Three sessions shared the Mac, so the check waited its turn.

## Findings and decisions
1. **The owner was asked about a card that no screen shows (#122).** The issue said "check before building"; the lead searched for the field four
   times and took its hits in the DTO and `api.ts` as proof. Cost: a yes of the owner, a commit and its revert. **Accepted P1** (`delegation.md` "Open work"):
   name the file that draws it, before building and before asking.
2. **Five state faults came out of the reviews, not out of a table**: no way back after a slip, an answer lost on a page that is still loading, the focus
   lost after a failed save, a double tap that lands on "Wijzig", the web's answer kept in the card. `ui-states.md` asks for the table before
   the first brief, and a lead that builds alone writes no brief. **Accepted P2** (`ui-states.md`: also before the lead's own first edit, three
   more actions). Its second line in `delegation.md` **rejected**: one place is enough.
3. **A picture named "saved" showed the question.** `--eval` had said "saved"; the tool then resizes the page for the shot, and that undid it. The
   designer saw that two pictures were the same. It was a real fault of the web. **Accepted P3** (`tools/screenshot.mjs --expect <css>`, looked at
   after the shot; `verification.md`). Tried on a test page: state there = exit 0; never there, and undone by the resize = exit 1.
4. **Rule the lead broke.** A web run started on a machine check of two minutes earlier. The rule is clear; no new text.

## Experiments
- AQ2 (tests red in the full check that a targeted run could show): 1, `TestNameLintTest`: the lead ran the classes it
  changed, not the lint on their names (7 seconds with all of `:shared:jvmTest`). KEPT for one more deliverable with app code, target 0.
- AR1 (places missing from a ruling's list): 1 (the page that is still loading), target at most 1. Met, CLOSED.
- AR2 (three or more issues: the app part to a builder): not exercised twice. CHANGED: an issue that touches the backend and both clients.
  Baseline this one: lead 57%, 2 summaries; target below 50% and at most 1; note the elapsed time too.
- AS1 ("not shown to run" musts): 0 false, 2 true; target 0 and 0. The false half is solved. KEPT for the true half.
- AT1 (P2): state faults that reviews find per component that saves. Baseline 5, target at most 1.

## Not verified
- The buttons on a real phone: with the next app build; on the owner's server: after the nightly update that follows the push.
- A real notification on a phone: #108.
- From retro 067: the shorter hint on a real iPhone (#126), the keyboard ring on a real iPad, #303, the speed check in `tools/release.sh`.
- Found on the way: #308 (the server still works out the last workout), #309 (two words touch at 320 wide).
