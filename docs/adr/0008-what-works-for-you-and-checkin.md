# ADR 0008: What works for you (effect cards) + morning check-in

- Status: accepted
- Date: 2026-11-20
- Owners: architect (this ADR, REST contract); backend-lead (core, app, V6, stub); frontend-lead (dashboard, `/insights`)
- Spec: `agent-os/specs/2026-11-20-1300-what-works-for-you/` (`shape.md` = the user's decisions)

## Context
Level 4 turns the per-session response of ADR 0007 into ranked personal effects ("what works for you"), and starts
collecting a subjective morning rating next to Garmin's readiness. No new Garmin endpoint, no Garmin client change.
One migration, `V6__morning_checkin.sql`; main applies it to the real DB by restarting the user's backend.

## Decisions

### 1. Effect definitions (core, pure, `core/insights/`)
All dates are local to `garmincoach.sync.zone`; "today" = `LocalDate.now(clock.withZone(zone))`.

**Metrics** (enum `EffectMetric`, this order everywhere): `HRV` (last night, ms), `RESTING_HR` (bpm),
`SLEEP_SCORE` (score), `SLEEP_DURATION` (seconds), `BODY_BATTERY_AT_WAKE` (level). These are exactly the ADR 0004
`Metric`s of `dashboard(M)`. Better direction: up for all, except `RESTING_HR` (down is better).
Readiness is NOT an effect metric (ruling I1).

**Per-session, per-morning value.** For a session and a morning `M` (ADR 0007 §1 `M1`/`M2`, `firstMorning`, `wake`):
- `delta` = `dashboard(M).<metric>.deltaVs7d`, UNROUNDED (ADR 0004 R4). Null when the value or the 7-day baseline is
  missing: the session then does not count for that metric at that morning.
- `margin` = `baseline28d.sd` (unrounded) when valid and `> 0`; else the ADR 0004 fixed margin (R22 fallback):
  HRV 3 ms, resting HR 2 bpm, sleep score 2, sleep duration 1200 s, Body Battery at wake 5.
- `z` = `delta / margin` ("units of your normal variation", the same yardstick as the dashboard verdicts).
- The numbers must equal what `DashboardService.dashboard(M)` computes (same `Baselines`), but the service must NOT
  call `dashboard()` per session: read the daily series once per request and compute in memory (ruling I9).

**Eligibility.** A session (an `activity` with a non-null `type_key`) is eligible for a morning-1 effect when
`M1 <= today` and NO other activity starts in `[end, Wake(M1))` (ADR 0007 overlap before morning 1). For a
morning-2 effect (RECOVERY only) the whole window `[end, Wake(M2))` must be free and `M2 <= today`. Excluded sessions
are counted per card (`excludedOverlap`), never silently dropped. Sessions with a null `type_key` are ignored.

**Aggregate (`MetricEffect`)** over a set of eligible sessions, per metric: `sampleSize` = sessions with a non-null
`delta`; when `sampleSize >= MIN_SESSIONS (5)`: `delta` = mean of the deltas, `effectSd` = mean of the `z`s,
`sameDirection` = sessions whose `z` has the sign of `effectSd` (0 counts as neither); else all three null.
Means of unrounded values, output rounded HALF_UP: `delta` and `effectSd` 1 decimal.

**Clear vs. small.** An effect is CLEAR when `|effectSd| >= 0.5`, else SMALL (ruling I3). `valence` = `BETTER` or
`WORSE` by the metric's better direction, only for a CLEAR effect, else null.

**Card kinds** (one card per kind and `type_key`; `groups` as listed; headline rules below):

| Kind | Groups (key: sessions) | Listed when | OK when | Headline metric |
|---|---|---|---|---|
| `TYPE` | `ALL`: eligible sessions, at `M1` | ≥ 1 eligible session | some metric `sampleSize >= 5` | largest `\|effectSd\|` in `ALL` |
| `RECOVERY` | `MORNING_1`, `MORNING_2`: the SAME sessions (eligible for morning 2), at `M1` / `M2` | ≥ 1 such session | some metric `>= 5` in both groups | the WORST metric at `MORNING_1` (lowest valence-signed `effectSd`) |
| `TIME_OF_DAY` | `MORNING`: eligible, local start `< 12:00`; `EVENING`: local start `>= 17:00` (12:00–16:59 in neither) | ≥ 1 in each group | some metric `>= 5` in both groups | largest `\|EVENING.effectSd − MORNING.effectSd\|` |
| `BACK_TO_BACK` | `BACK_TO_BACK`: eligible sessions with a session of the same type starting the previous local date; `SINGLE`: the other eligible sessions | ≥ 1 in `BACK_TO_BACK` | some metric `>= 5` in `BACK_TO_BACK` | largest `\|effectSd\|` in `BACK_TO_BACK` |

Local start time/date = `start_time` in `garmincoach.sync.zone`. Ties on the headline metric: `EffectMetric` order.
Only metrics that meet the "OK when" sample rule compete for the headline.

**Headline** `{ metric, delta, effectSd, valence }`:
- `TYPE`, `BACK_TO_BACK`: the headline metric's `MetricEffect` of `ALL` / `BACK_TO_BACK`.
- `RECOVERY`: its `MORNING_1` effect, plus `recoveredBy`: a metric is "below normal" at a morning when its effect is
  CLEAR and `WORSE`. `MORNING_1` = no metric below normal at morning 1 ("no dip"); `MORNING_2` = some below at
  morning 1, none at morning 2 ("back to normal after 2 nights"); `NOT_WITHIN_2` = still some below at morning 2.
  The card's `strength` is `SMALL` when `recoveredBy = MORNING_1`, else `CLEAR`.
- `TIME_OF_DAY`: `delta` = `EVENING.delta − MORNING.delta`, `effectSd` = `EVENING.effectSd − MORNING.effectSd`
  (difference of the unrounded means, then rounded); `valence` for evening vs. morning.

**Card status.** `OK` when the "OK when" rule holds, else `NOT_ENOUGH_DATA` (`headline`, `strength` null).
`sampleSize`: OK = the headline metric's `sampleSize` (the smaller group for `TIME_OF_DAY`/`RECOVERY`);
NOT_ENOUGH_DATA = the largest per-metric `sampleSize` reached (smaller group for two-group kinds), for "3 of 5".

**Ranking** (`/api/insights` order): `OK`+`CLEAR` by `|headline.effectSd|` desc, then `sampleSize` desc, then kind
order (`TYPE, RECOVERY, TIME_OF_DAY, BACK_TO_BACK`), then `typeKey` asc; then `OK`+`SMALL` in the same order; then
`NOT_ENOUGH_DATA` by `sampleSize` desc, kind, `typeKey`.

**Dashboard top 3**: from the ranked `OK`+`CLEAR` cards, first pass takes cards whose `typeKey` is not yet taken,
second pass fills up in rank order; at most 3 (ruling I4). `[]` when none.

### 2. Wording (deterministic; frontend renders from the structured fields; design owns exact copy within these meanings)
Type names via `formatCode` (W9). `{delta}` with the metric's unit and sign; `{sd}` as "× your usual swing" or as the
designer words it; never "causes", always "after" / "in your data".
- `TYPE` CLEAR: "After {Type}: {metric} {delta} the next morning ({sd}), {n} sessions."
- `TYPE` SMALL: "After {Type}: {metric} not clearly different the next morning ({n} sessions)." (V5-3 Step 3, 2026-12-09:
  the sentence names its metric, because metrics now share three tones and the mark alone no longer tells them apart.)
- `RECOVERY`: `MORNING_1` "After {Type}: no dip the morning after ({n} sessions)."; `MORNING_2` "After {Type}:
  {metric} back to your normal after 2 nights."; `NOT_WITHIN_2` "After {Type}: {metric} still below your normal two
  mornings after."
- `TIME_OF_DAY`: "{Type} in the evening: {metric} {delta} the next morning compared with morning sessions ({nE}
  evening, {nM} morning)."
- `BACK_TO_BACK`: "Two {Type} days in a row: {metric} {delta} the next morning ({n} times)." plus, when
  `SINGLE` has `>= 5` for that metric, "After a single day: {delta}."
- `NOT_ENOUGH_DATA`: "{Type}{kind phrase}: not enough data yet ({n} of 5)." Two-group kinds name the short group.
- `excludedOverlap > 0`: secondary line "{k} sessions left out: another session followed before the next morning."
- Page footer, once: "Patterns in your own data, not medical advice."

### 3. Morning check-in (V6)
```sql
-- V6__morning_checkin.sql
CREATE TABLE morning_checkin (
    calendar_date date        PRIMARY KEY,
    energy        smallint    NOT NULL CHECK (energy BETWEEN 1 AND 5),
    soreness      smallint    NOT NULL CHECK (soreness BETWEEN 1 AND 5),
    areas         text[]      NOT NULL DEFAULT '{}' CHECK (areas <@ ARRAY['NECK','SHOULDERS','ARMS','UPPER_BACK',
                  'LOWER_BACK','HIPS','THIGHS','KNEES','CALVES','ANKLES_FEET']::text[]),
    created_at    timestamptz NOT NULL,
    updated_at    timestamptz NOT NULL
);
```
- Not a Garmin record: no `raw` column. Upsert `ON CONFLICT (calendar_date) DO UPDATE` (energy, soreness, areas,
  updated_at; `created_at` kept). Timestamps from the injected `Clock`.
- Scales: energy 1 = very low … 5 = very high; soreness 1 = none … 5 = very sore. Areas are optional (`[]`).
- Area enum (`BodyArea`, this order): `NECK, SHOULDERS, ARMS, UPPER_BACK, LOWER_BACK, HIPS, THIGHS, KNEES, CALVES,
  ANKLES_FEET`. Stored and returned unique, in enum order.
- Only today can be written: the endpoint has no date parameter; "today" is computed server-side at request time.
  No back-fill, no delete. Check-ins are not used by the effect cards in this level.
- Port: `CheckinRepository` (write + read by date/range) in `core/port/`; reads for the API through `OverviewQueries`
  or the port's read method, backend-lead's choice within the module rules.

**You vs. Garmin** (`agreement` per day): energy tier 1–2 = LOW, 3 = MID, 4–5 = HIGH; readiness band
`TAKE_IT_EASY` = LOW, `MODERATE` = MID, `READY` = HIGH. Same tier `SAME`; yours higher `YOU_HIGHER`; lower
`YOU_LOWER`; null when there is no check-in or no readiness band.
Copy: `YOU_HIGHER` "you feel better than Garmin thinks"; `YOU_LOWER` "you feel worse than Garmin thinks"; `SAME`
"you and Garmin agree". Agreement statistics: later (about 20 entries).

### 4. REST contract (fixed; changes go through the architect and are announced to both leads)
ADR 0002 §6 applies: PUT needs an allowed `Origin` and `Content-Type: application/json` (else 403 / 415). Field order
is not significant; the frontend ignores unknown fields. `typeKey` is an open Garmin string (`formatCode`).

#### `GET /api/insights`
```jsonc
{
  "asOf": "2026-11-20",                 // today
  "minSessions": 5,
  "cards": [                            // ranked (§1); [] when no activity has a type
    {
      "id": "TYPE:yoga",                // "<kind>:<typeKey>", stable
      "kind": "TYPE",                   // TYPE | RECOVERY | TIME_OF_DAY | BACK_TO_BACK
      "typeKey": "yoga",                // never null
      "status": "OK",                   // OK | NOT_ENOUGH_DATA
      "strength": "CLEAR",              // CLEAR | SMALL; null when NOT_ENOUGH_DATA
      "sampleSize": 7,
      "excludedOverlap": 1,             // int >= 0
      "headline": {                     // null when NOT_ENOUGH_DATA
        "metric": "HRV",                // HRV | RESTING_HR | SLEEP_SCORE | SLEEP_DURATION | BODY_BATTERY_AT_WAKE
        "delta": 6.2,                   // 1 decimal, metric unit (sleep duration: seconds)
        "effectSd": 0.9,                // 1 decimal
        "valence": "BETTER"             // BETTER | WORSE | null (SMALL)
      },
      "recoveredBy": null,              // RECOVERY + OK only: MORNING_1 | MORNING_2 | NOT_WITHIN_2; else null
      "groups": [                       // TYPE: [ALL]; RECOVERY: [MORNING_1, MORNING_2];
                                        // TIME_OF_DAY: [MORNING, EVENING]; BACK_TO_BACK: [BACK_TO_BACK, SINGLE]
        { "key": "ALL", "sessionCount": 7,
          "effects": [                  // always 5, EffectMetric order
            { "metric": "HRV", "sampleSize": 7, "delta": 6.2, "effectSd": 0.9, "sameDirection": 6 },
            { "metric": "BODY_BATTERY_AT_WAKE", "sampleSize": 3, "delta": null, "effectSd": null, "sameDirection": null }
          ] }
      ],
      "sessions": [                     // the eligible sessions behind the card, newest first (links to /workouts/{id})
        { "id": 1234567890, "startTimeLocal": "2026-11-16T07:30:00", "group": null }
        // group: TIME_OF_DAY / BACK_TO_BACK only (the group key), else null
      ]
    }
  ]
}
```
Errors: none specific (no parameters). `500` ProblemDetail as elsewhere.

#### `GET /api/checkin/today`
```jsonc
{ "date": "2026-11-20", "checkin": { /* CheckIn */ } }        // "checkin": null when not done today
```
`CheckIn` = `{ "date": "2026-11-20", "energy": 4, "soreness": 2, "areas": ["LOWER_BACK", "KNEES"],
"updatedAt": "2026-11-20T06:41:00Z" }` (energy/soreness int 1..5; areas possibly `[]`).

#### `PUT /api/checkin/today`
Body `{ "energy": 4, "soreness": 2, "areas": ["KNEES", "LOWER_BACK"] }` (`areas` optional, default `[]`;
duplicates are collapsed). `200` with the saved `CheckIn` (areas in enum order). `400` ProblemDetail
`code: INVALID_CHECKIN` when energy/soreness are missing, not integers or outside 1..5, or an area is unknown;
malformed JSON is `400` as well. `403`/`415` from the filter.

#### Additive fields on `GET /api/dashboard?date=`
```jsonc
"insights": [ /* Card, same shape as above, OK + CLEAR only, <= 3 */ ],   // null when date != today; [] when none
"checkin": { /* CheckIn */ },                                            // the check-in OF `date`; null when none
"youVsGarmin": [                                                         // exactly 14, oldest first, last = date
  { "date": "2026-11-20", "energy": 4,                                   // int | null (no check-in)
    "readinessScore": 58, "readinessBand": "MODERATE",                   // ADR 0004 readiness of that date; null when INSUFFICIENT_DATA
    "agreement": "YOU_HIGHER" }                                          // SAME | YOU_HIGHER | YOU_LOWER | null
]
```

**Contract nullability fixtures** (frontend `lib/api.ts` + fixtures, one payload per branch, each rendered by a test;
backend JSON-shape tests cover the same): `insights: null` (past date) and `[]`; `checkin: null`; a `youVsGarmin` day
with `energy: null`, one with `readinessScore: null` + `readinessBand: null`, one per `agreement` value incl. null;
cards with `status: NOT_ENOUGH_DATA` (`headline: null`, `strength: null`), `strength: SMALL` (`valence: null`), each
`kind`, each `recoveredBy` incl. null, a `MetricEffect` with null `delta/effectSd/sameDirection`, `excludedOverlap: 0`
and `> 0`, a session `group` null and non-null; `GET /api/checkin/today` with `checkin: null`; check-in `areas: []`.

### 5. Stub (ADR 0006, backend-lead)
Seeded so `/api/insights` on the stub shows every kind and both statuses; values synthetic, relative to today:

| # | Scenario | Change |
|---|---|---|
| S1 | `TYPE` CLEAR better + worse | existing yoga week (HRV up) and basketball streak (HRV down, resting HR up) |
| S2 | `RECOVERY` `MORNING_2` | NEW: the Saturday run (rhythm) is followed by a Sunday dip (HRV −8 ms, resting HR +3 bpm); Monday normal |
| S3 | `TIME_OF_DAY` OK | NEW: a Tuesday 19:30 strength session (45 min) in the rhythm; the Wednesday after it has sleep score −6. Thursday 07:00 strength stays (morning group) |
| S4 | `BACK_TO_BACK` OK | existing basketball streak (6 back-to-back sessions) |
| S5 | `NOT_ENOUGH_DATA` | NEW: exactly 3 eligible "Stub hike" sessions (`hiking`) on Fridays 10:00 outside the scenario weeks → `TYPE:hiking` "3 of 5"; basketball `RECOVERY` stays below 5 (streak overlaps) |
| S6 | both mornings `NOT_YET` (retro 007 open item) | NEW: today a 20-min "Stub walk" (`walking`) at 07:40 local, after today's wake; visible once completed (from about 08:00 local) |

Stub tests assert S1–S6 through the core service (each kind present, statuses as listed). Dashboard numbers on the
affected days change; docs or screenshots quoting old values are updated, not the stub (W4). Check-ins are local
data, not Garmin data: for screenshots the designer may insert synthetic rows into `postgres-stub` with `psql`
(never the user's DB).

### 6. Frontend (frontend-lead)
- Dashboard (today only): check-in card (prompt until done → energy, soreness, areas → saved; editable all day);
  you-vs-Garmin line ("You 4/5, readiness 58: you feel better than Garmin thinks") + 14-day two-row strip; top-3
  insight strip linking to `/insights` (`[]` → one honest line, not a centred empty state). Past dates: the stored
  check-in read-only, the strip, no insight strip (`insights: null`).
- `/insights`: all cards grouped by kind, `NOT_ENOUGH_DATA` muted with "n of 5", sessions linked to `/workouts/{id}`.
- Accessible 1–5 and chip controls (radio groups / toggle buttons with labels, keyboard); loading, error, saving,
  save-failed states. Morning edition look, 360 / 1440 / 3440, light/dark.

## Rulings
| # | Ruling |
|---|---|
| I1 | Readiness is not an effect metric: it is a composite of the five metrics plus load, so it would double-count, and it has no 28-day SD. Body Battery at wake is the fifth metric instead. Readiness appears only in you-vs-Garmin. |
| I2 | Overlap is EXCLUDE (with a visible count), not flag: an effect mixing two sessions' nights is not an effect of either. Same-day double sessions: the night is attributed to the later one. |
| I3 | CLEAR threshold 0.5 (mean of per-session z). The daily verdict uses 1 margin for ONE day; a mean over ≥ 5 sessions is less noisy, so half a margin is the bar. `sameDirection` is shown so the user sees consistency ("6 of 7"). No p-values. |
| I4 | Dashboard strip: distinct type first, so one strong type cannot fill all three slots. |
| I5 | `insights` on the dashboard is computed only for today (`null` otherwise): effects are "as of now", and browsing past days must not recompute them. |
| I6 | Wording is rendered by the frontend from structured fields; the backend sends no prose. Exact words: designer, within §2 meanings. |
| I7 | Time-of-day: 12:00–16:59 starts belong to neither group (no "morning" label on a 13:30 session). |
| I8 | `sessions` lists only eligible sessions (overlap-excluded ones are only counted). |
| I9 | Performance: `/api/insights` and the dashboard `insights` field compute from one batched read of activities, sleep ends and the five daily series (through `EffectDayQueries`: only the values the cards use, once per request); no per-session `dashboard()` call. A core test asserts per-session `delta`/`margin` equal `dashboard(M)`'s `deltaVs7d`/`baseline28d.sd` for sample dates (incl. a fallback-margin date). |
| I10 | CLEAR is judged on the ROUNDED `effectSd` (1 decimal), so the label never contradicts the number shown (0.45 → shown 0.5 → CLEAR). The dashboard top 3 are returned in rank order, whatever pass selected them. (backend review, 2026-11-20) |
| I11 | `recoveredBy` checks ONLY the metrics that meet the RECOVERY sample rule (`>= 5` at BOTH mornings), the same set the headline is chosen from. A metric below normal at morning 1 whose morning-2 value is unknown must not produce "back to normal". (final review must-fix, 2026-11-20) |
| I12 | `sessions[].startTimeLocal` is never null: when Garmin's `start_time_local` is null, use `start_time` in `garmincoach.sync.zone`. (final review) |
| I13 | NOT_ENOUGH_DATA `sampleSize` for `BACK_TO_BACK` is the `BACK_TO_BACK` group's (its OK rule ignores `SINGLE`); "smaller group" applies to `RECOVERY` and `TIME_OF_DAY` only. `sameDirection` uses the sign of the unrounded mean (as §1 says). |
| I14 | `PUT /api/checkin/today` returns only the `CheckIn`; the client re-reads `GET /api/dashboard` for `agreement` and the strip (no contract change). Until the re-read lands, a stale agreement clause is not shown. (frontend-lead question, 2026-11-20) |
| I15 | Copy, `RECOVERY` `NOT_WITHIN_2`: "After {Type}: some measures still below your normal two mornings after." (no metric named: the headline is the worst morning-1 metric, not necessarily the one still below at morning 2). Supersedes the §2 string. (frontend review) |

## Consequences
- Effects are computed on read; changing ADR 0004 baselines changes them. No cache unless measured slow.
- With ~90 days of history most types reach `TYPE`; two-group kinds often stay `NOT_ENOUGH_DATA`. That is the honest
  state and the reason the cards say so.
- The check-in table starts the data set for "you vs. Garmin" agreement statistics and later effect inputs.
