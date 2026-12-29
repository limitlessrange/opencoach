# ADR 0007: Workout response view

- Status: accepted
- Date: 2026-11-19
- Owners: architect (this ADR, REST contract); backend-lead (core, app, stub); frontend-lead (pages)
- Spec: `agent-os/specs/2026-11-19-1600-workout-response-view/` (`shape.md` = the user's decisions)

## Context
Roadmap 1.3: per workout, answer "how did my body respond?". Everything is already synced: `activity` (summary +
detail columns), `activity_heart_rate_sample`, `heart_rate_zones`, and the ADR 0004 dashboard inputs. No new Garmin
endpoint, no Garmin client change. No Flyway migration is expected; if one turns out to be needed it is `V6`, and main
applies it to the real DB.

## Decisions

### 1. Definitions (core, pure functions in `core/workout/`)
All calendar dates are local to `garmincoach.sync.zone`. Garmin keys sleep, HRV and resting HR on the **wake date**,
so "night N" and "morning N" are one unit, keyed by the morning's date `M`.
- **Activity end** = `start_time + duration_seconds`. If `duration_seconds` is null, end = the last HR sample's `ts`;
  if there are none, end = `start_time`.
- **Morning 1 (`M1`).** Let `E` = the end's local date. If a sleep row for `E` exists with `sleep_end > end` (the
  session ended before that night's wake, e.g. after midnight), `M1 = E`. Otherwise `M1 = E + 1`.
  (This replaces the plan's "same day for morning sessions": a morning session's same-date sleep is the night
  *before* it.)
- **Morning 2** `M2 = M1 + 1`.
- **Wake(M)** = `sleep_end` of the sleep row for `M`; if there is no row or it is null, `M` at 12:00 local.
- **Window** = `[end, Wake(M2))`.
- **Overlap** = any other activity whose `start_time` lies in the window. It is `beforeMorning: 1` when its start is
  before `Wake(M1)`, else `2`. Overlaps are always returned, never used to hide data.
- **Per-morning response** = `DashboardService.dashboard(M)` (ADR 0004), reused, not re-implemented: readiness
  (status/score/band), sleep score, sleep duration, HRV last night (+ Garmin's band), resting HR, Body Battery at
  wake, each a full ADR 0004 `Metric` (baselines, `baseline28d.sd`, `deltaVs7d`, `last7Days`). A morning whose date is
  after today is `NOT_YET` and carries no dashboard values.
- **Recovery HR.**
  - `garminRecoveryHeartRate` = column `recovery_heart_rate` (Garmin, passed through).
  - `drop60s` / `drop120s` from `activity_heart_rate_sample`: `hrAtEnd` = the last sample with `ts <= end`;
    `hrAt(+s)` = the first sample with `ts >= end + s`, only if `ts <= end + s + 15 s`. `drop = hrAtEnd - hrAt(+s)`
    (positive = HR fell). Null when either sample is missing; usually null, because the FIT series stops at the stop.
- **HR zones.** Floors from `heart_rate_zones`: the row whose `sport` equals `upper(type_key)`, else `DEFAULT`, else
  null. This is the *current* zone configuration (no history is stored); the response says which `sport` row it used.
- **Downsampling** (server-side). `n <= 300` samples: all of them. Otherwise split `[first ts, last ts]` into 300
  equal time buckets; each non-empty bucket gives one point: `t` = offset in seconds of its first sample from
  `start_time`, `bpm` = the bucket's mean, rounded HALF_UP. Empty buckets give no point (gaps stay visible).
- **Comparison.** The current session plus up to 9 earlier sessions (`start_time` before the current one) with the
  same `type_key`, oldest first, so ≤ 10 entries. `typical` = the mean over the *other* entries (current excluded) of
  each field, each mean over the entries that have a value; a field's mean is null when fewer than 3 entries have it.
  Each entry's `nextMorning` is its own `M1` readiness (`NOT_YET` rules apply).
- **Rounding:** HALF_UP (ADR 0004 R1). Training effect 1 decimal, means 1 decimal, bpm and seconds ints.

### 2. Data access
- Reads go through ports in `core/port/` (`OverviewQueries` and/or a new `WorkoutQueries`): activity by id, activities
  by type before a start, activities starting in an instant range, HR samples, zone floors, sleep end per date. The
  adapter does SQL only; core does the window, overlap, drop, downsampling and comparison logic.
- `WorkoutResponseService` (core, no Spring) gets `DashboardService` injected for the mornings.
- The web layer has its own DTOs (`WorkoutResponse.kt` next to `DashboardResponse.kt`); core types never leak.

### 3. REST contract (fixed; changes go through the architect and are announced to both leads)
The `/api` filter from ADR 0002 applies (GET only). Field order is not significant; the frontend ignores unknown
fields. `typeKey`, `trainingEffectLabel` are open Garmin strings: render unknown values as text (`formatCode`).

#### `GET /api/workouts?type=&before=&limit=`
- `type`: exact `type_key`, optional; an unknown type gives an empty list (200).
- `before`: ISO-8601 instant, exclusive upper bound on `startTime`, optional (paging cursor).
- `limit`: 1..100, default 30.
- `400` ProblemDetail `code: INVALID_PARAMETER` for a malformed `before` or an out-of-range `limit`.
```jsonc
{
  "workouts": [                                   // newest first
    { "id": 1234567890, "name": "Basketball", "typeKey": "basketball",
      "startTime": "2026-11-18T18:05:00Z", "startTimeLocal": "2026-11-18T19:05:00",
      "durationSeconds": 5400, "distanceMeters": null,
      "averageHeartRate": 142, "maxHeartRate": 181,
      "aerobicTrainingEffect": 3.4, "anaerobicTrainingEffect": 1.9, "trainingEffectLabel": "TEMPO",
      "trainingLoad": 168.0, "hasHeartRate": true }  // all nullable except id, startTime, hasHeartRate; ints for bpm/seconds/meters
  ],
  "nextBefore": "2026-10-02T06:30:00Z",           // startTime of the last item when more exist, else null
  "types": [ { "typeKey": "running", "count": 33 }, { "typeKey": "strength_training", "count": 28 } ]  // all time, count desc
}
```
`WorkoutSummary` = one element of `workouts` above. `typeKey` may be null (rendered "Other").

#### `GET /api/workouts/{id}`
- `404` ProblemDetail `code: WORKOUT_NOT_FOUND` for an unknown id; `400 INVALID_PARAMETER` for a non-numeric id.
```jsonc
{
  "workout": { /* WorkoutSummary */,
    "endTime": "2026-11-18T19:35:00Z", "calories": 820,
    "bodyBatteryDifference": -18 },               // ints | null
  "heartRate": {
    "points": [ { "t": 0, "bpm": 96 }, { "t": 18, "bpm": 104 } ],   // ≤ 300, t = seconds from startTime; [] when no series
    "sampleCount": 5312,                          // raw samples stored
    "zones": { "sport": "DEFAULT", "floors": [98, 118, 137, 157, 176] },  // null when no zone row; floors[i] nullable
    "timeInZoneSeconds": [600, 1500, 1800, 1200, 300]   // zones 1..5, each int | null; whole array null when absent
  },
  "recovery": { "garminRecoveryHeartRate": 31, "drop60s": null, "drop120s": null },  // ints | null
  "response": {
    "window": { "start": "2026-11-18T19:35:00Z", "end": "2026-11-20T06:12:00Z" },
    "mornings": [                                 // always exactly 2: index 0 = morning 1, index 1 = morning 2
      { "index": 1, "date": "2026-11-19",
        "status": "OK",                           // OK | NOT_YET (date after today: every field below is null)
        "readiness": { "status": "OK", "score": 71, "band": "MODERATE" },   // ADR 0004 shapes; status INSUFFICIENT_DATA allowed
        "sleepScore": { /* Metric */ }, "sleepDuration": { /* Metric */ },
        "hrv": { /* Metric */ }, "hrvBand": { "lowUpper": 45, "balancedLow": 52, "balancedUpper": 71 },  // band members nullable
        "restingHeartRate": { /* Metric */ }, "bodyBatteryAtWake": { /* Metric */ },
        "overlaps": [                             // morning 1: start in [end, Wake(M1)); morning 2: [Wake(M1), Wake(M2))
          { "id": 1234567999, "typeKey": "strength_training", "name": "Strength",
            "startTime": "2026-11-19T07:00:00Z", "startTimeLocal": "2026-11-19T08:00:00" } ] }
    ]
  },
  "comparison": {
    "typeKey": "basketball",
    "sessions": [                                 // ≤ 10, oldest first, the current one has "current": true
      { "id": 1234567001, "startTimeLocal": "2026-09-02T19:00:00", "current": false,
        "durationSeconds": 5100, "averageHeartRate": 139, "maxHeartRate": 178,
        "timeInZoneSeconds": [700, 1400, 1700, 1000, 300],
        "aerobicTrainingEffect": 3.1, "anaerobicTrainingEffect": 1.6, "trainingLoad": 150.0,
        "nextMorning": { "date": "2026-09-03", "status": "OK", "readinessScore": 74, "readinessBand": "MODERATE" } }
    ],
    "typical": { "durationSeconds": 5000.0, "averageHeartRate": 140.2, "maxHeartRate": 179.0,
                 "aerobicTrainingEffect": 3.2, "anaerobicTrainingEffect": 1.7, "trainingLoad": 155.3,
                 "nextMorningReadinessScore": 73.5 }   // each 1 decimal | null (< 3 other values); null when typeKey null
  }
}
```
- `Metric`, `readiness.band`/`status` and units are exactly ADR 0004 §4; the frontend reuses the dashboard's
  verdict/margin logic (P1/R22/P2) through one shared helper.
- A `NOT_YET` morning: `readiness`, the metrics and `hrvBand` are null; `overlaps` is still filled.
- `comparison.sessions` with a null `typeKey`: only the current session.

#### Day link: additive field on `GET /api/dashboard`
```jsonc
"workouts": [ { "id": 1234567890, "typeKey": "basketball", "name": "Basketball",
                "startTimeLocal": "2026-11-18T19:05:00", "durationSeconds": 5400 } ]   // start_time_local on `date`, oldest first; [] when none
```
Chosen over a date filter on the list: one request, no second loading state on the dashboard, and ADR 0004 allows
additive fields. Assembled in the web layer from a query port; `Dashboard` in core is unchanged.

### 4. Stub (ADR 0006, backend-lead)
The default scenario must contain, with HR samples: one `type_key` with ≥ 10 sessions; one session with another
session inside its window (overlap before morning 2 at least); one session ending after midnight (`M1 = E`); one
session whose HR series runs ≥ 2 min past the end (drops non-null); a `heart_rate_zones` `DEFAULT` row. Data stays
relative to today, so a session from yesterday evening shows morning 2 as `NOT_YET`.

### 5. Frontend (frontend-lead)
- `/workouts`: list with a type filter (from `types`), paging by `nextBefore`. `/workouts/[id]`: in this order the
  response (morning 1, morning 2, overlap notes in plain words: "You also did Strength on Wed"), HR over time with
  zone floors and time-in-zone, intensity facts (TE, load, Body Battery difference, recovery HR), the comparison
  with a small trend. Dashboard: links to that day's `workouts`.
- Morning edition look (docs/design/direction.md), 360 / 1440 / 3440; every state: loading, 404, no HR series,
  `NOT_YET`, null values (em dash), invalid baselines, backend unreachable.

## Rulings
| # | Ruling |
|---|---|
| W1 | `types[].typeKey` is never null: `types` lists only non-null `type_key` values. Workouts with a null `typeKey` appear only in the unfiltered list (rendered "Other"); there is no filter for them. (frontend-lead question, 2026-11-19) |
| W2 | `typical` is the mean of the UNROUNDED values, then rounded to 1 decimal (ADR 0004 R4 spirit). It may differ by 0.1 from a mean of the rounded ints shown in `sessions`; that is accepted. |
| W3 | `nextBefore` is an OPAQUE cursor string (e.g. `<instant>_<id>`); clients pass it back verbatim as `before`. Order is `start_time DESC, activity_id DESC`, so rows sharing a start time (multisport parent/legs) are never skipped. `before` also still accepts a bare ISO instant. Malformed -> `400 INVALID_PARAMETER`. |
| W4 | Stub rows for days -2 (after-midnight ride) and -1 (basketball with HR tail) are in ADR 0006 §2. The stub dashboard numbers for those days changed: docs or screenshots quoting the old values are updated, not the stub. |
| W5 | Frontend test verification under machine load (frontend-lead evidence 2026-11-20: 3/20 full runs failed at load 12-25 on 12 cores, a different set each run, all timeouts incl. pure-logic files; raising timeouts/capping workers changed nothing). A verification run counts only when `uptime` load (1 min) is below the core count at the start, the load is recorded with the result, and the run is fully green with the default config. A TIMEOUT failure under higher load is re-run on a quiet machine; an assertion failure is never excused by load and is a flake to fix (verification.md). Candidate for verification.md in retro 007. |
| W6 | An empty `?type=` means no filter (same as omitting it), not "type equals empty string". (final review nit) |
| W7 | Contract, additive (U10, user request 2026-11-20): `response.before = { "date": "<M1 - 1>", "readiness": { "status", "score", "band" } }`, the readiness of the morning BEFORE the session (`DashboardService.dashboard(M1 - 1)`), the starting point. Always present; `readiness` null only when that date is after today (cannot happen in practice). |
| W8 | Copy (U10). Morning headings: "Morning after (<Sat 21 Nov>)" and "Two mornings after (<Sun 22 Nov>)". One intro line above them: "How your body recovered over the 48 hours after this session." `NOT_YET`: never an empty block. Both mornings `NOT_YET` -> ONE line "Your recovery appears here tomorrow morning, after your watch syncs." plus the starting point from W7 ("Before the session: readiness 71, Moderate"). Only morning 2 `NOT_YET` -> morning 1 as normal, morning 2 as one line "Two mornings after (<date>): appears tomorrow morning, after your watch syncs." Elsewhere showing the starting point is the designer's call. Wording within these meanings: designer. |
| W8a | Copy amendment (design review, 2026-11-20), supersedes the matching W8 strings: intro "How your body responds in the two mornings after this session." A NOT_YET morning can be today's not-yet-synced morning, so never say "tomorrow": both `NOT_YET` -> "Your recovery appears here after your watch syncs on <Fri 20 Nov>." (date of morning 1); morning 2 only -> "Two mornings after (<date>): appears after your watch syncs that morning." The both-`NOT_YET` block keeps a heading (h2, e.g. "The mornings after") for screen readers. Layout at >= 64rem: a compact morning 2 sits beside morning 1 (column 2, top), never as a full-width row below it. |
| W9 | `trainingEffectLabel` and `typeKey` display: acronyms keep their case: `VO2MAX` / `Vo2max` -> "VO2 max" (in `formatCode`, one place, with a test). |
| W10 | Frontend types follow §3 nullability exactly: `comparison.typical` nullable, `DayWorkout.startTimeLocal` nullable; contract fixtures include the null branches (`typical: null`, `NOT_YET` mornings, `zones: null`, `timeInZoneSeconds: null`). (final review must-fix + should-fix) |

## Consequences
- Every detail request computes up to 12 dashboards (2 mornings + ≤ 10 comparison mornings). Fine at single-user
  scale; the backend may batch the reads, the numbers must not change.
- Zone floors are today's configuration; an old session is drawn against current zones.
- No storage, no migration: everything is computed on read, so tuning the ADR 0004 scoring changes past responses too.
