# ADR 0010: Journal (massage, sauna, alcohol, stress …), its effects, and auto-discovered moments

- Status: accepted
- Date: 2026-11-22
- Owners: architect `arch-l7` (this ADR, REST contract, catalogue file); backend-lead `be-l7` (core, app, V8, stub,
  seed); frontend-lead `fe-l7` (journal row/sheet on Today and in the check-in, moments, What works cards)
- Spec: `agent-os/specs/2026-11-22-1039-journal/` (`shape.md` = the user's decisions)

## Context
The user logs things the watch does not see (a sports massage, sauna, alcohol, a stressful day) and wants to see what
they do to recovery, the body log and the same day, "a little bit how Whoop does that". The app also finds notable
moments in Garmin's own Body Battery events and asks the user to label them with one tap; it never decides on its
own. No LLM: no Garmin data leaves the machine. No new Garmin endpoint and no spec change (§4). One migration,
`V8__journal.sql`; main applies it to the real DB by restarting the user's backend.

Machine-readable companion (part of this ADR, owned by the architect): `docs/adr/0010-journal-items.json`, the item
catalogue and the moment label options. Backend enum `JournalItem` and the frontend list are each tested against it.

All dates are local to `garmincoach.sync.zone`; "today" = `LocalDate.now(clock.withZone(zone))`, one `today`/`now`
per request (ADR 0009 B19). Rounding HALF_UP.

## Decisions

### 1. Item catalogue
13 items in 3 groups (ids UPPER_SNAKE, order = catalogue order):

| Group | Items |
|---|---|
| `RECOVERY_CARE` | `SPORTS_MASSAGE`*, `SAUNA`, `STRETCHING`, `PHYSIO`*, `FOAM_ROLLING`*, `COLD_EXPOSURE` |
| `LIFESTYLE` | `ALCOHOL`, `LATE_CAFFEINE` (after 14:00), `LATE_MEAL`, `SCREEN_IN_BED` |
| `STRESS_MOOD` | `STRESSFUL_DAY`, `TRAVEL`, `ILL` |

`*` = body-part capable: an entry may carry ADR 0009 §1 part ids (optional). No own items in this level.

### 2. Journal model (V8)
One row per local date and item: "on that day I did / had X". A second sauna the same day is the same entry.

```sql
-- V8__journal.sql (part 1)
CREATE TABLE journal_entry (
    calendar_date date        NOT NULL,
    item          text        NOT NULL CHECK (item IN ('SPORTS_MASSAGE', 'SAUNA', 'STRETCHING', 'PHYSIO',
                  'FOAM_ROLLING', 'COLD_EXPOSURE', 'ALCOHOL', 'LATE_CAFFEINE', 'LATE_MEAL', 'SCREEN_IN_BED',
                  'STRESSFUL_DAY', 'TRAVEL', 'ILL')),
    time_local    time,                                   -- optional wall-clock time (minutes), display only
    parts         text[]      NOT NULL DEFAULT '{}',      -- ADR 0009 §1 ids, validated in core; body-part items only
    source        text        NOT NULL DEFAULT 'USER' CHECK (source IN ('USER', 'AUTO_CONFIRMED')),
    moment_id     text,                                   -- §5 id when created by labelling a moment
    created_at    timestamptz NOT NULL,
    updated_at    timestamptz NOT NULL,
    PRIMARY KEY (calendar_date, item)
);

CREATE TABLE journal_moment (                             -- only moments the user acted on
    moment_id     text        PRIMARY KEY,                -- §5 id
    calendar_date date        NOT NULL,
    status        text        NOT NULL CHECK (status IN ('LABELLED', 'DISMISSED')),
    item          text        CHECK (item IN ('SPORTS_MASSAGE', 'SAUNA', 'STRETCHING', 'PHYSIO', 'FOAM_ROLLING',
                  'COLD_EXPOSURE', 'ALCOHOL', 'LATE_CAFFEINE', 'LATE_MEAL', 'SCREEN_IN_BED', 'STRESSFUL_DAY',
                  'TRAVEL', 'ILL')),
    reason        text        CHECK (reason IN ('NAP', 'OTHER')),
    created_at    timestamptz NOT NULL,
    updated_at    timestamptz NOT NULL,
    CHECK ((status = 'LABELLED') = (item IS NOT NULL)),
    CHECK (status = 'DISMISSED' OR reason IS NULL)
);
```
- Not Garmin data: no `raw`. Upserts `ON CONFLICT ... DO UPDATE`; timestamps from the injected `Clock`.
- **Today/yesterday rule**: writes accept only `today` and `yesterday` (server-side, from the clock at request time).
  Older days are never written through the API. Reads (effects, patterns) use all history.
- `parts`: unique, stored and returned in catalogue order; non-empty only for `*` items (else `400`).
- Ports in `core/journal/port/` (ADR 0045): `JournalRepository` (writes, only for the journal itself) and
  `JournalEntryQueries` (reads by date range, moment states).

### 3. Effects (core, pure, `core/journal/`, reusing `core/insights/`)
One card per item that has ≥ 1 entry (kind `JOURNAL`, id `JOURNAL:<ITEM>`).

**Metrics** (enum `JournalMetric`, this order): the five ADR 0008 `EffectMetric`s at the NEXT morning
(`HRV`, `RESTING_HR`, `SLEEP_SCORE`, `SLEEP_DURATION`, `BODY_BATTERY_AT_WAKE`, morning `M = D + 1`), then two SAME-DAY
metrics at `D`:
- `DAY_STRESS` = `dashboard(D).stress.average` (daily average stress); down is better; fixed margin 3.
- `DAY_RECHARGE` = the sum of `bodyBatteryImpact` of D's `RECOVERY` and `NAP` events (§4); `0` when D has a
  `body_battery` row without such events; absent when D has no `body_battery` row. Up is better; fixed margin 5.
Per-day value: `z = delta / margin` exactly as ADR 0008 §1 (delta vs the 7-day baseline, unrounded; margin =
28-day SD when valid and > 0, else the fixed margin), using the same `Baselines`/`MetricSeries` code; for
`DAY_RECHARGE` the series is the per-day sum above. Batched read, no per-day `dashboard()` call (I9).

**Days.** `start` = the earliest `journal_entry` date (any item; before it the user was not journaling). For item I:
- `WITH` = dates `D >= start` with an entry for I.
- `WITHOUT` = dates `D >= start` without an entry for I.
- A date counts for a next-morning metric when `D + 1 <= today`, for a same-day metric when `D <= today − 1`.
- `DAY_RECHARGE` skips `WITH` days whose entry is `AUTO_CONFIRMED` (they were found by that very signal, J5).
Workouts are NOT excluded (that would leave no data): `alsoWorkoutDays` = `WITH` days with an activity (non-null
`type_key`) starting on local date D, shown on the card.

**Aggregate** per group and metric: ADR 0008 `MetricEffect` (`sampleSize`, mean `delta`, mean `z` as `effectSd`,
`sameDirection`), null when `sampleSize < MIN_DAYS (5)`.

**Status and headline** (the TIME_OF_DAY rule of ADR 0008, `WITH` vs `WITHOUT`):
- `OK` when some metric has `sampleSize >= 5` in BOTH groups, else `NOT_ENOUGH_DATA` (`headline`, `strength` null).
- Headline metric = among those metrics the largest `|WITH.effectSd − WITHOUT.effectSd|` (unrounded); ties
  `JournalMetric` order. `delta` = `WITH.delta − WITHOUT.delta`, `effectSd` = the z difference (differences of the
  unrounded means, then rounded to 1 decimal).
- `CLEAR` when the ROUNDED `|effectSd| >= 0.5` (I3, I10), else `SMALL`; `valence` BETTER/WORSE by the metric's
  better direction, CLEAR only. *Amended 2026-12-28 (#337, ADR 0008 "Amendment 2026-12-28"):* the difference must also pass the chance bar, the
  weekday is taken off, the headline is chosen among the metrics that count, and the card carries `fixedDays`.
- `sampleSize`: OK = the smaller group's `sampleSize` for the headline metric; NOT_ENOUGH_DATA = the largest
  `min(WITH, WITHOUT)` over all metrics ("3 of 5").
**Ranking**: OK+CLEAR by `|effectSd|` desc, `sampleSize` desc, catalogue order; then OK+SMALL likewise; then
NOT_ENOUGH_DATA by `sampleSize` desc, catalogue order.

**Wording** (designer owns the words within these meanings; never "causes"/"because"/"cure"; always "in your data"):
- next-morning CLEAR: "After {item}: {metric} {delta} the next morning, compared with days without ({n} times)."
- same-day CLEAR: "On {item} days: {metric} {delta}, compared with days without ({n} times)."
- SMALL: "{item}: no clear difference yet ({n} times)." NOT_ENOUGH_DATA collapses into the one progress line (system.md
  §4.7). `alsoWorkoutDays > 0`: "{k} of these days also had a workout." Footer: ADR 0008's.

### 4. Body Battery events: parsed, stored (no spec change)
Checked: the generated `BodyBatteryDailyReportDTO.bodyBatteryActivityEvent: List<BodyBatteryActivityEventDTO>`
already exists (spec, `docs/garmin/personal-api-schemas.txt` lines 1188-1195 and 1369; D1 maps `eventStartTimeGmt`
to `LocalDateTime`); the real BB reports parse today (127 days stored), so no deviation. The adapter does NOT map the
events yet: they live only in `body_battery.raw`. Level 7 maps them (`GarminClientDataSource`, the only DTO → domain
place) to `BodyBatteryRecord.events: List<BodyBatteryEvent>`:
`BodyBatteryEvent(type: String, start: Instant /* eventStartTimeGmt as UTC */, durationSeconds: Long?
/* durationInMilliseconds / 1000, truncated */, impact: Int?, feedbackType: String?, shortFeedback: String?)`.
An event without `eventType` or `eventStartTimeGmt` is skipped (one WARN with the count, no values). `type` is an
open Garmin string (`ACTIVITY`, `SLEEP`, `STRESS`, `RECOVERY`, `NAP`, others kept as is).

```sql
-- V8 (part 2): parsed events, backfilled from the stored raw (V4 pattern: every cast guarded)
CREATE TABLE body_battery_event (
    calendar_date  date        NOT NULL REFERENCES body_battery (calendar_date) ON DELETE CASCADE,
    event_type     text        NOT NULL,
    start_utc      timestamptz NOT NULL,
    duration_s     bigint,
    impact         integer,
    feedback_type  text,
    short_feedback text,
    PRIMARY KEY (calendar_date, event_type, start_utc)
);
INSERT INTO body_battery_event (calendar_date, event_type, start_utc, duration_s, impact, feedback_type, short_feedback)
SELECT bb.calendar_date, e ->> 'eventType',
       (e ->> 'eventStartTimeGmt')::timestamp AT TIME ZONE 'UTC',
       CASE WHEN jsonb_typeof(e -> 'durationInMilliseconds') = 'number'
            THEN trunc((e ->> 'durationInMilliseconds')::numeric / 1000)::bigint END,
       CASE WHEN jsonb_typeof(e -> 'bodyBatteryImpact') = 'number'
            THEN round((e ->> 'bodyBatteryImpact')::numeric)::integer END,
       e ->> 'feedbackType', e ->> 'shortFeedback'
FROM body_battery bb
CROSS JOIN LATERAL jsonb_array_elements(
    CASE WHEN jsonb_typeof(bb.raw -> 'bodyBatteryActivityEvent') = 'array'
         THEN bb.raw -> 'bodyBatteryActivityEvent' ELSE '[]'::jsonb END) AS e
WHERE jsonb_typeof(e -> 'eventType') = 'string'
  AND (e ->> 'eventStartTimeGmt') ~ '^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,9})?$'
ON CONFLICT DO NOTHING;
```
- Sync: the BB upsert replaces the date's events (delete + insert, one transaction; duplicates on the key: last wins).
  The persistence test asserts a backfilled day and a re-synced day store the same rows for the same raw.
- If the backfill finds 0 rows on the real DB although raw has events (aggregate check by the architect, counts
  only), the time format differs: that is an OBSERVED deviation and follows CLAUDE.md (deviations entry + patch).

### 5. Auto-discovered moments (core, pure, deterministic)
**Source**: `body_battery_event` of local dates `yesterday` and `today` (the dates a label may be written for).

| Event type | Moment kind | Detected when (all required) |
|---|---|---|
| `RECOVERY` | `RELAXED` | `duration_s >= 1200` (20 min) and `impact >= 2` (J10) |
| `NAP` | `RELAXED` | `duration_s >= 600` (10 min) |
| `STRESS` | `STRESSFUL` | `duration_s >= 900` and `impact <= −3` |
Other types (`ACTIVITY`, `SLEEP`, unknown) are never moments. A null `duration_s` (or a null `impact` where a rule
needs it) → not a moment. Not a moment either when `[start, start + duration)` intersects an activity's
`[start, end)` (ADR 0007 `activityEnd`): the watch already knows that one. Constants live in one core object
(`MomentRules`); they are tuned only through a ruling here.

- **Id**: `<EVENT_TYPE>-<start_utc epoch seconds>`, e.g. `RECOVERY-1763737800` (path-safe, stable across re-syncs).
- **Open** = detected, no `journal_moment` row. Open moments are listed newest first (`start` desc), all of them
  (the frontend caps the display, system.md §4.6). *Amended 2026-12-27 (#339, ADR 0034 §20.6):* and no answered Energie question
  about the same moment. Derived at every read through a port; no row and no word of it in the diary. Label and dismiss still work on one
  that only Energie closed (a second device may still show it).
- **Local times**: `start`/`end` in `garmincoach.sync.zone` (not the event's `timezoneOffset`: one zone everywhere).
- **Label options** per kind: `0010-journal-items.json` `momentLabelOptions` (RELAXED: the six recovery-care items;
  STRESSFUL: `STRESSFUL_DAY`, `TRAVEL`, `ILL`, `LATE_CAFFEINE`). "Something else" / "a nap" are dismissals with
  `reason` `OTHER` / `NAP` (no own items in this level).
- **Label**: writes the journal entry `(moment date, item)` with `time_local` = the moment's local start (HH:mm),
  `parts` from the request (body-part items only), `source = AUTO_CONFIRMED`, `moment_id` = id; when that entry
  already exists it is kept unchanged (its source and time win). The moment becomes `LABELLED` with `item`.
- **Dismiss**: `DISMISSED` with the optional `reason`. Never asked again.
- Deleting an entry that has a `moment_id` marks that moment `DISMISSED` (reason null): no re-asking.

**Heart-rate context** (`heartRate`, nullable): `mean` = mean of the non-null intraday samples (`daily_heart_rate.raw
-> heartRateValues`, rows `[epochMs, bpm|null]`, spec + D6) with timestamp in `[start, end)`; needs ≥ 3 samples.
`usual` = mean of day-means over the 14 previous local dates, each the same local wall-clock window on that date,
counted only when it has ≥ 3 samples and does not intersect an activity; needs ≥ 5 such days. Else `heartRate: null`.
`mean` integer, `usual` 1 decimal, `delta` = unrounded mean − unrounded usual, 1 decimal. Read through a query port
(`JournalQueries.heartRateSamples(from, to)`, non-null samples only, one call per request) implemented in
`app/persistence` over `daily_heart_rate.raw` (J7: no new HR table). Amended 2026-12-17 (BL-215): the query hands over each
day's array and the adapter reads it; unpacking 17 days with `jsonb_array_elements` took a third of the home's time.

Copy (designer owns words): RELAXED "Very relaxed {start}–{end} (+{impact} Body Battery). {heart-rate clause} What was
it?"; STRESSFUL "A stressful moment at {start} ({impact} Body Battery). What was it?"; heart-rate clause "Heart rate
{|delta|} bpm below/above your usual for that time." only when `heartRate` is non-null and `|delta| >= 3`.

### 6. Body-part patterns: journal items as previous-day events (extends ADR 0009 §4)
**Attribution** of an observation (part P, day D) gets a second, independent dimension next to workout types:
- `AUTO` observations: every `RECOVERY_CARE` entry on D − 1 whose `parts` contain P, or whose `parts` are empty
  (whole body), attributes the observation to that item. `LIFESTYLE` and `STRESS_MOOD` items are never attributed to
  body parts. The workout dimension (types of D − 1 or `typeKey: null`) is unchanged: one observation may count for
  `basketball` AND `SPORTS_MASSAGE`.
- `TAGGED` observations (the user named an activity): no journal attribution (B3: the tag wins).
**Pattern** per (P, item): the ADR 0009 §4 rules unchanged (`n`, counts, `otherDays` = P's observations not
attributed to that item, min 5, B11/B14 contrast). Serialized like a workout pattern with `typeKey: null` and the new
`journalItem` set. Headline value for a journal pattern: `"JOURNAL:<ITEM>"` (B10 style). Ties in pattern order and
headline choice: workout patterns first (existing order), then journal patterns in catalogue order.
**Wording**: as ADR 0009 §4 with "after {item}" (no "the day after" when tagged > 0 is moot: journal attributions are
never tagged, so "the day after {item}" is correct). A BETTER hint may say "it may be worth keeping {item} in your week".

### 7. REST contract (fixed; changes go through the architect and are announced to both leads)
ADR 0002 §6 applies: PUT/DELETE need an allowed `Origin`; PUT needs `Content-Type: application/json` (403/415).
Field order is not significant; the frontend ignores unknown fields. Enums UPPER_CASE; part ids ADR 0009 §1.

#### Shared shapes
```jsonc
// JournalEntry
{ "date": "2026-11-21", "item": "SPORTS_MASSAGE",
  "time": "15:10",                       // "HH:mm" local | null
  "parts": ["lower-back"],               // catalogue order; [] when none (always [] for non-body-part items)
  "source": "USER",                      // USER | AUTO_CONFIRMED
  "momentId": null,                      // string | null
  "updatedAt": "2026-11-21T15:40:00Z" }
// JournalDay
{ "date": "2026-11-22", "entries": [ /* JournalEntry, catalogue order; [] when none */ ] }
// Moment (open only)
{ "id": "RECOVERY-1763737800", "date": "2026-11-21",
  "kind": "RELAXED",                     // RELAXED | STRESSFUL
  "eventType": "RECOVERY",               // RECOVERY | NAP | STRESS
  "start": "2026-11-21T15:10:00", "end": "2026-11-21T16:00:00",   // local, no offset
  "durationMinutes": 50,                 // int, duration_s / 60 rounded HALF_UP
  "bodyBatteryImpact": 12,               // int, signed (STRESS negative)
  "heartRate": { "mean": 64, "usual": 76.0, "delta": -12.0 },     // | null (§5)
  "labelOptions": ["SPORTS_MASSAGE", "SAUNA", "STRETCHING", "PHYSIO", "FOAM_ROLLING", "COLD_EXPOSURE"] }
// Journal
{ "today": { /* JournalDay */ }, "yesterday": { /* JournalDay */ },
  "moments": [ /* Moment, newest first; [] when none */ ] }
```

#### Endpoints (every write returns `200` with the full `Journal`; the client then re-reads `GET /api/home` /
`GET /api/insights` for derived data, as I14)
- `GET /api/journal` → `Journal`.
- `PUT /api/journal/{day}/{item}`, `day` ∈ `today` | `yesterday`, body `{ "time": "07:30" | null, "parts": [] }`
  (both optional; defaults `null`, `[]`; duplicates collapsed) → upsert (an existing entry keeps `source`,
  `momentId`, `created_at`; `time` and `parts` are replaced).
- `DELETE /api/journal/{day}/{item}` → removes it (§5 dismissal side effect). `404 NO_JOURNAL_ENTRY` when absent.
- `PUT /api/journal/moments/{id}/label` body `{ "item": "SAUNA", "parts": [] }` (`parts` optional) → §5 label.
- `PUT /api/journal/moments/{id}/dismiss` body `{ "reason": "NAP" | "OTHER" | null }` (`reason` optional) → §5.
- `404 NO_MOMENT`: `{id}` is not an OPEN moment now (unknown, older than yesterday, below threshold, already
  labelled or dismissed).
- `400 INVALID_JOURNAL_ENTRY`: unknown `day` or `item`; `item` not in the moment's `labelOptions`; `parts` non-empty
  for a non-body-part item; unknown part id; `time` not `HH:mm` (00:00–23:59); unknown `reason`; malformed JSON.
  Check order: path (`day`, `item`/moment existence → 400 before 404), then body.

#### Additive: `GET /api/home`
```jsonc
"journal": { /* Journal */ }
```
and in `painPatterns.parts[].patterns[]`: `"journalItem": "SPORTS_MASSAGE" | null` (null for every workout pattern;
when set, `typeKey` is null and the pattern is a journal pattern, §6); `headline.worse|better` may be
`"JOURNAL:<ITEM>"`.

#### Additive: `GET /api/insights`
```jsonc
"journal": {
  "minDays": 5,
  "startedOn": "2026-11-21",             // earliest journal_entry date | null (no entries: cards [])
  "cards": [                             // §3 ranking; [] when no entries
    { "id": "JOURNAL:ALCOHOL", "item": "ALCOHOL",
      "status": "OK",                    // OK | NOT_ENOUGH_DATA
      "strength": "CLEAR",               // CLEAR | SMALL | null (NOT_ENOUGH_DATA)
      "sampleSize": 6,
      "alsoWorkoutDays": 2,              // int >= 0
      "headline": { "metric": "HRV",     // JournalMetric: the 5 EffectMetrics | DAY_STRESS | DAY_RECHARGE
                    "delta": -7.4, "effectSd": -1.1, "valence": "WORSE" },   // null when NOT_ENOUGH_DATA; valence null when SMALL
      "groups": [                        // always [WITH, WITHOUT]
        { "key": "WITH", "dayCount": 6,  // days in the group (any metric)
          "effects": [ { "metric": "HRV", "sampleSize": 6, "delta": -6.9, "effectSd": -1.0, "sameDirection": 6 } ] }
                                         // always 7, JournalMetric order; delta/effectSd/sameDirection null when < 5
      ],
      "days": ["2026-11-15", "2026-11-08"] }   // WITH dates, newest first
  ]
}
```

**Contract nullability fixtures** (frontend fixtures + backend JSON-shape tests, one payload per branch): `Journal`
with both days `entries: []` and `moments: []`; an entry with `time: null`, `parts: []`, `source` each value,
`momentId` null and set; a Moment per `kind` and `eventType`, `heartRate: null` and set (delta negative and
positive); `journal.startedOn: null` with `cards: []`; a card per `status` and `strength`, `headline: null`,
`valence: null`, a headline per metric group (next-morning, `DAY_STRESS`, `DAY_RECHARGE`), `alsoWorkoutDays` 0 and
> 0, a `MetricEffect` with nulls; a pattern with `journalItem` set and null; a headline `"JOURNAL:<ITEM>"`.

### 8. Frontend (fe-l7)
Within `docs/design/system.md`: Today gets one compact journal row (logged items as text + "Add" → a sheet/sub-route:
today/yesterday toggle, the three groups, optional parts via the body map for `*` items); open moments appear as at
most one one-tap question in the check-in panel (label options + "Something else" + "Nap" for RELAXED), the rest
behind "Show all"; the check-in asks "Yesterday: anything to add?" through the same sheet. What works gets a
"Journal" section (cards with data, one progress line for the rest, footer). Budgets: Today at 390 ≤ 1,690 px, first
screen ≤ 640 px; What works ≤ 1,690. Designer review on stub screenshots 360/390/1440, light + dark.

### 9. Stub (ADR 0006, be-l7)
Garmin side (generator, `garmin-stub`): every BB report carries `bodyBatteryActivityEvent` (an `SLEEP` event per
night, an `ACTIVITY` event per activity, `RECOVERY` events on most days with varied impact so `DAY_RECHARGE` has a
baseline). Local side: `tools/stub/journal-seed.sql` (be-l7 may create it), run with `psql` against `postgres-stub`
ONLY after the first stub sync and after `body-log-seed.sql`; idempotent (deletes its own rows first); dates relative
to the stub's today. A test runs it on a stub-synced DB and checks every scenario through the core services.

| # | Scenario |
|---|---|
| J1 | Massage with parts: `SPORTS_MASSAGE` on `lower-back` yesterday (USER, time 15:10); and on ≥ 5 earlier days D − 1 of `lower-back` BETTER observations from the body-log seed (H3) → a journal pattern `JOURNAL:SPORTS_MASSAGE` OK BETTER |
| J2 | `ALCOHOL` OK: on the last ≥ 6 Saturdays (the S2 Sunday dip follows) → card OK, CLEAR, WORSE (next morning); journal `start` ≥ 30 days back so `WITHOUT` ≥ 5 |
| J3 | Below N: `SAUNA` on 2 days → `NOT_ENOUGH_DATA` "2 of 5" |
| J4 | Moments (generator): yesterday a `RECOVERY` 15:10–16:00 local, impact +12 (RELAXED, open) and a `STRESS` 09:30–10:05, impact −6 (STRESSFUL, open); yesterday also a `RECOVERY` of 8 min, +2 (below threshold: never a moment); intraday HR lower in the RECOVERY window so `heartRate.delta` is negative |
| J5 | Nothing logged today (the smoke logs a massage with parts for today) |

## Rulings
| # | Ruling |
|---|---|
| J1 | One row per (date, item), effects are day-level: a second sauna adds nothing the data could resolve. |
| J2 | Writes only for today and yesterday, computed server-side; the path carries `today`/`yesterday`, never a date, so a stale tab after midnight writes relative to the server's today. |
| J3 | `WITHOUT` days start at the first journal entry: before it, "not logged" means "not journaling", not "didn't". After it, an unlogged day counts as without; that bias is stated in the Consequences, not hidden. |
| J4 | Journal effects compare WITH against WITHOUT (difference of mean z), not against zero like `TYPE`: lifestyle items cluster (weekends), and the 7-day baseline alone would credit the weekend to the item. |
| J5 | `DAY_RECHARGE` skips `AUTO_CONFIRMED` WITH days: a day found by a recharge event would show more recharge by construction. |
| J6 | Moments come only from Garmin's own BB events (RECOVERY/NAP/STRESS) with thresholds; there is no intraday stress series and ~6 BB points per day, so spike detection on a curve is not possible. HR gives context, never detection. *Amended 2026-12-27 (#339):* since 6 December there are about 159 points a day. Energie now finds its own moments in the curve and the heart rate (ADR 0034 §20); the diary's own moments still come only from Garmin's events. |
| J7 | HR context reads `daily_heart_rate.raw -> heartRateValues` in the persistence adapter (the stored Garmin record, spec shape + D6) instead of a new sample table: it is a soft context number for at most a few moments per request. BB events get a parsed table because moments, labels and dismissals reference them. |
| J8 | Dismissals and labels are remembered by moment id; a moment older than yesterday is simply no longer asked (no backlog). |
| J10 | RECOVERY threshold from the real data (2026-11-22; every event has a parseable time, numeric duration and impact): most RECOVERY events have impact <= 1 (often 0 or negative). `>= 15 min, >= 3` matched almost none; `>= 20 min, >= 2` matches about one a week. NAP and STRESS pass as written. Supersedes the §5 RECOVERY row's first draft. The V8 backfill regex matches all stored events. |
| J11 | The deployed V8 backfill supersedes the §4 SQL text: `SELECT DISTINCT ON (calendar_date, event_type, start_utc) ... ORDER BY ..., ordinality DESC` (the LAST duplicate wins, the same as the sync path) plus a `jsonb_typeof(e) = 'object'` guard. `BodyBatteryEventMigrationTest` pins backfill == re-sync. (final review) |
| J12 | Null `impact`: a NAP without impact is not a moment (`bodyBatteryImpact` stays a non-null int in §7; in real data every NAP has one); in `DAY_RECHARGE` a RECOVERY/NAP event with null impact adds 0. (final review) |
| J13 | `groups[].dayCount` = the group's dates that are eligible for at least one metric (`D + 1 <= today` or `D <= today − 1`), whether or not they have data. (final review) |
| J14 | Label and dismiss evaluate the clock ONCE per request (B19): the open-moment check and the write use the same `today`/`now`. (final review, should-fix) |
| J9 | Lifestyle and stress items are not attributed to body parts: "lower back worse after alcohol" invites false patterns; recovery care is the hypothesis the user named. |

## Consequences
- With a fresh journal most cards stay `NOT_ENOUGH_DATA` for weeks (5 days per group); the progress line says so.
- Unlogged days count as WITHOUT (J3): logging irregularly shrinks effects toward zero, never inflates them.
- Co-occurring items (massage + sauna the same day) are not separated; each card says "compared with days without".
- Later options: own items, "ill" as a call cap, free-text logging (would revisit "no LLM").
