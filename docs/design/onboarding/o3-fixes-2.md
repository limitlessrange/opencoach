# O3 fix list, round 2 (lead, 2026-12-05)

From the re-review (R2) and the design re-check (D2) of the O3 fix round at 7960d93b. Rulings E43–E49 (ADR 0033 and
ADR 0022 §10, commit cfabd1c1) are binding. Words are already re-copied (commit after this file) with `tools/words.mjs`,
which now passes `\uXXXX` escapes through (E46): the TS/Kotlin dictionaries hold ` ` escapes, and **every parity
test must decode `\uXXXX` in the ADR cell before comparing** (web: tests/foodWordsParity, tests/noGarminWordsParity,
tests/onboardingWordsParity and any other ADR parity test that reads a row with an escape; app: FoodWordsParityTest,
NoGarminWordsParityTest, OnboardingWordsParityTest). D92 is at docs/design/v4/decisions.md:1333.

## Both clients

- C1 (E43) compact check-in card on a CHECKIN call repeats nothing: only the door `nog.checkin.edit`.
- C2 (E44) BODY expenditure in charts: key `target.history.keyExpenditure.BODY`, end label
  `target.history.expenditure.BODY`; when the line equals the target on every drawn day, neither line nor key entry.
- C3 (E45) Verloop NONE empty weeks: heading + `nog.week.empty`.
- C4 (E46) "Zo leert het" says "een keer per week" once (new row text); no split "1.200 kcal" / "zelf ingevoerd"
  (escapes in the rows; check the weight readout too).
- C5 (E47) ADAPTIVE expenditure drawn with its existing words in every mode; only GARMIN hidden without a key.
- C6 (E48) `floorBasis` null (stored day): `target.floorNote` with a key, no floor note without.
- C7 (E49) `no-garmin-food` scenario (web tools/fixtures; app fixtures) gets its own coach profile: direction null,
  pace 0.
- C8 one kind order on both clients = the contract order (Kracht, Hardlopen, Basketbal, Yoga, Fietsen, Wandelen,
  Rekken en losmaken, Zwemmen, Anders) — the app's NoGarminText order changes (D2 A-M4, R2 S7).
- C9 while the mode or weight is loading/failed, a NONE user never sees "Garmin" words (floor/learn lines, chart key):
  hold those lines until the mode is known (R2 nit, both).
- C10 E39 empty line while the Garmin list loads: hidden on both (web does it; app shows it).

## Web only

- W1 (D2 W-M1) Verloop NONE at ≥ 900 px: one column (lede, then Per week) in the 40rem column; no empty column 1.
- W2 (D2 W-S1) no empty `.v3-la` band under CHECKIN (render only with proposals, or `:empty{display:none}`).
- W3 (D2 W-S2) wide Vandaag col 3: spot rows share the door rows' edge (no extra 16 px inset).
- W4 (D2 W-S3) every label in the sheet and body form on the D73 16 px inset, track questions included.
- W5 (D2 W-S4) manual rows: distance in the distance column under a "Training · Afstand" head row (existing words if
  they exist in the workouts dictionary; else a word question in the hand-back), as the app.
- W6 (R2 S1) Trainingen: hold only the lede and the manual-group slot until the mode is known; the Garmin list renders
  at once for everyone.
- W7 (R2 S3) REST "Liever niet": keep the PATTERN avoid rows next to `restAvoid` (as the app, E36).
- W8 (R2 S6) unknown body kind → STIFF words (never a TypeError) in nl/en status.ts.
- W9 the CI failure on 7960d93b: `tests/nogarmin/Body.test.tsx` "B3 (E35): the floor line follows target.floorBasis…"
  fails on GitHub Actions (cannot find the floorNote text) but passed locally; find why (locale/number formatting,
  timing, the words change) and fix it so it passes in CI's environment (run the test with `TZ=UTC LANG=C` or as CI
  does).
- W10 nits: dialog 38rem (D92); Day.tsx awaits the in-flight `modeRead` instead of a second GET.

## App only

- A1 (D2 A-M1) Verloop NONE: `nog.verloop` in lede style (sub 15/21 ink2) with an accessible heading, not the display
  h1.
- A2 (D2 A-M2) AX5 manual workout rows stack like the Garmin rows (parts one per line, distance in the stack, ›
  after the name); no mid-word breaks.
- A3 (D2 A-M3) sheet and body form content at the standard 20 pt form inset (remove the extra horizontal 16 dp in
  ManualWorkout.kt:109 and the BodyForm column), so "Hoe zwaar" fits one row.
- A4 (D2 answer 1) the kind track: 2 per row in the contract order inside the same track (knob grid, no hairs), "Anders" alone
  on the last row and as wide as the others, not the whole row (owner, 2026-12-24, #320; web and app); one per row with
  hairs at AX sizes (three-option tracks and CONNECTED screens unchanged).
- A5 (D2 A-M5) PENDING Vandaag: one Primary only — the key banner's button becomes Secondary (D6).
- A6 (D2 A-S1) order under the verdict: because line → `nog.honest` → rest note (as the web).
- A7 (D2 A-S2) weight-409: after the re-read the entry form is gone and `nog.weight.fromGarmin` shows (fixture answers
  CONNECTED after the re-read); the UI test asserts the form is gone.
- A8 (D2 A-S3) every form label on the field-label inset (Soort, Datum, Hoe zwaar, the body form's questions), as
  coach-edit.
- A9 (R2 S2) Verloop holds for `/api/functions` only when the status call is CHECKIN (as the web), never for
  CONNECTED.
- A10 nits: one chevron column and glyph for manual and Garmin rows; "Gewicht invoeren" title 17/23 680; no hair next
  to the chosen knob in one-track mode; `today.lastMode` cleared on sign-out.
