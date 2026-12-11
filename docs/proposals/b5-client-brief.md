# B5 client brief (lead, 2026-12-02): what the backend now answers

Binding: ADR 0022 F22 (incl. amendment 7) + design D76 (docs/design/v4/decisions.md) + docs/proposals/b5-carb-target.md
§8 as amended by D76. Words: ADR 0022 §10 (all B5 keys, incl. `profile.carbGuide*` and `fuel.*`, go into the clients'
FOOD dictionaries).

## REST (implemented on branch food/carb-target, commit c4ce51e5; all additive)
- `GET /api/food` `target` gains:
  - `trainingMinutes` int (0 if none), `longSpreadKcal` int, `carbGuide`: "OFF" | "OFFER" | "ON"
  - `carbs`: `{ "g":345, "gPerKg":7, "guideG":630, "capped":true, "dayClass":"LONG", "refKg":"WEIGHT" }` | null
    (`dayClass` REST|LIGHT|MODERATE|HARD|LONG; `refKg` GOAL|WEIGHT)
  - `carbsNone`: "NO_WEIGHT" | "NO_ROOM" | null (only when carbGuide ON and carbs null)
  - `trainingAdjustKcal` is now t + tLong
  - `remaining.carbsG` double | null (null without carbs; 0 eaten when the day has no intake; null when intake exists
    but states no carbs)
  - past days: carbGuide ON/OFF by the current profile (never OFFER); carbs only while the guide is on.
- `GET /api/food/target/history` days gain `carbTargetG` int | null.
- `GET /api/week`: every workout (days[].workouts[], acceptedToday[]) gains `fuel`; PATCH responses carry `fuel: null`, clients re-read the week:
  `{ "beforeCarbsG":70, "duringMinGPerHour":60, "duringMaxGPerHour":90, "afterCarbsG":70, "afterProteinG":20 }` | null
  (always present; null unless a counted, unskipped RUN/CYCLING/SWIM item ≥ 90 min with the guide on and a weight).
  `fuel.during.gut` shows when `duringMaxGPerHour` = 90.
- `GET/PUT /api/coach/profile`: `carbGuide` boolean (PUT absent keeps it). Fixed-session and one-off minutes 10-300 for
  RUN, CYCLING, SWIM, WALK, else 10-120 (400 INVALID_PROFILE as before).

## Client work (D76)
Vandaag carb part (app readout second line / web third row part; left out when remaining.kcal ≤ 0); Eten day line
carbs "x van y g" / "koolhydratendoel y g"; Dagdoel carb row + capped note + NO_WEIGHT/NO_ROOM, the doctor line under
the panel, the OFFER door after Tempo aanpassen, training minutes note, spread row; Week fuel block after the adjusted
line (hidden on SKIPPED and past days); Settings › Coach read row + form control (saved with Opslaan) and the minutes
stepper 5/15 steps up to 300 for run/ride/swim/walk; fixtures for ON/OFF/OFFER/NO_WEIGHT/NO_ROOM and a long-day week;
spoken forms and AX per D76.
