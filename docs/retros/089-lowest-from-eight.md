# Retro 089: the lowest in Energie says from when it counts

Scope: #373, web and app, 2026-12-28, ADR 0034 §6.1 and §12.7. Short on purpose (one small fix, built by the lead): no `agentic-specialist` run.

## Facts
Started 22:09, built and reviewed 22:26. Two texts changed and one key gone in both clients, no layout and no server. Four tests on the web and four in the app, all red first on the old words. One code review (no must; two additions
to the web tests taken as one line, an English label check) and one design review (approved, no must, no should).

## Findings
1. **The fix is a better name, not a sentence more.** The issue and the ADR asked for "a sentence that says so". The designer put it in the row's own name: it stands beside the number, costs no line at normal text, and explains the dash
   before 08:00 too. The words come from the key of "Terugkijken", so the two pages now say the same.
2. The existing fixtures have no day whose line goes under its lowest, so no existing picture could show the fault. The lead made three states in the scratch folder and shot the same list before and after the change; that was
   what the designer judged from, and it gave none of the doubt of retro 087 finding 3.
3. The designer's sign-off said the app had no helper that keeps "’s ochtends" together; it had one since #241.
4. The pictures at 320 px with large text showed an older fault in the same page: #378.

## Decided and applied (the lead)
Nothing in the way of working. Open: #378, #376.

## Experiments
- **BF4**, **BH1**, **BJ1**, **BK1**: not exercised (no question to the owner, no save, nothing that scrolls or takes the focus, no new page). All go on.

## Not verified, with what closes it
- How VoiceOver says it: the owner listens in the next TestFlight build ("Laagste vanaf 8 uur ’s ochtends, geen waarde" before 08:00; this replaces the example of retro 087).
- A new app with a server from before #371 can show a lowest from the night under this name. The build's text says which server it needs.
- Still open from before: the points of retros 086 and 088.
