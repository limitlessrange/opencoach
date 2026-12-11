# ADR 0003: Garmin DTOs generated from the official OpenAPI spec

- Status: accepted
- Date: 2026-11-18
- Supersedes: the handwritten DTOs of ADR 0001 §2

## Context
In Level 1 the DTOs in `garmin-client/dto/*.kt` were written by hand, with "only the fields we use". The first live
sync with the user's real key failed on 4 streams. The 2 errors that are still stored show handwritten types that
disagreed with reality:
- DAILY_HEART_RATE: `Cannot construct instance of ConnectDate ... from String value ('2026-11-18')`.
- FITNESS_AGE: `Expected a JSON array from /fitnessage-service/fitnessage/v2/...`.
- BODY_BATTERY and STRESS failed in the first runs on null `bodyBatteryValuesArray` / `values`, as reported by the
  team-lead. They passed in run 3, and their error text was overwritten.

**The user's principle:**
- We follow what Garmin publishes and trust the spec. DTOs are generated, not written by hand.
- No speculative workarounds or defensive layers.
- When reality differs from the spec, we handle that one observed case, minimally, and record it.

## Decisions

### 1. Generate at build time; models only
- The upstream spec moves, unchanged, to `garmin-client/src/main/openapi/garmin-personal-api.json`.
- The `org.openapi.generator` Gradle plugin (7.27.0) runs the `kotlin` generator with
  `serializationLibrary=jackson`. It generates models only (no API client and no supporting files) into
  `garmin-client/build/generated/openapi`, with package `dev.garmincoach.garmin.model`.
- Generated code is never committed. `compileKotlin` depends on generation.
- **Why Kotlin data classes and not Java records:**
  - The spec's `required` lists map straight onto Kotlin nullability, so an absent optional field is a compile-time
    `?`. Records would give platform types and lose that.
  - The rest of the module is Kotlin, and the Kotlin generator's Jackson output only uses
    `com.fasterxml.jackson.annotation.*`, which Jackson 3 still uses.
- Unknown properties stay ignored (`FAIL_ON_UNKNOWN_PROPERTIES=false`, as today). Garmin sends fields that aren't in
  the spec, and this is the documented Jackson setting, not a workaround.
- Our own HTTP client, retry policy, `Fetched<T>(dto, rawJson)` and raw `jsonb` storage are unchanged.
- Generated types never leave `garmin-client` and the `app/garmin` adapter (ADR 0001 boundaries).

### 2. Known spec deviations: one registry, applied at generation time
- Deviations are recorded in `agent-os/standards/garmin/spec-deviations.md` and implemented in exactly one place:
  the generation step of `garmin-client`. There are two kinds:
  - **Field- or response-specific:** an RFC 6902 JSON Patch, `src/main/openapi/garmin-personal-api.deviations.json`.
    It is applied to the upstream spec to produce `build/openapi/garmin-personal-api.effective.json`.
  - **Spec-wide type:** a generator `typeMappings` entry in `garmin-client/build.gradle.kts`.
- Generation and the fixture contract test both use the **effective** spec. The contract test also proves, for each
  deviation fixture, that it fails against the upstream spec and passes against the effective one. This stops a
  deviation from being added "just in case".
- The deviations, all observed in this user's real data on 2026-11-18. Counts are rows out of rows stored. Values
  were not copied.

| ID | Endpoint / schema | Field | Spec says | Garmin returns | Mechanism |
|---|---|---|---|---|---|
| D1 | all | every `format: date-time` | RFC 3339 with offset | local date-time **without** offset (e.g. `...T06:30:00.0`), in 30+ fields across sleep, daily summary and Body Battery | `typeMappings: DateTime=LocalDateTime` |
| D2 | `/sleep-service/sleep/dailySleepSummariesByDate`, `DailySleepDTO` | `sleepStartTimestampGMT`, `sleepEndTimestampGMT`, `sleepStartTimestampLocal`, `sleepEndTimestampLocal` | `string`, `date-time` | integer epoch milliseconds (180/180 rows) | JSON Patch: `integer`, `int64` |
| D3 | `/wellness-service/wellness/dailyHeartRate`, `DailyHeartRateDTO` | `calendarDate` | `$ref ConnectDate` (object) | `"2026-11-18"` (string) | JSON Patch: `string`, `date` |
| D4 | `/fitnessage-service/fitnessage/v2/{calendarDate}` | 200 response body | array of `FitnessAgeDTO` | a single `FitnessAgeDTO` object | JSON Patch on the response schema; the client reads one object (an empty body gives null) |
| D5 | `/wellness-service/wellness/dailyHeartRate`, `DailyHeartRateDTO` | `startTimestampGMT`, `endTimestampGMT`, `startTimestampLocal`, `endTimestampLocal` | `$ref ConnectTimestamp` (object) | date-time strings without offset (live runs 2026-11-19; the siblings come from the values-free shape log) | JSON Patch: `string date-time` (D1 then gives `LocalDateTime`) |
| D6 | `/wellness-service/wellness/dailyHeartRate`, `DailyHeartRateDTO` | `heartRateValues[][]` | `[[object]]`, not nullable | `[[number]\|[number\|null]]`: a `null` heart rate for a minute without a reading (live run on a4f2d51, from the shape log) | JSON Patch: inner `items.nullable` (the observed null), plus outer `items.nullable`. The outer one is needed because jackson-module-kotlin's default `StrictNullChecks` decides nested-list element nullability from the OUTER type argument, so `List<List<Any?>>` is still rejected and `List<List<Any?>?>` works. Probed 2026-11-19 |

- **Not deviations:**
  - Null `bodyBatteryValuesArray` / `values`: not `required` in the spec, so they are generated as nullable.
  - `bodyBatteryValuesArray` items are numbers where the spec says `object`. They deserialize into `Any`.
  - Extra fields: ignored.
  - `DailyHeartRateDTO.heartRateValues` items are numbers where the spec says `object`, the same case as Body Battery.
    `heartRateValueDescriptors` matches the spec. Null cells are D6.
  - **Watch, not patched:** `BodyBatteryDailyReportDTO.bodyBatteryValuesArray` has the same `[[object]]` shape. A null cell
    there has not been observed. If one appears, the run ends PARTIAL with `last_error` "Cannot map
    BodyBatteryDailyReportDTO at ...[\"bodyBatteryValuesArray\"]->ArrayList[n]->ArrayList[i]" and a WARN shape line, and
    the fix is the same two `nullable` ops (a D6-like entry).
- A sanitized fixture covers each case.
- **Validation and generation conventions** (not deviations):
  - In the contract test, a JSON `null` counts as an absent property, consistent with optional fields being nullable.
  - Under D1, the effective validator accepts `date-time` values without an offset.
  - Generator naming (not a data deviation): the spec's object schema `UUID` (used by
    `ActivitySummaryDTO.activityUUID`) collides with `java.util.UUID`, which the generator also uses for every
    `format: uuid` string. The patch file therefore renames the schema to `ConnectUuid` (a `move` op plus a re-pointed
    `$ref`). `modelNameMappings` can't separate the two uses. `LocalTime` -> `ConnectLocalTime` via `modelNameMappings`.
  - `SummarizedActivityDTO.activityUUID` is a string and the detail's `activityUUID` is an object. Both match the
    upstream spec (91/91 rows each), so neither is a deviation.

### 2a. Observing a failing record: values-free shape log
A stream that never maps successfully stores no raw row, so the real-data shape check can't see it. When a record
fails to map, `garmin-client` logs one WARN line with the target type, Jackson's path, and the record's JSON **shape**
(paths and JSON types, never values; capped at 4096 characters). Jackson's own message is not logged, because it quotes the
value. The thrown exception, and so `last_error` and `/api/sync/status`, carries only the type and the path,
with no Jackson cause. That line is the evidence for the next deviation entry.

We chose this over storing the raw response before mapping. It needs no schema or port change and no "quarantine"
semantics for data that failed validation, and the first failure already shows the whole record's shape, siblings
included. Field names are logged. They come from Garmin's schema, but a map with value-like keys would show those
keys.

### 3. Adding or changing an endpoint (replaces ADR 0001 §2's handwritten-DTO step)
Spec (upstream, unchanged) → generate → client method returning `Fetched<GeneratedType>` → adapter mapping to the
domain → fixture that passes the contract test. A deviation is added only after it has been observed, with the
evidence in the registry.

## Live verification
The live sync with the user's key took four iterations: D5 (1 field), then D5 extended (4 fields, from the shape log),
then D6 (null cells), then SUCCEEDED on 702efcb with 10/10 streams. The real-data check is closed. New deviations
follow the registry process.

## Consequences
- A generated DTO parses every field, not just the ones we use. A new real-world deviation in any field fails that
  record's mapping, and the stream ends PARTIAL with an `Unavailable` error naming the field. We then add one
  registry entry and fix it. This is the intended trade-off: it shows us deviations instead of hiding them.
- Generated enums reject values that aren't in the spec. None were observed (0 occurrences in the stored data). If
  one appears, it goes into the registry like any other deviation.
- Swapping in a newer spec is mechanical: replace the file, regenerate, then the compile errors and the contract test
  show what changed.
