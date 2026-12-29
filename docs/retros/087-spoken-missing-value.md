# Retro 087: a row of Energie without a value says so to a screen reader

Scope: #374, app and web, 2026-12-28, ADR 0034 §6.1 and §12.7. Short on purpose (one small fix, built by the lead): no `agentic-specialist` run.

## Facts
One new spoken word, "geen waarde" / "no value", one line in the app and one place on the web. Three new tests in the app and one on the web, all red first ("Laagste vandaag" alone; a dash that is not hidden). They are also the
first tests of state `OK` with a curve and no lowest. The designer signed the word before the build and approved the result; one code review. No must; its one should-fix (the web tests again after the merge) is what the full check does.

## Findings
1. **The words that were there would have been untrue.** "Niet gemeten" and "geen gegevens" both name a cause, and before 08:00 the watch did measure. The brief gave the designer the four cases in which the row is empty, and that decided it.
2. **The web had the fault in another form.** It gives the screen reader a bare dash, and NVDA leaves that out at its default level. The issue said "in the app"; the look at the other client was one line in the request, and it widened the fix by one element.
   Many more pages in both clients draw a bare dash (#376).
3. The "before" pictures were made by putting the old markup back in the page, and no log said so. The designer noticed and judged from the stylesheet instead.

## Decided and applied (the lead)
Nothing in the way of working. Open: #376, #373.

## Experiments
- **BF4**, **BH1**, **BH3**, **BJ1**: not exercised (no question to the owner, no save, no lead fix after a review, nothing that scrolls or takes the focus). All go on.
- **BI1** (client builders' commits that change generated word lines, target 0): not exercised, the lead built it. Goes on.

## Not verified, with what closes it
- How VoiceOver says it: the owner listens in the next TestFlight build ("Laagste vandaag, geen waarde", before 08:00).
- What VoiceOver does with a bare dash: the first step of #376.
- Still open from before: the points of retro 086, without #374.
