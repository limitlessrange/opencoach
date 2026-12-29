# ADR 0021: Week planner and coach (a language model plans, deterministic rules guard)

- Status: accepted (2026-11-29, shaping answers in `agent-os/specs/2026-11-29-1032-week-planner-coach/shape.md`)
- Roadmap: new level. Reverses the "Deprioritised (2026-11-20): Outside-LLM AI coach" line (see §0).
- Slice 1 of 3. Slice 2 (food log + daily target) and slice 3 (more providers, ICS export, push) get their own ADRs.

## Context
The user asked for help getting a grip on weight, meals and activities, and for GarminCoach to be a real coach.
GarminCoach explains the past and today, but never plans ahead and never talks back.
This level adds a week plan (workouts in free calendar slots, meals from the user's Mealie), a Sunday draft, a
mid-week adjust, a coach chat, and the weight trend from Garmin.

User decisions (2026-11-29):
1. An outside language model is OK ("Claude or Gemini would be good"). It **plans**; the existing deterministic
   signals are **guardrails it can't overrule**.
2. The model must be **easily exchangeable**: "we can decide what LLM we choose later (local, Gemini or Claude)". The
   first real provider will be Gemini (key on the server).
3. Calendar: secret **ICS feed URLs**, read-only, any provider.
4. Mealie: the coach **writes meal plans into Mealie** from the user's Mealie recipes.
5. Weight is weighed in Garmin. Food logging (MyFitnessPal replacement) is slice 2.
6. Web + app, design v4. The user is away: Mealie, calendar and model key checks run at the end (§13 real-data check);
   everything is built against stubs and a fake model first.

Facts checked (2026-11-29): `docs/garmin/personal-api-schemas.txt:114-122` (weight `all` and `range`), `:39-42`
(effective weight goal), `DateWeightDTO` `:1329`, `WeightRangeDTO` `:1344`, `UserGoalHighLowRangeDTO` `:773`.
Mealie v2 docs: long-lived API tokens (`/user/profile/api-tokens`), meal plans at `/api/households/mealplans`.
NOT verified yet: the user's Mealie version, its `entryType` values, how many recipes carry nutrition, the weight unit
(grams expected, as everywhere else in Garmin) → each is a ruling to confirm in §13.

## 0. Health data leaves the server (user decision, recorded)
- What may be sent to the model provider: the computed `CoachContext` of §2 only (words, numbers and dates GarminCoach
  computed, user-entered profile text, recipe names, free/busy intervals without titles).
- What is never sent: Garmin raw JSON, any key/token/password/ICS URL/Mealie token, calendar event titles or
  locations, other users' data, user names or e-mail addresses. A test asserts this on the serialized request (§12).
- Opt-in per user, **off by default** (`coach_profile.enabled`). Without opt-in the planner still works in
  `FALLBACK` mode (deterministic, §3.4), so nothing ever leaves the server for that user.
- The admin puts the provider key in `backend.env`. The key is never in the DB, the UI or a log line.
- Roadmap: "Deprioritised: Outside-LLM AI coach" is replaced by a pointer to this ADR. Fixed-template sentences
  elsewhere (today's call, weekly verdict) stay template-based.

## 1. Language model port (provider-neutral; swapping provider = config)
Core owns the conversation loop, the repair loop and the guardrails; an adapter only translates one request.

```kotlin
// core/coach/port/LanguageModel.kt (no Jackson, no HTTP; JSON travels as String)
interface LanguageModel {
    val status: ModelStatus                       // AVAILABLE | NOT_CONFIGURED
    fun complete(request: ModelRequest): ModelReply   // throws ModelException
}
data class ModelRequest(
    val purpose: ModelPurpose,                    // DRAFT_WEEK | REPAIR_WEEK | ADJUST | CHAT
    val system: String,
    val messages: List<ModelMessage>,
    val tools: List<ToolSpec> = emptyList(),
    val responseSchema: String? = null,           // JSON Schema text; the adapter asks for JSON output if it can
)
sealed interface ModelMessage {
    data class User(val text: String) : ModelMessage
    data class Assistant(val text: String?, val toolCalls: List<ToolCall> = emptyList()) : ModelMessage
    data class ToolResult(val callId: String, val name: String, val json: String, val isError: Boolean = false) : ModelMessage
}
data class ToolSpec(val name: String, val description: String, val parametersSchema: String)
data class ToolCall(val id: String, val name: String, val argumentsJson: String)
data class ModelReply(val text: String?, val toolCalls: List<ToolCall>, val stop: ModelStop) // END | TOOL_CALLS | LENGTH | REFUSED
sealed class ModelException(message: String) : RuntimeException(message) {
    class Unavailable(message: String) : ModelException(message)   // network, 5xx, timeout
    class RateLimited(message: String) : ModelException(message)   // 429
    class Rejected(message: String) : ModelException(message)      // 400/401/403: config or key problem
}
```

Adapters in `app/coach/model/`, chosen by `garmincoach.coach.provider`:

| provider | adapter | covers |
|---|---|---|
| `none` (default) | `NotConfiguredLanguageModel` | status NOT_CONFIGURED; the planner runs FALLBACK |
| `openai-compatible` | `OpenAiCompatibleLanguageModel` (JDK `HttpClient` + Jackson, no SDK) | **Gemini** (`https://generativelanguage.googleapis.com/v1beta/openai/`), local Ollama / LM Studio / vLLM (`http://host:11434/v1/`), any `/chat/completions` server |
| `fake` | `FakeLanguageModel` | stub stack and tests: deterministic, reads the context, plans a valid week, answers chat from a script |
| later: `anthropic` | `AnthropicLanguageModel` on the official Java SDK (`com.anthropic:anthropic-java`) | Claude; never through an OpenAI-compatible shim |

Config (`backend.env` / `application.yml`; env names in this ADR use the old `GARMINCOACH_` prefix: since ADR 0039
phase 2 they are `OPENCOACH_*`, and the API key env is `OPENCOACH_COACH_APIKEY`):
```
garmincoach.coach.provider=openai-compatible
garmincoach.coach.base-url=https://generativelanguage.googleapis.com/v1beta/openai/
garmincoach.coach.model=<model id, e.g. a current Gemini Flash>
GARMINCOACH_COACH_API_KEY=...            # env only; optional for local servers; sent as "Authorization: Bearer"
garmincoach.coach.timeout=90s
garmincoach.coach.structured-output=true  # send response_format json_schema; false for servers that reject it
garmincoach.coach.daily-chat-limit=40     # per user, cost guard
```
- The OpenAI-compatible adapter sends `model`, `messages` (system first), `tools` (`type: function`), and, when
  `responseSchema` is set and `structured-output=true`, `response_format: {type: json_schema, json_schema: {name,
  schema, strict: true}}`. It maps `finish_reason` `stop`→END, `tool_calls`→TOOL_CALLS, `length`→LENGTH,
  `content_filter`→REFUSED. 401/403/400 → Rejected, 429 → RateLimited, 5xx/timeout/IO → Unavailable (no retry inside
  the adapter; core decides).
- Core never trusts structured output: it parses and validates every JSON reply itself (§3.3), so a provider without
  JSON mode still works.
- Key handling follows `global/secrets.md`: never logged, never in exception messages or ProblemDetail; error bodies
  from the provider are not logged verbatim (they can echo input), only status + a values-free shape.

## 2. CoachContext (what the model sees; built in core from ports, serialized by core to JSON text)
- `today` (date, weekday), `week` (ISO week, dates), zone id.
- `profile` (§5): goals, fixed sessions, preferred times, sessions per week, meal slots, dislikes, free-text notes.
- `body`: today's call level + reason keys (ADR 0009/0020), effective week verdict (ADR 0020), load ratio acute/chronic
  (ADR 0004) with `TodayCall.SAFE_MAX_LOAD_RATIO`, last 7 check-in energies, open body spots as `{part name, kind,
  severity, mode}` (ADR 0016), strength holds as exercise names (ADR 0015).
- `history`: last 14 days of activities as `{date, typeKey, minutes, trainingLoad}` (+ `feel` when the person stored
  one, R42; + `relative` "today" or "yesterday" for those two dates, ADR 0027 N4 e); usual weekly kinds and counts over
  8 weeks.
- `weight`: latest kg, 7-day average, change per week over 4 weeks, goal kg (§7).
- `calendar`: per day of the planned week, busy intervals `{start, end}` (local times) and `allDayBusy`; NO titles.
- `recipes`: Mealie recipes `{id, name, tags, kcalPerServing|null}` (max 150, most recently cooked/planned first).
- `rules`: the guardrail list of §3 in plain words, so the model aims for a valid plan first time.

## 3. Planning and guardrails (core `planner/`)
### 3.1 Plan shape
`Intensity { REST, EASY, NORMAL, HARD }` maps 1:1 onto `CallLevel { REST, EASY, NORMAL, GO }`.
`PlannedKind { STRENGTH, RUN, BASKETBALL, YOGA, CYCLING, WALK, MOBILITY, SWIM, OTHER }` with the Garmin `typeKey`s
that count as doing it (DONE matching, §4): STRENGTH `strength_training`; RUN `running, treadmill_running,
trail_running`; BASKETBALL `basketball`; YOGA `yoga`; CYCLING `cycling, indoor_cycling, road_biking,
mountain_biking`; WALK `walking, hiking`; MOBILITY `yoga, pilates, breathwork` + any STRETCHING journal entry (ADR 0016
V11); SWIM `lap_swimming, open_water_swimming`; OTHER never auto-matches.

The model returns (JSON, validated by core):
```json
{ "focus": "Twee keer kracht, basketbal op dinsdag, vrijdag rustig.",
  "workouts": [ { "date": "2026-12-01", "kind": "STRENGTH", "title": "Kracht bovenlichaam", "intensity": "NORMAL",
                  "start": "07:00", "minutes": 45, "why": "Je herstel is goed en dinsdagavond heb je basketbal." } ],
  "restDays": ["2026-12-04"],
  "meals": [ { "date": "2026-12-01", "slot": "DINNER", "recipeId": "e3b0…", "servings": 2 } ] }
```

### 3.2 Guardrails (each violation has an id; the model can't overrule them)
| id | rule | inputs |
|---|---|---|
| G1 | a workout on **today** has intensity ≤ today's call level | ADR 0009 `TodayCall` |
| G2 | effective week verdict WATCH → no HARD in the planned week (cap NORMAL, like WEEK_CAREFUL) | ADR 0020 |
| G3 | open spot with mode REST → every non-MOBILITY workout ≤ EASY; mode GENTLE → no HARD; until the spot is gone/better | ADR 0016 |
| G4 | the plan never prescribes weights or weight increases; STRENGTH links to Kracht, whose HOLD/HOLD_WEEK stay authoritative | ADR 0015 |
| G5 | no two HARD days in a row; max HARD days per week = 3, or 1 when load ratio ≥ `SAFE_MAX_LOAD_RATIO` | ADR 0004 |
| G6 | at least one day without a workout (MOBILITY ≤ 20 min allowed) | — |
| G7 | every workout fits a free slot: no overlap with busy intervals ± `profile.bufferMinutes` (default 30), inside `profile.earliest`–`profile.latestEnd` (defaults 06:30–21:30) | calendar, profile |
| G8 | profile fixed sessions are planned as given (date from weekday, time, kind, intensity) and count for G5 | profile |
| G9 | date inside the week, 10 ≤ minutes ≤ 120, max 2 workouts per day, no workout in the past | — |
| M1 | a meal's `recipeId` exists in the context's recipe list; slot ∈ `profile.mealSlots` | Mealie cache |
| M2 | the same recipe at most twice per week | — |

Today's call exists only for today, so G1 bites at draft time for today and again every morning through the adjust
triggers (§4.3); future days are bounded by G2–G9.

### 3.3 Draft workflow (`WeekPlannerService.draft(week)`)
1. Build `CoachContext`. 2. If the model is AVAILABLE and the user opted in: `complete(DRAFT_WEEK)` with the schema.
3. Parse + validate; JSON/shape errors and guardrail violations go back as one `REPAIR_WEEK` message listing ids and
   items (max 2 repair rounds). 4. Whatever still violates is fixed deterministically: G1/G2/G3/G5 lower intensity
   (HARD→NORMAL→EASY), G7 moves the workout to the nearest free slot that day, else drops it; G9/M1/M2 drop the item;
   G6 drops the lowest-priority workout; each changed item lists `adjustedBy` ids. 5. Store as DRAFT, `source=MODEL`.
- Model unavailable, not opted in, or every model call failed: **FALLBACK** draft, `source=FALLBACK`: fixed sessions
  (G8), then the user's usual kinds over 8 weeks spread over free slots at NORMAL (respecting G1–G9), no meals,
  `focus` from the words table. The plan is always guardrail-valid; a fallback is never shown as the coach's words.

### 3.4 Plan lifecycle
- `week_plan.status`: GENERATING → DRAFT | FAILED; DRAFT → ACCEPTED (then the previously accepted plan of that week →
  ARCHIVED) or DISCARDED. At most one GENERATING/DRAFT and one ACCEPTED per user per week (partial unique indexes).
- Sunday 18:00 in `garmincoach.sync.zone` (global until per-user zones, ADR 0019 U7): a DRAFT for next week for every
  user who said yes to "Hulp bij plannen" (ADR 0051 H13, 2026-12-26; before: every user with `coach_profile.enabled`) and has no
  DRAFT/ACCEPTED yet. On demand: `POST /api/week/draft`.
- Accept → meals are written to Mealie (§6.3) on the coach executor; `mealieSync` NONE | PENDING | DONE | FAILED.

## 4. During the week
### 4.1 Item status
`planned_workout.status`: PLANNED | DONE | SKIPPED | MOVED. DONE is set automatically on sync when an activity on the
same local date has a matching `typeKey` (§3.1); each activity matches at most one item (earliest planned start
first) and the item keeps `activityId`. The user can set DONE/SKIPPED/PLANNED manually (`PATCH`).

### 4.2 Proposals
A proposal is a suggested change to one item of the ACCEPTED plan: `{intensity?, kind?, start?, minutes?, rest:
boolean}` + `why`. It is never applied without the user (Accept / Keep). Accepting applies it and sets MOVED when
date/time changed. (R44, 2026-12-03: only a USER proposal, the person's own "Verplaats naar…", may carry a `date`;
until R44 only the time could change.)

### 4.3 Adjust triggers (core `AdjustTriggers`, evaluated after check-in save, after each sync run and after each
calendar refresh, on the coach executor, never in the request thread)
| id | trigger |
|---|---|
| T1 | today's PLANNED workout intensity > today's call level |
| T2 | today's or tomorrow's PLANNED workout overlaps a busy interval (calendar changed) |
| T3 | today's check-in energy is in the low tier (ADR 0008 tiers) and today's workout is NORMAL or HARD |
| T4 | a new open body spot with mode REST/GENTLE conflicts with a workout today or tomorrow (G3) |
At most one OPEN proposal per item; a trigger that no longer holds marks its OPEN proposal EXPIRED. The proposal comes
from `complete(ADJUST)` (validated against §3.2) when available + opted in, else from the deterministic fix of §3.3
step 4 with a words-table `why` (`source=FALLBACK`).

## 5. Coach chat and profile
- One rolling conversation per user. Stored: `coach_message (role USER|COACH, text, createdAt, proposalIds)`. Tool
  calls are not stored or replayed; each turn sends the system prompt, the current `CoachContext`, the last 20 messages
  and the new text. Of the recipes the chat and the daily note send 20, spread over the list, and the number left out
  (`recipesNotListed`); `search_recipes` looks through all of them; only the week planner sends the whole list (2026-12-25, #226:
  150 recipes were about 5,000 input tokens in every call).
- Tools (core-implemented, JSON in/out): `get_week`, `get_day(date)`, `get_free_slots(date)`, `search_recipes(query)`,
  `get_weight_trend`, `propose_change(workoutId, change, why)` (creates a proposal through §3.2; a violation returns an
  error result the model sees), `update_profile(field, value)` (whitelisted fields of the profile). Max 6 tool rounds
  per turn; then the turn ends with a words-table apology.
- **Intake:** while `coach_profile.intakeDone=false`, the system prompt asks the model to run an intake first (goals,
  weight goal + date, fixed sessions, preferred times, sessions per week, meal slots, dislikes) and to save answers with
  `update_profile`; the model sets `intakeDone` when done. Settings has the same fields as a form.
- Cost guard: `daily-chat-limit` USER messages per user per local day → 429 `COACH_DAILY_LIMIT`.
- Not opted in or model NOT_CONFIGURED → the chat shows a words-table explanation, no input.

`coach_profile` (one row per user): `enabled bool`, `intake_done bool`, `goal_text`, `weight_goal_kg numeric NULL`,
`weight_goal_date date NULL`, `sessions_per_week int NULL`, `fixed_sessions jsonb` (`[{weekday, start, minutes, kind,
intensity, title}]`), `earliest time` (06:30), `latest_end time` (21:30), `buffer_minutes int` (30),
`meal_slots text[]` (`{DINNER}`), `dislikes text`, `notes text`, `updated_at`.

## 6. Integrations and their secrets
### 6.1 Storage
- ICS URLs and the Mealie token are credentials: write-only API (as ADR 0002), never returned (status only), never
  logged, never in ProblemDetail, never sent to the model. Stored AES-256-GCM encrypted (random 96-bit nonce per value)
  in `integration_secret`, key from env `GARMINCOACH_SECRETS_KEY` (base64, 32 bytes). Missing key = a normal state:
  `GET /api/integrations` says `secretsReady=false` and the PUT/POST endpoints answer 503 `SECRETS_KEY_MISSING`.
- Deleting a user cascades (all tables have `user_id` + RLS, ADR 0019 pattern `V13__multi_user.sql:56`).
- Outbound fetches use JDK `HttpClient`, timeout 15 s, max body 5 MB, no redirects to another host, `https` only for
  ICS; Mealie may be `http` (home LAN). Hosts resolving to link-local/metadata ranges (169.254.0.0/16, fe80::/10) are
  refused. Invite-only users (ADR 0018), so this is defence in depth, not a public SSRF surface.

### 6.2 Calendar (ICS)
- Up to 5 feeds per user (`calendar_feed: id, label, secret ref, status, last_fetched_at, error_code`).
- Fetched every 30 min, on PUT, and before a draft. Parsed with ical4j in the adapter (`app/calendar/`): RRULE/EXDATE
  expansion, TZID, floating times in the sync zone. Only `calendar_busy (user_id, feed_id, starts_at, ends_at, all_day)`
  for the next 21 days is stored; titles, locations and attendees are never stored.
- An event blocks time unless `STATUS:CANCELLED` or `TRANSP:TRANSPARENT`. All-day events block only with an explicit
  `TRANSP:OPAQUE` (holidays/birthdays are usually all-day). Failures keep the last good intervals and set `error_code`
  (`UNREACHABLE | NOT_ICS | TOO_LARGE | HTTP_<status>`).

### 6.3 Mealie
- `mealie_connection (user_id, base_url, secret ref, status, recipe_count, last_fetched_at, error_code)`. `base_url`
  defaults to env `GARMINCOACH_MEALIE_URL` (one household instance), editable per user.
- PUT validates with `GET {base}/api/users/self` (Bearer token); 401/403 → 422 `MEALIE_TOKEN_REJECTED`.
- Recipes: `GET {base}/api/recipes?page=N&perPage=100` → `mealie_recipe (user_id, recipe_id, slug, name, tags[],
  kcal_per_serving NULL, raw jsonb)`; refreshed daily and on PUT. `kcal_per_serving` parsed from `nutrition.calories`
  when numeric, else null.
- Writes on Accept: `POST {base}/api/households/mealplans {date, entryType, recipeId}` per meal; the returned id is
  stored on `planned_meal.mealie_entry_id`. Re-accept / discard of an accepted plan deletes only entries GarminCoach
  created (`DELETE {base}/api/households/mealplans/{id}`). Slot → `entryType`: BREAKFAST `breakfast`, LUNCH `lunch`,
  DINNER `dinner`, SNACK `snack` (to verify, §13).

## 7. Weight (new Garmin streams, `garmin/adding-an-endpoint.md`)
- `SyncStream.WEIGHT(Kind.RANGE, 31)`: `GET /weight-service/weight/range/{start}/{end}?includeAll=true`; backfill 365
  days. Each `allWeightMetrics[]` entry → `weight_entry (user_id, timestamp_gmt, calendar_date, weight_grams, bmi,
  body_fat_pct, muscle_mass_grams, raw jsonb)`, natural key `(user_id, timestamp_gmt)` (no sample id in the spec).
- `SyncStream.WEIGHT_GOAL(Kind.SNAPSHOT, 1)`: `GET /goal-service/goal/user/effective/weightgoal/{today}/{today+365}`;
  the latest `userGoals[]` with `userGoalType=WEIGHT_GRAMS` → `weight_goal (user_id PK, goal_grams, start_date,
  end_date, category, raw)`; none → row deleted.
- Derived (core `weight/WeightTrend`, pure): daily value = latest entry of the day; `avg7` = mean of daily values in
  the 7 days ending that day (≥ 3 values, else null); `changePerWeekKg` = (avg7 today − avg7 28 days ago) / 4 (both
  non-null, else null); goal = `coach_profile.weight_goal_kg`, else the Garmin goal, `goalSource` PROFILE | GARMIN |
  null. ADR 0037 G1 replaces ADR 0021 §7 goal order (Garmin's goal used to win).
- Weight unit grams: expected from Garmin; the first real sync confirms (§13). An observed difference → a
  spec-deviations entry, not a guess.

## 8. Schema (new Flyway files; never edit applied ones)
`V14__weight.sql` (weight_entry, weight_goal), `V15__integrations.sql` (integration_secret, calendar_feed,
calendar_busy, mealie_connection, mealie_recipe), `V16__week_plan.sql` (coach_profile, week_plan, planned_workout,
planned_meal, coach_proposal), `V17__coach_messages.sql` (coach_message). Every table: `user_id bigint NOT NULL
REFERENCES app_user(id) ON DELETE CASCADE`, RLS policy as V13, keys `(user_id, …)`. `sync_state` gets the two new
streams through the existing mechanism.

## 9. REST contract (fixed; both clients copy it)
Errors: ProblemDetail with `code`. Times are local wall-clock `HH:mm` in the sync zone; instants are ISO UTC.

**`GET /api/weight`** → 200
```json
{ "latestKg": 84.2, "latestDate": "2026-11-28", "avg7Kg": 84.5, "changePerWeekKg": -0.35,
  "goalKg": 80.0, "goalSource": "GARMIN",
  "points": [ { "date": "2026-11-28", "kg": 84.2, "avg7Kg": 84.5 } ] }
```
`points`: last 90 days with a weigh-in, oldest first. Empty data: all scalars `null`, `points: []`.
Added 2026-12-15 (ADR 0022 F24.10): `noTrend`, `FEW` | `SHORT` | `NOISY`, right after `changePerWeekKg` and non-null
exactly when that is null (so `FEW` without any data). Added 2026-12-22 (ADR 0048 R35): `toGoalKg`, `goalReached`, right after
`garminGoalKg` (ADR 0040).

**`GET /api/integrations`** → 200 (status only, never a URL or token)
```json
{ "secretsReady": true,
  "calendar": { "feeds": [ { "id": 3, "label": "Werk", "status": "OK", "errorCode": null,
                             "lastFetchedAt": "2026-11-29T09:30:00Z" } ] },
  "mealie": { "configured": true, "baseUrl": "http://mealie:9000", "status": "OK", "errorCode": null,
              "recipeCount": 124, "lastFetchedAt": "2026-11-29T06:00:00Z" },
  "coach": { "provider": "openai-compatible", "available": true, "enabled": false } }
```
`status`: OK | PENDING | FAILED. `mealie.configured=false` → other mealie fields null except `baseUrl` (env default or
null).
- `POST /api/integrations/calendar/feeds {label, url}` → 201 feed status | 400 `INVALID_URL` | 409 `TOO_MANY_FEEDS` |
  503 `SECRETS_KEY_MISSING`. `DELETE /api/integrations/calendar/feeds/{id}` → 204.
- `PUT /api/integrations/mealie {baseUrl|null, token}` → 200 mealie status | 400 `INVALID_URL` | 422
  `MEALIE_TOKEN_REJECTED` | 502 `MEALIE_UNREACHABLE` | 503 `SECRETS_KEY_MISSING`. `DELETE` → 204.

**`GET /api/coach/profile`** → 200 the §5 fields in camelCase (`fixedSessions` as array, `earliest` "06:30").
**`PUT /api/coach/profile`** (same shape, all fields) → 200 | 400 `INVALID_PROFILE`. Turning `enabled` on is the §0
opt-in; the clients show the §10 `optin.*` words before it.

**`GET /api/week?week=2026-W49`** (default: current ISO week in the sync zone) → 200
```json
{ "week": "2026-W49", "from": "2026-11-30", "to": "2026-12-06",
  "view": "DRAFT",
  "accepted": null,
  "draft": { "id": 12, "status": "DRAFT", "source": "MODEL", "focus": "…", "createdAt": "2026-11-29T17:00:02Z",
             "mealieSync": "NONE" },
  "days": [ { "date": "2026-11-30",
              "busy": [ { "start": "09:00", "end": "17:30" } ], "allDayBusy": false,
              "workouts": [ { "id": 81, "kind": "STRENGTH", "title": "Kracht bovenlichaam", "intensity": "NORMAL",
                              "start": "07:00", "minutes": 45, "why": "…", "status": "PLANNED",
                              "adjustedBy": [], "activityId": null, "fixed": false } ],
              "meals": [ { "id": 40, "slot": "DINNER", "recipeId": "e3b0…", "recipeName": "Linzensoep",
                           "servings": 2, "kcalPerServing": null, "mealieStatus": "NONE" } ],
              "checkinEnergy": null, "callLevel": null } ],
  "proposals": [ { "id": 7, "workoutId": 81, "trigger": "T3", "status": "OPEN", "source": "MODEL",
                   "change": { "intensity": "EASY", "kind": "WALK", "start": null, "minutes": 30, "rest": false },
                   "why": "…", "createdAt": "2026-12-01T06:40:00Z" } ],
  "coach": { "available": true, "enabled": true } }
```
- `view`: DRAFT when a GENERATING/DRAFT/FAILED plan exists (status in `draft.status`), else ACCEPTED when one exists,
  else NONE. `days` (always 7) show the plan named by `view`; with NONE only busy/check-in/call. `callLevel` only on
  today. `proposals`: OPEN ones for the accepted plan. `kcalPerServing` null when Mealie has no number.
- `POST /api/week/draft {week}` → 202 `{planId}` | 409 `DRAFT_EXISTS` (a GENERATING/DRAFT exists) | 400 `PAST_WEEK`.
  Clients poll `GET /api/week` every 3 s while `draft.status=GENERATING`.
- `POST /api/week/plans/{id}/accept` → 200 week response | 409 `NOT_A_DRAFT`.
  `POST /api/week/plans/{id}/discard` → 204.
- `PATCH /api/week/workouts/{id} {status}` (DONE | SKIPPED | PLANNED) → 200 workout.
- `POST /api/week/workouts/{id}/move {date}` (R44, 2026-12-03) → 200 week response with an OPEN `USER` proposal |
  400 (malformed body) | 404 `PLANNED_WORKOUT_NOT_FOUND` | 409 `NOT_ACCEPTED` | 409 `PROPOSAL_OPEN` | 422
  `MOVE_NOT_VALID`.
- `POST /api/coach/proposals/{id}/accept` → 200 week response | 409 `PROPOSAL_CLOSED`.
  `POST /api/coach/proposals/{id}/dismiss` → 204.

**`GET /api/coach/messages?before={id}&limit=30`** → 200
`{ "messages": [ { "id": 5, "role": "COACH", "text": "…", "createdAt": "…", "proposalIds": [7] } ], "hasMore": false }`
(newest last).
**`POST /api/coach/messages {text}`** (1..2000 chars) → 200 `{ "reply": <message>, "proposals": [<proposal>] }` |
409 `COACH_DISABLED` | 503 `COACH_UNAVAILABLE` | 429 `COACH_DAILY_LIMIT` | 502 `COACH_FAILED`. Synchronous, up to the
model timeout; clients use a 120 s request timeout and show a typing state.
**`POST /api/coach/messages/open {language?}`** → 200 `{ "reply": <message> | null, "proposals": [] }`: the coach
opens the intake in an empty conversation (R37).

## 10. Words (signed off 2026-11-29, D33–D48; clients copy verbatim + a parity test that parses this table)
| key | NL | EN |
|---|---|---|
| nav.week | Week | Week |
| week.title | Je week | Your week |
| week.none | Nog geen plan voor deze week. | No plan for this week yet. |
| week.make | Maak een weekplan | Make a week plan |
| week.generating | De coach maakt je week… | The coach is planning your week… |
| week.failed | Het weekplan lukte niet. | The week plan didn't work out. |
| draft.banner | Voorstel voor {range} | Proposal for {range} |
| draft.accept | Neem dit plan | Use this plan |
| draft.discard | Gooi weg | Discard |
| fallback.focus | Je vaste trainingen, aangevuld met wat je meestal doet. | Your fixed sessions, filled in with what you usually do. |
| intensity.REST | Rust | Rest |
| intensity.EASY | Rustig | Easy |
| intensity.NORMAL | Gewoon | Normal |
| intensity.HARD | Zwaar | Hard |
| kind.STRENGTH | Kracht | Strength |
| kind.RUN | Hardlopen | Run |
| kind.BASKETBALL | Basketbal | Basketball |
| kind.YOGA | Yoga | Yoga |
| kind.CYCLING | Fietsen | Cycling |
| kind.WALK | Wandelen | Walk |
| kind.MOBILITY | Rekken en losmaken | Mobility |
| kind.SWIM | Zwemmen | Swim |
| kind.OTHER | Anders | Other |
| status.DONE | Gedaan | Done |
| status.SKIPPED | Overgeslagen | Skipped |
| status.MOVED | Verplaatst | Moved |
| busy.allDay | Hele dag bezet | Busy all day |
| meal.BREAKFAST | Ontbijt | Breakfast |
| meal.LUNCH | Lunch | Lunch |
| meal.DINNER | Avondeten | Dinner |
| meal.SNACK | Tussendoor | Snack |
| mealie.FAILED | niet in Mealie | not in Mealie |
| proposal.title | De coach stelt voor | The coach suggests |
| proposal.accept | Pas het plan aan | Change the plan |
| proposal.keep | Hou het plan | Keep the plan |
| proposal.fallback.T1 | Je advies vandaag is rustiger dan wat er gepland stond. | Today's call is easier than what was planned. |
| proposal.fallback.T2 | Er staat nu iets in je agenda op dit tijdstip. | Something is in your calendar at this time now. |
| proposal.fallback.T3 | Je gaf vandaag aan weinig energie te hebben. | You said your energy is low today. |
| proposal.fallback.T4 | Een plek die je meldde, heeft nu rustiger bewegen nodig. | A spot you reported needs gentler movement now. |
| chat.title | Coach | Coach |
| chat.placeholder | Vraag of vertel iets aan je coach | Ask or tell your coach something |
| chat.typing | De coach denkt na… | The coach is thinking… |
| chat.off | De coach staat uit. | The coach is off. |
| chat.notConfigured | Je hebt nog geen taalmodel gekoppeld. | You haven't linked a language model yet. |
| chat.limit | Dit was je laatste vraag voor vandaag. Morgen kan het weer. | That was your last question for today. You can ask again tomorrow. |
| chat.failed | De coach gaf geen antwoord. | The coach didn't answer. |
| chat.toolLimit | Dat werd te veel tegelijk. Vraag je het in stukjes? | That was too much at once. Could you ask one thing at a time? |
| optin.title | Coach aanzetten | Turn on the coach |
| optin.confirm | Zet aan | Turn on |
| settings.links | Koppelingen | Connections |
| settings.calendar | Agenda's | Calendars |
| settings.calendarHelp | Plak de geheime iCal-link van je agenda (hij eindigt meestal op .ics). We bewaren alleen wanneer je bezet bent. | Paste your calendar's secret iCal link (it usually ends in .ics). We only keep when you're busy. |
| settings.mealie | Mealie | Mealie |
| settings.mealieToken | API-token | API token |
| settings.secretsMissing | Koppelingen staan uit: de server kan zijn sleutelbestand niet schrijven. Zet OPENCOACH_SECRETS_KEY of maak de map schrijfbaar. | Connections are off: the server can't write its key file. Set OPENCOACH_SECRETS_KEY or make the folder writable. |
| weight.title | Gewicht | Weight |
| weight.down | Je gewicht daalt: {kg} kg per week. | Your weight is going down: {kg} kg per week. |
| weight.up | Je gewicht stijgt: {kg} kg per week. | Your weight is going up: {kg} kg per week. |
| weight.steady | Je gewicht blijft gelijk. | Your weight is holding steady. |
| weight.toGoal | Nog {kg} kg tot {goal} kg. | {kg} kg to go to {goal} kg. |
| weight.none | Nog geen weegmomenten in Garmin Connect. | No weigh-ins in Garmin Connect yet. |
| week.this | Deze week | This week |
| week.next | Volgende week | Next week |
| week.eyebrow.none | Week {n} · {range} | Week {n} · {range} |
| week.eyebrow.accepted | Je plan voor {range} | Your plan for {range} |
| draft.bannerNew | Nieuw voorstel voor {range} | New proposal for {range} |
| week.noneNext | Nog geen plan voor volgende week. | No plan for next week yet. |
| week.noneBody.coach | De coach plant je trainingen in je vrije tijd, om je agenda en je herstel heen. | The coach fits your workouts into your free time, around your calendar and your recovery. |
| week.noneBody.rules | Zonder coach maken we een plan uit je vaste trainingen en je gewone ritme. | Without the coach, we make a plan from your fixed sessions and your usual rhythm. |
| week.generatingRules | Je weekplan wordt gemaakt… | Making your week plan… |
| week.generatingNote | Je kunt dit scherm gerust verlaten. Het voorstel staat hier straks klaar. | You can leave this screen. The proposal will be here when it's ready. |
| week.loadError | Je week kon niet geladen worden. | Your week couldn't be loaded. |
| week.remake | Maak een nieuw voorstel | Make a new proposal |
| week.nextReady | Je voorstel voor volgende week staat klaar | Your proposal for next week is ready |
| week.noCalendar | Koppel je agenda, dan plannen we om je afspraken heen. | Link your calendar and we'll plan around your appointments. |
| week.noMealie | Koppel Mealie, dan komen er ook maaltijden in je plan. | Link Mealie to get meals in your plan too. |
| week.mealie.PENDING | Je maaltijden gaan naar Mealie… | Sending your meals to Mealie… |
| week.mealie.FAILED | Je maaltijden staan niet in Mealie. | Your meals aren't in Mealie. |
| week.mealie.retry | Probeer opnieuw | Try again |
| draft.accepted | Je plan staat. | Your plan is set. |
| draft.discardConfirm | Voorstel weggooien? | Discard this proposal? |
| draft.discardNote.keep | Je huidige plan blijft staan. | Your current plan stays. |
| draft.discardNote.none | Je hebt dan geen plan voor deze week. Je kunt altijd een nieuw voorstel maken. | You'll have no plan for this week. You can always make a new proposal. |
| draft.fallback.off | Gemaakt zonder coach, want die staat uit. | Made without the coach, because it's off. |
| draft.fallback.notConfigured | Gemaakt zonder coach: je hebt nog geen taalmodel gekoppeld. | Made without the coach: you haven't linked a language model yet. |
| draft.fallback.failed | Gemaakt zonder coach: hij gaf geen bruikbaar antwoord. | Made without the coach: it gave no usable answer. |
| status.PLANNED | Gepland | Planned |
| status.inline.DONE | ✓ gedaan | ✓ done |
| status.inline.SKIPPED | overgeslagen | skipped |
| status.inline.MOVED | verplaatst | moved |
| status.inline.PASSED | tijd voorbij | time passed |
| workout.minutes | {n} min | {n} min |
| workout.fixed | vaste training | fixed session |
| workout.line | {intensity} · {minutes}[ · {fixed}][ · {status.inline}] | {intensity} · {minutes}[ · {fixed}][ · {status.inline}] |
| workout.kracht | Je gewichten staan in Kracht | Your weights are in Strength |
| workout.activity | Bekijk de training | See the workout |
| adjusted.recovery | Rustiger gemaakt voor je herstel | Made easier for your recovery |
| adjusted.week | Rustiger gemaakt: pas deze week op jezelf | Made easier: take care this week |
| adjusted.spot | Rustiger gemaakt voor een plek in je lichaam | Made easier for a spot in your body |
| adjusted.calendar | Verschoven naar een vrij moment | Moved to a free moment |
| busy.spoken | Bezet {from} tot {to} | Busy {from} to {to} |
| busy.none | Geen afspraken | No appointments |
| day.today | Vandaag | Today |
| day.tomorrow | Morgen | Tomorrow |
| day.energy | energie {word} | energy {word} |
| meal.servings.one | 1 portie | 1 serving |
| meal.servings.other | {n} porties | {n} servings |
| meal.kcal | {n} kcal | {n} kcal |
| meal.line | {slot} · {recipe}[ · {servings}][ · {kcal}] | {slot} · {recipe}[ · {servings}][ · {kcal}] |
| proposal.titleFallback | Voorstel voor je plan | Suggested change |
| proposal.item | [{day} ]{start} {name} · {intensity} · {minutes} | [{day} ]{start} {name} · {intensity} · {minutes} |
| proposal.instead | in plaats van {old} | instead of {old} |
| proposal.ask | Bespreek het met de coach | Talk it over with the coach |
| proposal.accepted | Je plan is aangepast. | Your plan has been changed. |
| proposal.kept | Je plan blijft zoals het was. | Your plan stays as it was. |
| proposal.closed | Dit voorstel is niet meer nodig. | This suggestion is no longer needed. |
| proposal.more.one | Nog 1 voorstel in je week | 1 more suggestion in your week |
| proposal.more.other | Nog {n} voorstellen in je week | {n} more suggestions in your week |
| today.planned | Gepland | Planned |
| today.plannedNone | Geen training | No workout |
| today.draftDoor | Je weekvoorstel staat klaar | Your week proposal is ready |
| chat.send | Stuur | Send |
| chat.you | Jij | You |
| chat.openLabel | Gesprek met je coach | Conversation with your coach |
| chat.earlier | Eerdere berichten | Earlier messages |
| chat.yesterday | Gisteren | Yesterday |
| chat.intro.title | De coach leert je eerst kennen. | The coach gets to know you first. |
| chat.intro.body | Hij vraagt naar je doelen, je vaste trainingen, wanneer je kunt en wat je eet. Je antwoorden staan daarna in Instellingen › Coach. | It asks about your goals, your fixed sessions, when you can train and what you eat. Your answers end up in Settings › Coach. |
| chat.empty | Vraag iets over je week, je training of je gewicht. | Ask about your week, your training or your weight. |
| chat.offBody | Met de coach aan kun je hier vragen stellen, en past hij je plan aan als je week verandert. | With the coach on you can ask questions here, and it adjusts your plan when your week changes. |
| chat.retry | Opnieuw | Try again |
| chat.loadError | Je gesprek kon niet geladen worden. | Your conversation couldn't be loaded. |
| chat.count | {n} van 2000 | {n} of 2,000 |
| optin.lead | De coach gebruikt {provider}. Om je week te plannen en je vragen te beantwoorden, krijgt hij een samenvatting van je gegevens. | The coach uses {provider}. To plan your week and answer your questions, it gets a summary of your data. |
| optin.sendsLabel | Gaat mee | Sent |
| optin.sends | je herstel, hoe je je voelde, je trainingen en hoe ze gingen (goed of zwaar, zonder je notities), je gewicht, plekken die je meldde, je dagboek, je doelen en wat je over jezelf schreef, je vrije tijden (zonder agendatitels), je recepten, wat je at met de calorieën, wat je beschrijft of fotografeert om te laten schatten en wat je de coach vertelt | your recovery, how you felt, your training and how it went (well or tough, not your notes), your weight, spots you reported, your journal, your goals and what you wrote about yourself, your free times (no calendar titles), your recipes, what you ate with its calories, what you describe or photograph for an estimate and what you tell the coach |
| optin.neverLabel | Nooit | Never |
| optin.never | je Garmin-gegevens zelf, je naam of e-mailadres, sleutels, wachtwoorden en agendalinks | your Garmin data itself, your name or e-mail address, keys, passwords and calendar links |
| optin.off | Je kunt hem altijd uitzetten. Zonder coach maken we je week uit je vaste trainingen en je gewone ritme, en gaat er niets naar buiten. | You can turn it off any time. Without the coach we plan your week from your fixed sessions and usual rhythm, and nothing leaves the server. |
| provider.unknown | je taalmodel | your language model |
| coach.on | Aan | On |
| coach.off | Uit | Off |
| coach.unavailable | Niet gekoppeld | Not linked |
| coach.onDone | De coach staat aan. | The coach is on. |
| coach.offDone | De coach staat uit. Er gaat niets meer naar {provider}. | The coach is off. Nothing goes to {provider} any more. |
| settings.weekCoach | Week en coach | Week and coach |
| settings.coach | Coach | Coach |
| settings.coachNote.on | De coach gebruikt {provider}. | The coach uses {provider}. |
| settings.coachNote.off | Uit: er gaat niets naar buiten. Je weekplan komt dan uit je vaste trainingen en je gewone ritme. | Off: nothing leaves the server. Your week plan then comes from your fixed sessions and your usual rhythm. |
| settings.linksValue.calendars.one | 1 agenda | 1 calendar |
| settings.linksValue.calendars.other | {n} agenda's | {n} calendars |
| settings.linksValue.mealie | Mealie | Mealie |
| settings.linksValue | {calendars}[ · {mealie}] | {calendars}[ · {mealie}] |
| settings.linksValue.none | Niet gekoppeld | Not linked |
| settings.linksIntro | Je agenda en Mealie helpen bij het plannen. We bewaren alleen bezette tijden en recepten, nooit wat er in je agenda staat. | Your calendar and Mealie help with planning. We only keep busy times and recipes, never what's in your calendar. |
| settings.calendarAdd | Agenda toevoegen | Add calendar |
| settings.calendarName | Naam | Name |
| settings.calendarNamePlaceholder | Werk | Work |
| settings.calendarUrl | Link | Link |
| settings.calendarMax | Je hebt 5 agenda's gekoppeld, het maximum. | You've linked 5 calendars, the maximum. |
| feed.OK | bijgewerkt {time} | updated {time} |
| feed.PENDING | wordt opgehaald… | fetching… |
| feed.FAILED | {error} · we gebruiken de laatst opgehaalde tijden | {error} · we use the last times we fetched |
| feed.error.UNREACHABLE | niet bereikbaar | unreachable |
| feed.error.NOT_ICS | geen agenda-bestand | not a calendar file |
| feed.error.TOO_LARGE | te groot (meer dan 5 MB) | too large (over 5 MB) |
| feed.error.HTTP_404 | link werkt niet meer | link no longer works |
| feed.error.HTTP_401 | geen toegang | no access |
| feed.error.HTTP_403 | geen toegang | no access |
| feed.error.HTTP | fout {status} van de server | error {status} from the server |
| feed.error.PUSH_REJECTED | bijwerken mislukt | update failed |
| feed.remove | Verwijderen | Remove |
| feed.removeTitle | {name} verwijderen? | Remove {name}? |
| feed.removeNote | Daarna plannen we niet meer om deze agenda heen. | After that we no longer plan around this calendar. |
| error.INVALID_URL.feed | Dit is geen geldige link. Een agendalink begint met https://. | This isn't a valid link. A calendar link starts with https://. |
| error.INVALID_URL.mealie | Dit is geen geldig adres, bijvoorbeeld http://mealie:9000. | This isn't a valid address, for example http://mealie:9000. |
| error.MEALIE_TOKEN_REJECTED | Mealie kent deze token niet. | Mealie doesn't recognise this token. |
| error.MEALIE_UNREACHABLE | Mealie is niet bereikbaar op dit adres. | Mealie can't be reached at this address. |
| settings.mealieUrl | Adres | Address |
| settings.mealieHelp | Maak een token in Mealie bij je profiel › API-tokens. We tonen hem nooit. | Create a token in Mealie under your profile › API tokens. We never show it. |
| settings.mealieConnect | Mealie koppelen | Link Mealie |
| settings.mealieReplace | Token vervangen | Replace token |
| mealie.status.OK | {n} recepten · bijgewerkt {time} | {n} recipes · updated {time} |
| mealie.status.PENDING | recepten worden opgehaald… | fetching recipes… |
| mealie.status.FAILED | fout bij ophalen | couldn't fetch |
| settings.mealieRemove | Mealie ontkoppelen | Unlink Mealie |
| settings.mealieRemoveNote | Daarna plant de coach geen maaltijden meer. Je recepten in Mealie blijven staan. | After that the coach plans no meals. Your recipes in Mealie stay. |
| settings.secretsMissingUser | Koppelingen staan nog uit op deze server. Vraag je beheerder ze aan te zetten. | Connections are still off on this server. Ask your admin to turn them on. |
| profile.title | Wat de coach van je weet | What the coach knows about you |
| profile.edit | Aanpassen | Edit |
| profile.goal | Wat je wilt bereiken | What you want to achieve |
| profile.weightGoal | Streefgewicht | Goal weight |
| profile.weightGoalDate | Wanneer | By when |
| profile.weightGoalLine | {kg} kg vóór {date} | {kg} kg by {date} |
| profile.weightGoalGarmin | Je streefgewicht in Garmin is {kg} kg. Dat telt tot je hier zelf een streefgewicht invult. | Your goal weight in Garmin is {kg} kg. It counts until you enter your own here. |
| profile.weightGoalGarminDiffers | In Garmin staat nog {kg} kg. Pas je streefgewicht daar ook aan. | Garmin still has {kg} kg. Change your goal weight there too. |
| profile.sessionsPerWeek | Trainingen per week | Workouts per week |
| profile.fixedSessions | Vaste trainingen | Fixed sessions |
| profile.fixedAdd | Vaste training toevoegen | Add fixed session |
| profile.fixedLine | {weekday} {start} · {kind} · {intensity} · {minutes} | {weekday} {start} · {kind} · {intensity} · {minutes} |
| profile.weekday | Dag | Day |
| profile.start | Begint om | Starts at |
| profile.minutes | Minuten | Minutes |
| profile.kind | Soort | Type |
| profile.intensity | Zwaarte | Intensity |
| profile.sessionTitle | Naam | Name |
| profile.times | Tijden | Times |
| profile.timesLine | {earliest} – {latestEnd} · {buffer} min ruimte rond afspraken | {earliest} – {latestEnd} · {buffer} min around appointments |
| profile.earliest | Vroegst om | Earliest at |
| profile.latestEnd | Uiterlijk klaar om | Done by |
| profile.buffer | Ruimte rond afspraken | Room around appointments |
| profile.mealSlots | Maaltijden in je plan | Meals in your plan |
| profile.dislikes | Liever niet eten | Rather not eat |
| profile.notes | Verder nog | Anything else |
| profile.notesHint | Bijvoorbeeld een aandoening, medicijnen of wisseldiensten. De coach houdt er rekening mee, maar geeft geen medisch advies. | For example a condition, medication or shift work. The coach takes it into account but gives no medical advice. |
| profile.intakeNote | De coach vult dit in tijdens jullie eerste gesprek. Je kunt alles aanpassen. | The coach fills this in during your first conversation. You can change anything. |
| profile.invalid | Dit kon niet worden opgeslagen. Kijk de tijden en aantallen na. | This couldn't be saved. Check the times and numbers. |
| profile.saved | Opgeslagen. | Saved. |
| weight.latest | {kg} kg · gewogen {date} | {kg} kg · weighed {date} |
| weight.atGoal | Je hebt je streefgewicht van {goal} kg bereikt. | You've reached your goal weight of {goal} kg. |
| weight.noTrend | Nog te weinig weegmomenten voor een trend. | Too few weigh-ins for a trend yet. |
| weight.noTrend.SHORT | Je weegmomenten beslaan nog een te korte periode voor een trend. | Your weigh-ins cover too short a period for a trend yet. |
| weight.noTrend.NOISY | Je gewicht schommelt nog te veel voor een trend. | Your weight still moves around too much for a trend. |
| weight.goalRef | doel {goal} | goal {goal} |
| weight.window | laatste 90 dagen | last 90 days |
| weight.spoken | Gewicht {kg} kg, gewogen {date}. | Weight {kg} kg, weighed {date}. |
| weight.source | Je gewicht komt uit Garmin Connect. Geen Garmin-weegschaal? Zet je gewicht in de Garmin Connect-app; het staat hier na de volgende synchronisatie. | Your weight comes from Garmin Connect. No Garmin scale? Add your weight in the Garmin Connect app; it shows here after the next sync. |
| chat.connect | Taalmodel koppelen | Link a language model |
| chat.proposalInPlan | Dit voorstel staat hiernaast in je plan. | This suggestion is in your plan, on the left. |
| profile.fixedAddShort | Toevoegen | Add |
| settings.loadError | Dit kon niet geladen worden. | This couldn't be loaded. |
| model.title | Taalmodel | Language model |
| model.model | Model | Model |
| model.status | Status | Status |
| model.ok | werkt · gecontroleerd {time} | works · checked {time} |
| model.connect | Taalmodel koppelen | Link a language model |
| model.change | Koppeling wijzigen | Change link |
| model.kind | Soort | Type |
| model.preset.gemini | Google Gemini | Google Gemini |
| model.preset.perplexity | Perplexity | Perplexity |
| model.keyHelp.perplexity | Maak een sleutel aan bij Perplexity en plak hem hier. | Create a key at Perplexity and paste it here. |
| model.keyLink.perplexity | Sleutel aanmaken | Get a key |
| model.keyNeeded | Plak eerst je API-sleutel. | Paste your API key first. |
| model.keyLink.newTab | (opent in een nieuw tabblad) | (opens in a new tab) |
| model.chosenForYou | Al voor je gekozen; je hoeft hier niets te doen. | Already chosen for you; nothing to do here. |
| model.chosenKeyFirst | Al voor je gekozen. Wil je een ander model? Vul dan eerst je API-sleutel in. | Already chosen for you. Want another model? Enter your API key first. |
| error.COACH_UNREACHABLE.perplexity | Perplexity is nu niet bereikbaar. Probeer het later opnieuw. | Perplexity can't be reached right now. Try again later. |
| model.preset.ollama | Lokaal (Ollama) | Local (Ollama) |
| model.preset.other | Anders | Other |
| model.preset.claude | Claude (later) | Claude (later) |
| model.url | Adres | Address |
| model.name | Naam | Name |
| model.key | API-sleutel | API key |
| model.keySet | Er staat een sleutel. Leeg laten = houden. | A key is stored. Leave empty to keep it. |
| model.keyRequired | Vul de API-sleutel opnieuw in: het adres is veranderd. | Enter the API key again: the address changed. |
| model.pick | Kies een model | Choose a model |
| model.loadingModels | Modellen ophalen… | Fetching models… |
| model.noModels | Deze server gaf geen modellen terug. Typ de naam zelf. | This server returned no models. Type the name yourself. |
| model.other | Ander model… | Other model… |
| model.keyFirst | Vul eerst je API-sleutel in om de modellen te zien. | Enter your API key first to see the models. |
| model.search | Zoek een model | Search models |
| model.saved | Gekoppeld. | Linked. |
| model.remove | Taalmodel ontkoppelen | Unlink the language model |
| model.removeNote | Daarna plant de coach niet meer; je weekplan komt uit je vaste trainingen en je gewone ritme. | After that the coach stops planning; your week comes from your fixed sessions and your usual rhythm. |
| model.env | Ingesteld in de serverconfiguratie. | Set in the server configuration. |
| error.COACH_KEY_REJECTED | Het taalmodel kent deze sleutel niet. | The model does not accept this key. |
| error.COACH_UNREACHABLE | Niet bereikbaar op dit adres. | Not reachable at this address. |
| model.fallback | Reservemodel | Backup model |
| model.fallbackHint | Neemt het over als je model overbelast is of te traag antwoordt. | Takes over when your model is busy or answers too slowly. |
| model.fallbackNone | Geen | None |
| error.MODEL_BUSY | Het taalmodel is even overbelast. Probeer het zo opnieuw, of kies een reservemodel bij je taalmodel in Instellingen. | The language model is busy right now. Try again in a moment, or pick a backup model for your language model in Settings. |
| setup.title | Aan de slag | Get started |
| setup.lede | Een paar stappen, dan kan de coach je week plannen. Je kunt alles overslaan en later doen in Instellingen. | A few steps, then the coach can plan your week. You can skip anything and do it later in Settings. |
| setup.step.GARMIN_KEY | Garmin-sleutel | Garmin key |
| setup.step.GOAL | Afvallen, houden of aankomen | Lose, maintain or gain |
| setup.step.MEALIE_SERVER | Mealie-adres voor deze server | Mealie address for this server |
| setup.step.MEALIE_TOKEN | Je Mealie-token | Your Mealie token |
| setup.step.CALENDAR | Je agenda's | Your calendars |
| setup.step.COACH_MODEL | Je taalmodel | Your language model |
| setup.step.COACH_ON | Coach aanzetten | Turn on the coach |
| setup.done | klaar | done |
| setup.open | Instellen | Set up |
| setup.dismiss | Niet meer tonen | Don't show again |
| setup.continue | Naar je week | Go to your week |
| setup.settingsRow | Aan de slag | Get started |
| feed.error.RELINK | koppel opnieuw: de opgeslagen link is niet meer te lezen | link again: the stored link can no longer be read |
| mealie.status.RELINK | koppel opnieuw: de opgeslagen token is niet meer te lezen | link again: the stored token can no longer be read |
| settings.secretsMissing.INVALID_KEY_FILE | Koppelingen staan uit: het sleutelbestand van de server is beschadigd. Zet OPENCOACH_SECRETS_KEY of herstel het bestand. | Connections are off: the server's key file is damaged. Set OPENCOACH_SECRETS_KEY or restore the file. |
| settings.secretsMissing.INVALID_ENV_KEY | Koppelingen staan uit: OPENCOACH_SECRETS_KEY is geen geldige sleutel (32 bytes, base64). | Connections are off: OPENCOACH_SECRETS_KEY is not a valid key (32 bytes, base64). |
| setup.progress | {done} van {total} | {done} of {total} |
| chat.placeholderShort | Vraag je coach | Ask your coach |
| chat.off.lead | Staat hij aan, dan: | When it is on, it: |
| chat.off.note | schrijft hij elke ochtend een korte noot op Vandaag | writes a short note on Today every morning |
| chat.off.answers | beantwoordt hij je vragen en neemt hij je check-in mee in je advies | answers your questions and takes your check-in into your advice |
| chat.off.week | stelt hij je week voor | suggests your week |
| week.earlier | Eerder deze week | Earlier this week |
| week.expand | Uitklappen | Expand |
| week.collapse | Inklappen | Collapse |
| week.retry | Probeer opnieuw | Try again |
| week.pastWeek | Deze week is al voorbij. | This week is already over. |
| action.notSaved | Niet opgeslagen. | Not saved. |
| error.INVALID_URL.model | Dit adres kan niet. Gebruik https://, of http:// voor een server thuis, zoals http://localhost:11434/v1/. | This address can't be used. Use https://, or http:// for a server at home, like http://localhost:11434/v1/. |
| model.urlRequired | Vul het adres van de server in. | Enter the server's address. |
| model.required | Vul de naam van het model in. | Enter the model's name. |
| form.discardTitle | Wijzigingen weggooien? | Discard changes? |
| form.discard | Weggooien | Discard |
| form.keepEditing | Verder bewerken | Keep editing |
| profile.weightGoalInvalid | Vul een gewicht in kilo's in, bijvoorbeeld 80 of 79,5. | Enter a weight in kilos, for example 80 or 79.5. |
| item.move | Verplaats naar… | Move to… |
| item.moveSpoken | Verplaats {name} naar een andere dag | Move {name} to another day |
| move.title | Naar welke dag? | To which day? |
| proposal.moveTitle | Verplaatsen? | Move it? |
| error.MOVE_NOT_VALID | Dat past niet in je week. Kies een andere dag. | That doesn't fit your week. Pick another day. |
`weight.steady` when |changePerWeekKg| < 0.1. Numbers via `Intl` with one decimal.
- Separator " · " is space, U+00B7, space. Ranges from `Intl` ("30 nov – 6 dec", en dash with spaces). `{kg}`
  and its unit are joined with a no-break space. Square brackets in a template = optional part.
- `weight.toGoal` / `weight.atGoal` show the server's `toGoalKg` and `goalReached` (ADR 0048 R35), counted from `latestKg`, the
  number shown beside them, so the sum adds up (owner 2026-12-16; was `avg7Kg`).
- `mealie.FAILED` is a meal-line suffix (" · niet in Mealie").
- `source=FALLBACK`: clients render `proposal.fallback.{trigger}` / `fallback.focus` / `draft.fallback.{reason}`
  and ignore the server's `why`/`focus` text (R5).
- Signed off by the designer (`docs/design/v4/decisions.md` D33–D48, `docs/design/v4/week-coach.md`).
- D81 amendment (2026-12-02, `docs/design/v4/polish-b1.md` §2 G10–G12): one goal vocabulary, *streefgewicht* for the
  target weight; `weight.atGoal`, `profile.weightGoalGarmin` and `profile.goal` (the free-text field, now "Wat je wilt
  bereiken") reworded.

## 11. Clients (both; design v4 binding)
- The designer decides placement first. Constraint: the iPhone `TabView` holds 5 tabs before "More"
  (`mobile/iosApp/GarminCoach/GarminCoachApp.swift:14`); the web nav has 5 (`frontend/components/ui/AppShell.tsx:13`).
- Screens: Week (7 days; busy blocks; workouts with intensity, time, why, status; meals; draft banner; generating/failed
  states), proposal card on Vandaag + Week, Coach chat (with intake), Settings › Koppelingen (feeds, Mealie) and
  Settings › Coach (opt-in with `optin.*`, profile form), weight row (Week and Presteren).
- UI states per `frontend/ui-states.md`; null → em dash.

## 12. Stub (ADR 0006) and tests
- `garmin-stub`: weight (90 days, slowly falling, grams) + weight goal fixtures from the official spec; plus two
  non-Garmin route groups for the stub stack only: `/mealie/api/...` (users/self, recipes, households/mealplans with
  in-memory POST/DELETE) and `/calendar/{name}.ics` (a work week with a recurring event and an all-day OPAQUE day).
  backend-stub: `garmincoach.coach.provider=fake`, `GARMINCOACH_MEALIE_URL` → stub, a test secrets key.
- core: guardrails G1–G9/M1–M2 one test each (incl. a model that keeps returning a forbidden HARD day and ends
  downgraded with `adjustedBy`), FALLBACK draft valid, triggers T1–T4, weight trend, DONE matching, chat tool loop with
  a scripted fake (tool round limit, proposal through guardrails).
- garmin-client: weight + goal fixtures pass the OpenAPI contract test.
- app: Testcontainers for every new table incl. RLS cross-user tests (ADR 0019 pattern); WireMock for the
  OpenAI-compatible adapter (request shape, response_format on/off, finish_reason mapping, 400/401/429/5xx/timeout),
  Mealie (validate, paging, POST/DELETE, 401, 5xx), ICS (RRULE/EXDATE/TZID/all-day/TRANSP/cancelled, 404, non-ICS,
  too large); secrets: value never in any response or captured log; **data minimisation**: the serialized model
  request for a seeded user contains no ICS URL, token, event title, e-mail, username or Garmin raw field name.
  The test-hosts guard (`backend/gradle/test-hosts`) already blocks every non-loopback name.

## 13. Real-data check (when the user is home; counts only, user's consent)
Mealie version + `entryType` values + recipes with numeric `nutrition.calories`; one ICS feed parses (events in the
next 14 days, recurring ones); first real weight sync (entries, unit plausible); one real draft with the configured
provider (guardrail violations repaired / downgraded counts, latency, token usage if reported). Each outcome is a
ruling below.

## 14. Order
Phase A (backend, parallel after the foundation commit): A1 weight streams; A2 integrations (secrets, ICS, Mealie);
A3 planner core + guardrails + fallback + triggers; A4 model adapters + chat + REST. Phase B (after the designer signs
off §10/§11): web and app in parallel against this contract. Phase C: stub stack smoke, real-data check, docs, retro.

## Rulings
- **R1 (weight unit, A1 hand-back):** the official spec says `DateWeightDTO.weight` is "Weight measurement in
  kilograms" and `UserGoalDTO.goalValue` is "Target weight in grams". We trust the spec (memory: trust upstream spec):
  `weight_entry.weight_kg` (kg), `weight_goal.goal_grams` (grams), stub + fixtures follow the same units. §7's "grams"
  for entries is wrong and replaced by this. V14 has never been applied outside test databases, so V14 itself is
  corrected (not a new migration). The §13 real-data check confirms; an observed difference → spec-deviations entry.
- **R2 (A1):** `SyncStream` gets `minBackfillDays` (WEIGHT = 365); the planner uses `max(backfillDays,
  minBackfillDays)`. Ports `WeightQueries`, `GarminDataSource.weight/weightGoal`, `WellnessRepository.upsertWeight/
  replaceWeightGoal` accepted. Multiple WEIGHT_GRAMS goals → latest `startDate`, then `updateDate`.
- **R3 (placement, D33–D48):** accepted as written. Tabs: Vandaag · Week · Verloop · Trainingen · Dagboek; Wat werkt
  becomes a pushed page (`/insights` kept). Chat is a pushed screen (side column ≥ 1560 px Week area). The app shows
  Koppelingen status only; links and tokens are entered on the web (D44, same as the Garmin key).
- **R4 (provider name):** `GET /api/integrations` `coach` and `GET /api/week` `coach` get `providerName: string|null`
  from `garmincoach.coach.provider-name` (e.g. "Google Gemini"); null → clients use `provider.unknown`. `provider` (the
  adapter id) is never shown.
- **R5 (language of server text):** `coach_profile.language` (`nl` | `en`, default `nl`). `POST /api/week/draft` and
  `POST /api/coach/messages` take an optional `language`; when present it is stored on the profile. The model is told
  to write `focus`, `title`, `why` and chat replies in that language; the Sunday job uses the stored one. For
  `source=FALLBACK` the clients ignore server text and render words (§10 notes). `week_plan` gets
  `fallbackReason: OFF | NOT_CONFIGURED | FAILED | null` in the `accepted`/`draft` objects → `draft.fallback.*`.
  The chat reply gets `kind: TEXT | TOOL_LIMIT`; for TOOL_LIMIT the clients render `chat.toolLimit` and ignore `text`.
- **R6 (old workout on proposals; today while a draft is open):** `proposals[].workout = {date, start, kind, title,
  intensity, minutes}` (the accepted item as it is now). `GET /api/week` gets `acceptedToday: [workout]` (the accepted
  plan's workouts for today, also when `view=DRAFT`; `[]` when none or today is outside the week).
- **R7 (Mealie retry):** `POST /api/week/plans/{id}/mealie-sync` → 202 | 409 `NOT_ACCEPTED`; re-sends only meals not
  yet DONE. Words `week.mealie.retry`.
- **R8 (failed chat turn):** a turn that ends in 502/503 stores nothing (neither the user message nor a reply); 429 is
  checked before anything is stored.
- **R9 (manual status):** a manual `PATCH` sets `statusManual=true`; auto-matching never changes a manual status.
  `PATCH {status: PLANNED}` clears `activityId`. The UI may hide the control on matched items (D-week-coach).
- **R10 (A1):** `SqlUserIdHygieneTest`-style scanners and the multi-user schema tests use one `ALL_DATA_TABLES` list;
  every new table of V15–V17 is added to it in the same change. That covers `SqlUserIdHygieneTest` (scanner set),
  `CrossUserIsolationTest` (guard, `rowsOfB`, `assertUnchanged`) and the `MultiUserSchemaTest` grants loop;
  `DATA_TABLES` stays only where a check is about the original 28 (staging default).
- **R11 (deleted weigh-ins, A1 review):** a weigh-in the user deletes in Garmin must disappear here. Within each fetched
  WEIGHT chunk, the user's `weight_entry` rows in `[chunk.start, chunk.end]` that are not in the response are deleted
  (same transaction; precedent: body battery delete-and-reinsert per date). A failed chunk deletes nothing.
- **R12 (goal choice, amends R2):** among WEIGHT_GRAMS goals, the latest `startDate ≤ today` wins (null `startDate` =
  in effect), then `updateDate`; a goal that only starts in the future is ignored.
- **R13 (latest weigh-in):** `latestKg`/`latestDate` come from the user's latest entry overall (own query), not from
  the 90-day window; `points` stay the last 90 days. A weigh-in 100+ days ago → `latestKg` set, `points: []`,
  `avg7Kg`/`changePerWeekKg` null.
- **R15 (secrets and server settings in the UI, the user 2026-11-29 asked to set the secrets in the UI, as a first-time
  setup):** amends §0, §1 and §6.1.
  1. *Secrets key:* env `GARMINCOACH_SECRETS_KEY` wins; else the key file `secrets.key` in the directory of the owner's
     Garmin key file (`GARMIN_PERSONAL_API_KEY_FILE`'s parent, default `~/.config/garmin/`; in deploy that is the
     persisted `garmin-key` volume). Missing file → generated on first need (32 random bytes, base64; temp file 0600 in
     the same dir, fsync, ATOMIC_MOVE; dir 0700), never returned or logged. `secretsReady=false` only when neither
     works (e.g. unwritable dir); `GET /api/integrations` then adds `secretsReason: "UNWRITABLE"`. Tests resolve it
     under `build/` (like the Garmin key guard).
  2. *Server settings* (table `server_setting (key text PK, value text, secret bool, updated_at)`, global, no RLS,
     ADMIN only; secret values AES-GCM encrypted with the secrets key). Keys: `coach.provider`, `coach.baseUrl`,
     `coach.model`, `coach.providerName`, `coach.apiKey` (secret), `coach.structuredOutput`, `mealie.defaultUrl`.
     Precedence per key: an explicitly set env/property (`GARMINCOACH_COACH_*`, `garmincoach.coach.*`,
     `GARMINCOACH_MEALIE_URL`) → `managedBy: ENV`, read-only in the UI (409 `ENV_MANAGED`); else the DB value
     (`managedBy: UI`); else the default (`provider=none`). The adapter reads the effective settings per call, so a
     change needs no restart.
  3. *Admin endpoints* (403 for USER):
     `GET /api/admin/setup` → `{ "coach": { "provider": "openai-compatible", "baseUrl": "https://…/openai/",
     "model": "…", "providerName": "Google Gemini", "apiKeySet": true, "structuredOutput": true, "managedBy": "UI",
     "lastCheck": { "ok": true, "at": "…", "errorCode": null } }, "mealie": { "defaultUrl": "http://mealie:9000",
     "managedBy": null } }` (`apiKeySet` only, never the key; unset strings null).
     `PUT /api/admin/coach {provider, baseUrl, model, providerName, apiKey|null, structuredOutput}` (`apiKey: null` =
     keep the stored one) → validates first with `GET {baseUrl}models` (Bearer key when set; OpenAI-compatible list
     models, works for Gemini and Ollama) → 200 setup | 400 `INVALID_URL` | 422 `COACH_KEY_REJECTED` (401/403) | 502
     `COACH_UNREACHABLE` | 409 `ENV_MANAGED` | 503 `SECRETS_KEY_MISSING`. `provider: none` skips validation.
     `DELETE /api/admin/coach` → 204, back to `none` (DB values removed). `PUT /api/admin/mealie {defaultUrl|null}`
     → 200 | 400 | 409.
  4. *First-time setup:* `GET /api/setup` (current user) → `{ "steps": [ { "id": "GARMIN_KEY", "done": true } , …],
     "show": true }`. Step ids in order: ADMIN `GARMIN_KEY, COACH_MODEL, MEALIE_SERVER, MEALIE_TOKEN, CALENDAR,
     COACH_ON`; USER `GARMIN_KEY, MEALIE_TOKEN, CALENDAR, COACH_ON` (COACH_ON only when the model is configured).
     `done` from existing state; `show` = not dismissed and any step not done. `POST /api/setup/dismiss` → 204
     (`coach_profile.setup_dismissed_at`). Web: `/setup` checklist shown once after login while `show`, also reachable
     from Settings; each step reuses the existing card/form; every step skippable. App: the same checklist as status
     rows with "open in the web app" for secret steps (D44 holds: the app never takes secrets).
  5. Presets in the UI (no server meaning, they only fill the form): Google Gemini (`https://generativelanguage.googleapis.com/v1beta/openai/`,
     name "Google Gemini"), Local (Ollama) (`http://<host>:11434/v1/`, no key), Other (OpenAI-compatible). Claude shows
     as "later" until its adapter exists.
  6. Security: the admin controls where the coach key is sent (their own server); the key never leaves the backend
     otherwise; values never logged/echoed (secrets.md applies to `coach.apiKey` exactly as to the Garmin key).
- **R16 (each user brings their own model key; user 2026-11-29: own key, the owner does not pay for other users):**
  supersedes R15 items 2–3 for the coach and §0's "the admin puts the provider key in backend.env".
  1. The coach connection is **per user**: table `coach_connection (user_id PK, provider, base_url, model,
     provider_name, api_key secret ref (AES-GCM, R15.1 key), structured_output, last_check_ok, last_check_at,
     last_check_error, updated_at)`, `user_id` + RLS + cascade like every data table (goes into `ALL_DATA_TABLES`).
     A user's key is only ever used for that user's draft, adjust and chat calls (like the Garmin key, ADR 0019 U5);
     no fallback to another user's or a server key.
  2. Env `GARMINCOACH_COACH_*` / `garmincoach.coach.*` apply to the **owner only** (lowest user id, the ADR 0019 U5
     precedent): `managedBy: ENV`, read-only in the owner's UI. Other users always configure their own.
  3. Per-user endpoints (replace `/api/admin/coach`): `GET /api/coach/connection` → `{ "provider", "baseUrl",
     "model", "providerName", "apiKeySet", "structuredOutput", "managedBy", "lastCheck": {ok, at, errorCode} }`;
     `PUT /api/coach/connection` (same body + `apiKey|null`, null = keep) with the R15.3 validation and status codes;
     `DELETE /api/coach/connection` → 204. `server_setting` keeps only `mealie.defaultUrl` (`GET /api/admin/setup` →
     `{ "mealie": {...} }`, `PUT /api/admin/mealie` as R15.3).
  4. Core gets the model per user: port `LanguageModels.forUser(userId): LanguageModel` (status NOT_CONFIGURED when the
     user has no connection); the Sunday job and adjust triggers resolve it per user. `coach.available` in
     `GET /api/integrations` and `GET /api/week` is the current user's connection status; `coach.providerName` is theirs.
  5. The opt-in (`coach_profile.enabled`, §0 consent to data leaving) stays separate from having a connection; both are
     needed for MODEL plans. `daily-chat-limit` stays as a runaway guard (server default 40, per user).
  6. Setup steps (R15.4) become: ADMIN `GARMIN_KEY, MEALIE_SERVER, MEALIE_TOKEN, CALENDAR, COACH_MODEL, COACH_ON`;
     USER `GARMIN_KEY, MEALIE_TOKEN, CALENDAR, COACH_MODEL, COACH_ON`. `COACH_MODEL` is a secret step: web only (D44).
  7. Words: `chat.notConfigured`, `draft.fallback.notConfigured`, `provider.unknown` and `optin.*` must not say "your
     admin"; the designer rewords them in the setup round (e.g. "Je hebt nog geen taalmodel gekoppeld.").
- **R17 (web hand-back, contract gaps):** `fixedSessions[].weekday` uses `java.time.DayOfWeek` names (`MONDAY` …
  `SUNDAY`). `GET/PUT /api/coach/profile` carry `language` (R5) and `setupDismissedAt` (read-only, R15.4).
  `workouts[].statusManual: boolean` is in the contract (R9).
- **R18 (FALLBACK workout text):** in a `source=FALLBACK` plan the clients hide a workout's `why` and `title` falls back
  to `kind.*` words; only `adjusted.*` lines explain changes. Backend sends `why: null` for FALLBACK workouts.
- **R19 (elevation):** `frontend/tests/look.test.ts` ("no elevation") is binding; D38's soft shadow on the draft bar is
  replaced by a hair top border (both clients).
- **R20 (web review round 1):**
  1. R18 clarified: in a FALLBACK plan a workout from a profile fixed session (`fixed: true`) shows its user-entered
     title; every other FALLBACK workout shows the `kind.*` word; `why` is null and hidden. `why` is `string|null` in
     the contract.
  2. R8 extended: a client-side timeout or network failure (no status) → the client re-reads
     `GET /api/coach/messages` before offering "Opnieuw" and drops its temporary message when the server stored the
     turn (match on the latest USER text + createdAt after the send started).
  3. `kind: TEXT | TOOL_LIMIT` is stored and returned on every message (`GET /api/coach/messages` too), not only on the
     POST reply.
  4. Words: R16.7 rewording, the Taalmodel group (`model.*`, `error.COACH_*`), `chat.connect`, `chat.proposalInPlan`,
     `settings.loadError`, `profile.fixedAddShort` and the first-time setup (`setup.*`) are in §10; design amendments
     D49 + week-coach.md §10.1. Client-only helper strings may stay in a client `extra` dictionary but go into §10 at
     the retro.
  5. R16 connection UI (Settings › Coach › Taalmodel, `GET/PUT/DELETE /api/coach/connection`) and the first-time setup
     page (`/setup`, R15.4 + R16.6) are in this slice for web; the app shows setup and the model step as status only.
- **R21 (A2 hand-back gaps, confirmed):** ICS is https-only, `webcal://` = https; `garmincoach.integrations.allow-insecure-feeds`
  (default false) only for tests and the stub stack. `POST feed` / `PUT mealie` answer with status PENDING and fetch on
  `integrationsExecutor`; the coach work of §3–§5 uses its own single-thread `coachExecutor` (model calls are slow and
  must not delay feed refreshes). Blank label/token → 400 `INVALID_FORMAT`; check order 503 → 400 → 409. `secretsReason`
  may also be `INVALID_KEY_FILE` (an existing malformed `secrets.key` is never overwritten; clients show
  `settings.secretsMissing` for both reasons). Mealie `errorCode` may also be `NOT_MEALIE` (clients show
  `mealie.status.FAILED`). Refused redirects and link-local hosts → `UNREACHABLE`. `muscle_mass` keeps Garmin's raw
  value (unit unstated in the spec).
- **R22 (A2 review):** a stored secret that no longer decrypts (key changed, DB restored without the key volume) →
  feed/Mealie `errorCode: "RELINK"`, the host is not contacted, `status: FAILED`; words `feed.error.RELINK` /
  `mealie.status.RELINK`. A set but malformed `GARMINCOACH_SECRETS_KEY` fails closed: `secretsReady=false`,
  `secretsReason: "INVALID_ENV_KEY"` (never falls back to the file). One overall 15 s deadline per outbound exchange
  incl. redirects and body (cancel the future on timeout). An interrupt is never a feed failure: stop the loop, mark
  nothing. Recurrences with `FREQ=SECONDLY|MINUTELY` are ignored (never block time); hitting the interval cap →
  `errorCode: "TOO_LARGE"`. Replacing or unlinking a Mealie token deletes the old secret in the same transaction (row
  lock). `DELETE /api/integrations/calendar/feeds/{id}` 404 code `FEED_NOT_FOUND`. URL scheme check is
  case-insensitive. R15.1 wording: the key file is created via temp file + hard link (never replaces an existing file).
- **R23 (A3 hand-back, accepted):** core keeps its own `json/MiniJson.kt` (no JSON library in core). §9 error codes added:
  400 `INVALID_WEEK` | `INVALID_LANGUAGE` | `INVALID_STATUS`; 409 `NOT_ACCEPTED` (also PATCH on a draft workout); 404
  `PLAN_NOT_FOUND` | `PLANNED_WORKOUT_NOT_FOUND` | `PROPOSAL_NOT_FOUND` (another user's id → the same 404). Dismissing a
  closed proposal → 204 no-op. Discard works on GENERATING, DRAFT, FAILED and ACCEPTED (an accepted one deletes the
  Mealie entries we created); a new draft discards a FAILED plan of that week. A `rest: true` proposal sets the item to
  `intensity=REST` (stays PLANNED); a workout capped at REST is dropped from a draft. Fallback reason order OFF before
  NOT_CONFIGURED. T4 fires while a REST/GENTLE spot conflicts. "Keep the plan" = no new proposal for that item that
  day. Fixed sessions may be lowered (G1–G3/G5) or moved (G7) with `adjustedBy`; max 6 fixed weekdays. A draft uses the
  stored busy intervals; the calendar trigger also runs after a `POST feed` fetch. Recipes in the context: name order,
  max 150 (recency later).
- **R24 (A3 review + client reviews, round 3):**
  1. Adjust proposals (model or fallback) are validated against the **whole accepted week** with the change applied;
     any new violation of G1–G9 rejects the proposal, `why` runs through the G4 weights check, and a proposal may
     never raise intensity, add minutes to a G6 rest-day MOBILITY, or move a workout to another day.
  2. G8 impossibility is decided by the same placement the fixer does (fixed sessions of a day placed first, in
     priority order); additionally `CoachProfile` refuses overlapping fixed sessions on one weekday
     (400 `INVALID_PROFILE`). When lowering for G5, non-fixed HARD days are lowered before fixed ones.
  3. Triggers T1–T4 apply to items with status PLANNED or MOVED. "Keep the plan" blocks new proposals for that item
     only while `resolved_at` of the dismissal is on the current local date. Proposals of a plan that is archived or
     discarded are EXPIRED; accept on a non-ACCEPTED plan → 409 `PROPOSAL_CLOSED`. An adjust for an item in next week
     uses next week's input and context.
  4. GENERATING plans older than 10 minutes (or found at startup) become FAILED (`fallbackReason` stays null,
     clients show `week.failed`). Discarding an ACCEPTED plan only changes the status in the request; the Mealie
     deletes run on `coachExecutor`.
  5. Model output hygiene: control characters are stripped from model text; at most 14 workouts, 28 meals and 30
     listed repair issues are processed. Item writes are targeted UPDATEs (the tracker never overwrites
     `status_manual=true` rows or proposal-applied fields). Schemas sent with `strict: true` have
     `additionalProperties: false` and enums.
  6. §2 context keys are our own names (`type`, `minutes`, `load`), not Garmin's (`typeKey`, `trainingLoad`); §12's
     "no Garmin raw field name" check means the JSON keys of Garmin payloads. The app-level data-minimisation test
     (seeded ICS SUMMARY/LOCATION, Mealie token, username, e-mail → absent from the recorded `ModelRequest`) is part of
     A4, through a recording `LanguageModels` bean.
  7. Chat (both clients): a 504 or any 5xx without a ProblemDetail `code` is treated like a timeout (R20.2: re-read
     before "Opnieuw"). The R20.2 match uses the client clock at send start vs `createdAt`. iOS sets both request and
     socket timeout to 120 s.
  8. `settings.secretsMissing` is the UNWRITABLE sentence; INVALID_KEY_FILE and INVALID_ENV_KEY have their own words
     (§10). The setup offer flag is removed as soon as Vandaag reads it. `chat.placeholderShort` below 480 px.
     Client-only helper strings move into §10 (`week.earlier`, `week.expand`, `week.collapse`, `week.retry`,
     `week.pastWeek`, `action.notSaved`, `error.INVALID_URL.model`, `model.required`, `model.urlRequired`: an empty
     address, #297); others may stay as extras.
  9. 3440 layout: the docked chat keeps its width (no change requested by the user).
- **R25 (A3 re-review):**
  1. `rest: true` normalises to a pure rest change (kind/start/minutes ignored); accepting it sets `intensity=REST`
     and leaves status and time as they are.
  2. Moving a fixed session (start changes) adds `G7` to its `adjustedBy` when applied and when stored, so the
     accepted week passes G8.
  3. R24.1's rest-day rule is literal: on any day without a non-MOBILITY workout, a model change may not raise a
     MOBILITY workout above 20 minutes or change its kind.
  4. "New violation" is compared by (guardrail id, workout id), not by message text.
  5. Stale GENERATING: `generate` first stamps `started_at` (no-op and no model call when the plan is no longer
     GENERATING); the read path fails a plan only when `started_at` is older than 3 × `coach.timeout` + 2 min. A queued,
     never-started plan is failed only at startup, where the cut-off is the boot instant captured before the loop.
  6. Accepting a proposal whose item is no longer PLANNED or MOVED → 409 `PROPOSAL_CLOSED` (and it is EXPIRED); a
     manual PATCH expires the item's OPEN proposal. When an item's matched activity disappears, a MOVED item goes back
     to MOVED (not PLANNED).
  7. Mealie deletes after discard re-read the plan's entry ids when the executor task runs; `syncMeals` re-checks
     ACCEPTED before each meal.
  8. Outbound: an `IOException` with the thread's interrupt flag set is INTERRUPTED. ICS recurrences with `BYSECOND`,
     or whose estimated expansion (increments in the window × product of BY* list sizes) exceeds the 5 000 cap, are
     skipped (never block time) before expansion. DNS stays outside the 15 s deadline (accepted; JDK resolver).
- **R26 (one proposal validator, replaces the piecemeal checks of R24.1/R25.3–4):**
  1. `ProposalValidator.check(acceptedWeek, workoutId, change, inputs, now)` is the only rule, used when a proposal is
     created (model or fallback) AND again when it is accepted. It applies the change to the current accepted week
     with the current busy intervals and clock, then runs the full `Guardrails.check`. Valid only when: the changed
     item has **no violation of any guardrail**; no other item has a violation it did not have before (compared as
     the full set of (guardrail id, workout id, message)); intensity is not raised; the date is unchanged; the R25.3
     rest-day MOBILITY rule holds; `why` passes G4.
  2. Items whose start is already past (`start ≤ now`) get no trigger and no proposal.
  3. A REST item (intensity REST) is exempt from G5–G9 placement rules (nobody trains), so a pure rest change is valid
     whenever 1's other conditions hold.
  4. On create: an invalid model change → try the fallback; an invalid fallback → no proposal. On accept: invalid →
     the proposal is EXPIRED and the answer is 409 `PROPOSAL_CLOSED`. An accept expires the other OPEN proposals of
     the same plan date in the same transaction; the next trigger evaluation re-proposes against the new week.
  5. `Guardrails.g1g2g3` reports each violated guardrail id separately.
  6. `acceptProposal` sets MOVED only when this proposal changes the start (not from the cumulative `moved` flag).
     `discard` returns nothing; remove the dead `deleteMealieEntries`.
- **R27 (amends R26.1 comparison):** violations outside the changed item are compared as a **multiset of (guardrail
  id, message)** without the workout id; week-level count violations (G5 count, G6) are keyed by guardrail id only,
  because a valid change can never raise intensity or remove a free day, so a smaller count is not "new". The changed
  item itself must still be clean of every guardrail. Concurrent accepts on one date lock all OPEN proposals of that
  date (`FOR UPDATE ORDER BY id`) before resolving; a lock failure still maps to 409 `PROPOSAL_CLOSED`. The repository
  `discard` returns Boolean.
- **R28 (A4 hand-back):**
  1. Proposal trigger `CHAT` for proposals made through `propose_change` in a chat turn (always `source=MODEL`). V16 is
     committed, so a NEW migration widens the trigger check. `AdjustService` never expires a CHAT proposal because a
     trigger "no longer holds"; it is EXPIRED at the end of its local day, when its item changes (accept of another
     proposal, PATCH), or with its plan (R24.3), and it is re-validated on accept (R26). Clients: `trigger` gains
     `CHAT`; a MODEL proposal shows its `why`; an unknown trigger on a FALLBACK proposal shows `proposal.titleFallback`
     without a reason line.
  2. There is no e-mail field in the model, so §0/R24.6's "e-mail" clause is satisfied by construction; the test seeds a
     mail-like username instead.
  3. Confirmed from A4: PUT `/api/coach/connection` order 503 → 400 → 409 → validation (422/502); blank `apiKey` = keep;
     `provider: none` = unlink (200); a connection whose key no longer decrypts reports `available=false`; providers
     other than `openai-compatible`/`none` → 400 `INVALID_FORMAT` (`fake` only via the owner's env); any model failure
     in a chat turn → 502 `COACH_FAILED`; `update_profile` can never set `enabled` or `language`.
- **R29 (A4 review):**
  1. A chat turn writes only the profile fields its `update_profile` calls changed (targeted UPDATE); it never writes
     `enabled`; `language` goes through the language-only write. The turn's proposals, profile changes and messages are
     stored in one transaction after the model succeeded.
  2. Adjust triggers skip an item that has any OPEN proposal (of any trigger), so no model call is made for it.
  3. `apiKey: null` keeps the stored key only when scheme, host and port of `baseUrl` are unchanged; otherwise a
     non-blank `apiKey` is required (400 `INVALID_FORMAT`). A key with characters outside visible ASCII → 400
     `INVALID_FORMAT` (never reaches the HTTP client).
  4. `GET /api/week` hides CHAT proposals created on an earlier local day.
  5. One deadline per chat turn: 110 s for all model calls and tool rounds together; when it passes → 502
     `COACH_FAILED`, nothing stored (below the clients' 120 s).
  6. Clients: a FALLBACK proposal with trigger CHAT renders like an unknown trigger (title fallback, no reason line).
- **R30 (observed 2026-11-29, first real sync; replaces R1's unit for weigh-ins):** `DateWeightDTO.weight` arrives in
  **grams** (67 entries, values 93 209–99 779) although the spec says kilograms. Spec-deviations entry + patch; the
  adapter converts to kg; fixtures and the stub use grams like reality; `V19__weight_grams_to_kg.sql` repairs stored
  rows (`weight_kg > 500` → /1000). Other `DateWeightDTO` units stay unverified.
- **R31 (observed 2026-11-29):** `UserGoalDTO.startDate/endDate/updateDate/createDate` arrive as strings (shape
  `startDate:string, endDate:null, updateDate:string, createDate:string`); the generated type rejected them.
  Spec-deviations entry + patch to string; the adapter parses ISO date, ISO date-time or epoch millis to a LocalDate,
  unparseable → null (values-free WARN).
- **R32 (user 2026-11-29: every setting must be changeable in the app, without a redirect to the browser; replaces D44, R3's "app shows Koppelingen status only", the app parts of R15.4/R16.6 and R20.5):** every
  setting the web has is editable in the app too: Garmin key (`PUT/DELETE /api/garmin/key`, the single writer of
  ADR 0002), calendar feeds (add/remove), Mealie address (admin) and token (connect/replace/unlink), the language model
  connection (presets, key, check, unlink), coach on/off + profile, and every setup step. Secrets stay write-only:
  entered in a secure text field, sent once over the app's existing connection, never stored on the device (no
  Keychain, no UserDefaults, no logs), cleared from memory after the request, never shown again (`apiKeySet`/status
  only). No setting opens the browser. Words `settings.linksInWeb`, `settings.linksManage`, `setup.inWeb` are removed
  from §10 in the same change that removes their use in the app (until then they stay, so parity holds on main); the
  app uses the same form words as the web.
- **R33 (first-login password in the app, follows R32):** the app shows the password change form on
  `mustChangePassword` / `403 PASSWORD_CHANGE_REQUIRED` instead of the blocking text (amends ADR 0019 U9 "App"); the
  word `app.mustChange.text` is removed from ADR 0019's table; the server gate is unchanged. The three R32 words
  (`settings.linksManage`, `settings.linksInWeb`, `setup.inWeb`) are removed from §10 with the app change that ended
  their use. VoiceOver focus on the changed row after a save (D52) is deferred.
- **R34 (model picker; user 2026-11-29 "can this be a model picker?"):**
  1. `POST /api/coach/connection/models {provider, baseUrl, apiKey|null}` → 200 `{ "models": ["gemini-2.5-flash", …] }`
     (sorted, de-duplicated, max 200; ids exactly as the provider's OpenAI-compatible `GET {baseUrl}models` returns
     them in `data[].id`, with a leading `models/` stripped for display AND storage) | the R15.3 codes (400
     `INVALID_URL`/`INVALID_FORMAT`, 422 `COACH_KEY_REJECTED`, 502 `COACH_UNREACHABLE`, 503 `SECRETS_KEY_MISSING`).
     Same key rule as PUT (R29.3): `apiKey: null` uses the stored key only for the same scheme/host/port, else no
     Authorization; nothing is stored; same outbound rules, timeout and values-free logging as the PUT validation.
     Ids that are obviously not chat models (containing `embedding`, `embed`, `imagen`, `veo`, `tts`, `aqa`) are left
     out. Owner with `managedBy: ENV` → 409 `ENV_MANAGED`.
  2. Clients (web + app, Taalmodel form): order Soort → Adres → API-sleutel → Model. Model is a picker row: once the
     address (and, when the provider needs one, the key) is filled, it loads the list (`model.loadingModels`) and opens
     a searchable list page/sheet; the current value is marked; the last row `model.other` switches to the free-text
     field. Load failure → the error under the field it belongs to (§16 mapping) plus `model.noModels` and the
     free-text field. Before a key is entered for Gemini: `model.keyFirst` on the row. Ollama needs no key.
- **R35 (R34 review):** `model.keyFirst` (row disabled) only for Gemini without a typed key and without a stored key
  usable for this server (R29.3 same scheme/host/port); Ollama and Anders may load the list without a key (keyless
  OpenAI-compatible servers), a 401/403 then lands under API-sleutel. A list-call 400 `INVALID_FORMAT` maps to
  API-sleutel with `model.keyRequired` (both clients). `ENV_MANAGED` on the list call pops/closes the form and re-reads,
  like PUT. A network failure or a 5xx without a code shows the generic save/load error line, not `model.noModels`.
  After a failed load the free-text box replaces the picker (one control per value, D66); editing Soort, Adres or the key brings the picker back (retry). Server: one shared
  key-format + inputs check for PUT and the list call. Field order Soort → Adres → Naam (Anders) → API-sleutel →
  Model; the picker states are the D66 table (docs/design/v4/week-coach.md §10.1).
- **R36 (picker review):** a list-call 400 `INVALID_FORMAT` shows `model.keyRequired` only when a stored key exists
  and was left out of the request (empty key field, other server); otherwise (a malformed typed key) the generic key
  error under API-sleutel, as the PUT does (the app's reading; the web follows in a small round).
- **R14 (grants):** every new migration grants `SELECT, INSERT, UPDATE, DELETE` on its tables to `garmincoach_app`
  explicitly (migrations.md), even though afterMigrate/V13 defaults also cover it.
- **R37 (the coach opens the intake; user 2026-11-30 "the coach should take the lead if my information is not known
  yet"):** §5 made the model run the intake only after the person wrote first; an empty chat waited for them.
  1. `POST /api/coach/messages/open {language?}` → 200 `{ "reply": <message> | null, "proposals": [] }` | 409
     `COACH_DISABLED` | 503 `COACH_UNAVAILABLE` | 502 `COACH_FAILED` | 400 `INVALID_LANGUAGE`. It opens the
     conversation only when the coach is on, the model is AVAILABLE, `intakeDone=false` and the user has NO messages
     at all; otherwise it answers 200 `reply: null` without a model call (idempotent; a second call is harmless).
     `language` is handled as in `POST /api/coach/messages` (validated, stored on the profile when it differs). Check
     order: `INVALID_LANGUAGE`, `COACH_DISABLED`, `COACH_UNAVAILABLE`, then the `reply: null` cases (so a coach that is
     off or has no model answers 409/503, never `reply: null`).
  2. The turn is a normal chat turn (same system prompt with `Intake: not done yet.`, same tools, rounds and R29.5
     deadline) whose only user message is the fixed, provider-neutral instruction `ChatPrompts.OPEN` (never stored,
     never shown): greet in one sentence, say in at most one sentence what the context already shows (only facts from
     the context or tools), then ask the first one or two intake questions. Only the COACH reply is stored
     (`kind: TEXT`). Proposals and profile changes the model makes in this turn are dropped (the person said nothing
     yet). A TOOL_LIMIT end, an empty or refused answer or a model error → 502 `COACH_FAILED`, nothing stored.
  3. It is not a USER message: it does not count toward `daily-chat-limit` and is not checked against it.
  4. Race: the reply is stored only if the user still has no messages at write time (checked and inserted in one
     transaction under a per-user lock); otherwise nothing is stored and the answer is 200 `reply: null` (two tabs, or
     the person sent a message while the coach was opening). The normal send's write takes the same per-user lock, so
     an opening can never land after the person's first message.
  5. Clients (web + app, in the shared store for the app): after the conversation loads with zero messages, the
     profile says `intakeDone=false`, the coach is on and the model is available, they call `open` once per visit of
     the chat and show `chat.typing` while it runs; a reply is appended like any coach message. The input stays usable;
     a message the person sends meanwhile goes as usual. Any failure of `open` (502, 503, 409, network) is quiet: no
     error line, the intro and the input stay as they are (the person can still start). `chat.intro.body` is reworded
     (§10) so it reads right both when the coach asked first and when the opening failed and the person starts (R37
     review). While the model keeps failing, each visit of an empty intake chat tries once more (one model call per
     visit, until the intake has a first message); accepted.
  6. Stub/fake: `FakeLanguageModel` answers the `OPEN` instruction with a fixed Dutch/English greeting + first question,
     so the stub stack and the e2e tests show the opening without a real model.
  7. Known edge (accepted): a send whose model call is already running when the opening is stored commits after it
     as opening, person, reply; that reply was written without the opening in its history. Rare (the person typed
     within the opening's few seconds) and harmless: the next turn sees all three.
- **R38 (thinking models are too slow for a food estimate; user 2026-11-30, observed):** with `gemini-3.8-flash` every
  "Beschrijven" estimate ran into ADR 0022's 30 s limit (reproduced: 502 after 30.0 s; the model thinks at length by
  default). The OpenAI-compatible adapter sends `reasoning_effort: "low"` for `ESTIMATE_FOOD` and `CHAT` when the base
  URL is Gemini's endpoint (`generativelanguage.googleapis.com`, which maps it to its thinking level; `minimal` is not
  accepted by 3.8 Flash). Planning purposes keep the model's default. Other servers get no new field (some reject
  unknown fields). The estimate's failure log now carries the adapter's fixed reason text (`Unavailable: … (TIMEOUT)`,
  a status code), never a key or a body. Observed right after: Gemini answered 503 within seconds (chat) and did not
  answer within 30 s (estimate); the timeout is logged as `UNREACHABLE` (OutboundHttp maps a timeout to that kind).
- **R39 (backup model, one retry, a clear "busy" message; user 2026-11-30 "de hogere modellen zijn eigenlijk altijd
  niet beschikbaar", chose a backup model):**
  1. Data: new Flyway `V25__coach_fallback_model.sql`: `coach_connection.fallback_model text NULL` (grants per R14).
     Same provider, base URL and key as the main model (R16: never another user's or a server key). Owner with
     `managedBy: ENV`: `garmincoach.coach.fallback-model` (optional).
  2. API: `GET /api/coach/connection` adds `"fallbackModel": "…" | null`; `PUT` accepts `fallbackModel` (null or blank =
     none; an ABSENT field keeps the stored backup, so a client that does not know the field yet never clears it (R39
     review); switching Soort in a form clears the backup field there; trimmed; same length rule as `model`; equal to `model` → stored as none). The PUT's validation call still
     tests only the main model (no extra model call). `POST /api/coach/connection/models` is unchanged (the clients
     reuse its list).
  3. Behaviour (app layer, one wrapper around the OpenAI-compatible adapter, so every purpose gets it: draft, repair,
     adjust, chat incl. R37's opening, estimate): a call that fails with `Unavailable` (5xx, timeout, unreachable,
     unreadable reply) or `RateLimited` (429) moves on; `Rejected` (other 4xx: key/config) never does.
     - With a backup model: the main model gets half of the call's time budget (the request's `timeout`, else the
       adapter's), then the backup model gets what is left. No retry of the main model.
     - Without one: one retry of the main model after 1 s, only for a 5xx/429 (not after a timeout) and only when at
       least 5 s of the budget remain.
     - The log names which attempt answered (`main`, `retry`, `backup`) and each failure's fixed reason; never a key,
       prompt or body.
  4. Errors: when the last attempt failed with `Unavailable`/`RateLimited`, the endpoints that answered 502
     `COACH_FAILED` / `ESTIMATE_FAILED` for it answer **503 `MODEL_BUSY`** instead: `POST /api/coach/messages`,
     `POST /api/food/estimate` (ADR 0022 §6), and `open` (R37; still quiet in the clients). A refused/empty reply, a
     tool limit or `Rejected` keep their old codes. Clients show `error.MODEL_BUSY` where they showed `chat.failed` /
     `error.ESTIMATE_FAILED` for it (same place, same retry affordance).
  5. Form (both clients, Taalmodel): after Model a row **Reservemodel** (`model.fallback`) with `model.fallbackHint`
     under it, a picker on the same model list as Model (R34/R35 rules, same loading and failure states) plus a first
     row `model.fallbackNone`; free text via `model.other` as for Model. Not shown for `managedBy: ENV` (read-only
     value instead). Saved with the same PUT.
  6. Port (accepted from the implementation): `ModelException.Unavailable` carries `retryable` (true only for a 5xx;
     a timeout, an unreachable server or an unreadable reply are false), and a new `ModelException.Busy` is thrown
     only by the wrapper when the last attempt failed with `Unavailable`/`RateLimited`; core maps `Busy` to
     `ChatError.MODEL_BUSY` / `EstimateError.MODEL_BUSY`. A timeout therefore counts as busy (too slow). The 5 s rule of
     item 3 is measured after the 1 s pause.
- **R40 (Gemini 3 thought signatures; observed 2026-11-30):** with `gemini-3.5-flash-lite` a chat turn whose first
  model call made a tool call failed on the second call with 400 (`Rejected`, so `COACH_FAILED`, "De coach gaf geen
  antwoord"). Gemini 3 attaches a thought signature to each tool call in the non-standard per-call field
  `extra_content` (`{"google": {"thought_signature": …}}`) and rejects the follow-up request when it is missing. The
  port's `ToolCall` gets an opaque `providerData` (core never reads it; not logged, not stored: tool calls are not
  replayed across turns, §5); the OpenAI-compatible adapter keeps a call's `extra_content` object and sends it back
  untouched with that call. Calls without it send no `extra_content`. Known limit: a backup model (R39) that continues a
  turn the main model started gets the main model's signature and may reject it (then `COACH_FAILED` as before).
- **R41 (lead, 2026-12-02; user test with seven personas, product owner decisions UX1, UX2, UX4):**
  1. **The consent list follows what the tools send.** `optin.sends` (section 10) now names the journal, what you ate
     with its calories (ADR 0025 `get_food_day` sends entry names) and photos for an estimate. A word change in a read
     tool's scope updates this row in the same commit.
  2. **The settings privacy line is honest.** Settings › Over no longer says the data stays on your own network. App
     and web: NL "Je gegevens staan op de server waar deze app draait, niet bij een bedrijf. Geen analyse, geen
     reclame. Staat de coach aan, dan gaat wat je hem vraagt, beschrijft of fotografeert, met een samenvatting van je
     gegevens, naar het taalmodel dat je bij Coach hebt gekozen. Zoekwoorden en barcodes gaan naar Open Food Facts."
     EN "Your data is on the server this app runs on, not at a company. No analytics, no ads. When the coach is on,
     what you ask, describe or photograph goes, with a summary of your data, to the language model you chose under
     Coach. Search words and barcodes go to Open Food Facts."
  3. **Weight comes from Garmin Connect, and the screens say so.** Gewicht shows `weight.source` under the chart,
     with and without data; `weight.none` names Garmin Connect. A weight typed in GarminCoach itself stays out (#5
     "weighed in Garmin" holds); the owner checks once that a weight added by hand in the Garmin Connect app comes
     through the Personal API weight range.
  4. **"Verder nog" says what it is for.** `profile.notesHint` under the field: a condition, medication or shift work;
     the coach takes it into account but gives no medical advice (ADR 0022 F17.2).
  5. **Integration check (lead):** the read-tool check found the profile (goals, pace, hours, dislikes, the "Verder nog"
     notes) missing from `optin.sends`; it now says "je doelen en wat je over jezelf schreef" / "your goals and what you
     wrote about yourself". The English `adjusted.week` "watch yourself" becomes "Made easier: take care this week", as
     ADR 0020 W19 did for the verdict.
- **R42 (architect, 2026-12-03; backlog N5, push PO §5 "the coach reads the feel"): the coach reads the per-workout
  feel label, never its note.** The feel (ADR 0031 §6: `GOOD`/`HARD` + an optional note ≤ 200, table `activity_feel`)
  is stored but no model input carries it (`CoachContext.kt`, `ChatTools.kt`).
  1. **Context line (the main read).** Each `history.last14Days` entry of §2 gains `"feel": "GOOD" | "HARD"` when the
     person stored one for that activity; the key is absent when nothing is stored (as `fuel` and `sport`). Built in
     `PlannerContexts.context` (`PlannerContexts.kt:94-96`, the activities already have their id there) through a new
     read on the existing port: `ActivityFeelRepository.feels(userId, activityIds: Collection<Long>): Map<Long, Feel>`
     (`port/Notifications.kt:78`; one `SELECT activity_id, feel … WHERE user_id = :u AND activity_id IN (:ids)` in
     `JdbcActivityFeelRepository`, `JdbcNotificationRepositories.kt:207`; RLS as every read). `HistoryActivity`
     (`CoachContext.kt:36`) gets `feel: Feel? = null`; `PlannerContexts` gets an optional `feels: ActivityFeelRepository?
     = null` (wired in `CoachConfiguration.kt:279`). The context is shared, so the chat, the daily note (ADR 0027 §1) and
     the week planner and adjust calls all see it; no ADR 0027 change.
  2. **Read tool.** `get_activities` rows (ADR 0025 §1, `CoachReads.kt:152-165`) gain the same `feel` key, so a range
     the context does not hold (up to 31 days) reads the same; `ServiceCoachReads` gets the repository
     (`CoachConfiguration.kt:224`). Tool description (`ChatTools.kt:769`): "… (id, date, kind, minutes, distance, load,
     and feel when the person said how it went) …". No new tool.
  3. **The note is not sent, nor whether one exists.** The label is enough for what the coach does with it (an easier
     or harder next session, a question), and data minimisation (§0) sends the least that serves the purpose. The note
     is free text written on the workout screen for the person themself, with no consent cue there; it can hold
     anything (health details, other people's names), the riskiest kind of field. The why can be asked in the chat
     ("Wat maakte het zwaar?"), where the person chooses what to send. Sending the note later is an owner decision
     (one field, a consent word change and a hint under the note field).
  4. **Prompt rule.** A new `PlannerPrompts.FEEL_RULE` (English, to the model): "An activity's \"feel\" is the
     person's own answer to \"how did it go?\": GOOD (went well) or HARD (tough). Weigh a recent HARD like a low
     check-in energy when you plan or suggest the next sessions; it is not an injury and not by itself a reason to skip.
     You may ask what made it hard." It is appended where `SPORT_BUSY` is: the chat system prompt
     (`CoachChatService.kt:607`), the draft prompt (`PlannerPrompts.kt:66`), `adjustSystem` (`PlannerPrompts.kt:126`)
     and the daily note prompt (`DailyNoteService.kt:210`, `DailyNotePrompts`). No deterministic rule changes (the
     guardrails and `AdjustTriggers` ignore the feel).
  5. **Consent words (R41.1).** `optin.sends` (§10) names it, changed in place: "je trainingen" → "je trainingen en hoe
     ze gingen (goed of zwaar, zonder je notities)"; "your training" → "your training and how it went (well or tough,
     not your notes)". Both clients' dictionaries copy the row (app `PlanDict.kt:155` and its EN twin, web
     `lib/i18n/{nl,en}/week.ts` `optin.sends`); `PlanWordsParityTest` and `weekWordsParity.test.tsx` go red → green in
     the client commit. The settings privacy line (R41.2) already covers it ("met een samenvatting van je gegevens").
  6. **No REST change, no migration.** The feel REST of ADR 0031 §6 is unchanged.
  7. **Tests (behaviour names).** core: `the context lists the feel of an activity that has one and no feel key for
     one without`; `the serialized context never holds a feel note`; `get_activities rows carry the feel and never the
     note`; `the chat, draft, adjust and daily note prompts carry the feel rule`. app: `feels returns only the asking
     user's feels for the given ids` (`@PersistenceTest`, two users); `DataMinimisationEndToEndTest`: `a stored feel
     note never reaches the model in a draft, an adjust, a chat turn or a daily note, while the feel label does`.
     Clients: the two parity tests above.
- **R43 (architect, 2026-12-03; backlog B12 "one voice on Vandaag"): first count, then decide.** The verdict (today's
  call) and an open adjust card on Vandaag could say different things (C17 was fixture-only). The call already uses the
  check-in energy (`CallAssembler.kt:28`) and the note follows the chat (ADR 0027 N3). Batch 3 builds only an
  env-gated, counts-only measurement; the "Waarom" line is designed and built only if it finds a disagreeing day.
  1. **Disagree, precisely.** For today `D` (sync zone) let `L` be `PlannerSignals.callLevel` (the same `CallAssembler`
     call Vandaag shows, ADR 0014 S26; `null` = no check). For each OPEN proposal `P` on an accepted-plan item `W` with
     `W.date == D` and `W.status == PLANNED` (a CHAT proposal of an earlier day is excluded, as `WeekViewService.kt:134`
     hides it): `after = REST` when `P.change.rest`, else `P.change.intensity ?: W.intensity`. Levels compare in
     `CallLevel` order (REST < EASY < NORMAL < GO; `Intensity.toCallLevel()`, HARD = GO).
     - `ABOVE_CALL`: `after.toCallLevel() > L` (the card asks more than the verdict allows);
     - `EASIER_THAN_CALL`: `after < W.intensity` and `W.intensity.toCallLevel() <= L` (the card makes easier a session
       the verdict already allows: "train hard" next to "make it easier", C17);
     - else `AGREE` (a change of time, kind or minutes only is AGREE: it is not about effort).
  2. **Where it runs.** `AdjustService.run` (`AdjustService.kt:40`), after the expiry pass (`:65-69`), over the OPEN
     proposals that survived it: the adjust evaluation runs after every check-in, sync run (and N7 poll with a new
     activity, ADR 0001 A1) and calendar refresh, which are the moments the call or the cards change. A card prepared in
     a chat turn is checked at the next evaluation (accepted: the count is of days, not minutes). A pure core function
     `OneVoice.judge(level, item, proposal): OneVoiceKind?` holds rule 1.
  3. **Stored, counts only.** New Flyway `V39__one_voice_check.sql`: `ALTER TABLE coach_proposal ADD COLUMN one_voice
     text NULL CHECK (one_voice IN ('AGREE', 'ABOVE_CALL', 'EASIER_THAN_CALL'))`. A new port method
     `WeekPlanRepository.markOneVoice(userId, proposalId, kind): Boolean` sets it from NULL, or from AGREE to a
     disagreement, never otherwise (one `UPDATE … WHERE one_voice IS NULL OR (one_voice = 'AGREE' AND :kind <> 'AGREE')`);
     `true` = a disagreement was newly set. The column survives redeploys (container logs do not: Dockwatch recreates
     the container), which is why a log alone is not enough.
  4. **Logged, counts only.** When `markOneVoice` newly sets a disagreement, one INFO line from core:
     `one-voice: an open card disagrees with today's call (kind=EASIER_THAN_CALL, trigger=T4)`. Only the kind and the
     trigger code: no user id, date, intensity, level, `why` text, body part or plan title. Nothing else is logged.
  5. **The flag, off by default.** `GARMINCOACH_ONE_VOICE_CHECK` (`true`/`false`), bound in `application.yml` as
     `garmincoach.coach.one-voice-check: ${GARMINCOACH_ONE_VOICE_CHECK:false}` (`CoachProperties`); `AdjustService` gets
     `oneVoiceCheck: Boolean = false`. Off: no judgement, no write, no log. The server compose passes it through
     (`deploy/compose.yml`: `GARMINCOACH_ONE_VOICE_CHECK: ${GARMINCOACH_ONE_VOICE_CHECK:-false}`, architect at
     integration) and `deploy/README.md` documents the owner's read (below).
  6. **Reading the count (owner, counts only).** As the database owner, which RLS does not restrict:
     `docker compose --env-file backend.env exec -T postgres psql -U garmincoach -d garmincoach -c "SELECT p.one_voice,
     p.trigger_id, count(DISTINCT (p.user_id, w.plan_date)) AS days FROM coach_proposal p JOIN planned_workout w ON
     w.user_id = p.user_id AND w.id = p.workout_id WHERE p.one_voice IS NOT NULL GROUP BY 1, 2 ORDER BY 1, 2"`. The
     `AGREE` rows are the days with a card that agreed (the denominator).
  7. **Decision rule.** The owner turns the flag on for 14 days of real use (backlog U8), then the lead reads the
     count. Any `ABOVE_CALL` or `EASIER_THAN_CALL` day → the "Waarom" line is shaped as a new item (design first; which
     card trigger it concerns decides its words). None → B12 closes; the flag goes back off; the column stays (harmless,
     NULL when off).
  8. **No REST change, no client change, no word.**
  9. **Tests (behaviour names).** core: `OneVoiceTest` — `a card above the call is ABOVE_CALL`, `a card that lowers a
     session the call allows is EASIER_THAN_CALL`, `a rest card on a GO day is EASIER_THAN_CALL`, `a time-only change
     agrees`, `no call means no judgement`; `AdjustService`: `with the check on, today's open cards are marked once and
     an agreement may become a disagreement but never back`, `tomorrow's items, done items and an earlier day's chat
     card are not judged`, `with the check off nothing is judged or marked`. app: `markOneVoice sets AGREE once,
     upgrades it to a disagreement and never changes a disagreement` (`@PersistenceTest`); `the one-voice log line holds
     only the kind and the trigger` (output capture); the property binds from `GARMINCOACH_ONE_VOICE_CHECK` and defaults
     to off.
- **R44 (architect, 2026-12-03; backlog B11 "Verplaats naar…"): the person moves a session through a USER proposal.**
  Week has a MOVED status but no way to move an item; `ProposalChange` has no date and `propose_change` keeps the day
  ("the day stays"). Design D85. Smallest sound form: the person picks a day, the server makes an OPEN proposal with
  trigger `USER`, and the existing card (accept = R26 re-validation, MOVED) applies it. The coach's `propose_change`
  is unchanged (it still cannot move a day).
  1. **Schema.** New Flyway `V42__proposal_move.sql`: `ALTER TABLE coach_proposal ADD COLUMN change_date date NULL`;
     widen `coach_proposal_trigger_id_check` to `('T1', 'T2', 'T3', 'T4', 'CHAT', 'USER')` (V18's drop/add pattern);
     `CONSTRAINT coach_proposal_change_date_user CHECK (change_date IS NULL OR trigger_id = 'USER')`.
  2. **Model.** `ProposalTrigger` + `USER`; `ProposalChange` + `date: LocalDate? = null`. `AdjustTriggers.apply` sets
     `date = change.date ?: w.date` and counts a date change as moved (MOVED when the item was PLANNED/MOVED, `moved =
     true`; the G7 mark only for a fixed item, as for a time change). `AdjustTriggers` `when` branches: `USER` lowers
     nothing. `Words` (`Words.kt:40, :48`): `USER` has no reason text (empty, like a FALLBACK proposal without words).
  3. **Route.** `POST /api/week/workouts/{id}/move` body `{ "date": "2026-12-04" }` (§9). Order: body (400 when
     missing/malformed) → item of the user's ACCEPTED plan (404 `PLANNED_WORKOUT_NOT_FOUND`; an occurrence id `< 0` or
     an item of a non-accepted plan → 409 `NOT_ACCEPTED`) → an OPEN proposal on the item (409 `PROPOSAL_OPEN`, new
     PlannerError, also when `insertProposal` loses the unique race) → validity (422 `MOVE_NOT_VALID`, new
     PlannerError). Valid when: status PLANNED or MOVED; intensity not REST; `date` inside the plan's week (Monday to
     Sunday), `date ≥ today`, `date ≠` the item's date; the item has not started (`date + start > now`, local zone)
     and the moved start (`date + start`) is after now; and `ProposalValidator.isValid` passes with the date allowed.
     Then one proposal is stored: `trigger USER`, `source FALLBACK` (deterministic, no model), `why ""`, change
     `{date}` only; 200 with the week response (the card shows under the item, §10 words). Nothing is applied yet.
  4. **Validator.** `ProposalValidator.isValid(…, allowDate: Boolean = false)`: the "date is unchanged" rule holds
     unless `allowDate`; the guardrails (G5-G9, busy overlap, R27 multiset) decide as for any proposal. The move route
     and `ProposalService.accept` pass `allowDate = (trigger == USER)`; the coach and the triggers never do.
  5. **Accept.** `ProposalService.accept` unchanged in shape (R26 re-validation; a USER proposal lasts its local day
     like CHAT: `ProposalService.kt:34`, `AdjustService.kt:72` and `WeekViewService.kt:134` treat USER as CHAT).
     `acceptProposal` (`JdbcWeekPlanRepository.kt:396-425`) also writes `plan_date = :date`, sets MOVED when the date or
     the start changed (`plan_date <> :date OR start_time <> :start`), and locks the OPEN proposals of BOTH the old and
     the new date (one `FOR UPDATE ORDER BY id` over `plan_date IN (:old, :new)`). A done/skipped item expires it (R25.6).
  6. **REST.** `ProposalChangeResponse` + `date` (ISO date or null); `trigger` gains `USER`. Old clients: the app reads
     an unknown trigger as `UNKNOWN` (`PlanDto.kt:383`, `coerceInputValues`) and would draw the card without the new
     day, so backend and both clients ship together (as ADR 0022 F23.5).
  7. **Clients.** The action `item.move` sits in the item row's expanded block (web `components/week/Day.tsx`
     `WorkoutRow` :161-197; app the plan row in `screens/plan/`); shown only for a plan row (`id > 0`) of the accepted
     plan with status PLANNED or MOVED, intensity not REST, start in the future, no OPEN proposal on it, and at least one
     target day (a movable row always counts as "has more", so it is expandable). Its spoken label `item.moveSpoken`.
     The day list (sheet in the app, dialog on the web) titled `move.title`: the plan week's days from today, the
     item's own day absent, today only while the item's start is still ahead, worded with the existing relative day
     words. A tap posts the move; 200 → close and render the week (the card appears); 422 → `error.MOVE_NOT_VALID`
     under the list, the list stays; 409 `PROPOSAL_OPEN` → close and reload the week; network → `action.notSaved`.
     The card: title `proposal.moveTitle` for trigger USER (before the FALLBACK/MODEL title rule), no reason line; the
     next line always shows the day (`proposal.item` with `{day}` = the new date) and `proposal.instead` names the old
     day (and nothing else changes). Accept/Keep as for every card.
  8. **Words.** §10 rows `item.move`, `item.moveSpoken`, `move.title`, `proposal.moveTitle`, `error.MOVE_NOT_VALID`
     (parsed by `weekWordsParity.test.tsx` and `PlanWordsParityTest`; each client's words commit turns its test green).
  9. **Tests (behaviour names).** core: `ProposalValidatorTest` — `a USER move to a free day is valid`, `a move is
     refused without allowDate`, `a move onto a busy time is refused`; `MoveServiceTest` (or in `WeekPlannerService`)
     — `a move outside the plan week is refused`, `a move to a past day or today after the start is refused`, `a
     moved-to day equal to the item's day is refused`, `a rest item or a done item cannot be moved`, `a second open
     proposal on the item is refused`, `a move stores a USER proposal with only the date and applies nothing`;
     `ProposalServiceTest` — `accepting a move sets the date and MOVED`, `a move made yesterday has expired`; `AdjustService`
     — `a USER proposal is not expired because no trigger holds`. app: V42 migration test (`a change date needs the
     USER trigger`), `WeekEndToEndTest` — `move then accept puts the session on the new day as MOVED`, the 400/404/409/
     422 codes, `CrossUserIsolationTest` (another user's item is 404), the Origin filter on the new write.
  10. **Review rulings (lead, 2026-12-03).**
      1. *A fixed session does not move.* G8 expects every fixed session on its own day, so a move of one could only
         fail; a fixed session sits on its day by nature (club night). R44.7 adds `fixed == false` to when
         `item.move` shows (both clients); the route answers 422 `MOVE_NOT_VALID` for a fixed item before the
         validator. Test: `a fixed session cannot be moved`.
      2. *Accept locks the move's days too.* In `acceptProposal` the `FOR UPDATE` and the EXPIRE statements also
         take OPEN proposals whose `change_date` is the old or the new day, so two accepts that land on one day share
         rows and the second finds its card EXPIRED (409 `PROPOSAL_CLOSED`). Test: `two moves onto one day cannot both
         be accepted`.
      3. *Week counts do not grow.* With `allowDate` the validator also refuses a move after which the week has more
         HARD days than before (G5 at week level), and the KDoc no longer says a valid change never removes a free
         day. Tests: `a move onto the day after a HARD day is refused`, `a move onto the last free day is refused`,
         `a move onto another session's time is refused`; for the week count itself (R45): `a move that spreads HARD
         sessions over one more day is refused, also within the weekly limit`, `a move that adds a HARD day to a week
         already over its HARD limit is refused`.
      4. *The one-voice count (R43) skips USER proposals:* a move asks nothing about effort.
- **R45 (architect, 2026-12-04; backlog batch 8, open from batch 5): the week-level HARD-day guard of R44.10.3 gets
  tests that fail without it.** The guard is `core/.../planner/ProposalValidator.kt:42-43` (with `hardDayCount`, `:54`).
  None of the move tests in `core/src/test/.../planner/MoveServiceTest.kt` needs it: `a move onto the day after a HARD day
  is refused` (`:170-178`) is G5's day-after rule (`Guardrails.kt:112-117`), `a move onto the last free day is refused`
  (`:180-193`) is G6 (`Guardrails.kt:128`), `a move onto another session's time is refused` (`:195-203`) is the overlap
  check (`ProposalValidator.kt:40`); none changes the number of HARD days. Only the guard sees that number grow, for two
  reasons: within the weekly limit there is no G5 violation at all, and in a week already over it G5's week count is
  keyed by id alone (`ProposalValidator.kt:61`), so "2 HARD days" before and "3 HARD days" after count as the same one.
  1. **Tests (core, `MoveServiceTest`, the validator section next to `:170-203`, with `validMove` `:165-168`).** One
     week for both: Tuesday (`day(1)`) a HARD run at 07:00 and a HARD cycling at 18:00, Friday (`day(4)`) a HARD run at
     18:00; the clock as in `world` (Monday 08:00).
     - `a move that spreads HARD sessions over one more day is refused, also within the weekly limit`: default signals
       (at most 3 HARD days, `Guardrails.kt:57`). Moving Tuesday's cycling to Sunday (`day(6)`, Tuesday, Friday, Sunday)
       is refused by `validMove` and by `w.moveService.move` (`PlannerError.MOVE_NOT_VALID`, no proposal stored);
       control: moving Friday's run to Sunday (still two HARD days) is valid.
     - `a move that adds a HARD day to a week already over its HARD limit is refused`: `w.sig.current = signals(today =
       monday, callLevel = CallLevel.GO, loadRatio = 2.0)` (at most 1 HARD day, `Guardrails.kt:58`, `:108-109`; the
       pattern of `ProposalValidatorTest.kt:157`), so the week starts with one G5 week violation. The same move of the
       cycling to Sunday is refused; the same control (Friday's run to Sunday, two HARD days before and after) is valid.
  2. **Revert evidence.** With `ProposalValidator.kt:43` deleted in the working tree, both "refused" assertions fail and
     both controls still pass; restored, all green. The hand-back quotes both failures. No production change is
     committed.
  3. R44.10.3's test list gains these two names (done, lead).
- **R46 (architect, 2026-12-05; ADR 0033 §3.3, §3.4): the planner, the context and the consent follow the functions.**
  1. §0's consent list ("Gaat mee") is composed from twelve parts decided by the server (`GET /api/functions`
     `coachSends`); with all parts it equals §10 `optin.sends` exactly. Weekplan off removes FREE_TIME, Eten off
     RECIPES, FOOD and ESTIMATES, Gewicht off WEIGHT, no Garmin key RECOVERY; off functions show under "Staat uit".
  2. With Weekplan off: no Sunday draft, no adjust proposals (§4.3), no T5; the week tools are not offered; the context
     leaves out the sessions, calendar, usual week, rules and the planning profile fields. With Eten off: no meal slots
     planned and nothing written to Mealie; the food tools and keys are left out. Stored plans and meals stay.
  3. R15.4/R16.6 setup steps follow the functions and the Garmin mode: no CALENDAR with Weekplan off, no MEALIE_* with
     Eten off, GOAL only while Eten or Gewicht is on, no GARMIN_KEY for a user who answered "geen Garmin".
  4. The after-login `/setup` offer is replaced by the onboarding flow (`/welkom`); "Aan de slag" stays as the list of
     what is still open.
- **R47 (architect, 2026-12-06; backlog batch 9 U-4): §10 gains `feed.error.PUSH_REJECTED`** ("bijwerken mislukt" /
  "update failed"), the error part of `feed.FAILED` for a phone source whose push the server refused (ADR 0023 R5). Both
  clients re-copy §10 once (`node tools/words.mjs`), which also settles the known `PlanDict.kt` drift
  (`docs/next-levels.md`, O1-O3 deferred list) or names the hand edit that causes it.
- **R48 (lead, 2026-12-12; owner: easy for somebody without IT knowledge): a Perplexity preset.**
  Research (Perplexity docs, read 2026-12-12; nothing called yet): Sonar Chat Completions ended 2026-09-27 and never
  took custom tools; the **Orchestrator API** is OpenAI Chat Completions compatible (`POST {base}chat/completions` with
  `tools`, `role: tool`, `tool_calls`, `response_format: json_schema`, always strict) and lists models at
  `GET {base}models` as `{data:[{id}]}` with ids like `google/gemini-3.8-flash`. So the existing `openai-compatible`
  adapter and check fit unchanged: **no server or contract change.** It extends R15.5 (presets fill the form only).
  1. Preset `perplexity`, label `model.preset.perplexity`, address `https://api.perplexity.ai/orchestrator/v1/`, provider
     name "Perplexity", default model and default backup: R49.1 (both callable at
     Perplexity's lowest tier per its models page; neither verified with a real call yet, see 5). Order of the kinds:
     Gemini, Perplexity, Ollama, Other. A saved address whose host is `api.perplexity.ai` opens as `perplexity`.
  2. With `perplexity` the Address and Name rows are not shown (the address is the preset's). The key row shows
     `model.keyHelp.perplexity` and a link `model.keyLink.perplexity` to `https://console.perplexity.ai` (opens outside
     the app: a new tab on web, the browser on iPhone). R35's `model.keyFirst` disables the pickers for `perplexity`
     as for Gemini (its hint: see 6.2).
  3. Choosing `perplexity` fills Model and Backup model with the defaults of 1 (switching kinds still clears a backup
     first, R39 review, then sets this one); a tap on the kind already shown keeps what is there; leaving
     `perplexity` also clears Model (its ids mean nothing to another kind). A linked Perplexity connection opens with
     its stored values. Saving works
     without opening either picker. Saving with no typed and no stored key shows `model.keyNeeded` on the key row and
     sends nothing (Perplexity only; other kinds keep today's behaviour).
  4. Photos: superseded by ADR 0029 P4 (2026-12-15; on for the Gemini models there). Was: off for Perplexity
     (`garmincoach.coach.image-hosts` unchanged), inline base64 `image_url` not documented for the Orchestrator API.
     No speculative error mapping: Perplexity's documented 402 (model above the account's tier) stays
     `ModelException.Rejected` until a real call shows what an empty balance returns.
  5. Open until a real-key test (owner, after the build): the default and backup each pass a link, a week draft
     (structured output), a coach chat with a tool round and an empty-balance call; a default that fails is replaced
     here before it is used for real. Recorded in `docs/next-levels.md`.
  6. Review round 1 (2026-12-12; supersedes 2's keyFirst sentence for `perplexity`):
     1. No error may target a row that is not shown. With `perplexity`, `COACH_UNREACHABLE` and `INVALID_URL` (list
        or save) show on the key row as `error.COACH_UNREACHABLE.perplexity`.
     2. With `perplexity` the `model.keyFirst` hint is not shown; Model and Backup model draw their values like normal
        values (not greyed), stay disabled until a key is typed (R35 unchanged), and Model's hint is
        `model.chosenKeyFirst` until then, `model.chosenForYou` after (R49.2).
     3. `model.keySet` shows only while the stored key would be kept (R29.3 `keyKept`), on web as in the app.
     4. The key link: web adds a visually hidden `model.keyLink.newTab` and the ↗ mark of the Garmin hint; the app
        makes the link a whole row with a 44 pt minimum height and the ↗ mark (GarminPages pattern).
     5. The app's host check never treats a backslash as part of userinfo (same result as the web's URL parser).
     6. The app's kind control is one track, one kind per row, below 480 dp (designer, done); web links inside
        `.cs-hint` are ink, semibold, underlined (designer, done).
- **R49 (lead, 2026-12-15; first beta tester: the coach costs too much, "Sleutel aanmaken" opens nothing, Flash-Lite
  cannot be picked).** Sources read 2026-12-15: Perplexity `docs/orchestrator/models`, `docs/orchestrator/reasoning-and-caching`,
  `api-reference/gateway-chat-completions-post`; Google `aistudio.google.com/docs/{pricing,caching,thinking}`. No real
  Perplexity call made yet (R48.5 stays open, now for the models of 1).
  1. Amends R48.1: the preset's default model is `google/gemini-3.5-flash-lite` (0.30/2.50 USD per million, the owner's
     own main model on Google's endpoint), the default backup `perplexity/glm-5.3-flash` (0.15/0.50 from 2026-12-16;
     another maker, so a busy Gemini does not take the backup with it). Both are Tier 0. `gemini-3.8-flash` (0.75/3.75)
     doubles on 2027-01-01. A stored connection keeps its models: nothing is migrated.
  2. Amends R48.6.2: while the pickers wait for a key (`keyFirst`), Model's hint with `perplexity` is
     `model.chosenKeyFirst`; with a key it is `model.chosenForYou`. The rows stay disabled without a key.
  3. The iOS shell opens a `safari` route only for the hosts of `ExternalPages.hosts` (`ShellModel.swift`, the sheets and
     the onboarding cover alike): `connect.garmin.com` and `console.perplexity.ai`. Before, R48's link was dropped
     silently. A new external link adds its host there.
  4. Amends R38: `reasoning_effort: "low"` also goes to host `api.perplexity.ai` for `google/gemini-` models (same three
     purposes). Without it 3.8 Flash thinks at its default (medium), billed as output. Other models there get no such
     field: an unsupported value is a 400. Flash-Lite keeps `low` (its default is minimal) on both hosts: `low` is what
     the owner's coach was tuned and tested with.
  5. The chat's system prompt runs from fixed to changing: rules first, then the functions/Garmin scope and the intake
     state, then the local time with the day sentence and `DAY_RULE` (it speaks of "this sentence"), today's note and the
     context JSON. The provider's automatic prompt cache then serves the tools and rules across turns (Gemini 3: from
     4 096 tokens, cached input at 10 %). No rule's text changes except the greeting line, which points to the time below.
  6. `api.perplexity.ai` also gets `prompt_cache_key: "opencoach-<purpose>"` (a fixed word, nothing personal): its docs
     name it for cache affinity. No other host gets it.
- **R50 (lead, 2026-12-20; GitHub issue 25, a beta tester on the coach page: "Sign worse is niet bekend"): codes are for the
  model, never words for the person.** The context's `body.todaysCall.reasons` and the `get_status` movers are bare ADR 0009
  reason codes, and the model wrote one to the person.
  1. `PlannerPrompts.PLAIN_WORDS_RULE`, a fixed rule (R49.5: with the other rules, before the per-turn text), in the chat,
     the daily note, the week draft and the adjuster: no code or key name in the text, also not as normal words; every reason
     code with its meaning in plain words. A test fails when a `ReasonCode` has no meaning in the rule.
  2. §2 context: `body.todaysCall` gains `worseSigns`, the metric of each SIGN_WORSE reason in the call's order (`[]` without
     one); a `get_status` mover with code SIGN_WORSE gains `metric`. So the coach names the signal ("je HRV").
