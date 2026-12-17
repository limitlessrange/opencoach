# Retro 050: "Mijn maaltijden", save a logged meal and log it again (2026-12-16)

Scope: GitHub issue 10 (ADR 0022 F36, design D97), bf082e23..3197beb0 and the commits of this retro. Server, web and app in one day.

## Facts
- Rounds: server 2, web 4, app stores 1, app screens (Compose) 3, app shell and stores (Swift, Kotlin) 6, the last one by the lead.
- Must-fixes found by review: web 8 (3 design, 5 code), app 9 (2 design, 7 code), server 1 (evidence). Five of the code musts were
  brought in by a fix for an earlier finding, the last two by a fix for a should. The fourth re-check found nothing.
- The first app brief held screens, shell, tests and pictures. Its builder stopped after 8 minutes with a usable plan and the
  lead split it in two.
- Running every revert showed 7 tests that prove nothing (web 5, app 2); all were replaced.
- The lead's walk on the simulator found three faults no test or picture had shown, and three older ones (BL-223).
- Main gained ADR 0045 and new architecture tests meanwhile: one port moved, one line added. Another session had taken
  BL-213 to BL-221 and retro 049, so this one renumbered.
- Usage until 19:55, issue 9 included: $eq 198; lead 28 %, app builders 27 %, web builder 17 %, reviewers 12 %.

## Findings and decisions
1. Fixes, built as the review wrote them, broke another caller of the same code, five times ("+" from Vandaag said nothing;
   yesterday's food under another date; the cursor left the filter). ACCEPTED P1: a Fix names what must keep working, per
   caller (`reviewer.md`). The last two reviews already did, and the round after the second one was the first clean one.
2. 6 of 8 behaviour musts came from outside the screen: the other panel, the day pager, another tab, a late re-read.
   ACCEPTED P5: those events are actions in the state table (`test-levels.md`).
3. The agent files told builders to restore a mutation from a copy with `cp`, against CLAUDE.md "Never", and to share one
   `revert.log`; the web's rows were lost, and result XMLs were overwritten before a reviewer saw them. ACCEPTED P2: restore
   with Edit, an own log and an own XML folder per round (the three builder files). An exception for `cp` is not asked for.
4. Two rounds were written at 11 GiB free and could not be compiled for 55 minutes. A resumed round did not feel like a
   first call. ACCEPTED: the lead checks the disk before a resumed round too (`delegation.md`). The owner
   said yes the same evening to one command for the whole check (`tools/verify.sh --machine`), named in CLAUDE.md, and to
   `docker builder prune` by the lead below 15 GiB.
5. A builder cleaned up with `pkill` by pattern and stopped every Gradle run on the machine, other sessions' too. ACCEPTED in
   `backend-implementer.md`; the owner said yes to a deny rule (`.claude/settings.json`) and a line in CLAUDE.md.
6. Both design musts were at the largest text size, in pictures 13,000 px high. ACCEPTED P6: a builder looks at those first,
   in parts, and lists what it did not open; BL-224 makes the pictures readable.
7. The web builder wrote to a test file with `cat >>`, was refused, and made the same change with Edit. The owner was told
   and let the change stay. No new rule: it stands, and the check caught it.
8. The lead let the app builder start while the full gate ran: the server part was green but got no receipt, 6 minutes lost.
   The rule stands (CLAUDE.md "Don't edit a tree while its full build runs"); the gate refused it as meant. The gate also
   stopped on a first name in ADR 0022. No new rule.

## Experiments
- AA1: the nightly run of 12-16 tested nothing (all jobs skipped: a manual run had already published). No evidence. Kept;
  only runs whose `verify` job ran count.
- AB1 (case table first): no matching rule here. Kept until 051, then closed if not exercised.
- AB2 (app builds lost to a test name): 0, target met. Closed; the check stands in the gate.
- AC1: not started, waits for the owner's answer in 049.
- AD1, events from outside: the next screen with a store gets the table of finding 2 in its design brief. Measure:
  behaviour musts set off by an outside event. Baseline 6 of 8, target at most 1.
- AD2, what must keep working: new musts brought in by a fix, found at the re-check. Baseline 5, target 0.

## Verification
- `tools/verify.sh` green on 3197beb0: server 6 min, web 54 s, words 21 s, app 13 min (2077 shared and 984 UI tests on the JVM,
  2018 and 6 on the iOS simulator). The 60 Swift tests (ShellLogic) green on the same tree.
- Walked on the simulator at 4f3b6055 (iPhone and iPad); the fixes after it are proven by tests only.

## Not verified
- Focus on the result line by touch with VoiceOver on an iPad (proven in the JVM only).
- Issue 9 with the owner's model, and the first publish by a nightly run (retro 048): still open.
- Saved meals in real use, by the person who asked for them: before issue 10 closes.
