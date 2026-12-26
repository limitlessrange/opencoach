# ADR 0014: "How am I doing?": the status endpoint (verdict, three answers, healing, phase)

- Status: accepted (2026-11-23, frozen after the S28 real-data check; see S28-result).
- Owners: architect (this ADR, REST contract); backend-lead (core `status/`, app adapter + controller, V9, stub);
  frontend-lead (web) and the mobile `shared` module (all copy, NL + EN).
- Spec: `agent-os/specs/2026-11-23-0930-how-am-i-doing/plan.md` (the user's words). Design: `docs/design/v3/system.md`
  (binding; §9.1 codes, §9.2 lead rule, §10 states, §13 "Data needed"), `critique.md` (open questions for this ADR),
  `concept-a.md` §8, `concept-b.md` §2/§7, `audit.md` §3 (G1–G12).

## Context
The user "can't find out how I'm doing today". Design v3 answers with one verdict (state + verb + at most two "because"
items) and three answers in the user's words: **Presteren · Herstel · Slaap & stress**, with healing inside Herstel.
Most inputs already exist (readiness and baselines, ADR 0004; ranges, ADR 0011; the call, ADR 0009; effects, ADR 0008;
body-log episodes, ADR 0009 §2). What is missing is the **rules that turn them into domain words**, a few unused stored
series (VO2 max, fitness age, training-effect labels, intraday stress snapshots), the healing duration, the phase of
the day and "when does my night usually arrive".

Principles carried over: **codes and numbers, never sentences** (copy is the clients', NL + EN, ADR 0011); computed on
read, deterministic, no LLM; `Clock` read once per request (ADR 0009 B19); dates local to `garmincoach.sync.zone`;
rounding HALF_UP; absent-vs-null as in ADR 0011 U1; unknown fields ignored by clients. **Every rule lives in the
backend, once** (team-lead decision 2026-11-23): clients never derive the lead, the words or the disagreement.

**Additive only.** Two new GET endpoints. No existing endpoint, field or enum changes. One small migration (V9).

## Evidence (schema and code, 2026-11-23; no data was read)
| Need | Stored? | Where |
|---|---|---|
| VO2 max, fitness age | yes, unused | `vo2_max (calendar_date, sport GENERIC/CYCLING/ROWING, value, precise_value)`, `fitness_age` (V1) |
| Training-effect label per session | **yes, already parsed** | `activity.training_effect_label` (V1, written by `JdbcActivityRepository.saveDetail`). The audit's "new migration" for G10 is not needed. |
| Daily training load | yes | `activity.training_load`, `DashboardInputs.dailyTrainingLoad` |
| Sleep need, wake time | yes | `sleep.sleep_need_minutes`, `sleep_need_baseline_minutes`, `sleep_end` (V4) |
| Intraday stress so far | yes, sparse | `daily_progress (calendar_date, observed_at, stress_avg …)` (V5, snapshot at most every 55 min) |
| Body Battery through the day | yes, sparse | `body_battery_sample` (V4; about 6 points a day, ADR 0004) + `body_battery_event` (V8) |
| Per-session effect deltas | computed, internal | `InsightsService` `EffectSeries.observation(metric, morning)` (delta, margin, z per session) |
| When a night first arrived | **no** | `sleep.synced_at` is overwritten on every re-sync (`JdbcWellnessRepository.upsertSleep`). Needs V9 (S20). |
| Sync schedule | config | full sync at 07:30 and every 2 h (`daily-cron`, `frequent-cron`); the 5-min snapshot does not fetch sleep. So "arrived here" is quantised to our schedule, not the watch's upload time (S21). |

## Decisions

### 1. Endpoints
- `GET /api/status` (no parameters; today in the sync zone; always `200`). Vandaag, the Verloop root and Cijfers read it.
- `GET /api/healing/{part}` (part = ADR 0009 §1 id; unknown id → `400 INVALID_PART`; a part with no rows → `200` with
  `open: null`, empty lists). The spot page (graft 2).
- Vandaag still reads `GET /api/home` (unchanged) for the chores: follow-up questions, the check-in write target, the
  journal moment. The two requests run in parallel; after any write the client re-reads both (as ADR 0008 I14). S2.
- ADR 0002 §6 filter applies unchanged (GET only).

### 2. Contract: `GET /api/status`
```jsonc
{
  "date": "2026-11-22",
  "now": "2026-11-22T06:12:00Z",              // the one clock read of this request
  "lastSyncedAt": "2026-11-22T06:30:02Z",      // ADR 0004 R12 (system.md `syncedAt`/`lastSyncAt`); null before the first sync
  "phase": "MORNING",                          // MORNING | AFTER_SESSION | EVENING (S17)
  "night": {
    "status": "IN",                            // IN | PENDING | MISSING (S19)
    "expectedAround": "07:30",                 // local "HH:mm" | null (S20, S21)
    "expectedBasis": 9                         // arrivals used, 0 when expectedAround is null
  },
  "yesterday": {                               // "Al bekend" while the night is pending; null when no row for D−1
    "stressAvg": 31, "stressLevel": "LOW",     // Garmin's own scale (S5); each nullable
    "bodyBatteryEnd": 28, "bodyBatteryEndAt": "2026-11-21T21:40:00Z"   // last sample of D−1; both nullable
  },
  "learning": { "active": true, "day": 5, "fullAt": 28 },     // always present (S24); per-domain counts in Availability
  "verdict": {
    "call": { /* ADR 0009 §7 `call` VERBATIM: status, level, reasons (ADR 0009 order, with cap), signs */ },
    "baseLevel": "NORMAL",                     // GO | NORMAL | EASY | null: ADR 0009 §5.3 base from the band (S26)
    "step": 2,                                 // REST 1 | EASY 2 | NORMAL 3 | GO 4 | null when level is null
    "readiness": { "status": "OK", "score": 66, "band": "MODERATE" },   // ADR 0004; score/band null when INSUFFICIENT_DATA
    "provisional": false,                      // true when night.status != IN
    "lead": {                                  // S8
      "domain": "RECOVERY",                    // RECOVERY | SLEEP_STRESS | PERFORMING | BODY | FEEL | NIGHT_PENDING | LEARNING | NONE
      "state": "IN_PROGRESS",                  // that domain's own code (§4 table) | null
      "part": null,                            // BODY only: ADR 0009 part id
      "session": { "activityId": 123, "typeKey": "basketball", "date": "2026-11-21" }   // RECOVERY only: the hard session ≤ 2 days back | null
    },
    "because": [ /* 0..2 ADR 0009 reasons, verbatim, from call.reasons, READINESS excluded (S9) */ ],
    "checkin": {                               // S10; always present
      "done": true,                            // today's energy is recorded
      "energy": 5,                             // 1..5 | null
      "spotAnswers": [ { "part": "gastrocnemius-right", "answer": "BETTER" } ]   // today's follow-up answers, catalogue order
    },
    "disagreement": "FEEL_HIGHER",             // NONE | FEEL_HIGHER | FEEL_LOWER | null (no energy today) (S10)
    "fits": {                                  // S11
      "ok":    [ { "typeKey": "yoga", "intensity": "LIGHT", "sessions56d": 7 } ],
      "avoid": [ { "typeKey": "basketball", "intensity": "HARD", "because": "PATTERN",
                   "part": "gastrocnemius-right", "kind": "STIFF" } ]          // part/kind: PATTERN only, else null
    }
  },
  "performing": {
    "state": "BUILDING",                       // BUILDING | HOLDING | LOWER | MUCH_MORE | NO_TRAINING | null (S3)
    "availability": { "status": "OK", "have": null, "need": null, "unit": null },   // Availability (S7)
    "load7d": 540.0, "sessions7d": 4, "sessionsWithoutLoad7d": 1,
    "loadWeekAvg28d": 492.0,                   // = ADR 0004 chronic28dWeekly of today
    "normalWeek": { "low": 400.0, "median": 470.0, "high": 560.0, "weeks": 8 },     // null unless availability OK
    "weeks": [ { "end": "2026-10-04", "load": 430.0, "sessions": 3 } ],  // 9: eight past rolling weeks + the current, oldest first (client shows the last 6 on Today)
    "todaySessions": [                         // today's ended sessions, oldest first; also the evening "session blocks"
      { "activityId": 321, "typeKey": "yoga", "start": "2026-11-22T06:40:00Z", "end": "2026-11-22T07:25:00Z",
        "durationMinutes": 45, "load": 22.0, "intensity": "LIGHT", "label": "RECOVERY" } ],   // load/label nullable
    "days": [ { "date": "2026-09-28", "load": 0.0, "sessions": 0, "typeKeys": [],
                "acute7d": 410.0, "chronic28dWeekly": 455.3 } ],   // 56, oldest first; typeKeys by load desc (Cijfers, week strip, Verloop sport)
    "intensityMinutes7d": { "total": 95, "goal": 150 },                  // each nullable (S6)
    "fitness": {
      "vo2max": { "value": 47.2, "sport": "GENERIC", "asOf": "2026-11-20", "change12w": 1.1, "direction": "UP",
                  "series": [ { "date": "2026-08-30", "value": 46.1 } ] },   // 13 weekly points, value nullable; whole object null when no row
      "fitnessAge": { "value": 38.5, "chronologicalAge": 44, "achievable": 36.0, "asOf": "2026-11-20",
                      "change12w": -1.0 }                                   // whole object null when no row
    },
    "mix28d": { "labels": [ { "label": "TEMPO", "sessions": 3 } ], "unlabeled": 1 }   // Garmin open set
  },
  "recovery": {
    "state": "IN_PROGRESS",                    // RECOVERED | IN_PROGRESS | BEHIND | null (S4)
    "availability": { "status": "OK", "have": null, "need": null, "unit": null },
    "keyMetric": "HRV",                        // HRV | RESTING_HR | BODY_BATTERY_AT_WAKE | null
    "metrics": [                               // always 3, this order: HRV, RESTING_HR, BODY_BATTERY_AT_WAKE
      { "metric": "HRV", "value": 46, "unit": "ms",
        "range": { /* ADR 0011 range, verbatim */ },
        "sign": "WORSE",                       // the ADR 0009 sign verdict of this metric
        "off": true, "farOff": false,          // S4
        "last7": [ { "date": "2026-11-16", "value": 58 } ] }   // 7, oldest first, value nullable
    ],
    "spots": [ /* Spot, S13 order; ALL open spots (spotsTotal = length) */ ]
  },
  "sleepStress": {
    "state": "SHORT",                          // GOOD | NEARLY_ENOUGH | SHORT | RESTLESS | BUSY (EVENING only) | null (S5)
    "availability": { "status": "OK", "have": null, "need": null, "unit": null },
    "night": { "sleepMinutes": 372, "needMinutes": 450, "percentOfNeed": 83, "awakeMinutes": 31,
               "score": 64, "scoreRange": { /* ADR 0011 SLEEP range */ } },   // null when night.status != IN
    "last7": [ { "date": "2026-11-16", "sleepMinutes": 455, "needMinutes": 460 } ],   // 7, oldest first, values nullable
    "debt7dMinutes": 220,                      // null when < 4 nights have both values
    "needTonightMinutes": 470,                 // latest sleep_need_minutes (Garmin's need of the last night) | null
    "usualWake": "07:05",                      // local "HH:mm", median of 14 nights (≥ 5) | null
    "bedtimeAround": "22:15",                  // local "HH:mm"; EVENING only, else null (S18)
    "stress": { "avgSoFar": 24, "level": "REST", "observedAt": "2026-11-22T17:40:00Z",
                "usual": "IN_LINE", "n": 9 },  // null when no snapshot today; usual ABOVE | IN_LINE | BELOW | NOT_ENOUGH_DATA
    "bodyBattery": { "latest": 41, "at": "2026-11-22T17:15:00Z",
                     "today": [ { "ts": "2026-11-22T05:58:00Z", "level": 63 } ] }   // null when no sample today
  },
  "effectOfTheDay": {                          // null when none qualifies (S12)
    "card": { /* ADR 0008 card, verbatim */ },
    "points": [                                // one per session behind the headline metric, oldest first (S12a)
      { "activityId": 555, "startTimeLocal": "2026-10-03T19:30:00", "morning": "2026-10-04",
        "group": "EVENING",                    // the card's group key (ALL, MORNING/EVENING, MORNING_1, …)
        "delta": 7.4, "z": 1.12 } ]            // headline metric unit; delta 1 decimal, z 2 decimals
  },
  "thenVsNow": [                               // always 5, this order (S16)
    { "metric": "RESTING_HR", "unit": "bpm", "then": 52.1, "now": 49.8, "nThen": 7, "nNow": 6,
      "direction": "DOWN", "valence": "BETTER" }
  ],
  "weeks": [                                   // Verloop: 8 ISO weeks (Mon–Sun), oldest first, last = current partial (S16a)
    { "from": "2026-11-16", "to": "2026-11-22", "performingState": "BUILDING",
      "recoveredMornings": 3, "judgedMornings": 6, "shortNights": 2, "nights": 7 } ]
}
```
Shared shapes:
```jsonc
// Availability (system.md "learning per domain")
{ "status": "OK",        // OK | NOT_IN_YET | LEARNING | NO_DATA
  "have": 5, "need": 14, // ints, LEARNING only, else null
  "unit": "NIGHTS" }     // NIGHTS | DAYS, LEARNING only, else null
// Intensity (S11): LIGHT | MODERATE | HARD | UNKNOWN
// Spot (S13–S15)
{ "part": "gastrocnemius-right", "kind": "STIFF", "severity": "MILD", "onsetSeverity": "MODERATE",
  "since": "2026-11-19", "day": 4, "lastEntryDate": "2026-11-21",
  "trend": "BETTER",                 // ADR 0009 OpenPart.trend (latest answer) | null
  "healingState": "ON_TRACK",        // NEW | IMPROVING | ON_TRACK | UNCHANGED | WORSE | SLOWER_THAN_USUAL | NEARLY_GONE
  "usual": { "low": 5, "median": 5, "high": 6, "episodes": 3 },   // null below 3 GONE episodes
  "earlierEpisodes": 3,              // closed episodes (GONE + LAPSED) of this part + onset kind ("de 2e keer")
  "answeredToday": false,
  "days": [ { "date": "2026-11-19", "severity": "MODERATE", "answer": null } ],   // onset..today, one per date; severity = rating that day | null, answer | null
  "flags": [] }                      // ADR 0009 BodyFlag
```
Enums are closed sets defined here, except `mix28d.labels[].label` (Garmin's `trainingEffectLabel`, open set: render
unknown values as text or not at all) and the verbatim ADR 0008/0009/0011 objects (their own rules).

### 3. Contract: `GET /api/healing/{part}`
```jsonc
{ "part": "gastrocnemius-right",
  "open": { /* Spot */ },                         // null when no open episode today
  "reports": [                                    // the open episode's rows, oldest first; [] when open is null
    { "date": "2026-11-19", "kind": "STIFF", "severity": "MODERATE", "answer": null,
      "sessionsThatDay": [ { "activityId": 123, "typeKey": "basketball", "name": "Basketball" } ] } ],  // name nullable
  "past": [ { "since": "2026-09-02", "until": "2026-09-07", "days": 6, "kind": "STIFF", "closedBy": "GONE" } ],  // newest first, max 20; closedBy GONE | LAPSED
  "usual": { "low": 5, "median": 5, "high": 6, "episodes": 3 },   // open part: of its onset kind; else of the latest past kind; null below 3
  "patterns": { /* the ADR 0009 painPatterns part entry for this part (the "associations") */ }   // null when no observations
}
```
The physio line is client copy and always shown here (ADR 0009 §4 footer).

### 4. Rules
All thresholds are constants in one place per rule object in `core/status/`, tested at, just below and just above each
edge, with table-driven cases.

**Performing (S3).** Rolling week `W(k)` = sum of `training_load` over `[D−7k−6, D−7k]` (`k = 0` is the current
week, today so far); activities count on their local start date (ADR 0004). Past weeks `k = 1..8` that lie fully on
or after the first stored day (ADR 0004 R6) are "usable"; a week without sessions counts as 0.
- `normalWeek` from the usable past weeks (≥ 3 needed, up to 8): `median`, `low` = P25, `high` = P75 (nearest rank on
  the sorted sums), widened to at least ±15 % of the median: `low = min(P25, 0.85·median)`, `high = max(P75,
  1.15·median)` (a very regular athlete must not flip words on one session).
- State, in this order: `NO_TRAINING` when no activity with a type in `[D−27, D]`; `MUCH_MORE` when `high > 0` and
  `W(0) > high + (high − low)`; `BUILDING` when `W(0) > high`; `LOWER` when `W(0) < low`; else `HOLDING`.
- Never "better": BUILDING is "a bit more than your normal week"; MUCH_MORE is said next to the verdict. No ratio and
  no danger zone is served here; `days[].acute7d`/`chronic28dWeekly` are the ADR 0004 definitions for the two-line chart.
- Under-measured sports are surfaced, not corrected: `sessionsWithoutLoad7d` = sessions in `W(0)` with a null load.

**Recovery (S4).** Over HRV, RESTING_HR and BODY_BATTERY_AT_WAKE. A metric is *judged* when its ADR 0011 range status is
`IN_RANGE`, `BELOW` or `ABOVE`. It is **off** when judged and on the bad side (HRV/BB `BELOW`, RHR `ABOVE`) **or** its
ADR 0009 sign is `WORSE`. It is **far off** when beyond the second mark: HRV with source `GARMIN_BALANCED` below
Garmin's `lowUpper`; otherwise (SD28) beyond `mean ∓ 2·sd` of the serialized `baseline28d` (HRV/BB below, RHR above).
- `RECOVERED`: no metric off. `IN_PROGRESS`: 1–2 off, none far off. `BEHIND`: 3 off, or any far off.
- Needs ≥ 2 judged metrics; else availability (S7) and `state: null`.
- The union with the sign is deliberate: the call's `SIGN_WORSE` (7-day reading) can never sit next to "Hersteld"
  (28-day reading). This resolves the ADR 0011 §1 two-readings gap for this screen.
- `keyMetric` = the first judged metric in the order HRV, RESTING_HR, BODY_BATTERY_AT_WAKE.

**Sleep & stress (S5).** `p = sleepSeconds / (needMinutes·60)`, need = that night's `sleep_need_minutes`, compared in
integers (`100·sleepSeconds` vs `k·needMinutes·60`).
- MORNING / AFTER_SESSION, first match: `SHORT` when `p < 0.85`; `RESTLESS` when the SLEEP range is `BELOW` or the
  `SLEEP_SCORE` sign is `WORSE`; `NEARLY_ENOUGH` when `p < 0.90` or the `SLEEP_DURATION` sign is `WORSE`; else
  `GOOD`. (A sleep `SIGN_WORSE` never sits next to "Goed geslapen".)
- No need value: `SHORT` when the duration is below `baseline28d.mean − sd`; then as above without the `p` tests.
  Neither need nor a valid duration baseline: LEARNING (`have` = baseline sampleDays, `need` 14, NIGHTS).
- EVENING: `BUSY` when `stress.usual == ABOVE`; otherwise the morning state stays (system.md has no "calm" word).
- `stress.usual`: today's latest `daily_progress` snapshot at local time `t` vs, for each of the previous 14 days, the
  snapshot nearest to `t` within ±60 min. ≥ 5 such days (`n`), else `NOT_ENOUGH_DATA`. `ABOVE` when
  `avgSoFar ≥ mean + sd`, `BELOW` when `≤ mean − sd` (sample SD, floored at 1), else `IN_LINE`. A same-time-of-day
  comparison, so it does not break ADR 0004 U8.
- `stress.level` / `yesterday.stressLevel`: Garmin's published stress scale, not a judgement: `REST` 0–25, `LOW`
  26–50, `MEDIUM` 51–75, `HIGH` 76–100 (the "Stress tot nu toe {laag}" word).
- `debt7dMinutes` = sum over `[D−6, D]` of `max(0, need − slept)` on nights with both values.

**Availability (S7).** `NOT_IN_YET` for recovery and sleepStress while `night.status == PENDING` (the client's "Komt
met je slaap"; system.md's PENDING state word; D81 amendment 2026-12-02, `docs/design/v4/polish-b1.md` S2: was "Komt met
je nacht", codes unchanged); `NO_DATA` when `MISSING`; `LEARNING` when the baselines behind the
word are not ready (recovery: < 2 judged and any range `WARMING_UP` → `have` = 14 − max `nightsNeeded`, `need` 14,
NIGHTS; performing: < 3 usable past weeks → `have` = days since the first stored day + 1, `need` 28, DAYS; sleep only
as in S5, usually never, because Garmin's need works from night 1); else `OK`. Performing is never `NOT_IN_YET`. The
answer's metrics and series stay filled when the state is null (raw values without a band, system.md §10 Learning).

**Verdict lead (S8)** (system.md §9.2, computed here only). In this order:
1. `night.status == PENDING` → `NIGHT_PENDING`.
2. Walk `call.reasons` in ADR 0009 order (LIMITS whose cap equals the final level come first, by its priority) and
   take the first that qualifies:
   | Reason | Domain | Qualifies when | `state` |
   |---|---|---|---|
   | `COMPLAINT` | BODY (+ `part`) | always | that Spot's `healingState` |
   | `SIGN_WORSE` HRV / RESTING_HR / BODY_BATTERY_AT_WAKE | RECOVERY | always (S4 union) | recovery.state |
   | `SIGN_WORSE` SLEEP_SCORE / SLEEP_DURATION | SLEEP_STRESS | always (S5) | sleepStress.state |
   | `LOAD_HIGH` | PERFORMING | performing.state is BUILDING or MUCH_MORE | performing.state |
   | `ENERGY_LOW` | FEEL | always | `LOW` (the energy itself is `checkin.energy`) |
   | `HARD_YESTERDAY` | RECOVERY | recovery.state is IN_PROGRESS or BEHIND | recovery.state |
   | `READINESS` (LIMITS) | RECOVERY, else SLEEP_STRESS | that domain's state is not RECOVERED / GOOD (tie → RECOVERY) | its state |
   SUPPORTS reasons never lead. **Amendment 2026-11-23 (S8a, widened after review):** a RECOVERY, SLEEP_STRESS or PERFORMING
   reason qualifies only when that domain's `state` is non-null (LEARNING, NO_DATA, NOT_IN_YET never lead with an empty
   word); COMPLAINT and ENERGY_LOW always have one.
3. Nothing qualifies: recovery availability LEARNING → `LEARNING`; recovery.state non-null → `RECOVERY` (system.md:
   "no LIMITS → Herstel"; on GO this is RECOVERED); else sleepStress.state non-null → `SLEEP_STRESS`; else `NONE`.
- `lead.session` (RECOVERY only, for "nog bezig met {zaterdag}"): the newest session with local start in `[D−2, D−1]`
  whose own TE is HARD (S11 thresholds); else null.
- The verdict's first sentence is the lead domain's own word, so it never restates a domain differently (must-fix 2).

**Because (S9, amended 2026-11-23).** The first 2 LIMITS reasons of `call.reasons` without `READINESS` (SUPPORTS
reasons such as `ALL_IN_LINE` never appear; an empty list is fine) (its number is already in the eyebrow), verbatim.
The system.md mover fields are in them: `metric` (the factor; SIGN_WORSE is always the bad direction), `typeKey` of
`HARD_YESTERDAY` (its date is D−1), `part`/`kind` of `COMPLAINT`.

**Check-in and disagreement (S10).** `checkin` from the ADR 0009 check-in and today's body rows. Energy tier: 1–2 LOW,
3 MID, 4–5 HIGH; call tier: REST/EASY LOW, NORMAL MID, GO HIGH. `FEEL_HIGHER` when the energy tier is 2 above the call
tier (HIGH vs REST/EASY: system.md "≥ 2 steps above the call"); `FEEL_LOWER` when an `ENERGY_LOW` reason's cap equals
the final level (the feeling lowered the call and leads, S8); else `NONE`; null without energy today. The call is
unchanged (ADR 0009 B6: feeling fresh never raises it). Replaces the draft's `feel` (readiness-band tiers): the copy
compares with the advice, so the rule does too.

**Fits (S11).** Sport list = type keys with ≥ 2 sessions in `[D−55, D]`. Intensity per type = medians over those
sessions with a non-null aerobic TE: `LIGHT` aerobic < 2.0 and anaerobic < 1.0 (ADR 0011 U8 "light"); `HARD` aerobic
≥ 3.0 or anaerobic ≥ 2.0 (Garmin's "improving" and up); else `MODERATE`; no TE → `UNKNOWN`. A single session's own
intensity (todaySessions, `lead.session`) uses the same thresholds on its own TE.
- By level: GO/NORMAL: ok = all known types, avoid = none. EASY: ok = LIGHT, avoid = HARD (`because: LEVEL`).
  REST: ok = [], avoid = MODERATE + HARD. Call INSUFFICIENT_DATA: ok = [], avoid = [].
- Pattern: for each open spot whose ADR 0009 headline `worse` is a type key (not `NO_WORKOUT`, not `JOURNAL:…`) in the
  sport list → avoid it with `because: PATTERN`, that `part` and the spot's current `kind` (overrides LEVEL; removed
  from ok).
- `ok` by sessions56d desc then typeKey, max 4; `avoid` max 3, PATTERN first.
- Sport types only, never movements: "Springen" cannot be derived; generic suggestions ("een wandeling") are copy.

**Effect of the day (S12).** The first ADR 0008 card in `/api/insights` rank order with status OK, strength CLEAR,
`headline.valence == BETTER`, kind `TYPE` or `TIME_OF_DAY`, and `typeKey` in `fits.ok`. Else null (no empty state).
**S12a points:** for that card's headline metric, one point per eligible session that has a non-null delta in each of
the card's groups (TYPE: `ALL` at M1; TIME_OF_DAY: `MORNING` and `EVENING`), from the same `EffectSeries`
observations the card's means come from (ADR 0008 I9). `delta` and `z` unrounded → 1 and 2 decimals. Invariant
(tested): per group, the count equals the group's `sampleSize` for that metric and the mean of the unrounded `z`
rounds to its `effectSd`, so the dots and the summary can never disagree.

**Spots and healing (S13–S15).** Spots = ADR 0009 open parts, ordered by `lastEntryDate` desc, then severity
(BAD > MODERATE > MILD), then catalogue order; all are served (the client shows 2 + "en N andere", must-fix 6).
- `day` = `D − since + 1` (onset day is day 1). `days[]` = one entry per date from `since` to D: that date's rating
  severity and answer (null on dates without a row). `answeredToday` = today's row has an answer.
- **Episodes** extend ADR 0009 §2 without changing it: the walk also returns every closed episode `{ since, end,
  onsetKind, closedBy }`; `end` = the GONE row's date, or for LAPSED the last row's date.
- **Usual** for (part, onset kind): durations `end − since + 1` of the most recent ≤ 8 `GONE` episodes. Shown only
  with **≥ 3**; `low`/`median`/`high` = P25/P50/P75 nearest rank. LAPSED episodes do not count (we do not know when
  they ended) but do count in `earlierEpisodes`.
- **Healing state**, first match: `WORSE` latest answer WORSE · `NEW` no answer yet in this episode · `NEARLY_GONE`
  the last two answers BETTER and current severity MILD · `SLOWER_THAN_USUAL` `usual` present and `day > usual.high` ·
  `ON_TRACK` `usual` present (latest BETTER or SAME) · `IMPROVING` latest BETTER · `UNCHANGED` latest SAME.

**Then vs now (S16).** Now = `[D−6, D]`, then = `[D−34, D−28]`.
- RESTING_HR, HRV (ms), SLEEP_DURATION (minutes): means, 1 decimal, each side needs ≥ 4 values (else that side null
  and `direction` null). `direction` UP/DOWN when `|now − then| ≥ 0.5 × margin`, margin = today's `baseline28d.sd`
  when > 0 else the ADR 0004 fixed margin (the ADR 0008 I3 bar for means); else STABLE.
- VO2_MAX: latest value on/before D vs latest on/before D−28 (each within 28 days), threshold 1.0; n = 1 per side.
- PAIN_DAYS (system.md: per 4 weeks): days with ≥ 1 open episode in `[D−27, D]` vs `[D−55, D−28]`; a side is null
  when its window starts before the first body-log row ever. Threshold 3 days.
- `valence`: BETTER/WORSE by the ADR 0008 better direction (RHR down, others up; PAIN_DAYS fewer); null when STABLE
  or null. The client words the slope (system.md §9.1 direction words).

**Verloop weeks (S16a).** 8 ISO weeks ending with the current one. `performingState` = S3 applied with D = the week's
Sunday (current week: today). `recoveredMornings` = dates with recovery state RECOVERED, `judgedMornings` = dates with a
non-null recovery state; `shortNights` = dates with sleep state SHORT (morning rule), `nights` = dates with a sleep
row. Computed from the batched `DashboardService.dashboards(dates)` (ADR 0013), never per-day calls. Past **call
levels** are not served (calls are not stored and cannot be reconstructed, ADR 0011 U8): Verloop's day rows use
`/api/history` readiness and `performing.days[].typeKeys`.

**Phase (S17).** Local time `t` of `now`: `EVENING` when `t ≥ 18:00` or `t < 04:00`; else `AFTER_SESSION` when an
activity with local start date D is stored and has ended (ADR 0007 §1 end ≤ now); else `MORNING`. Positions on screen
never move; phase changes words and the Slaap & stress content only. Dev-only override: property
`garmincoach.status.phase-override` (MORNING | AFTER_SESSION | EVENING, unset by default; WARN at startup when set).

**Bedtime (S18).** EVENING only: `usualWake` (median local time of `sleep_end`, last 14 nights, ≥ 5) −
`needTonightMinutes`, rounded **down** to 15 min (system.md §3.2). Else null. Copy says "rond", never "moet".

**Night (S19).** `IN` when today's sleep row has a non-null `sleep_seconds`; else `PENDING` before 12:00 local, then
`MISSING` (not worn, or not synced; the copy does not guess which).

**Expected arrival (S20, S21).** Median local time-of-day of `sleep.first_synced_at` over the last 14 calendar dates
before D where the arrival's local date equals the calendar date; ≥ 5 needed, else null; rounded to 5 min. It is
when the night arrived **here**, bounded by our sync schedule (07:30 and every 2 h).

### 5. Migration V9 (the only one)
```sql
-- V9__sleep_first_synced_at.sql
ALTER TABLE sleep ADD COLUMN first_synced_at timestamptz;   -- when a night with sleep_seconds first arrived; no backfill
```
Upsert (`JdbcWellnessRepository.upsertSleep`): INSERT sets `first_synced_at = CASE WHEN :sleepSeconds IS NOT NULL
THEN :syncedAt END`; ON CONFLICT sets `first_synced_at = COALESCE(sleep.first_synced_at, CASE WHEN
sleep.sleep_seconds IS NULL AND EXCLUDED.sleep_seconds IS NOT NULL THEN EXCLUDED.synced_at END)`. Existing rows stay
null (their first arrival is unknowable; a re-sync must not invent one), so `expectedAround` appears about 5 days
after deploy. A derived timestamp of our own, not Garmin data: no domain-record change beyond the adapter.

### 6. Module placement
- **core** `dev.opencoach.core.status`: `StatusService` (orchestration, one `now`), pure objects `PerformingRules`,
  `RecoveryRules`, `SleepStressRules`, `HealingRules`, `VerdictLead`, `Disagreement`, `Fits`, `EffectOfTheDay`,
  `ThenVsNow`, `VerloopWeeks`, `Phase`, `NightArrival`; models `Status`, `Spot`, `Availability`. `HealingService` for
  `/api/healing/{part}`.
  - Reuse, not duplicate: `DashboardService` (today + `dashboards(dates)` batched), `Understanding` ranges,
    `RecoverySigns` and `TodayCall`, `BodyEpisodes` (extended with closed episodes, S14), `PainPatterns`,
    `InsightsService` + ranking (plus a public `sessionPoints(card)` over its existing `EffectSeries`, S12a),
    `CheckinService`.
  - The `CallInput` assembly moves out of `HomeService` into `core/call/CallAssembler`, which also exposes the base
    level; both services build the identical call. `HomeService` output is unchanged (its tests pass untouched).
  - New read port `core/port/StatusQueries`: `sleepArrivals(range): Map<LocalDate, Instant>`,
    `vo2Max(range): List<Vo2Point>`, `fitnessAge(range)`, `sessions(range)` (id, type, start/end, TE, load, label),
    `progressSnapshots(range)` (observedAt, stressAvg). Body log via the existing `BodyLogRepository`.
- **app**: `persistence/JdbcStatusQueries`, V9 + the upsert change; `web/StatusController` (`/api/status`,
  `/api/healing/{part}`) with its own response DTOs (core types never serialized); `config/StatusConfiguration`;
  `OpenCoachProperties.kt` (`StatusProperties.phaseOverride`).
- No change to `garmin-client`, the sync streams, or the spec patch.

### 7. Stub (ADR 0006)
New `STUB_SCENARIO` values (stub server) and seed additions (`tools/stub/body-log-seed.sql`, psql variable
`scenario`, default `default`). Switching scenario needs a fresh **stub** volume only (never `down -v`, ADR 0006).

| # | Scenario | How |
|---|---|---|
| T1 | Good day | `good-day`: today READY, all five signs IN_LINE, every range IN_RANGE, load inside the normal week, 7 h 50 against a 7 h 30 need; seed rates H2 `lower-back` MILD (no cap) → call GO, lead RECOVERY RECOVERED, sleep GOOD. |
| T2 | Night not in yet | `night-pending`: today's sleep and HRV are empty all day; seeded `first_synced_at` for the last 14 dates (07:30 / 09:30 local) → `PENDING`, `expectedAround`, `yesterday`, Presteren and spots still answered. |
| T3 | Warming up | `new`: data only for days −4..0, onboarding shape (no HRV band, no `restingValue`) → `learning.day 5`, recovery LEARNING 5/14 (have from `nightsNeeded`), sleep from Garmin need, performing LEARNING 5/28. |
| T4 | Healing with ≥ 3 past episodes | all scenarios (seed H8): `gastrocnemius-right` STIFF closed by GONE after 5, 5 and 6 days (between D−120 and D−30, not overlapping H1–H4), open episode onset D−3 MODERATE, D−1 rated MILD + BETTER → `day 4`, `usual 5/5/6 n 3`, `ON_TRACK`. |
| T5 | Evening | any scenario with `GARMINCOACH_STATUS_PHASEOVERRIDE=EVENING` on `backend-stub` → `bedtimeAround`, `usualWake`, `bodyBattery.today`, `stress.usual` from seeded `daily_progress` rows (14 days) → IN_LINE (morning word stays); BUSY in `good-day`, whose today stress is set high. |
| T6 | After session | default after 08:00 local (the ADR 0008 S6 07:40 walk has ended) or override `AFTER_SESSION`. |
| T7 | No training in 28 days | `no-training`: no activities in `[D−27, D]` → `NO_TRAINING`, fits empty, effect null. |
| T8 | Feel vs data | seed `scenario=feel-higher` (with stub `default`): today's check-in energy 5 under the EASY call → `FEEL_HIGHER`; seed `feel-lower`: energy 1 → ENERGY_LOW leads, `FEEL_LOWER`. |
`default` stays ADR 0009 H7 (EASY, short night) and gains T4 and the seeded arrivals.

### 8. Test plan
- **core unit (fakes, no mocks):** each rule object table-driven at every edge (S3 ±15 % floor, `high + IQR`, < 3
  weeks; S4 every off/far-off combination incl. GARMIN_BALANCED vs SD28 and sign-only off; S5 at p = 0.8499/0.85/
  0.8999/0.90, no-need fallback, BUSY at mean + sd, stress level 25/26, 50/51, 75/76; S8 every reason row, the skip cases and
  each fallback; S10 every tier pair; S11 TE edges 1.99/2.0/2.99/3.0; S12a counts and mean-z invariants; S13–S15
  every healing state, 2 vs 3 GONE episodes, LAPSED excluded, day count, `days[]` gaps; S16 each metric incl. < 4
  values; S16a a week with no nights; S17 17:59/18:00/03:59/04:00 and an unfinished session; S18 round-down; S19
  11:59/12:00; S20 4 vs 5 arrivals, other-date arrivals ignored). Invariants: lead state equals the named domain's
  state; no recovery `SIGN_WORSE` with RECOVERED; no sleep `SIGN_WORSE` with GOOD; `HomeService` call ==
  `StatusService` call for the same fakes. The cases also go into `docs/adr/0014-status-cases.json` (architect
  reviews) so the rules are readable outside code.
- **app (Testcontainers + WireMock):** V9 upsert keeps the first arrival across re-syncs and never invents one for an
  existing row; `/api/status` and `/api/healing/{part}` end-to-end JSON shape; `400 INVALID_PART`; query count bounded
  (as ADR 0013); phase override bean.
- **stub:** a test syncs each scenario T1–T8 and asserts the codes through the services (as ADR 0009 §9).
- **contract fixtures (web `frontend/lib` + mobile `shared` commonTest, one payload per branch, each rendered):**
  `night` IN / PENDING with and without `expectedAround` / MISSING; `yesterday` null and with nulls; `learning.active`
  true/false; every `lead.domain` incl. BODY with `part` and RECOVERY with and without `session`; `call.status
  INSUFFICIENT_DATA` (`step`, `baseLevel` null, readiness nulls); `because` 0/1/2; `checkin.done` false; each
  `disagreement` incl. null; `fits` empty and with PATTERN; each state of the three domains and each Availability
  status (LEARNING with have/need); `normalWeek: null`; `todaySessions: []`; `vo2max`/`fitnessAge` null; `mix28d`
  empty; a Spot per `healingState`, `usual` null, `days` with null entries; `stress`/`bodyBattery`/`bedtimeAround`/
  `usualWake`/`needTonightMinutes`/`debt7dMinutes` null; `effectOfTheDay` null and TIME_OF_DAY with two groups of
  points; `thenVsNow` rows with null sides; a `weeks` entry with zero nights; healing `open: null` and `patterns: null`.

## Rulings
| # | Ruling |
|---|---|
| S1 | New endpoints `GET /api/status` and `GET /api/healing/{part}`; additive only, no existing contract changes. |
| S2 | Vandaag reads `/api/status` + `/api/home` in parallel (answers vs chores); status repeats only the check-in facts the verdict needs. Re-read both after a write. |
| S3 | Presteren word from the current rolling week vs the normal week (P25–P75 of ≤ 8 past rolling weeks, ≥ 3 needed, floored to ±15 % of the median); MUCH_MORE beyond one band width above; NO_TRAINING with no session in 28 days. No ratio, no zone. |
| S4 | Herstel word over HRV/RHR/BB at wake: off = bad side of the ADR 0011 range OR an ADR 0009 WORSE sign; far off = beyond 2 SD (HRV: below Garmin `lowUpper`). 0 off RECOVERED, 1–2 IN_PROGRESS, 3 or any far off BEHIND; ≥ 2 judged. |
| S5 | Slaap word from percent of Garmin's sleep need (< 85 SHORT, < 90 or a duration WORSE sign NEARLY_ENOUGH, else GOOD), RESTLESS from the sleep score range/sign; EVENING BUSY from same-time-of-day stress snapshots (≥ 5 days, ≥ mean + 1 SD), else the morning word stays. Stress level words use Garmin's 0–25/26–50/51–75/76–100 scale. |
| S6 | Intensity minutes 7 d = sum of `moderate + 2·vigorous` over `[D−6, D]` (today so far), goal = the latest weekly goal. |
| S7 | Availability per domain with its own count: recovery 14 nights (ADR 0011 U5), performing 28 days (ADR 0004 R6), sleep from night 1 with Garmin's need. Pending = availability NOT_IN_YET, not a state code. |
| S8 | The verdict lead is computed in the backend only: night pending first; then the first call reason whose domain agrees (table §4); else LEARNING, RECOVERY, SLEEP_STRESS, NONE. The first sentence uses the lead domain's own word. |
| S8a | A RECOVERY / SLEEP_STRESS / PERFORMING reason qualifies as lead only when that domain's state is non-null (amended twice: t3 fixture, then review on t2-night-missing). |
| S8b | `lead.session` is served only when the lead state is IN_PROGRESS or BEHIND (review nit). |
| S7a | Recovery LEARNING progress: `have` = 14 − the 2nd-smallest `nightsNeeded` among HRV/RHR/BB (recovery becomes OK once 2 metrics are judged), so the counter moves every night (review; replaces "max"). |
| S13a | Fits: with call INSUFFICIENT_DATA both lists are empty, PATTERN avoids included (§4 holds). T7's "fits empty" is corrected: T7 serves the EASY level rules (avoid HARD types), as §4 says. |
| S16b | VO2 `change12w` baseline: the newest value within 28 days around D−84; none → null (review nit). |
| S28-result | Run 2026-11-23 on a copy of the user's DB, 180 mornings, 0 failed. performing BUILDING 18 / HOLDING 34 / LOWER 21 / MUCH_MORE 13 / learning 13 %; recovery RECOVERED 59 / IN_PROGRESS 14 / BEHIND 21 / learning 6 %; sleep GOOD 65 / NEARLY_ENOUGH 9 / RESTLESS 12 / SHORT 14 %. Flag: GOOD 65 % > 60 %. **Accepted, not retuned** (main as architect): GOOD requires ≥ 90 % of Garmin's sleep need and no WORSE sign, so those nights were genuinely enough; a stricter cut would call adequate nights short. The ADR is frozen with this result. |
| S9 | `because` = first 2 LIMITS call reasons without READINESS (amended: SUPPORTS excluded), verbatim ADR 0009 shapes (they carry factor, sport, part). |
| S10 | Disagreement compares the energy tier with the call tier: FEEL_HIGHER at 2 tiers above, FEEL_LOWER when ENERGY_LOW set the level; never changes the call. |
| S11 | Fits from the user's own types over 56 days and median TE (LIGHT < 2.0/1.0, HARD ≥ 3.0/2.0); avoid by level, and by an OK WORSE pain pattern of an open spot (with part and kind). Types only, never movements. |
| S12 | Effect of the day: first ranked OK + CLEAR + BETTER TYPE/TIME_OF_DAY card whose type fits today; else null. S12a: it carries one point per session (delta, z) for its headline metric, consistent with the card's means by test. |
| S13 | All open spots served (length = spotsTotal), ordered by latest entry, severity, catalogue; each with per-day severity since onset and `answeredToday`. |
| S14 | Closed episodes come from the existing ADR 0009 walk (GONE or LAPSED), no new table. |
| S15 | Usual duration = P25/P50/P75 of the last ≤ 8 GONE episodes of part + onset kind, shown from 3; healing state by the §4 first-match list (7 codes, NL words in system.md §9.1). |
| S16 | Then vs now: 7-day means 4 weeks apart for RHR/HRV/sleep (≥ 4 values, 0.5 × personal SD bar), VO2 max (≥ 1.0), pain days over 4-week windows (≥ 3). S16a: 8 ISO-week rows for Verloop; past call levels are not served. |
| S17 | Phase: EVENING 18:00–04:00, AFTER_SESSION once today's first session is stored and ended, else MORNING; positions never move. Dev-only override property for the stub. |
| S18 | Bedtime = median wake − latest sleep need, rounded down to 15 min, evening only; `usualWake` and `needTonightMinutes` are served too. |
| S19 | Night IN / PENDING (before 12:00) / MISSING; provisional advice while not IN. |
| S20 | V9 `sleep.first_synced_at`, set only when a night's `sleep_seconds` first appears; no backfill. |
| S21 | Expected arrival = median arrival here (≥ 5 of 14 same-day arrivals), stated as arrival in GarminCoach; the copy offers the manual sync (`POST /api/sync`). |
| S22 | VO2 max: GENERIC sport, else CYCLING; `precise_value` else `value`, 1 decimal; 13 weekly points; change over 12 weeks UP/DOWN only at ≥ 1.0. Fitness age: latest snapshot + 12-week change. Served on status, not added to `/api/history`. |
| S23 | Training-effect mix from the existing `activity.training_effect_label` column, 28 days; no migration (corrects audit G10). |
| S24 | `learning.day` = D − first stored day + 1, `active` while < 28; per-domain counts in Availability. |
| S25 | Codes and numbers only; copy NL + EN in the clients; healing and patterns keep ADR 0009 §4 guardrails ("in je data", physio line, no diagnosis). |
| S26 | `call`, `readiness`, ranges, reasons and effect cards are served verbatim from the existing services, never recomputed; `CallAssembler` makes `/api/home` and `/api/status` share one call and gives `baseLevel`. |
| S27 | Stub scenarios T1–T8; scenario switch = fresh stub volume only. |
| S28 | Freeze gate: before the build is merged, main runs a counts-only distribution of each domain state over the user's last 180 days (no values read). If one state covers > 60 % of days, or BEHIND / SHORT / MUCH_MORE > 25 %, the architect retunes the constant in this ADR before merging. |

## Reconciliation with system.md (§9.1, §9.2, §10, §13)
Two passes: system.md §13 (team-lead, 2026-11-23) and ux-v3-system's R1–R7 after it aligned system.md to this ADR.
**Final codes are the ones system.md §9.1 now uses**; this ADR follows them.

| system.md asks | ADR 0014 answer |
|---|---|
| `phase` MORNING / AFTER_SESSION / EVENING, EVENING from 18:00 or before 04:00 | `phase`, S17 (same) |
| `verdict.lead` served, domains RECOVERY / SLEEP_STRESS / PERFORMING / BODY / FEEL / NIGHT_PENDING / LEARNING / NONE | S8, backend only (team-lead). Plus `lead.session` for "nog bezig met {zaterdag}" (optional for the client). |
| **R1** receipt cap sentence "66 geeft Gewone dag" | `verdict.baseLevel` (S26); the client does not map the band itself |
| Because movers { factor, direction, sport, date } | `because` = verbatim ADR 0009 reasons (metric, typeKey, part, kind); SIGN_WORSE is always the bad direction; HARD_YESTERDAY's date is D−1 |
| Disagreement line (§9.2 uses `feel.agreement` YOU_HIGHER + `gap` 2) | **Changed:** `verdict.disagreement` FEEL_HIGHER / FEEL_LOWER / NONE plus `verdict.checkin` { done, energy, spotAnswers }. The copy compares the feeling with the *advice* ("je cijfers zeggen rustig aan"), so the rule compares with the call tier, not the readiness band (S10). system.md §9.2 must read `disagreement == FEEL_HIGHER`; the FEEL template reads `checkin.energy`. |
| performing NO_TRAINING; sleepStress GOOD / NEARLY_ENOUGH / SHORT / RESTLESS / BUSY (evening only, no calm word) | S3, S5 (same) |
| healing NEW / IMPROVING / ON_TRACK / UNCHANGED / WORSE / SLOWER_THAN_USUAL / NEARLY_GONE | S15 (same) |
| availability NOT_IN_YET / NO_DATA / LEARNING with per-domain counts (Slaap werkt al · Herstel n/14 · Presteren n/28) | Availability, S7 |
| **R2 / R6** "Vandaag: yoga 0:45, licht"; yoga block on the evening Body Battery curve | `performing.todaySessions[]` { typeKey, start, end, durationMinutes, intensity, load, label } (replaces the draft's `today` summary) |
| **R3** this week's sports per day (wide) | `performing.days[].typeKeys` (by load desc) |
| **R4** intensity minutes (G8) | `performing.intensityMinutes7d` { total, goal } is served (S6); it can go back into Cijfers |
| **R5** HealMini severity per day, no extra request per spot | `Spot.days[]` { date, severity, answer } from onset to today, inside `/api/status` |
| **R7** Verloop week rows | `weeks[]` (8 ISO weeks) { performingState, recoveredMornings, judgedMornings, shortNights, nights } (S16a) |
| Verloop day rows { date, level, readiness, sport } | readiness from `/api/history`, sport from `performing.days`; **level not served**: past calls cannot be rebuilt (ADR 0011 U8) |
| `rhr`, `bodyBatteryWake` { value, range } | `recovery.metrics[]` (all three with the ADR 0011 range) |
| spotsTotal | all spots are served; total = `spots.length` |
| `needTonightMinutes`, `usualWake`, `bodyBatteryNow`, `bodyBatteryDay[]`, `bedtimeAround` | served (S18; bedtime rounded down to 15 min) |
| night pending: usual sync time, `lastSyncAt`, `yesterday` | `night.expectedAround` = arrival **in GarminCoach** (S21; copy "komt hier meestal binnen rond 07:30" + Nu ophalen, done in system.md), `lastSyncedAt`, `yesterday` |
| Spot page { reports with sessionThatDay, pastEpisodes, associations } | `GET /api/healing/{part}` (`reports[].sessionsThatDay`, `past[]`, `patterns`); no `note` (the body log stores none) |
| Verloop `thenVsNow[]` (pain days per 4 weeks) | S16 |
| Cijfers load 8 weeks; VO2 max 12 weeks + fitness age | `performing.days[]` (acute7d, chronic28dWeekly); `performing.fitness`; `/api/history` unchanged (S22) |
| "Bij jou gezien" draws one dot per session | `effectOfTheDay.card` + `points[]` (team-lead), S12a |
| Liever niet names a sport ("Basketbal, zolang je rechterkuit stijf is") | `fits.avoid[]` { typeKey, part, kind }; never movements |
| Body-part names | client maps ADR 0009 ids to NL/EN |

No open items remain on the backend side. The one system.md change still needed is the disagreement row above.

## Consequences
- One cheap read per Today load, computed from existing tables; no cache unless measured slow.
- The domain words are our own transparent rules; changing a constant changes history views, acceptable because
  everything is computed on read.
- `expectedAround` and `usual` need time: about 5 mornings after deploy, and 3 "Weg" answers per part + kind. Users
  who never answer "Weg" never get a usual duration (honest, and a reason for the check-in to offer "Weg").
- Open risks: thresholds unvalidated on real data until S28; Body Battery has ~6 points a day, so the evening curve is
  coarse; the sync schedule limits how soon "the night is in"; a morning sleep poll in the snapshot check is a
  possible follow-up (a sync change, not in this ADR); the Verloop weeks make status the heaviest read (56 days of
  batched dashboards), covered by the query-count test.

## Amendment 2026-11-24 (ADR 0020)
- `performing.week` (always present; ADR 0020 §6) and `weeks[].fitness` (Verloop, S16a). S8 lead table:
  `WEEK_CAREFUL` / `WEEK_FITTER` walk on (ADR 0020 W4). S26: `CallAssembler` takes the week verdict for both endpoints.

## Amendment 2026-12-03 (backlog batch 5: B23, B10, B20; architect)

Brief: `docs/design/v4/batch5.md`. Design decisions D83 (B23) and D84 (B10/B20) in `docs/design/v4/decisions.md`; the
words are in `docs/design/v3/system.md` §9.2 and §9.3 (B23/B10 rows dated 2026-12-03).

- **S8c (B23, owner's real use 2026-12-03): a BEHIND lead under a call that allows training names the metric.** The
  owner saw "Je herstel loopt achter. Je kunt gewoon trainen." under Gewone dag (readiness 83): a state that reads as a
  warning stacked on an advice that allows training (design anti-pattern "copy that contradicts the call", retro 020).
  The served lead is unchanged (S8 still decides `domain`/`state` in the backend only; no REST change); the client
  picks the template, as system.md §9.2 says, from data `/api/status` already serves:
  1. Applies when `lead.domain == RECOVERY`, `lead.state == BEHIND`, `call.status == OK` and `call.level` is NORMAL or
     GO. Under EASY and REST the stronger sentence "Je herstel loopt achter." stays (the call already says it).
  2. Sentence 1 = the first metric of `recovery.metrics` (served order HRV, RESTING_HR, BODY_BATTERY_AT_WAKE) with
     `farOff == true`, worded "Je {metric} ligt vandaag flink {onder/boven} je normaal." (`lead.behindFar.<METRIC>`);
     with no far-off metric (S4: then all three are off) "HRV, rusthartslag en Body Battery zijn vandaag alle drie minder
     goed." (`lead.behindAll`; words of 2026-12-16, S32). A served BEHIND with neither (impossible by S4) keeps `lead.behind`.
     "Vandaag", not "vannacht": D81 rule 2 (Garmin files the reading under the wake-up date) and the glossary ban.
  3. Sentence 2 under such a lead = one sentence that carries the caution: with a planned session today (ADR 0025 A19
     `hasPlannedToday`) "Train zoals gepland; houd het rustig als het zwaar voelt." (`act.behindPlanned`), else "Je kunt
     gewoon trainen; houd het rustig als het zwaar voelt." (`act.behindNoPlan`). It replaces `act.GO`, `act.NORMAL`
     and `act.normalNoPlan` only where those would be chosen: the night-pending, evening, after-session-easy and
     learning branches of sentence 2 keep their order and words. The spoken verdict (§11) follows automatically.
     *(2026-12-16: beside a session heavier than the call the no-plan sentences stand; S30.)*
  4. Tests (behaviour names, both clients' status copy tests, NL and EN): `a far-off HRV under a normal call names the
     metric and keeps the caution in the advice`, `a far-off resting heart rate under a go call names it`, `a far-off
     Body Battery names it`, `the first far-off metric wins in the served order`, `all three off without a far-off
     metric names all three`, `under an easy or rest call the behind lead keeps its own sentence`, `the caution names
     the plan only when today has a planned session`, `the spoken verdict carries the new sentences`.
- **S9a (B23): the because line is one link to the first mover's page.** *(2026-12-16: the reason stands in the hero
  when S31 gives a line there, and this card line is then absent; the targets below hold for both. The mover words are S32's.)*
  "Vooral door ● HRV onder je normaal." could
  not be tapped. The line (both clients, every place it is drawn: phone under the prompt slot, wide in the verdict)
  becomes ONE link whose target is decided by the **first** mover in `verdict.because`:
  | First mover | Web | App (`TodaySub` key) |
  |---|---|---|
  | `SIGN_WORSE` HRV / RESTING_HR / BODY_BATTERY_AT_WAKE | `/herstel#herstel-hrv` / `#herstel-rhr` / `#herstel-bb` | `herstel:hrv` / `herstel:rhr` / `herstel:bb` |
  | `SIGN_WORSE` SLEEP_SCORE / SLEEP_DURATION | `/slaap` | `slaap` |
  | `HARD_YESTERDAY`, `LOAD_HIGH`, `WEEK_CAREFUL` | `/presteren` | `presteren` |
  | `COMPLAINT` (+ part) | `/body/{part}` | `heal:{part}` |
  | `ENERGY_LOW`, or no mover | no link | no link |
  The state sentences in the because slot (night pending, missing, learning, FEEL_LOWER, evening, after-session) are
  never a link. The lead (sentence 1) is **not** a link: the verdict is one heading with one spoken sentence (§11) and
  two adjacent links to one page would say the same thing twice; the because line sits right under it. Visible: the
  line as now plus a trailing " ›" in `ink3` (the "Gereedheid 83 ›" door pattern), hit target ≥ 44 pt. Spoken: ONE
  link whose label is the plain line followed by `because.opens` ("Vooral door lagere HRV. Opent Herstel.");
  in the app the line stops being hidden from accessibility (it was hidden because it carried nothing to act on).
  **Focus on the metric.** Web: each Herstel metric card (`components/status/DomainView.tsx`, the `m-{id}` sections)
  gets `id="herstel-{hrv|rhr|bb}"` and `tabIndex={-1}`; once the cards render, a hash naming one scrolls it into view
  (instant under `prefers-reduced-motion`) and focuses it, once per mount. App: `TodaySub.DomainPage` gains an optional
  focus (`herstel:hrv|rhr|bb` parse and key; plain `herstel` unchanged); `DomainPageV4` brings that card into view once
  when it is composed. The iOS shell treats `herstel:<m>` as the Herstel domain page (title `domainRecovery`, the
  switcher shows Herstel selected and switching drops the focus): `ScreenViewController.kt` `ShellTitle` and
  `GarminCoachApp.swift` `isDomain`/picker use the part before ":". Tests: `a recovery mover links to Herstel at that
  metric`, `a sleep mover links to Slaap`, `a load mover links to Presteren`, `a complaint links to its spot page`,
  `an energy mover or a state sentence is no link`, `the link's spoken label is the line and the page it opens`,
  `opening Herstel at a metric scrolls to and focuses that card` (web), `herstel focus keys parse and round-trip` (app).
- **S16c (B10, B20): Verloop weeks carry km and load per sport.** `weeks[]` gains `sports` (always present, `[]` when
  the week has no session):
  ```jsonc
  "sports": [ { "typeKey": "running", "sessions": 3, "distanceMeters": 21400, "load": 312.0 },
              { "typeKey": "walking", "sessions": 3, "distanceMeters": 5200, "load": null } ]
  ```
  1. Source: the sessions S3 already reads (`StatusQueries.sessions`, 120 days ⊇ 8 weeks; no new query).
     `StatusSession` gains `distanceMeters: Double?` (`activity.distance_meters`).
  2. Per ISO week (dates `≤ today`, local start date): one entry per `typeKey` (verbatim; a null `typeKey` is its own
     entry with `typeKey: null`). `sessions` = count; `distanceMeters` = the sum of the positive distances rounded to a
     whole metre, null when no session of that type has one; `load` = the sum of the non-null `trainingLoad`, one
     decimal, null when none has one. Order: `sessions` desc, then `distanceMeters` desc (null last), then `typeKey`.
  3. Walking (B20) is no separate field: `walking` and `hiking` are entries like any other type, so a walker reads
     "Wandelen 3 keer · 5,2 km" per week, four weeks under each other (D84).
  4. Additive: old clients ignore it; new clients read an absent `sports` as `[]`.
  5. Tests (core, `VerloopWeeksTest`): `a week sums distance and load per sport type`, `a type without distance or
     load has nulls, not zeros`, `sports are ordered by sessions then distance`, `the current week counts only up to
     today`, `a week without sessions has no sports`; the status JSON shape test writes `sports` into
     `docs/adr/0014-fixtures/` (the clients' copies follow).

## Amendment 2026-12-05 (ADR 0033 §4, §5.1, §5.2, §5.5)
- `verdict.call` gains `basis` (`GARMIN | CHECKIN`); a CHECKIN call has five `NO_DATA` signs and its own Vandaag words
  (ADR 0033 §13.1).
- Without a Garmin (mode NONE) Vandaag shows no Presteren/Herstel/Slaap answers, no doors to them, no "Wat we al
  kennen" and no "Nog geen gegevens" banner; the top line ends in "Zonder Garmin".
- During the first backfill (call INSUFFICIENT_DATA, fewer than 14 days with data) the headline is ADR 0033
  `today.first` / `today.firstDeck`.
- `weeks[].sports` (S16c) also counts manual workouts (sessions and distance; load unchanged).

## Amendment 2026-12-16 (Vandaag: the plan beside the advice, the reason under it, one "normaal"; owner's yes; architect)

Source: `docs/design/ux/2026-12-16-vandaag.md` (F1, F2, F3). No REST change: both clients compute S29–S32 from
`/api/status` and `/api/week`, and both pass `docs/adr/0014-today-line-cases.json`. Build index with the file lists:
`docs/proposals/ux-vandaag-1-rulings.md`.

- **S29 The sign on a planned session (Vandaag only, per session).** Session steps REST 1, EASY 2, NORMAL 3, HARD 4; call
  steps REST 1, EASY 2, NORMAL 3, GO 4.
  1. No sign at all when the item is not PLANNED or MOVED, when `call.status != OK` or `level` is null, or when a GARMIN
     night is PENDING (the stair shows no step then).
  2. **HARDER** when the session's step is known, is not REST and is higher than the call's step: "Zwaarder dan je
     advies" (`plan.sign.harder`), on EASY, REST and NORMAL; on GO it cannot occur.
  3. Else **BETTER_NOT** when a served `fits.avoid` row with `because == PATTERN` and a `part` has a `typeKey` of the item's
     kind (table `kindTypeKeys` in the case file, a copy of `PlanModels.kt:38-51`): "Liever niet: je {onderrug}"
     (`plan.sign.betterNot`), on every level, GO too. The first served row that matches gives the part. A `LEVEL` row gives
     no sign.
  4. Only one sign per session; HARDER wins. It follows the served data alone, so it stays after "Hou het plan" and goes
     when the session or the advice changes.
- **S30 Sentence 2 does not say "as planned" over a heavier session.** In S8c.3 and ADR 0025 A19 "a planned session today"
  becomes "a planned session today, and no item that is not SKIPPED is heavier than the call" (the step test of S29.2; DONE
  counts, so the sentence does not turn back after training). Otherwise the no-plan sentences stand: "Je kunt gewoon
  trainen." and `act.behindNoPlan`. On a CHECKIN call without reasons `nog.good.s2` gives way the same way.
- **S31 One reason line in the hero, under sentence 2.**
  1. **No line** when: the first-sync headline stands, `call` is not OK or has no level, `basis` is CHECKIN, the night is
     PENDING or MISSING, the lead is LEARNING, `disagreement` is FEEL_LOWER, the phase is EVENING, or it is AFTER_SESSION with a
     session today. The why card then keeps what it says now.
  2. **With movers** (max two of `because`, in served order): leave out the ones the headline already names, then
     | Headline (lead) | Names |
     |---|---|
     | BODY with `part` | the COMPLAINT of that part |
     | RECOVERY IN_PROGRESS with `lead.session` on D−1 | HARD_YESTERDAY |
     | RECOVERY BEHIND under NORMAL or GO: `behindFar` · `behindAll` | that metric's SIGN_WORSE · all three |
     | SLEEP_STRESS SHORT or NEARLY_ENOUGH · RESTLESS | SIGN_WORSE SLEEP_DURATION · SLEEP_SCORE |
     | PERFORMING BUILDING or MUCH_MORE | LOAD_HIGH |
     | FEEL | ENERGY_LOW |

     Nothing left = no line. Else the opening "Ook door " when something was left out; otherwise "Door " on EASY and REST and
     "Niet voluit door " on NORMAL (a reason there only keeps the day from being a hard one). Two movers join with " en ".
  3. **Without movers**, on NORMAL and GO only, from `recovery.metrics` (needs `recovery.state`; judged metrics in served
     order): none off "{HRV} en {rusthartslag} zijn in orde" (the first two); one off "{Body Battery} lager, de rest in orde", but
     with only two values judged the other one is named, "{HRV} lager, {rusthartslag} in orde" (EN "… lower, … looks good"): "de rest"
     would speak for a value nobody measured (lead, 2026-12-16); two off "{HRV} lager, {rusthartslag} hoger"; when the headline names a value that is off, only "Ook {lagere Body Battery}" for what is
     left, or no line. The direction is fixed by S4: HRV and Body Battery "lager", resting heart rate "hoger". On EASY and REST
     without movers there is no line: the readiness number above the headline is then the reason (S9 keeps it out of `because`).
  4. **Link:** the whole line is ONE link, " ›" at the end, no full stop, no metric marks. Target = S9a for the first mover
     that is **shown**; the lines of point 3 go to Herstel (`/herstel` · `herstel`); a line whose first mover is ENERGY_LOW is
     plain text. Spoken: the line, a full stop, then `because.opens`. It comes right after the headline in the spoken order.
  5. **One place per page.** The why card draws its movers line only when the hero draws no line (S31.1, "the headline is
     the whole cause", or the app's fold dropped it: `docs/design/v5/system.md` §13.4). With a hero line the card starts at
     the notes or Past / Liever niet; without any content there is no card.
  6. **The states of point 1 say the same on both clients** *(2026-12-24, #213)*. The why card's line is the first of these that holds:
     no night today and something was fetched ("Herstel en slaap slaan we vandaag over; de rest weet je al.") · lead LEARNING ·
     FEEL_LOWER · EVENING with a Body Battery value · AFTER_SESSION with a session today, unless WEEK_CAREFUL is a mover (ADR 0048
     R33): "Vandaag {basketbal 1:12}, {zwaar}." (EN "Today …") · the movers. So an evening without a Body Battery names the reasons
     and never leaves the line empty. Only the movers are a link (S9a); a sentence is plain text that a screen reader reads. Two
     exceptions: an awaited night is said by the app in its hero and by the web in this line, and a CHECKIN call has its movers
     alone (ADR 0033). The rest note ("Rust telt mee …") of a GARMIN call stands only with a night in, and not in the evening. The
     English words are the web's. Cases: `heroReason` with `card: OWN`.
- **S32 "Normaal" means the 28-day range, nowhere else.** Which values count as off does not change (S4). A value that is only worse than
  the last 7 days is called "lager" or "hoger", never "onder/boven je normaal":
  - the movers: "lagere HRV", "hogere rusthartslag", "lagere Body Battery", "lagere slaapscore" (EN "lower HRV", "higher resting heart
    rate", "lower Body Battery", "a lower sleep score"), in the hero and in "Vooral door …"; "weinig energie" / "low energy" in
    both clients (the web said "je lage energie");
  - all three off: "HRV, rusthartslag en Body Battery zijn vandaag alle drie minder goed." and, after the values, ": vandaag alle
    drie minder goed.";
  - the Herstel card of a value IN_RANGE whose sign is WORSE adds ", maar {hoger} dan de laatste 7 dagen".
  `behindFar` keeps "flink onder/boven je normaal": far off is always outside the range (`RecoveryRules.kt:64,73-81`).
