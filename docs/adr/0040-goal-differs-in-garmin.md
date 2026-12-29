# ADR 0040: Show the app's goal, and say when Garmin still has another one

Status: Accepted 2026-12-09 (owner answer, lead ruling); built 2026-12-09 (backend, web, app; retro 033)

Amendments from the build:
- R1: on the web the key is optional (`garminGoalKg?: number | null`, absent on an older server = null), like its
  siblings; a missing key never shows a note.
- R4: the web note sits above the Streefgewicht row's hairline (the row's line moves under the note); the app note is
  `GcListNote`, which follows the list inset at accessibility sizes; in the app settings read view both notes sit
  directly under the Streefgewicht value (as on the web), not under the whole panel.
- R5: the app takes the profile line whenever the profile has a goal (without a date it prints the same "{kg} kg").
- R6: the `+ 1e-9` nudge cannot be mutation-tested (no value with up to 3 decimals rounds differently without it);
  the half-way cases prove the rounding, not the nudge.

## Context
ADR 0037 G1 made the profile goal (`coach_profile.weight_goal_kg`) win over Garmin's goal, and G4 said that Garmin's goal is
then not shown anywhere. Two things were still open (`docs/next-levels.md`):
- The web Gewicht page shows a Garmin-only goal as a Streefgewicht row (`WeightView.tsx:157-163,254`). The app shows that
  row only when the profile has a goal (`WeightPage.kt:134`).
- A person who sets a goal in the app still has the old goal on the watch and in Garmin Connect. The Garmin Personal API
  is read-only, so the app cannot change it there.

The owner's answer (2026-12-09): show the profile goal, and tell the user to update it in Garmin as well.

## Decision

### R1 REST: Garmin's goal travels next to the winning goal
- `GET /api/weight` gets one new top-level key, `garminGoalKg`: Garmin's goal (`weight_goal.goal_grams / 1000`), with two
  decimals like every kg in this body, or explicit `null` when Garmin has no goal. It is reported no matter what the
  profile holds.
- `goalKg` and `goalSource` do not change (G1 stays).
- Core: `WeightTrendResult` gets `garminGoalKg: Double?`, set in `WeightTrend.compute` from the `garminGoalGrams` it
  already receives. `WeightResponse` maps it with `kg2()` and keeps `toString()` redacted.
- **This replaces ADR 0037 G4** and its "Rejected: a `garminGoalKg` field". The owner now wants Garmin's goal named
  whenever it differs.
- Clients:
  - web: `garminGoalKg: number | null` in the `api.ts` weight type;
  - app: `garminGoalKg: Double? = null` on the weight DTO (`PlanDto.kt`). It is nullable with a default, so an older
    server still parses.

### R2 When the goals "differ"
The goals differ when all of these hold:
- `goalSource == PROFILE`;
- `garminGoalKg != null`;
- `tenths(goalKg) != tenths(garminGoalKg)`, with `tenths(x) = floor(x × 10 + 0.5 + 1e-9)`. This is the half-up nudge of
  ADR 0038 F9, so two goals that print the same never differ.

Each client has one helper and every place below calls it:
- web: `goalDiffersInGarmin(weight)` in `frontend/lib/`;
- app: the same name in shared `text/`.

There is no hint when:
- the goal is Garmin's own (`goalSource == GARMIN`);
- Garmin has no goal (this covers every no-Garmin person);
- the two goals round to the same tenth.

### R3 Words (ADR 0021 §10, new row, lead W0)
| key | nl | en |
|---|---|---|
| profile.weightGoalGarminDiffers | In Garmin staat nog {kg} kg. Pas je streefgewicht daar ook aan. | Garmin still has {kg} kg. Change your goal weight there too. |

- `{kg}` is `garminGoalKg` with one decimal.
- In each client it is formatted exactly like the `profile.weightGoalGarmin` note in that client: the same number
  formatter, and on the web the same `joinUnit` no-break join.
- There is no link to Garmin Connect, because the API has no deep link for the goal and no write path.

### R4 Where the hint shows (web and app the same)
1. **Gewicht, Streefgewicht row:** when R2 holds, a footnote (ink2, footnote size) sits directly under the row and inside
   the row group, before the Tempo row. The design review picks the markup. The row's value does not change: the profile
   goal, with its date when set.
2. **Settings, coach profile, Streefgewicht** (web `CoachSettings.tsx` summary `:487` and editor `:330`; app
   `CoachSettings.kt:269,704`): when R2 holds, the new note goes in the same note slot. The existing
   `profile.weightGoalGarmin` note ("telt tot je hier zelf een streefgewicht invult") is unchanged and still shows only
   for a Garmin-only goal. The two notes never show together, because R2 needs `PROFILE`. Both settings places read
   the saved state from the weight response, not the value typed into the editor.

### R5 App Gewicht shows a Garmin-only goal (parity with web)
- `WeightPage.kt:134` shows the Streefgewicht row whenever `goalKg != null`, the same rule as web `:254`.
- The value is:
  - `PlanText.weightGoalLine(profile, lang)` when the profile has a goal with a date;
  - otherwise `{goalKg} kg` with one decimal, which is the web `:163` fallback.
- Tapping the row opens the pace editor, as it does now.

### R6 Tests (behaviour names, half-way cases per retro 031 P4)
- **core:** `WeightTrendTest` covers three cases:
  - both goals: the result carries `garminGoalKg` 93.0 while `goalKg` is 80.0, PROFILE;
  - Garmin only;
  - neither.
- **app module:** the `/api/weight` JSON has `garminGoalKg` in all three cases, with explicit `null`. Every pinned
  `/api/weight` body and fixture gets the key; the builder greps for all of them, including `docs/adr/0037-fixtures`.
- **web, helper:**
  - 80.0 against 93.0 differs;
  - 80.04 against 80.0 does not differ;
  - 80.05 against 80.1 does not differ (both are 801 tenths);
  - 80.05 against 80.0 differs (801 against 800 tenths);
  - GARMIN source does not differ;
  - a null Garmin goal does not differ.
- **web, views:**
  - Gewicht shows the note with "93,0 kg" under Streefgewicht;
  - the note is absent when the goals are equal;
  - for a Garmin-only goal there is no note and the row shows Garmin's value;
  - settings: the summary and the editor show the note.
- **app:** the same helper cases in shared tests. The UI tests cover the Gewicht footnote, the Garmin-only row (R5), and
  the settings note.

## Consequences
- One more key in `/api/weight`. Old apps ignore it, because unknown keys are ignored.
- A person who keeps two different goals on purpose sees the hint until they change the goal in Garmin, or remove the app
  goal so that Garmin's goal counts again. That is what the owner asked for.

## Tasks
- W0 (lead): this ADR, the §10 row, `tools/words.mjs`.
- W1 backend: R1 and the backend tests.
- W2 web: R1 type, R2, R4, and the tests.
- W3 app: R1 DTO, R2, R4, R5, and the tests.
