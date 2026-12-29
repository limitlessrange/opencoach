# Retro 053: "Gegeten en verbrand", eaten next to burned on Gewicht (2026-12-17)

Scope: GitHub issue 11 (ADR 0022 F37, design D98), bf7a69fc to d9021bd9, with the three work rules of retro 050 (77435c74) and the web test that blocked
the publish (dd3ee664). Server, web and app.

## Facts
- Rounds: server 2, web 3 and a small one by the lead, app 3, design 1 and two reviews.
- Must-fixes found by review: server 0; web 1 behaviour, and no pictures yet; app 3 behaviour; design 5, one of them for both clients and
  caused by the design's own text. Musts brought in by a fix: 0. One should was (a restored week thrown away).
- Two web tests failed on a slow machine only: three red runs (two on CI, one full verification). The website was not published for a night.
- The web builder's first round took 7.4 hours. It reported a busy machine; `pmset -g log` shows the Mac asleep, lid closed on battery, for
  443 of the 450 minutes between 23:00 and 06:30.
- Two sessions changed the same process text and `tools/verify.sh` in one night: two merge conflicts, once.
- Usage until 09:30: $eq 70; app builders 27 %, web builders 21 %, lead 18 %, reviewers 14 %, designer 13 %, server builder 7 %.

## Findings and decisions
1. Sleep was reported as load, by the builder and by the lead after it. `verify.sh --machine` said "free" on battery. ACCEPTED P1: it says so
   now, and `verification.md` names load too.
2. All 4 behaviour musts already stood in the design's state table; the tests missed the event. Midnight was tested from Wednesday to Thursday,
   never across Monday; the "pull" test called the store; nobody had grepped who else reloads that store; focus was tested for one landing
   state. ACCEPTED P2 (`ui-states.md`): an outside cell is tested by the event itself.
3. Tests waited for a heading that the loading state draws too. ACCEPTED P3 (`test-levels.md`); the 18 other files are BL-238.
4. One kcal was 10 % longer in one week than in another, because the word column took the width of its text. The design promised one scale and
   never showed a second week. ACCEPTED P4 (`design-anti-patterns.md`).
5. The design named "a difference of 2.950" and the lead copied it into a brief beside ranges that cannot reach it; three agents reported it.
   `delegation.md` already asks for the source of a fact: no new rule.
6. The state table said "week kept" on a change of language, while the web draws the whole page again then. RULED: on the web the language is
   changed in Instellingen, so it counts as leaving the page; the design says so now.
7. `pkill -9 -f x` still passed the deny rule of retro 050. ACCEPTED by the owner the same day: `Bash(pkill * -f*)` is denied too.

## Experiments
- AC1: no refusal in 3 runs; `verify-test.sh` proves the case. Closed.
- AD1 (outside events in the table): 4 musts, target 1, not met. Closed in 051; AF1 takes over.
- AD2 (musts brought in by a fix): 0, target met. Closed.
- AE1: not exercised, nothing here saves. Closed, part of AF1. AE2 and AE3: not exercised, kept until the check-in audit.
- AF1, outside cells tested by the event: behaviour musts that already stood in the table. Baseline 4, target at most 1.
- AF2, early waits: BL-238, then count red runs from such waits. Baseline 3, target 0 in the next 10.

## Not verified
- App on a phone: the week is kept after a change of tab, one re-read on a later day, no ring after a tap: at the install of this version.
- App on an iPad with a keyboard: the focus ring; and VoiceOver focus (050): the next iPad check.
- "wacht op Garmin" with real data: the first morning after the server has this version.
- The first publish by a nightly run (048, 052): the night of 2026-12-17 to 18.
- Still open without a date: issue 9 with the owner's model and saved meals in use (050) close with their GitHub issues; a push to a real phone (049).
