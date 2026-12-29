# Retro 084: the resting heart rate behind "Vanochtend"

Scope: #370, one word from the server, 2026-12-28, ADR 0034 §10.1 amended. Short on purpose (one small fix, built by the lead): no `agentic-specialist` run.

## Facts
Read 18:29, red test 18:30, fixed and the fixtures written again 18:32, reviewed by 18:37 (no must about the code, one word of the ADR taken over), the app's test 18:38. About 3 $eq.
No production code of the web or the app changed: both already printed the server's word.

## Findings
1. **The old test held the fault.** It said "resting HR the other way round" and pinned `ABOVE` for a lowered value, straight from the ADR, which called the words free of judgement and took them from a value signed by
   what is better. So the code, the test and the review all agreed with each other. Now a test compares the word of every signal with the value itself.
2. **The fault stood in our own fixtures**: in four of them the page said `ABOVE` and the sheet `BELOW` for the same resting heart rate. Nobody reads two fields of one file beside each other; the design review of #340 did, on the picture.
   The server's test now checks the two together, and the web's and the app's tests read the word from a real fixture.
3. Three sessions on one Mac: two runs were refused with 75 because another session's run was going. About four minutes of waiting, filled with light work.

## Decided and applied (the lead)
Nothing in the way of working. Finding 1 is one case, and #370 came out of a rule that works: the designer looks at every picture.

## Experiments
- **BF4**, **BG3**, **BH1**, **BH2**, **BH3**, **BI1**: not exercised (no question to the owner, no design, no save, no new words, no fix commit in main code, no client builder). All go on.
- **BG1** (minutes waiting for disk space or a simulator, at most 3): 0. The waiting above was for other sessions' runs, which it does not count.

## Not verified, with what closes it
- The sheet on a real morning: the server gets it after the next green night run; no new app is needed.
- Still open from before: the points of retro 083.
