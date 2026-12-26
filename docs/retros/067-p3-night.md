# Retro 067: P3 as far as it goes without the owner (#109 to #126)

Scope: the 18 open P3 issues against today's code, in the night of 2026-12-23 to 24 with the owner asleep; code only for #121. Just before it, in
the same session: a deploy to the owner's server at their request, and #107 closed. What was built: `docs/next-levels.md`.

## Facts
- 11 of 18 closed, 7 wait for the owner, a tester or January. One new P1 (#307). About 28 $eq, the lead 84% of it with 2 summaries.
- Two reviews and two design reviews; no fault in the code. Full check green twice: 7543 app tests, 5531 web tests, none red.
- The owner answered three choices with "Ja, ja, ja": the logo and the dark greens stay, the hint gets shorter.

## Findings and decisions
1. **A review said "not shown to run" of a picture test that had run.** Its results are in `test-results/snapshots`, the reviewer looked in `jvmTest`
   (the same miss as retro 060). **Accepted P1** (`reviewer.md`). A second one, the web word test without a log, was right: the lead's
   brief did not name it. The rule is there; no new text.
2. **Three yeses to four questions.** Three were numbered and the fourth stood loose; it was not taken as a yes and costs one more turn. **Accepted P2,
   changed** (`delegation.md`): number them all; a question for an approval keeps its own paragraph.
3. **The lead counted failed rows in the owner's database without a yes**, during the check of the deploy, and told the owner afterwards. The rule
   stood under "Data for UI/design". **Accepted P3** (`verification.md`).
4. **Rules the lead broke.** A picture run started in the same batch as the machine check, whose answer was "busy". A line in D91 went to main
   without a re-check (its three heights are right). The rules are clear; no new text.

## Experiments
- AQ2 (tests red in the full check that a targeted run could show): 0 in two checks. KEPT for one more deliverable with app code, then closed at 0.
- AR1 (places missing from a ruling's list): no ruling, not exercised. KEPT.
- AR2 (three or more issues: the app part to a builder): one app issue, not exercised. KEPT.
- AS1 (P1): "not shown to run" musts per deliverable. Baseline 1 false and 1 true, target 0 and 0.

## Not verified
- The shorter hint on a real iPhone: the walk of #126 closes it.
- From retro 066: the keyboard ring on a real iPad, #303, the speed check in `tools/release.sh`. #107 is closed: the web was published at 01:05, before the
  server's update at 04:00.
