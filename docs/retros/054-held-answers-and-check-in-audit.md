# Retro 054: sore-spot answers stay on screen, and the check-in audit (2026-12-17)

Scope: BL-233 (an answer that is not stored yet, or failed, stays on screen; v5 §13.5), web and app, b18ce89a to 0685be3a; the first UX audit of the
check-in and the sore spots (`docs/design/ux/2026-12-17-check-in.md`), e723efb9.

## Facts
- Rounds: web built by the lead, one fix after the reviews; app 1. Code review and design review: no must-fix, five shoulds or new rows.
- The table stood in the design before the app brief. Musts about order, ownership or a false "saved": 0 (baseline 8 in 051).
- Audit: 25 pictures, each of the three evaluators opened all of them (checked in their transcripts). 0 findings at severity 4, 2 at 3, 8 at 2.
- Full check 15 minutes for the app, all green the first time. Waits: up to 9 minutes at a time in fixed sleeps while the Mac was free; 3 minutes on a shell that only waited itself.
- Usage: $eq 35; lead 42 % (context up to 364k), ux-lead 23 %, app builder 19 %, evaluators 7 %, designer 6 %, reviewer 4 %.

## Findings and decisions
1. `tools/verify.sh` takes a waiting shell whose command line names a build tool for a heavy job. PROPOSED P1, waits for the owner (it is the gate):
   skip shells, and know the web build by the name it gives itself (`next-build`), which the pattern misses today.
2. The builder slept in fixed steps because the brief said "steps of at most 9 minutes". PROPOSED P2, waits for the owner (`CLAUDE.md`), after P1:
   one waiting line that ends when the machine is free, and the workaround text goes.
3. `pkill -f` by the builder: its base did not have the new deny rule yet. No new rule.
4. After "Weg" the question leaves the spot page and the web says nothing was reported (BL-263). The table said "as served" and the lead's brief "as now":
   both name a source, not what a person sees. ACCEPTED P3 (`ui-states.md`): such words are not a cell, and "stored and read again" is a state.
5. Two cells of the table were not built on the app's pages (BL-261), because the brief restated them differently; the reviewer called them fine.
   ACCEPTED P4 (`delegation.md`): a brief points at cells, the hand-back gives a test per cell or says "not built".
6. Nobody had a picture of a page just after a stored answer, and three of the five dropped claims were test data that never changes.
   ACCEPTED P5 (`ux-lead.md`): that picture is always on the list, and `index.md` says what the fixture server cannot show.
7. Existing rules the lead did not follow: the review brief named no web test log; 0685be3a changed `CheckInPanel.tsx` after the review and went to main
   without a second look; one session did two deliverables. Reviewed afterwards: its one must (a spot answered "Zelfde" would lose its mark under
   "Wijzig") did not hold, the row takes mark, kind and day from the status when it is drawn (`CheckInPanel.tsx:305-319`). No test says so: BL-231.

## Experiments
- AE1: stays closed, target met. AF1 (outside cells tested by the event): 0 musts, target met. Closed, the rule stays.
- AE2 (saving item apart): not exercised, one item only. Kept for the plan of this audit: BL-263 against BL-260 and BL-262.
- AE3 (audit from what exists): pictures met, cost missed ($eq 10, target 8; `ux-lead` alone 8). Closed, the cap of 25 stays.
- AF2 (early waits): starts with BL-238, still open. Kept.
- AG1, cells say what the person sees: table cells found unbuilt plus findings of severity 2 or higher about the state after a stored answer, in BL-263.
  Baseline 3, target 0.
- AG2, the machine check sees jobs and no shells (only after P1): waits on a shell, baseline 1, target 0; real builds missed, target 0.
- AG3, a fresh lead session for the build of this audit: the lead's highest context. Baseline 364k, target at most 250k.

## Not verified
- The fix on a phone with a bad connection; build 4 runs on the owner's iPhone since 10:58. The second household iPhone was out of reach that morning.
- From 051 and 053, now that this build is on a phone: the week is kept after a change of tab, one re-read on a later day, no ring after a tap. Ask the
  owner at the next install, build 5.
- BL-263 was read in the code and not seen: reproduce it first.
- Unchanged: the iPad checks, "wacht op Garmin" with real data, the first publish by a nightly run (night of 17 to 18), 049 and 050.
