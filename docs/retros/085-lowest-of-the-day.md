# Retro 085: the lowest of the day in Energie

Scope: #371, one rule on the server, 2026-12-28, ADR 0034 §6.1 amended. Short on purpose (one small fix, built by the lead): no `agentic-specialist` run.

## Facts
One line of main code became one small function; two new tests, both red first ("expected 31 but was 12", "expected null but was 10"). One review: no must, three should-fixes in the text around the code, taken over, and a
re-check of that commit. No production code of the web or the app changed, and no fixture: none had a lowest before 08:00.

## Findings
1. **The same fault was solved before, in one place of three.** D15 (2026-12-07) already said "never the night tail" for the links and the morning outlook. The number people see on the page itself kept the whole date, and nobody
   looked there, because no test and no fixture had a low just after midnight. The rules of #241 found it by writing the three "lowest" of one date side by side.
2. **"Both clients show the dash" was half true.** The block of rows goes away when no value is there at all. The brief said it as a fact, the reviewer opened the condition around the block and corrected it.
3. An empty value in state `OK` was new for the clients. By reading, both handle it; there is no test of it, and in the app VoiceOver says nothing of a missing value (#374).

## Decided and applied (the lead)
Nothing in the way of working. Open: #373 (nothing on the page says that the number leaves the night out), #374.

## Experiments
- **BF4**, **BG3**, **BH1**, **BH2**, **BH3**, **BI1**: not exercised (no question to the owner before the build, no design, no save, no new words, no client builder). All go on.
- **BG1** (minutes waiting for disk space or a simulator, at most 3): 0. The machine was busy with other sessions' runs three times; that is not counted there.

## Not verified, with what closes it
- The number on a real morning, before and after 08:00: the server gets it with its next update; no new app is needed.
- Still open from before: the points of retro 083.
