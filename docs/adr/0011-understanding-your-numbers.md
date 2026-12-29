# ADR 0011: Understanding your numbers: ranges, trends, rest paid off, warming-up, sleep feedback

- Status: accepted
- Date: 2026-11-22
- Owners: architect (this ADR), backend-lead (be-l8: core, app, stub), frontend-lead (fe-l8: all copy, NL + EN)
- Spec: `agent-os/specs/2026-11-22-1620-dutch-and-inspiration/ideas.md` (ideas 1, 5, 8, 10, 13)

## Context
Level 8 explains the numbers we already compute. **Additive fields only**: nothing is removed or renamed, unknown
fields are ignored by clients (ADR 0004 §4). **Codes only**: all copy, units in words and sentences live in the
frontend. No new Garmin endpoint, **no migration** (the sleep feedback codes are read from the stored `sleep.raw`
with `raw->>'sleepScoreFeedback'` in SQL, which is allowed by the raw-plus-parsed standard for a code we only pass
through). Rounding HALF_UP, dates local to `garmincoach.sync.zone`.

Evidence (spec, not data): `DailySleepDTO` has `sleepScoreFeedback` (38 codes) and `sleepScoreInsight` (18 codes), and
`sleep.raw` is the untouched DTO. Whether the real rows carry values other than `NONE` is NOT verified by this ADR (the
count was not run); the frontend must treat `sleep.feedback: null` as the normal case. Main may run
`select raw->>'sleepScoreFeedback', count(*) from sleep group by 1` and tell us; idea 13 is built either way.

## Decisions

### 1. Range per readiness factor (idea 1, idea 10): `range`
`GET /api/dashboard` adds `readiness.factors[].range` (always present, one per factor, same order) and
`GET /api/home` adds top-level `ranges` (always 5, factor order: SLEEP, HRV, RESTING_HR, BODY_BATTERY, LOAD; each
entry = `{ "key": ..., ...range }`).

```jsonc
"range": {
  "status": "BELOW",       // IN_RANGE | BELOW | ABOVE | WARMING_UP | NO_DATA
  "low": 61.2, "high": 69.8, // numbers (1 decimal) | null when WARMING_UP
  "source": "SD28",        // SD28 | GARMIN_BALANCED | SAFE_RANGE | null when WARMING_UP
  "nightsNeeded": null     // int >= 1 when WARMING_UP, else null
}
```

| Factor | Value used | `low` / `high` | `source` |
|---|---|---|---|
| SLEEP | `sleep.score` | `baseline28d.mean ∓ baseline28d.sd` | `SD28` |
| RESTING_HR | `restingHeartRate` | same | `SD28` |
| BODY_BATTERY | `bodyBattery.atWake` | same | `SD28` |
| HRV | `hrv.lastNight` | Garmin's `balancedLow` / `balancedUpper` when `hrv.band` is complete and valid as in ADR 0004 R5 and not inverted (`balancedLow <= balancedUpper`; an inverted band cannot be drawn), else `SD28` | `GARMIN_BALANCED` \| `SD28` |
| LOAD | `load.ratio` | fixed `0.8` / `1.3` (ADR 0004 safe range) | `SAFE_RANGE` |

- `SD28` means the **serialized** `baseline28d` of that metric (ADR 0004 P1): `low = round1(mean - sd)`,
  `high = round1(mean + sd)`. `sd` is already null unless the baseline is valid (>= 14 values in `[D-28, D-1]`).
- **Status** is judged from the SERIALIZED low/high and the serialized value: `value < low` BELOW, `value > high` ABOVE,
  else IN_RANGE (edges are inside). For LOAD, `status` is judged on the 2-decimal `load.ratio`.
- **WARMING_UP** (idea 10): the baseline behind the range is not valid. SLEEP/RESTING_HR/BODY_BATTERY:
  `baseline28d.valid == false`, `nightsNeeded = 14 - baseline28d.sampleDays` (>= 1; the window slides, so this is
  "about N more nights with data"). HRV: WARMING_UP only when the Garmin band is unusable AND the 28d baseline is
  invalid; `nightsNeeded` as for SD28. LOAD: `NOT_ENOUGH_HISTORY` (ADR 0004 R6): `nightsNeeded = 27 - (D - firstStoredDay)`
  days (>= 1). WARMING_UP wins over NO_DATA and over a present value: no band, no word about the value.
- **NO_DATA**: the baseline is fine but today's value is null (or LOAD has no ratio with enough history: chronic 0).
  `low`/`high`/`source` are still filled.
- **Relation to verdicts.** The range and the call's `signs` are two readings: signs compare with the 7-day mean by
  >= 1 SD (ADR 0004 P1/P2, unchanged), the range compares with the 28-day mean ± 1 SD. They can disagree (a WORSE sign
  with IN_RANGE). The frontend therefore never prints both words for one metric on one line; the Day details range
  rows replace the arithmetic as the first explanation and the arithmetic stays one tap deeper.

### 2. Trends (idea 5): `trends` on `GET /api/dashboard?date=`
`trends` is an array of **5** entries, order: `RESTING_HR`, `HRV`, `SLEEP_SCORE`, `SLEEP_DURATION`,
`BODY_BATTERY_AT_WAKE` (the same ids as `call.signs`). It
is never empty: it is always 5 entries. `/api/home` does not carry trends.

```jsonc
{ "metric": "RESTING_HR", "status": "OK",       // OK | NOT_ENOUGH_DATA
  "recent":   { "mean": 49.8, "n": 29 },        // last 30 days [D-29, D]; mean 1 decimal, null when NOT_ENOUGH_DATA
  "longTerm": { "mean": 51.9, "n": 171 },       // last 180 days [D-179, D] (includes the recent 30)
  "delta": -2.1,                                // recent - longTerm, 1 decimal | null
  "direction": "DOWN",                          // UP | DOWN | STABLE | null (NOT_ENOUGH_DATA); authoritative: computed unrounded, the frontend never re-derives it from the rounded numbers
  "threshold": 1.4 }                            // 0.3 x sample SD of the 180-day values, 1 decimal | null
```
- `n` counts days with a value and is always reported (also when NOT_ENOUGH_DATA, then `mean: null`).
- **Minimum N:** `recent.n >= 20` AND `longTerm.n >= 90`, else `NOT_ENOUGH_DATA` (direction, delta, threshold null,
  both means null).
- **Direction:** `UP` if `delta >= threshold`, `DOWN` if `delta <= -threshold`, else `STABLE`. `threshold = 0.3 x SD`
  (sample, n-1) of the 180-day values, computed unrounded; if the SD is 0, direction is STABLE when `delta == 0`
  else UP/DOWN by sign. Direction is NOT a verdict: UP is not "better". Words and glyphs are the frontend's.
- Body Battery at wake uses the same per-day wake window as ADR 0004 R9.

### 3. Rest paid off (idea 8): new call reason `REST_PAID_OFF`
A new `code` in `call.reasons`: `{ "code": "REST_PAID_OFF", "effect": "SUPPORTS", "cap": null,
"yesterdayBand": "TAKE_IT_EASY", "score": 74, "band": "MODERATE" }`. `score` and `band` are TODAY's readiness (as in the READINESS reason); `yesterdayBand` is the only field about yesterday. Never a streak, never counts, never lowers or
raises the level.
**Exact rule** (all must hold; computed on read, nothing stored, because yesterday's call cannot be reconstructed
from stored data and we do not store calls; "easy" is therefore yesterday's READINESS):
1. `dashboard(yesterday).readiness.status == OK` and `band == TAKE_IT_EASY` (yesterday's base level was EASY).
2. Yesterday was rest or light: no activity with local start date yesterday has `aerobicTrainingEffect >= 2.0`,
   `anaerobicTrainingEffect >= 1.0`, or a null `aerobicTrainingEffect` (unknown counts as not light).
   No activity at all counts as light.
3. Today: readiness `status == OK`, `band` is `READY` or `MODERATE`, and no sign is `WORSE`.
Placement (ADR 0009 §5.4): it is the first SUPPORTS candidate, before `ALL_IN_LINE` and a SUPPORTS `READINESS`; the
first-2-plus-READINESS selection is unchanged. At `REST` there is no SUPPORTS reason (B13), so it is not shown.
Parity: `docs/adr/0009-verdict-cases.json` gets a new section `restPaidOffCases` (inputs: yesterday band and
activities `{aerobic, anaerobic}`, today band and sign verdicts; `expected`: boolean) and `rangeCases` (value, low, high,
`expected`). Core tests run both. The existing `cases` array is untouched.

### 4. Sleep feedback (idea 13): `sleep.feedback` on `GET /api/dashboard`
`sleep.feedback` is `{ "score": ..., "insight": ... }` or `null`.
```jsonc
"sleep": { /* existing */ "feedback": { "score": "NEGATIVE_LONG_BUT_LIGHT", "insight": "NEGATIVE_LATE_BED_TIME" } }
```
- `score` = raw `sleepScoreFeedback`, `insight` = raw `sleepScoreInsight`. Each is `null` when absent, `NONE` or `INVALID`;
  the whole `feedback` is `null` when both are null. `sleepScorePersonalizedInsight` (160 codes) is NOT served.
- Both are OPEN sets (Garmin may add codes): the frontend maps the codes it has copy for and shows nothing for others.
- Known `score` codes (38 in the spec): POSITIVE_HIGHLY_RECOVERING, POSITIVE_OPTIMAL_STRUCTURE,
  POSITIVE_LONG_AND_{RECOVERING,DEEP,REFRESHING,CONTINUOUS,CALM}, POSITIVE_{RECOVERING,DEEP,REFRESHING,CONTINUOUS,CALM},
  POSITIVE_SHORT_BUT_{RECOVERING,DEEP,REFRESHING,CONTINUOUS,CALM}, NEGATIVE_LONG_BUT_{NOT_RESTORATIVE,LIGHT,NOT_REFRESHING,
  DISCONTINUOUS,RESTLESS,POOR_QUALITY,NOT_ENOUGH_REM,TOO_MUCH_REM}, NEGATIVE_{NOT_RESTORATIVE,LIGHT,NOT_REFRESHING,
  DISCONTINUOUS,RESTLESS,POOR_STRUCTURE,NOT_ENOUGH_REM,TOO_MUCH_REM}, NEGATIVE_SHORT_AND_{NONRECOVERING,POOR_STRUCTURE,
  POOR_QUALITY}. Known `insight` codes (16): POSITIVE_{ACCLIMATIZATION_IN_PROGRESS,STRESSFUL_DAY,RESTFUL_DAY,
  RESTFUL_EVENING,EXERCISE,DAILY_ACTIVITY,LATE_BED_TIME}, NEGATIVE_{ACCLIMATIZATION_IN_PROGRESS,VERY_STRENUOUS_EXERCISE,
  LATE_STRENUOUS_EXERCISE,STRENUOUS_EXERCISE,LATE_EXERCISE,HIGHLY_STRESSFUL_DAY,STRESSFUL_DAY,INACTIVE_DAY,LATE_BED_TIME}.
  Authority: `backend/garmin-client/src/main/openapi/garmin-personal-api.json`, `DailySleepDTO`.
- If real rows turn out to be all `NONE`, the field is always `null` and the frontend shows no line. Nothing else changes.

### 5. Endpoints at a glance
| Endpoint | New fields |
|---|---|
| `GET /api/dashboard?date=` | `readiness.factors[].range`, `trends[5]`, `sleep.feedback` |
| `GET /api/home` | `ranges[5]`, new reason code `REST_PAID_OFF` in `call.reasons` |
| everything else | unchanged |

## Rulings
| # | Ruling |
|---|---|
| U1 | Additive only; absent-vs-null as before: `range`, `trends`, `ranges` are always present, `sleep.feedback` is present and nullable; reason fields of `REST_PAID_OFF` are omitted-when-absent like the other reasons (none are optional). |
| U2 | Range uses the serialized `baseline28d` (mean, sd) and serialized value; edges are IN_RANGE. |
| U3 | HRV range follows Garmin's balanced band when complete, so the dot always agrees with P2 and the readiness factor. |
| U4 | LOAD range is the fixed safe range 0.8-1.3, no history needed; WARMING_UP follows ADR 0004 R6 (`nightsNeeded` in days). |
| U5 | WARMING_UP: `nightsNeeded = 14 - sampleDays` (SD28), the 28-day baseline minimum of ADR 0004 §1. |
| U6 | Trends: recent = 30 days, long = 180 days (overlapping, includes recent), min N 20 and 90, threshold 0.3 x SD of the 180-day values. Direction is not a verdict. |
| U7 | Trends cover the five recovery metrics only (cumulative metrics are never judged, ADR 0004 U8). |
| U8 | `REST_PAID_OFF` uses yesterday's readiness band as the "easy" signal because calls are not stored; light = no TE >= 2.0 / 1.0 and no unknown TE. |
| U9 | Sleep feedback: two open-set codes passed through from `sleep.raw`, no migration; personalized insight not served. |
| U10 | The call's `level`, caps and reason selection for existing codes are unchanged; `REST_PAID_OFF` only adds a SUPPORTS candidate. |
