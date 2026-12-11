# ADR 0004: Daily stats dashboard, personal baselines and GarminCoach readiness

- Status: accepted
- Date: 2026-11-19
- Scope: Level 2 (roadmap Phase 1, item 2)
- Owners: architect (this ADR and the contract), backend-lead (`backend/`), frontend-lead (`frontend/`)

## Evidence: the real data as stored on 2026-11-19
Every figure below is a count or a min..max aggregate. The source is the local Postgres; no daily values were read.

| Input | Days with a value | Source / notes |
|---|---|---|
| Sleep score, duration, stages | 181/181 | `sleep.score_overall`, `sleep_seconds`, `*_sleep_seconds`. `raw->sleepScores` has the keys `overall, totalDuration, deepPercentage, lightPercentage, remPercentage, awakeCount, restlessness, stress`. |
| Sleep need | 181/181 | `raw->sleepNeed.{actual,baseline}` is an integer. The spec (`SleepNeedDTO`) gives no unit; the observed range is 460..570, so the unit is **minutes**. `sleepNeed.calendarDate = sleep.calendar_date` in 181/181 rows. |
| Wake time | 181/181 | `raw->sleepEndTimestampGMT` is epoch milliseconds (deviation D2; the spec says "End of the confirmed/final sleep window, in UTC, in ms"). |
| HRV last night, weekly, status, baseline band | 181/181 | `hrv.*`. Status counts: BALANCED 142, UNBALANCED 25, LOW 14. |
| Resting HR | 181/181 | `daily_summary.resting_heart_rate`. Its 7-day average is **not** stored: `daily_heart_rate.last_seven_days_avg_resting_hr` covers only 14 days. We compute our own. |
| Body Battery report | 125/181 (from 2026-07-18) | `body_battery.*`. The values array has 750 points in total, each `[epochMs, level]`, with a median spacing of 375 min. There is no descriptor list, so column 1 is used (fallback). A point between 30 min before and 60 min after wake exists on 114/125 days. |
| Stress average and maximum | 181/181 | `daily_summary.stress_*`. Time per stress level exists only in `daily_summary.raw->stress.*DurationInMillis` (StressV2DTO). The `stress` table covers only 29 days. |
| Steps, intensity minutes and goals | 181/181 | `daily_summary.*` |
| Training load | 89/91 activities, on 82 distinct days | `activity.training_load` (`activityTrainingLoad`) |

## Decisions

### 1. Baselines (core, pure functions)
- **What a baseline is.** For day `D`, the window is the previous `N` days, `[D-N, D-1]`. Day `D` itself is excluded, so
  today is compared with the days before it.
  - `baseline7d` uses `N=7` and is valid when at least **4** days in the window have a value.
  - `baseline28d` uses `N=28` and is valid when at least **14** days have a value.
  - Both are the arithmetic mean of the days that have a value. An invalid baseline still reports `sampleDays`, with
    `mean = null`.
- **Delta.** `deltaVs7d = value - baseline7d.mean`. It is null when either side is null.
- **Which metrics get baselines:** sleep score, sleep duration, HRV last night, resting HR, Body Battery at wake,
  average stress, steps and intensity minutes. Garmin's own HRV baseline band is shown alongside; we do not recompute it.
- **Derived values:**
  - **Body Battery at wake.** Take the Body Battery report point nearest to the wake time (`sleepEndTimestampGMT` of
    the same `calendar_date`), within the window `[wake-30min, wake+60min]`. If several are equally near, take the
    later one. If no point falls in the window, the value is `null`. Expected coverage is 114 of 125 days.
  - **Intensity minutes total** = `moderate + 2 x vigorous`. This is Garmin's goal arithmetic, where vigorous minutes
    count double.
  - **Load.**
    - `acute7d` = the sum of `training_load` over `[D-6, D]`.
    - `chronic28dWeekly` = the sum over `[D-27, D]` divided by 4.
    - `ratio` = `acute7d / chronic28dWeekly`. It is null when `chronic28dWeekly` is 0, or when there are fewer than
      28 days since the first stored day.
    - Activities count on their `start_time_local` date.

### 2. GarminCoach readiness (core, pure function)
- **Scale and bands.** Readiness is a score from 0 to 100. A higher score means more ready to train. Bands:
  - `READY`: 75 or higher
  - `MODERATE`: 50 to 74
  - `TAKE_IT_EASY`: below 50
- **Factors.** Each factor gets a sub-score from 0 to 100 and a fixed weight. The weights add up to 1.0.

| Factor (`key`) | Weight | Value | Reference | Sub-score |
|---|---|---|---|---|
| `SLEEP` | 0.30 | sleep score | none | the value itself |
| `HRV` | 0.25 | HRV last night (ms) | Garmin's band `[lowUpper, balancedLow, balancedUpper]` | `>= balancedLow`: 100. Between `lowUpper` and `balancedLow`: `60 + 40*(x-lowUpper)/(balancedLow-lowUpper)`. Below `lowUpper`: `max(0, 60*x/lowUpper)` |
| `RESTING_HR` | 0.20 | resting HR (bpm) | our `baseline7d.mean` (must be valid) | `delta = value - mean`. `delta <= 0`: 100. Otherwise `max(0, 100 - 10*delta)` |
| `BODY_BATTERY` | 0.15 | Body Battery at wake | none | the value itself |
| `LOAD` | 0.10 | `ratio` (ACWR) | the safe range 0.8–1.3 | `ratio <= 1.3`: 100. Otherwise `max(0, 100 - 200*(ratio-1.3))` |

- **Why these weights.** The order follows how directly each input reflects overnight recovery. Sleep is Garmin's own
  composite. HRV against a personal baseline is the strongest single recovery marker the API exposes. Raised resting HR
  is a classic early warning. Body Battery at wake partly repeats sleep and HRV, so it gets less weight. Load is a risk
  modifier, not a recovery measurement. The weights are constants in one place in core, so they can be tuned in a
  later ADR.
- **Missing data:**
  - A factor is `MISSING` when its value or its reference is null or invalid. It gets a `missingReason`:
    `NO_DATA`, `BASELINE_NOT_READY` or `NOT_ENOUGH_HISTORY`.
  - The present factors' weights are re-normalised: `effectiveWeight = weight / sum(weights of present factors)`.
  - `coverage` is the sum of the weights of the present factors.
  - If `coverage < 0.60`, or if neither `SLEEP` nor `HRV` is present, then `status = INSUFFICIENT_DATA`, and
    `score = null` and `band = null`. Factors are still listed.
- **Transparency.**
  - `contribution = effectiveWeight * subScore`, rounded to 1 decimal.
  - `score = round(sum of contributions)`.
  - The UI shows each factor's contribution, so the score can always be explained.
- **Stored or computed.** Readiness is computed on read. Nothing is stored and there is no migration for it. With
  about 200 days of data, computing it on read is cheap.

### 3. Data access
- **Read port in core**, for example `DashboardInputs`. For a date range it returns per-day inputs (the values in the
  evidence table) plus the Body Battery points and wake time. Core does the arithmetic. The adapter does SQL only.
- **Migration V4 (backend-lead).** It adds parsed columns and backfills them from `raw`, following
  `database/raw-plus-parsed.md`:
  - `daily_summary`: `stress_rest_seconds`, `stress_low_seconds`, `stress_medium_seconds`, `stress_high_seconds`
    (from `raw->stress.*DurationInMillis / 1000`).
  - `sleep`: `sleep_end` (`timestamptz`, from the epoch ms), `sleep_need_minutes`, `sleep_need_baseline_minutes`.
  - A new table `body_battery_sample (calendar_date, ts timestamptz, level smallint, PK(calendar_date, ts))`, backfilled
    from `body_battery.raw->bodyBatteryValuesArray`.
  - The upsert paths must populate these columns from now on: domain record fields plus adapter mapping.
- No change to the sync, the Garmin client or the deviations.

### 4. REST contract (fixed; changes go through the architect and are announced to both leads)

`GET /api/dashboard?date=YYYY-MM-DD`
- `date` is optional. It defaults to today in `garmincoach.sync.zone`.
- `400` ProblemDetail `code: INVALID_DATE` when the date is not ISO, or is after today.
- A day without data is still `200`: values are null and readiness is `INSUFFICIENT_DATA`. There is no 404.
- The `/api` security filter from ADR 0002 applies (GET only, so no Origin is needed).

Response shape (all numbers are JSON numbers):
```jsonc
{
  "date": "2026-11-19",
  "lastSyncedAt": "2026-11-19T07:31:02Z",        // finishedAt of the latest SUCCEEDED/PARTIAL sync run; null if none
  "readiness": {
    "status": "OK",                               // OK | INSUFFICIENT_DATA
    "score": 78,                                  // int 0..100 | null
    "band": "READY",                              // READY | MODERATE | TAKE_IT_EASY | null
    "coverage": 1.0,                              // 0..1, 2 decimals
    "factors": [                                  // always 5, in this order: SLEEP, HRV, RESTING_HR, BODY_BATTERY, LOAD
      { "key": "SLEEP", "status": "OK", "missingReason": null,
        "weight": 0.30, "effectiveWeight": 0.30,
        "value": 82, "unit": "score", "reference": null,
        "subScore": 82.0, "contribution": 24.6 }   // subScore: number, 1 decimal (R3)
      // HRV:          unit "ms",    reference {"lowUpper":45,"balancedLow":52,"balancedUpper":71}
      // RESTING_HR:   unit "bpm",   reference {"baseline7d":49.4}
      // BODY_BATTERY: unit "level", reference null
      // LOAD:         unit "ratio", reference {"acute7d":412.0,"chronic28dWeekly":380.5,"safeMax":1.3}
      // MISSING factor: "status":"MISSING","missingReason":"NO_DATA"|"BASELINE_NOT_READY"|"NOT_ENOUGH_HISTORY",
      //                 value/subScore/contribution null, effectiveWeight 0
    ]
  },
  "sleep": {
    "score":    { /* Metric, unit "score" */ },
    "duration": { /* Metric, unit "seconds" */ },
    "qualifier": "GOOD",                          // EXCELLENT | GOOD | FAIR | POOR | null
    "stages": { "deepSeconds": 5400, "lightSeconds": 14400, "remSeconds": 6000, "awakeSeconds": 900 },  // each nullable
    "needMinutes": { "actual": 495, "baseline": 510 }                                                  // each nullable
  },
  "hrv": {
    "lastNight": { /* Metric, unit "ms" */ },
    "weeklyAvg": 61,                              // int | null
    "status": "BALANCED",                         // POOR | LOW | UNBALANCED | BALANCED | NONE | null
    "band": { "lowUpper": 45, "balancedLow": 52, "balancedUpper": 71 }   // each nullable
  },
  "bodyBattery": {
    "atWake": { /* Metric, unit "level" */ },
    "charged": 62, "drained": 55, "highest": 88, "lowest": 21           // each int | null
  },
  "restingHeartRate": { /* Metric, unit "bpm"; its baseline7d is "the 7-day average" */ },
  "stress": {
    "average": { /* Metric, unit "level" */ },
    "max": 87,                                                            // int | null
    "durations": { "restSeconds": 30000, "lowSeconds": 12000, "mediumSeconds": 4000, "highSeconds": 900 }  // each nullable
  },
  "activity": {
    "steps": { /* Metric, unit "steps" */ },
    "stepGoal": 8000,                                                     // int | null
    "intensityMinutes": { /* Metric, unit "minutes" (moderate + 2*vigorous) */ },
    "intensityMinutesBreakdown": { "moderate": 20, "vigorous": 15, "goal": 150 }   // each nullable; goal is weekly
  },
  "load": { "acute7d": 412.0, "chronic28dWeekly": 380.5, "ratio": 1.08 }  // acute7d/chronic28dWeekly always numbers; ratio nullable (R6, R7)
}
```

`Metric` (used for every `/* Metric */` above):
```jsonc
{
  "value": 82,                                   // number | null (ints for score/bpm/level/steps/minutes/seconds/ms)
  "unit": "score",
  "baseline7d":  { "mean": 78.4, "sampleDays": 7,  "valid": true },   // mean null when invalid; 1 decimal
  "baseline28d": { "mean": 76.9, "sampleDays": 27, "valid": true, "sd": 4.2 },   // sd: sample SD (n-1), 1 decimal; null when invalid (P1, 2026-11-19)
  "deltaVs7d": 3.6,                              // value - baseline7d.mean, 1 decimal | null
  "last7Days": [                                 // exactly 7 entries, oldest first, the last one is `date`
    { "date": "2026-11-13", "value": 74 }, /* ... */ { "date": "2026-11-19", "value": 82 }   // value nullable
  ]
}
```

- **Factor `reference`** (clarified 2026-11-19): `null` whenever the factor is `MISSING`. For an `OK` factor:
  - `SLEEP` and `BODY_BATTERY`: always `null`.
  - `HRV`, `RESTING_HR` and `LOAD`: the object shown above, with **all members non-null**.
- **Enums** (clarified 2026-11-19):
  - Closed sets, defined by us: `unit` (`score`, `ms`, `bpm`, `level`, `ratio`, `seconds`, `steps`, `minutes`),
    factor `key`, factor `status`, `missingReason`, `readiness.status` and `band`.
  - Open sets, passed through from Garmin: `sleep.qualifier` and `hrv.status`. Garmin may add values, so clients
    render unknown values as text.
- **Rounding:** means, deltas and contributions have 1 decimal; `coverage` and `effectiveWeight` have 2 decimals;
  `score` is an int.
- **Field order is not significant.** Unknown fields must be ignored by the frontend, so new fields can be added
  without breaking it.

### 4a. Rulings (2026-11-19, backend-lead R1–R12, all accepted)
| # | Ruling |
|---|---|
| R1 | Rounding mode is HALF_UP everywhere. |
| R2 | `contribution = round1(effectiveWeight * subScore)`, using the unrounded inputs. `score = round(sum of the rounded contributions)`, so the factors shown add up to the score. |
| R3 | `subScore` is a JSON number with 1 decimal, not an int. HRV and RESTING_HR give fractions. |
| R4 | Deltas, including the RESTING_HR delta, use the unrounded baseline mean. Only output values are rounded. |
| R5 | HRV value null -> `NO_DATA`. Otherwise, any of these -> `BASELINE_NOT_READY` with `reference` null: `lowUpper`, `balancedLow` or `balancedUpper` is null (`balancedUpper` added 2026-11-19, so an OK factor's reference stays all non-null; 0 such rows in real data), the band is degenerate (`lowUpper >= balancedLow`), or `lowUpper <= 0`. Values above `balancedUpper` score 100, because `balancedUpper` isn't used. |
| R6 | "First stored day" is the earliest `calendar_date` across `daily_summary`, `sleep`, `hrv` and `body_battery`. LOAD has enough history when `D - first >= 27`. Checks run in this order: `NOT_ENOUGH_HISTORY`, then `chronic28dWeekly == 0` -> `NO_DATA`. A null `training_load` is skipped. **`load.acute7d` and `load.chronic28dWeekly` are always numbers (0.0 when there are no activities). Only `load.ratio` is nullable.** The LOAD `reference` follows ADR §4 (null when the factor is MISSING). |
| R7 | `load.ratio`, and the LOAD factor `value`, have **2 decimals**. `acute7d` and `chronic28dWeekly` have 1 decimal. The sub-score uses the unrounded ratio. |
| R8 | Intensity total is null if `moderate` or `vigorous` is null. |
| R9 | The Body Battery-at-wake candidates are all samples with ts in `[wake-30m, wake+60m]`, inclusive. Wake is that day's `sleep_end`. No sleep row -> null. |
| R10 | Coverage is computed in exact hundredths, so 0.60 counts as sufficient. `effectiveWeight` has 2 decimals. |
| R11 | missingReason order: value null -> `NO_DATA`, then reference invalid -> `BASELINE_NOT_READY` (LOAD: see R6). For RESTING_HR, fewer than 4 baseline days -> `BASELINE_NOT_READY`. |
| R12 | `lastSyncedAt` = max(`finished_at`) over runs that are SUCCEEDED or PARTIAL. "After today" for `INVALID_DATE` is judged in `garmincoach.sync.zone`. Malformed dates, and dates before 2000-01-01 (no Garmin data, and outside what we compute windows for), -> `400 INVALID_DATE`. |

### 5. Frontend (frontend-lead)
- A new home view at `/`, the dashboard.
  - It contains: the readiness card with its band and a per-factor contribution bar; tiles for sleep, HRV, Body
    Battery, resting HR, stress and activity, each with its value, the delta against the 7-day baseline, and a
    `last7Days` sparkline; and a date picker with previous/next day.
  - The Level 1 status and Garmin connection page moves to `/settings`, with a link to it from the header.
- Handle every state: loading, `INSUFFICIENT_DATA`, null values (shown as an em dash), an invalid baseline ("building
  baseline: n/4 days"), and backend unreachable.
- **The current day is incomplete** (amended 2026-11-19, the user's choice (b) with fallback (a)). Garmin has no
  intraday series for steps, intensity minutes or average stress, and Body Battery has only 6 samples a day. So for
  these four, on the server's "today" (`date` equal to the no-param response's `date`), the UI:
  - labels the value "so far today";
  - shows NO better/worse verdict, and no green or red colour;
  - may show the 7-day average as neutral context.

  The four are `activity.steps`, `activity.intensityMinutes`, `stress.average` and `bodyBattery.charged`/`drained`.
  The readiness inputs and sleep, HRV, resting HR and Body Battery at wake are complete by morning, so they are
  judged normally. A real time-of-day comparison (b') would need self-collected sync snapshots. It is a possible
  follow-up deliverable, and the user decides.
- **Cumulative metrics are never judged** (amended 2026-11-19, design ruling U8). Steps, intensity minutes, average
  stress and Body Battery charged/drained show the signed difference to the 7-day average in neutral words, with no
  better/worse colour or verdict, **on every day**. For an athlete with rest days, the direction of these metrics
  doesn't reliably mean better or worse. Green and red stay on the readiness band and on the recovery metrics (sleep,
  HRV, resting HR, Body Battery at wake).
- **Recovery verdict margin = personal variability** (P1, 2026-11-19, user's choice; supersedes the fixed margins
  below as the primary rule). For each recovery metric the margin is `baseline28d.sd`: the **sample** SD (n-1) of that
  metric's values over the same 28-day window `[D-28, D-1]`. It's valid with ≥14 values, the same rule as
  `baseline28d`. It's computed in core next to the baselines and serialised with 1 decimal. The frontend judges when
  `|deltaVs7d| ≥ sd`. If `sd` is null (fewer than 14 days), **or ≤ 0 / not a number** (R22: a tiny
  real SD rounds to 0.0, and margin 0 would judge every non-zero delta), it falls back to the fixed margins below. The HRV
  balanced-band rule (P2) applies first.
  - Evidence: main's count on real data, 62 days, counts only.
    - Fixed margins: 1.7 strain signs a day, 21 clean days.
    - Larger fixed margins: 1.3 a day, 28 clean days.
    - 1 SD: 1.1 a day, 34 clean days.
    - Days with 4-5 signs only dropped from 9 to 7, so real dips stay visible.
  - Tests: just under, exactly at and just over 1 SD; the fallback when `sd` is null; `sd` with fewer than 14 days
    is null.
- **Recovery verdicts need a minimum difference** (amended 2026-11-19, the user's choice on R16; since P1 this is the
  FALLBACK used when `baseline28d.sd` is null). Sleep score, sleep
  duration, HRV, resting HR and Body Battery at wake are only judged better or worse, with colour plus a valence word,
  when |value - 7-day average| is at least the metric's margin:

  | Metric | Margin |
  |---|---|
  | sleep score | 2 points |
  | sleep duration | 20 min |
  | HRV | 3 ms |
  | resting HR | 2 bpm |
  | Body Battery at wake | 5 |

  Below the margin, the row reads "In line with your 7-day average (…)", with no colour and no verdict. The margins
  are frontend constants in one place, tunable later. The API is unchanged (`deltaVs7d` is still returned exactly).
- **HRV row vs. its readiness factor** (P2, 2026-11-19). If last night's HRV lies inside Garmin's balanced band
  `[balancedLow, balancedUpper]`, the HRV row has no strain or good colour or valence, whatever its difference to the
  7-day average. It reads "… your 7-day average, within your balanced range". The readiness factor uses Garmin's band
  (R5), so the row must not contradict a full-marks factor. Outside the band, the R16 margin rule applies.
- **Copy is owned by the design direction** (`docs/design/direction.md`, rulings C1–C15). Wording given in this ADR,
  such as "building baseline: n/4 days", is illustrative. The data rules it describes stay binding: validity
  thresholds, which metrics are judged, and "so far today" on the current day.
- The charting library is the frontend-lead's choice, with a reason given in its hand-back. The default is plain
  SVG, because there are only 7 points.

## Consequences
- The readiness score is ours. It is transparent, and comparable with how the user feels, which is the Phase 2
  check-in. It is not Garmin's Training Readiness.
- The weights and formulas sit in one place in core and can be tuned. Changing them changes the history shown, which
  is acceptable because readiness is computed on read.
- The dashboard is one request per day viewed. That is cheap at single-user scale.
