# Known Garmin Spec Deviations

We trust Garmin's published spec; DTOs are generated from it (ADR 0003). An entry is added ONLY for a deviation
observed in real responses, with evidence, implemented in exactly one place:
- field/response-specific: RFC 6902 op in `garmin-client/src/main/openapi/garmin-personal-api.deviations.json`
- spec-wide type: generator `typeMappings` in `garmin-client/build.gradle.kts`

Each entry needs a synthesized fixture that FAILS the upstream spec and PASSES the effective spec
(`FixtureContractTest`); that test must assert the violation names the deviating field. Mutation check: remove the
entry and confirm its test fails. Never copy real values into fixtures.
A semantic-only deviation (same type, different meaning, e.g. a unit: D8) cannot fail the validator: the patch replaces
the field's description, the test asserts the upstream vs effective description plus a fixture value that only the
real meaning allows (e.g. weight > 500), and the adapter test proves the conversion. When the spec says nothing about the
value (D12: a 0 for "not measured"), there is no description to correct: no patch, the adapter test alone proves it.

| ID | Endpoint / schema | Field | Spec | Garmin returns (observed 2026-11-18) | Mechanism |
|---|---|---|---|---|---|
| D1 | all | every `format: date-time` | with offset | local date-time without offset | `typeMappings DateTime=LocalDateTime` |
| D2 | `dailySleepSummariesByDate` / `DailySleepDTO` | `sleep{Start,End}Timestamp{GMT,Local}` | string date-time | integer epoch ms (180/180) | patch -> `integer int64` |
| D3 | `dailyHeartRate` / `DailyHeartRateDTO` | `calendarDate` | `ConnectDate` object | `"2026-11-18"` string | patch -> `string date` |
| D4 | `fitnessage/v2/{date}` | 200 body | array | single object | patch response schema; client reads one object |
| D5 | `dailyHeartRate` / `DailyHeartRateDTO` | `{start,end}Timestamp{GMT,Local}` | `ConnectTimestamp` object | date-time strings, no offset (2026-11-19, shape log) | patch -> `string date-time` |
| D6 | `dailyHeartRate` / `DailyHeartRateDTO` | `heartRateValues[][]` | `[[object]]` | `null` cells (minute without a reading) | patch `items.nullable` + `items.items.nullable` (outer one for Kotlin StrictNullChecks, see ADR) |
| D7 | `stats/stress/daily` / `MultiValueWellnessChartItemDTO` | `values{}` entries | `additionalProperties: number` | `null` entries (`highStressDuration`, `lowStressDuration`, `mediumStressDuration`; 2026-11-23, shape log) | patch `additionalProperties.nullable` -> `Map<String, BigDecimal?>`; null = not reported, stored as NULL |
| D8 | `weight-service/weight/range` / `DateWeightDTO` | `weight` | kilograms (description) | grams (67/67 entries, 93 209..99 779; 2026-11-29) | semantic only: patch replaces the description; adapter /1000; `V19` repairs rows > 500 (ADR 0021 R30). A unit change cannot fail the validator, so its test asserts the effective description + a fixture value > 500 |
| D9 | `goal-service/goal/user/effective/weightgoal` / `UserGoalDTO` | `startDate,endDate,updateDate,createDate` | ConnectDate/ConnectTimestamp object | strings, `endDate` null (2026-11-29, shape log) | patch -> `string`; adapter `lenientDate` (ISO date, ISO date-time, epoch ms; unparseable -> null) (ADR 0021 R31) |
| D10 | `nutrition-service/food/logs/{date}` / `DailyNutritionSummaryDTO` | `dayStartTime`, `dayEndTime` | `LocalTime` object | strings (2026-11-29, shape log `mealDate:string, dayStartTime:string, dayEndTime:string, mealDetails:[], loggedFoodsWithServingSizes:[]`) | patch -> `string`; unused by the adapter (ADR 0022 F4) |
| D11 | `wellness/bodyBattery/reports/daily` / `BodyBatteryDailyReportDTO` | `bodyBatteryValuesArray[][]` | `[[object]]` | `null` cells (2026-12-01, shape log `bodyBatteryValuesArray:[[number\|null]]`, error at `ArrayList[0]->ArrayList[1]`; the whole day failed to map) | same as D6: patch `items.nullable` + `items.items.nullable`; the adapter skips a null row or a row with a null cell |
| D12 | `weight-service/weight/range` / `DateWeightDTO` | `bodyFat`, `muscleMass`, `bodyWater` | a measurement or absent | `0` on a weigh-in without a body measurement (2026-12-24, seen as charts that start at 0 in feedback #303, not in a raw record) | semantic only, no patch: the spec does not describe the case; the adapter's `measured()` reads <= 0 as null, `V69` repairs stored rows (ADR 0048 R42) |

Validation conventions (not deviations): JSON `null` counts as an absent property (optional fields are nullable);
fields not in the spec are ignored. Generator naming (not deviations, also in the patch file / build script): schema `UUID` -> `ConnectUuid` (patch `move`;
clashes with `java.util.UUID` used for `format: uuid` strings), `LocalTime` -> `ConnectLocalTime` (`modelNameMappings`).
Before registering a deviation, check the UPSTREAM property in the spec first: a value can look odd yet match the spec.

Evidence for a stream that never mapped (no raw row stored): the WARN "Cannot map <Type>; path: ...; shape: ..."
line from `garmin-client` (values-free shape, ADR 0003 §2a). Register only the fields the shape/error shows.
The Body Battery watch item noted here before (a null cell in `bodyBatteryValuesArray`) was observed on 2026-12-01: D11.

Reading a shape line (WARN "Cannot map"): check every field type AND every `|null` / array element type against the spec
before patching, so one live run yields all deviations of that record (retro 004).
