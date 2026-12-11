# O3 fix list (lead, 2026-12-05)

One combined list from three reviews of O3 at 7f862fbc: web code review (R-W), app code review (R-A), design review
(D-W / D-A / D-B). Rulings E29–E34 (ADR 0033, commit 97191ff3) and E35–E42 (committed after this file) are binding.
Binding design: `docs/design/v4/decisions.md` D92 (starts at line 1333). Every fix gets a test; a behaviour finding in
one client is checked in the other (class rule).

## Both clients

- B1 (E29) BODY-target edit door = `fn.bodyData`; `nog.body.door` while there is no body data; `nog.body.title` only as
  the form's title. Words from a dictionary, never inline (the app's `NoGarminText.kt:27-28` inline rows go).
- B2 (E30) 409 GARMIN_CONNECTED on every manual write (weight, workout, Gedaan sheet, body form's weight): show
  `fn.error.GARMIN_CONNECTED` as a result line, re-read `/api/functions`, the entry control disappears, the line stays.
- B3 (E35) BODY target "Zo leert het": the learn/floor sentences per E35 (no "Garmin" to a NONE user).
- B4 (E36) PAIN+BAD rest note and Fits rows under CHECKIN per E36 — one behaviour on both clients.
- B5 (E37) the "Training, herstel en slaap" disclosure under CHECKIN per E37.
- B6 (E38) REST headline words per E38 (web `status.ts:85` "is pijn" today).
- B7 (E42) Verloop NONE per D92/E42: lede = `nog.verloop` (lede style, not the display h1; keep an accessible h1),
  no slope/bands/"Jij nu"/Per dag, **Per week kept** with manual sessions (sport lines only); no "Zonder Garmin" top
  line, no date (E32). Gewicht/Eten charts for NONE per E42.
- B8 (E41) manual workouts paging per E41.
- B9 (E34) no kind preselected; prefilled only from a plan item. Web: a D72 Track of the nine kinds, not a `<select>`
  (design D-W M5; if E34's placeholder row is kept for a select, follow E34). App: ONE GcSegmented radio group for all
  nine kinds, Answer style, balanced rows, one per row at AX with hair dividers (D-A M3) — not three chunked tracks.
- B10 "Gedaan" from an occurrence (negative id) opens the sheet too (app `PlanParts.kt:315` `w.id > 0` goes; R-A M6).
- B11 404 MANUAL_WORKOUT_NOT_FOUND on edit: close the sheet, result line over the list, reload (D92 :1423; app does it,
  web keeps the sheet open: `WorkoutSheet.tsx:155-158`).
- B12 Kracht door on Trainingen only with advice or exercises (D92 :1391; web `WorkoutList.tsx:217`, app
  `WorkoutsScreen.kt:114-116`).
- B13 PENDING Trainingen: no Garmin empty line for any mode ≠ CONNECTED (app `WorkoutsScreen.kt:222` → `mode ==
  CONNECTED`), and E31's `nog.workouts.lede` replaces "Alles wat je horloge opnam" for mode ≠ CONNECTED. E39 for old
  Garmin rows under NONE.
- B14 E33 weigh-in delete confirm on both clients (title `nog.weight.deleteConfirm`, message = row label, buttons
  `nog.weight.delete` / `food.cancel`).
- B15 E40 "Aan de slag" card place for mode ≠ CONNECTED.

## Web only

- W1 (R-W M2, D-W M1) Vandaag CHECKIN: CheckInPanel directly under VerdictHeader (NONE and PENDING); spots after the
  readouts on phone, in column 3 on wide (`TodayView.tsx:231-256`).
- W2 (R-W M2, D-W M2) while asking (INSUFFICIENT_DATA): no count line, no visible "Hoe voel je je?" (keep it as the
  radiogroup's accessible name); the track stays open after answering, no compact card return under CHECKIN
  (`CheckInPanel.tsx:67,200,228-230`). The app does it right (`TodayScreen.kt:507-511,356,1020,1046`).
- W3 (R-W M3) CONNECTED manual rows: no chevron, no edit sheet; a Plain `nog.workout.delete` at the row end with inline
  confirm (D92 :1392-1394; app `ManualWorkoutGroup`).
- W4 (R-W M5) body form after a 409 on its weight field: re-read the mode and continue to `putFoodBody` (as the app,
  `ManualStores.kt:505-514`); change `Body.test.tsx:147`.
- W5 (D-W M4) startdoel activity track: rows ≥ 48 px, hair dividers, knob on the chosen row (`nogarmin.css:52-53`).
- W6 (R-W S) Trainingen holds until the mode is known (no "je horloge" flash; `WorkoutList.tsx:59,151,216`).
- W7 (R-W S) weight form: an unmapped/network error says `action.notSaved`, never `e.message` (`ManualWeight.tsx:54`).
- W8 (R-W S) workout sheet: title counter from 50 characters; distance cleared when the kind has no distance (D92).
- W9 (D-W S2, S4) "Training invoeren" capsule under the header (full width on phone, own width ≥ 700); commit buttons:
  Plain Annuleren left, Primary right, same in the sheet and the body form.
- W10 nits: `?body=removed` stripped after showing; body form year from `localToday()`; Gewicht date field fill (D73);
  kg + date in one row at 360; kg leads the readout heading; E10 words under the right field (`planItem` not under
  Naam); "Gedaan" for a CONNECTED user doesn't wait on an uncached `/api/functions` before the PATCH.

## App only

- A1 (R-A M1) PENDING: draw the key banner ABOVE the verdict, never instead of it; plan block and details per §5.1/E37
  (`TodayScreen.kt:344,424`, `TodayParts.kt:138`); a UI test with a NOT_CONNECTED connection + pending fixture; the
  `today-pending` snapshot must really be PENDING (no stored key).
- A2 (R-A M2, D-A M1) no Gereedheid row under CHECKIN (`StatusText.kt:544`, `TodayScreen.kt:576-593`).
- A3 (R-A M3, D-A M2) no "Fitter of voorzichtig" door for NONE (`TodayScreen.kt:336-338`).
- A4 (R-A M5) render the `planItem` 400 word in the sheet (`ManualWorkout.kt`), with a test.
- A5 (R-A S1, D-A S1) `nog.honest` not under the asking headline (`StatusText.kt:525`); fix the vacuous test
  `NoGarminTest.kt:142`.
- A6 (R-A S3) CONNECTED user with an empty/loading/error Garmin list still sees the manual group (`WorkoutsScreen.kt:223`).
- A7 (D-A M4, S6, S7) GcSegmented one-track mode: hair dividers between rows at AX; sex one per row at AX5; activity
  one per row when labels don't fit; the ✓ room rule `>= 6` (`GcChoices.kt:162`).
- A8 (D-A M5) AX5 Gewicht own rows: "Verwijderen" under the label, unit never split from its number.
- A9 (D-A S3, S4) "Training invoeren" as a Secondary capsule (full width on phone); manual rows get the › column.
- A10 (D-A S8) date picker bounds today−31…today (`Forms.kt:242`, IosDatePicker and stepper).
- A11 (R-A S5) tests that prove their claim: the CONNECTED body-door test (`NoGarminUiTest.kt:94-96`), "never says night
  pending" also checks sentence1/pending/learningRows; tests for BodyForm (weight before body, UNSAID, BODY_UNDER_18,
  409), ManualWeightEntry 400/409, the StatusTrack Gedaan intercept.
- A12 (R-A M7) snapshots: re-render NoGarmin AND the existing Today/Workouts/Week/Target suites at the final commit;
  compare the CONNECTED ones with the pre-O3 PNGs (main at b7a8540a) and report differences (note `modeFirstRead` now
  holds the verdict band for every user until `/api/functions` answers — keep CONNECTED unchanged). sheet-edit and
  sheet-plan must really render their states (they are byte copies of sheet-new today).
- A13 nits: `remember(stores)` for `NoGarminEnv` in `ScreenViewController.kt:246` and once in App.kt; BodyForm reads the
  mode only once it is loaded; redact or reword the "never in a toString" claim (`ManualStores.kt:26`); `parseKg`
  rounding half-up; delete failures say `action.notSaved`.
