# ADR 0001: Architecture of level 1 (Garmin connection and sync)

- Status: accepted
- Date: 2026-11-18

## Context

GarminCoach pulls one person's data from the Garmin Connect **Personal API** (read-only, pull-only, one key
per person, 24 h bearer token, no refresh tokens, undocumented rate limits) and builds its own analysis on top
(readiness, load, trends: later levels). Level 1 only has to get the data in, reliably and repeatably.

## Decisions

### 1. Monorepo, three backend modules, one frontend

```
backend/                Gradle (Kotlin DSL), version catalog in gradle/libs.versions.toml
  garmin-client/        dev.opencoach.garmin  Typed Garmin Personal API client + FIT decoding. No Spring.
  core/                 dev.opencoach.core    Domain model, ports, sync use case. No Spring/HTTP/SQL.
  app/                  dev.opencoach.app     Spring Boot 4: adapters (Garmin, JDBC, web, scheduler), config.
frontend/               Next.js (App Router, TypeScript): status page proving the pipeline
docker-compose.yml      postgres (+ backend + frontend under the `app` profile)
```

Dependency rule (enforced by Gradle module boundaries, not by convention):
`app -> core`, `app -> garmin-client`. `core` and `garmin-client` never depend on each other or on Spring.

**Why:** ports-and-adapters. The sync logic is testable with in-memory fakes in milliseconds; Garmin JSON shapes
never leak into the domain; the Garmin client is reusable and testable against WireMock without a Spring context.

### 2. Garmin client (`garmin-client`)

- JDK `HttpClient` + Jackson 3 (`tools.jackson`, same major as Spring Boot 4). No Spring dependency.
- **Auth:** `POST /personalapitoken-service/personal-api/personal-api-key/token` with `Authorization: ApiKey <key>`;
  body is the JWT as plain text. Expiry is read from the JWT `exp` claim (signature not verified; we are not
  the audience). Token cached in memory; renewed at `exp - min(tokenRenewBefore, lifetime / 2)` (1 h for a 24 h
  token, but a token that lives only 30 min is reused for about 15 min instead of being renewed on every call).
  Thread-safe.
- **Retry policy:** `401` -> drop token, fetch a new one, retry **once**; a 401 that persists is `Unauthorized`.
  `429` and `503` -> exponential back-off honouring `Retry-After` (delay-seconds or HTTP-date), bounded attempts, then
  `RateLimited` (also for a persistent 503). A minimum interval between requests keeps us polite.
- **403:** on the **token endpoint** both 401 and 403 mean the key is refused: `Unauthorized`. On a **data request** a
  403 means "this resource is not accessible to us" (`GarminApiException.Forbidden`, never retried): the credentials
  are fine, so it must not abort a run.
- **Deadline:** every request (token and data) has one overall deadline of `requestTimeout` covering headers AND body
  (`sendAsync(...).get(timeout)`, future cancelled on expiry), plus a connect timeout. A server that dribbles its body
  therefore ends as `Transport`, not as a hung sync. `HttpRequest.timeout` alone only covers the headers.
- **Interruption:** the default sleeper and the request wait turn `InterruptedException` into
  `GarminApiException.Interrupted` and re-set the thread's interrupt flag.
- **API key** is read from `GARMIN_PERSONAL_API_KEY`, else from a key file (`GARMIN_PERSONAL_API_KEY_FILE`, default
  `~/.config/garmin/connect-personal-api-key`, same as Garmin's official client). It is resolved lazily on every token
  exchange, never logged, and never stored in the database.
- Every endpoint returns `Fetched<T>(dto, rawJson)`: typed DTO with only the fields we use (unknown fields ignored)
  plus the untouched JSON fragment for `jsonb` storage.
- FIT: the download endpoint returns a ZIP; we extract the `.fit` entry and decode `record` messages with the
  official Garmin FIT SDK (`com.garmin:fit`) into `(timestamp, bpm)` samples.
- Fixtures under `src/test/resources/fixtures` are validated against Garmin's official OpenAPI spec
  (`src/test/resources/openapi/garmin-personal-api.json`) so mocks cannot drift from the real contract.

### 3. Domain and ports (`core`)

- `GarminDataSource` (outbound): returns domain records (`DailySummary`, `SleepRecord`, ...) each carrying `RawJson`.
  Failures are only `GarminSourceException.{Unauthorized, RateLimited, Interrupted, Forbidden, NotFound, Unavailable}`.
  `activities(range, offset, limit)` returns `ActivityPage(activities, fetched)`: `fetched` is the RAW element count
  (records without an id are dropped from `activities` but still counted).
- `WellnessRepository`, `ActivityRepository`, `SyncStateRepository`, `SyncRunRepository` (outbound, write side).
- `OverviewQueries` (outbound, read side) for the REST API. Light CQRS: reads never go through write repositories.

### 4. Storage

- PostgreSQL, Flyway (`app/src/main/resources/db/migration`). Plain SQL via Spring `JdbcClient`: no JPA
  (jsonb, upserts and arrays are first-class in SQL, awkward in JPA).
- One table per stream, natural primary key (`calendar_date`, `(calendar_date, sport)`, `activity_id`, `sport`),
  parsed columns + `raw jsonb NOT NULL` + `synced_at`. Writes are `INSERT ... ON CONFLICT DO UPDATE`.
- FIT bytes kept in `activity_file` (re-decode without re-download); HR series in `activity_heart_rate_sample`.
  Amended by ADR 0046 §2 (V64): `raw` is cleared after 90 days, a FIT file goes a day after it is decoded.
- Single-tenant: no `user_id`. Garmin's terms make "each person runs their own instance" the multi-user model.

### 5. Sync design

Each `SyncStream` (`DAILY_SUMMARY, SLEEP, HRV, BODY_BATTERY, STRESS, VO2_MAX, DAILY_HEART_RATE, ACTIVITIES,
FITNESS_AGE, HEART_RATE_ZONES`) has its own `sync_state` row: `oldest_synced_date`, `newest_synced_date`,
`backfill_completed_at`, last attempt/success/error.

- **Invariant:** coverage is one contiguous interval `[oldest, newest]`.
- **Plan per run** (pure function `SyncPlanner`, unit-tested):
  1. *Incremental* (only if `newest != null`): `[max(newest - overlapDays, oldest), today]`, chunked forward.
     The overlap re-fetches late-arriving sleep/HRV and the partial "today". Upserts make it harmless.
  2. *Backfill* (until complete): from `oldest - 1` (or today on first run) back to `today - backfillDays + 1`
     (`perDayBackfillDays` for `PER_DAY` streams), chunked by `maxChunkDays`, **newest first**, so recent data is
     usable early. State is saved after **every** chunk: an interrupted backfill resumes, nothing is re-fetched.
  3. `SNAPSHOT` streams (fitness age, HR zones): fetched once per run, no ranges.
- **Activities:** search per chunk with paging (`activityPageSize`), upsert summaries (new rows start with
  `detail_status` and `file_status` `PENDING`), then enrich up to `maxActivityEnrichmentsPerRun` pending activities
  (newest first): detail JSON, then FIT download + decode. Detail and file have the same lifecycle
  `PENDING -> DONE | UNAVAILABLE | FAILED` with their own attempt counter and error column.
  - 404 or 403 on a detail or file -> `UNAVAILABLE`, final.
  - `Unavailable` and any other non-abort exception (a corrupt ZIP or FIT file, say) -> one failed attempt for that
    activity, `FAILED` after `maxActivityEnrichmentAttempts`; processing continues with the next activity, so one
    poisoned activity cannot fill the per-run limit and starve the rest. A full run tries a few `FAILED` ones again, a day
    and later a week after their last attempt (ADR 0048 R38, #278).
  - `Unauthorized`, `RateLimited` and interruption propagate and abort the run.
  Pending work is retried on the next run.
- **Paging rule:** the offset advances by the raw `fetched` count and paging stops only on an empty page
  (`fetched == 0`). This costs one extra, cheap request per chunk but stays correct when records are skipped or
  Garmin caps `limit`.
- **Failure policy:** only `Unauthorized` (token endpoint 401/403, or a 401 that persists after the one refresh),
  `RateLimited` and interruption abort the run (`FAILED`, error recorded on the stream, except for interruption).
  `Forbidden`, `NotFound`, `Unavailable` and anything else fail that stream (or that activity item) only and the run
  ends `PARTIAL`. Progress made before the failure is kept.
- **Interruption and stale runs:** if the sync thread is interrupted (shutdown after the grace period), the run
  ends `FAILED` with "Run interrupted at <stream>" and NO `last_error` is written on any stream (the interrupt says
  nothing about Garmin; every later call would fail the same way). A process that was killed mid-run leaves a
  `sync_run` row `RUNNING`; on startup, before any run, `SyncService.failStaleRuns()` marks those rows `FAILED` with
  "interrupted (application stopped)".
- **Idempotency:** natural-key upserts + per-chunk state = running the same sync twice changes nothing but
  `synced_at`. Proved by an integration test that compares the full row contents of every table (not only counts),
  leaving out only the timestamp columns that legitimately move.
- **Concurrency:** one run at a time per process (`ReentrantLock.tryLock` in `SyncService`). Single instance is
  the deployment model; a Postgres advisory lock is the upgrade path if that ever changes.
- **Scheduling (app):** startup run (resumes backfill; skipped per user when that user's last completed run is under
  30 minutes old and every backfill is complete, §8 A2.5), `garmincoach.sync.daily-cron` (default 07:30, full),
  `garmincoach.sync.frequent-cron` (default every 2 h). Manual run via `POST /api/sync`. Runs execute on a
  single-thread executor, never on the request thread. Between runs, a light activity poll (§8 A1) fetches only the
  activity list in daytime. The food log stream is fetched once a day while a user has no Garmin food (§8 A2.1).
- **No key configured:** the app starts normally; `SyncAvailability.Disabled("...")` is reported by
  `/api/sync/status` and runs are skipped. Re-evaluated every run, so dropping in a key file later just works.

### 6. REST API (app, JSON, errors as RFC 9457 `ProblemDetail`)

| Method | Path | Response |
|---|---|---|
| GET | `/api/sync/status` | `{enabled, disabledReason, running, lastRun: {id, trigger, status, startedAt, finishedAt, error} \| null, streams: [{stream, oldestSyncedDate, newestSyncedDate, backfillComplete, lastAttemptAt, lastSuccessAt, lastError}]}` |
| POST | `/api/sync` | `202 {result:"STARTED"}`, `409 {result:"ALREADY_RUNNING"}`, `503 {result:"DISABLED", reason}` |
| GET | `/api/days?limit=14` | `[{date, restingHeartRate, steps, stressAvg, bodyBatteryMax, bodyBatteryMin, sleepScore, sleepSeconds, hrvLastNightAvg, hrvStatus}]` newest first |
| GET | `/api/activities?limit=20` | `[{activityId, name, typeKey, startTimeLocal, durationSeconds, averageHeartRate, maxHeartRate, trainingLoad, fileStatus, heartRateSampleCount}]` newest first |
| GET | `/api/activities/{id}/heart-rate` | `[{timestamp, bpm}]` |

Dates are ISO-8601 (`2026-11-18`, `2026-11-18T07:30:00Z`, local date-times without offset). `limit` is 1..366.
Later endpoints are specified in their level's ADR (0004 dashboard, 0007 workouts, 0008 insights/check-in, 0009
home/body, 0010 journal/moments), each with example payloads.

### 7. Frontend

Next.js App Router, TypeScript strict. The browser calls `/api/*` on the Next server, which rewrites to the
backend (`BACKEND_URL`, default `http://localhost:8080`): no CORS, one origin. Level 1 is a single status page.

### 8. Amendments

**A1. The activity poll (architect, 2026-12-03; backlog N7, for ADR 0031 T1 "Training binnengekomen").** With the
full runs at 07:30 and every even hour, a workout reaches the app, and its T1 push, 0-2 h after Garmin has it. A light
poll between runs brings that to about 20 minutes in daytime. Garmin's Personal API is read-only and pull-only, so
polling is the only way.
1. **What it fetches: the activity list only.** One chunk `[today − 1, today]` (local dates in the sync zone; yesterday
   catches a workout that started before midnight or synced late) through the existing activity search
   (`GET /activitylist-service/activities/search/activities` with `startDate`/`endDate` and `start`/`limit`,
   `docs/garmin/personal-api-schemas.txt:19`; `GarminDataSource.activities(range, offset, limit)`), paged by the §5
   paging rule (an empty page ends it: normally 2 requests). The summaries are upserted (new rows start `PENDING`),
   then at most `max-enrichments` pending activities, newest first, get their detail and FIT file by the §5 lifecycle
   (`ActivityEnricher` with that limit), so the workout page a push opens shows its charts. Nothing else: no other
   stream, no snapshot stream, no route or strength backfill (they follow with the next full run).
2. **No bookkeeping.** A poll writes no `sync_run` and no `sync_state` row (as the weigh-in refresh, ADR 0031 A7.1):
   the coverage invariant of §5 and T4's "last SUCCEEDED/PARTIAL run" stay the full run's; `/api/sync/status` is
   unchanged. The next full run's overlap fetches the same range again (idempotent upserts).
3. **When.** On the existing 5-minute light tick (`SyncScheduler.snapshotRun`, ADR 0005), per ready user, after that
   user's snapshot check: `SyncService.pollActivitiesIfDue`. Due when all hold: the poll is enabled; the local time in
   the sync zone is in `[from, until)` (default 06:00-23:00; DST days by local time); and both that user's last poll
   attempt and last completed full run are at least `interval` ago (default 20 min; in-process memory, like the
   snapshot's `lastAttempts`; after a restart the first tick in the window polls). A poll never repeats what a run
   just did. The light tick and the cron rounds share Spring's single scheduler thread (the default pool size of 1,
   which stays: no `spring.task.scheduling.pool.size`), so a cron round fires after a running tick ends and is never
   skipped because of a poll; a poll that meets a running round is `HELD` (rule 5).
4. **Users (ADR 0019).** Every user a round would sync (the enabled users with an available key, or the owner with
   auth off; U1/U6), one at a time ordered by id, each with their own key (`sources.forUser`) in their own
   `UserScope`. A user without a key or with a rejected key is not ready and is skipped.
5. **Locks and pacing.** The poll takes the process-wide sync lock with `tryLock`, as `refreshWeightToday` does
   (`SyncService.kt:146`): while any run, snapshot or refresh holds it, the poll is `HELD`, calls nothing, and does not
   count as an attempt (the next tick tries again). The client's minimum request interval, back-off and `Retry-After`
   (§2) apply to every poll call. The tick holds the scheduler's `submitted` flag as today, so a "Sync now" during a
   poll answers `ALREADY_RUNNING` as during a snapshot tick (seconds). No new lock, executor or thread. The per-user
   push lock (ADR 0031 §2, advisory namespace 29e9) is taken only by the push evaluation of rule 7, after the poll has
   released the sync lock.
6. **Failures.** `RateLimited`: the poll is `FAILED`, the tick ends for every later user (as the snapshot, ADR 0019
   U18), and the process-wide pause of ADR 0031 A8.2 starts. That pause is now shared: one `lightCallsPausedUntil` (the
   renamed `refreshPausedUntil`, `SyncService.kt:147`) for weigh-in refreshes and polls, set by a 429 in either and by
   a full run that ends `RATE_LIMITED`, for `refreshRateLimitPause` (the client's max back-off, 60 s); while it lasts
   no poll and no refresh calls Garmin. `Unauthorized`: the data source marks the key rejected as in a run; the user
   is no longer ready. Any other failure: logged by exception class only (never the key, a token or Garmin values) and
   counted as an attempt (the next try is `interval` later). An interrupt restores the flag and is `HELD`.
7. **After a poll with a new activity.** When the upsert inserted at least one activity id that was not stored before
   (`ActivityRepository.upsertSummaries`, `port/Repositories.kt:72`, reports the inserted ids, e.g. `RETURNING
   activity_id, (xmax = 0) AS inserted`), the scheduler runs that user's coach hook (`CoachTriggerHook.afterSync`:
   DONE matching and adjust) and then the push evaluation (`NotificationHook.afterSync`), as after a completed run
   (`SyncScheduler.kt:160-167`), so T1 goes out in the same tick. A poll that only updated known rows runs neither
   (the 5-minute push tick of ADR 0031 §2 still runs as before). The food-target snapshot hook is not run (a poll
   reads no daily summary).
8. **Config** (`garmincoach.sync.activity-poll.*`, a nested `SyncProperties.activityPoll`, mapped into
   `SyncSettings`): `enabled: true`; `interval: 20m` (at least 10 min, validated at startup); `from: "06:00"` and
   `until: "23:00"` (local times in the sync zone, `from` before `until`, no wrap past midnight); `max-enrichments: 3`
   (0-10). Env overrides by Spring's relaxed binding (`GARMINCOACH_SYNC_ACTIVITYPOLL_ENABLED=false` turns it off).
   The full-run crons (`daily-cron`, `frequent-cron`) are unchanged.
9. **Budget.** At most 51 polls a user a day (17 h × 3), normally 2 requests each, plus 2 per new activity: about 100
   requests a user a day on top of the full runs. No 429 has been seen in the 180-day backfills or since (backlog L1).
10. **Tests (behaviour names).** core: `a poll lists yesterday and today only and enriches at most three new
    activities, newest first`; `a poll writes no sync run and no sync state`; `a poll while the sync lock is held is
    HELD and calls nothing`; `a rate-limited poll pauses every poll and weigh-in refresh in the process` (two users,
    the second makes no call; a refresh during the pause makes no call, and the other way round); `a full run that is
    rate limited starts the same pause`; `a poll reports only the activities it inserted` (a second poll of the same
    page reports none); `a rejected key in a poll is marked as in a run`; `an interrupted poll restores the flag`.
    app: `the tick polls a user only inside the window in the sync zone` (05:59, 06:00, 22:59, 23:00, a DST day);
    `a user is polled at most once per interval, and not within the interval after their full run`; `a held poll is
    tried again on the next tick`; `the coach and push hooks run once after a poll with a new activity and not after
    one without`; `a rate-limited poll ends the tick for later users`; `the activity-poll properties bind and an
    interval under 10 minutes fails at startup`; end-to-end (WireMock, fake push sender): `a workout that appears in
    the activity search between two ticks gets its T1 push on the next due tick without a new sync run row`.
11. **Review rulings (lead, 2026-12-03; amend rules 1, 3 and 7).**
    1. *Rule 3 premise corrected.* The scheduler pool is 4 threads (`spring.task.scheduling.pool.size`, b17ae7a5,
       pinned by `SchedulerPoolConfigTest`), not 1, so a cron round can fire while a light tick holds `submitted` and
       be refused `ALREADY_RUNNING`. A scheduled round (daily, frequent, Sunday) refused *because a light tick holds
       `submitted`* is remembered (one slot; daily wins over frequent) and submitted in the tick's `finally` right
       after `submitted` is released. A round refused because a full run is in progress keeps today's behaviour
       (logged, not re-queued). Test: `a frequent round requested during a light tick runs right after the tick`.
    2. *Rule 1, enrichment.* The poll enriches only the activity ids that this poll inserted (at most
       `max-enrichments`, newest first), never older pending rows: retries of a failed detail or FIT stay with the full
       run, so the shared `maxActivityEnrichmentAttempts` budget is not spent in 40 minutes on a fresh workout.
    3. *Rule 7, partial pages.* The inserted ids survive a failure on a later page or in the enrichment
       (`PollOutcome.Failed` carries them), and the hooks run for them. Test: `a 429 on the second page still reports
       the first page's inserts`.
    4. *Logging.* Poll and refresh lines may carry the internal user id, as every existing scheduler line does; never
       a key, a token, a date, Garmin values or a note. The one-voice lines (ADR 0021 R43.4) carry only the kind and
       the trigger code.
- **2026-12-05 (ADR 0033 §4):** the sync itself is unchanged and never reads the per-user function switches.
  `GET /api/sync/status` gains `backfill` (`daysPlanned`, `daysIn`, `daysWithData`, `normalNeeds`, `complete`) for the
  first-sync strip; null for a user without a Garmin key.

**A2. Fewer useless Garmin calls: the food log once a day while it is empty, no full sync right after a restart
(architect, 2026-12-06; backlog batch 9 U-3, usage analysis `docs/private/2026-12-06-usage-analysis.md` §4, §5.18,
§5.20).** Observed (production, counts only): the `FOOD_LOG` stream stored 0 records ever for every user
(`garmin_food_day` 0 rows), cost about 4 requests per run (14 runs, 57 chunks in 9 h of log) and was one of the failed
streams of 6 PARTIAL runs; the owner had 55 `STARTUP` runs in 8 days (one per restart; 22 on the deploy day 30-11)
next to 81 `SCHEDULED` and 15 `MANUAL`.
Facts read in the code (2026-12-06, main 032caf5a):
- `FOOD_LOG` is `PER_DAY` with 1-day chunks (`SyncStream.kt:26`); its syncer makes one `source.foodLog(date)` call per
  date (`StreamSyncers.kt:62-76`); after the backfill a run plans `[newest − overlapDays, today]` (`SyncPlanner.kt:23-28`)
  with `overlap-days: 3` (`application.yml:63`): 4 requests per run. Streams run in enum order (`SyncService.kt:69`),
  the food log last; a failed stream makes the run PARTIAL (`SyncService.kt:375-379`).
- The startup round: `SyncScheduler.onStartup` (`SyncScheduler.kt:312-317`) first marks runs left RUNNING as FAILED
  (`failStaleRuns`, `:320-334`, `SyncService.kt:303-315`), then, with `run-on-startup: true` (`application.yml:67`),
  requests a round with trigger `STARTUP` over every ready user (`requestRound`, `SyncScheduler.kt:111-115`; `runRound`
  `:138-168`), each a full run that writes a `sync_run` row (`SyncService.kt:128`).
- Crons: daily 07:30 and every even hour (`application.yml:68-69`, `SyncScheduler.kt:208-212`), trigger `SCHEDULED`
  through `requestScheduled` (`:340-349`); "Sync nu" is `requestRun(userId, MANUAL)` (`:105-108`). The 5-minute light
  tick (`application.yml:70`, `SyncScheduler.kt:220-263`) runs the snapshot check and the activity poll (A1). The
  scheduler pool is 4 threads (`application.yml:24`, pinned by `SchedulerPoolConfigTest`, A1.11.1); all sync work runs
  on the single sync executor (`SyncScheduler.kt:40-46`) under the process-wide lock (`SyncService.kt:75`, `:121-144`).
- Pacing and pauses: the client's 250 ms minimum interval, 3 rate-limit retries and 2-60 s back-off
  (`application.yml:54-57`); the shared 60 s light-call pause after a 429 or a RATE_LIMITED run
  (`SyncService.kt:85-91`, `:131`, `SyncSettings.kt:59`). A2 changes none of these.
- "Last completed run" already means the newest `sync_run` with status SUCCEEDED or PARTIAL and a `finished_at`
  (`JdbcDashboardInputs.kt:121`, `JdbcUserAdminRepository.kt:81`, ADR 0031 A2.5).
- ADR 0033 I3 and §3.3: the sync never reads the function switches and the sync plan is the same for every switch
  state (`0033:135`, `:393-397`); `foodKnown` evidence is the food log's backfill or coverage (`0033:122-123`,
  `JdbcFunctionEvidence.kt:29`).

1. **The quiet food log.** A user's `FOOD_LOG` stream is *quiet* when its backfill is complete AND the user has no
   Garmin food dated on or after `today − 30` (sync zone): no `garmin_food_day` row and no `food_entry` with source
   `GARMIN` from that date on; a row dated after today (a zone east of the sync zone) also counts, so it makes the
   stream not quiet (final review, 2026-12-06). The rule reads stored data only, never a switch or the intake source of a day (so I3 holds:
   the same data gives the same plan for every switch state).
2. **When a quiet stream is fetched.** In a `STARTUP` or `SCHEDULED` run a quiet stream is fetched only when its
   `sync_state.last_success_at` is before the start of today in the sync zone (the first run of each local day that
   succeeds for it; a failed attempt does not count, so the next run tries again). A fetch that failed partway (some
   chunks stored, then an error: `last_success_at` is today but `last_error` is set) also makes it due again at the next
   run, as built (`StreamCadence.kt:18`). Then its plan is the usual one
   (`[newest − 3, today]`), so a day logged later in Garmin Connect arrives with the next day's first run. Because the
   stream was skipped the rest of the previous day, `newest` is yesterday at that first fetch, so it costs **5**
   requests (yesterday − 3 … today); it is 4 only when the stored `newest` is already today (B-sync hand-back,
   2026-12-06).
   Otherwise the stream is skipped in that run: no Garmin call, no `sync_state` write, and it is neither a success nor
   a failure of the run (the run's SUCCEEDED / PARTIAL / "All streams failed" counts only the streams it attempted). A
   `MANUAL` run ("Sync nu") always fetches it. A stream that is not quiet is fetched by every run, as before.
3. **Waking up.** As soon as any Garmin food of the last 30 days is stored (by the daily fetch or a manual run), the
   stream is not quiet any more and every run fetches it again; after 30 days without any it is quiet again. A new
   user's backfill (120 days, `SyncStream.kt:26`) is never skipped. `foodKnown` (ADR 0033) is unchanged: the backfill
   stays complete and the coverage keeps moving daily; `foodDays28` sees Garmin food at most a day later.
4. **Where.** A pure core function `StreamCadence.due(stream, state, trigger, quiet, now, zone): Boolean` (only
   `FOOD_LOG` can be quiet; every other stream is always due) called in `SyncService.syncAll` before `syncStream`
   (`SyncService.kt:350-358`); `execute` passes the run's trigger. `quiet` comes from one new port read
   `WellnessRepository.latestGarminFoodDate(userId): LocalDate?` (the greatest date of the user's `garmin_food_day`
   rows and `GARMIN` `food_entry` rows), asked once per run and only for `FOOD_LOG`. `SyncPlanner` stays as it is.
   When that read fails, the run logs one WARN line with the exception's class name only, treats the stream as not
   quiet (fetches it), and records no stream failure for the read (`SyncService.kt:401-406`, as built): a broken
   check never costs Garmin data.
   Budget: for a quiet user 5 food-log requests a day (rule 2) instead of about 4 per run (the owner had about 19 runs a
   day, so about 76).
5. **Startup skip.** In a `STARTUP` round, just before a user's run (after the availability check,
   `SyncScheduler.kt:144-147`), the user is skipped when BOTH hold: (a) the user's last completed run (SUCCEEDED or
   PARTIAL, `finished_at` set) finished at most `startup-skip-within` ago (default 30 min); (b) every `SyncStream` of
   that user has a `sync_state` row with its backfill complete (a first sync that a deploy interrupted always resumes:
   ADR 0033 §4's strip must not read "failed" for 2 hours). A run left RUNNING by the stopped process is FAILED by then
   (`failStaleRuns` runs first) and never counts as completed, so an interrupted run is redone unless an earlier
   completed run is that recent.
6. **What a skip records.** No `sync_run` row, no `sync_state` write, no after-run hooks (coach, food target, push;
   nothing new arrived). One INFO line per skipped user: `Startup sync of user {} skipped: last completed run {} min
   ago` (the internal user id and a whole number of minutes, as A1.11.4 allows; never a date or a value).
   `GET /api/sync/status` is unchanged (its `lastRun` stays the last real run). The light tick after a restart is
   unchanged (its in-memory `lastFullRuns` is empty, so the first tick in the window may poll the activity list once,
   about 2 requests; accepted).
7. **MANUAL and SCHEDULED are unaffected by rule 5.** Only `runRound` with trigger `STARTUP` reads it; `requestRun`
   (MANUAL) and `requestScheduled` (SCHEDULED, including a deferred round, A1.11.1) never do. Rule 2 applies to
   SCHEDULED (and STARTUP) runs, never to MANUAL ones.
8. **Config** (`garmincoach.sync.*`, `SyncProperties` → `SyncSettings`): `startup-skip-within: 30m` (`0` = never skip;
   negative fails at startup) and `food-log-quiet-days: 30` (1-365). `run-on-startup: false` still turns the startup
   round off as before. The crons, the tick and the poll are unchanged.
9. **Ports.** `SyncRunRepository.latestCompleted(userId): SyncRun?` (newest SUCCEEDED or PARTIAL with `finished_at`;
   `port/Repositories.kt:127-134`) and `WellnessRepository.latestGarminFoodDate` (rule 4), each one indexed read under
   the user's scope (RLS). No schema change.
10. **Tests (behaviour names; the first of each group fails on today's code).** core `StreamCadenceTest`: `a quiet food
    log is fetched by the first scheduled run of a local day and skipped by the later ones`; `a manual run always fetches
    the food log`; `a food log with Garmin food in the last 30 days is fetched by every run`; `a food log whose backfill
    is not complete is fetched by every run`; `a quiet food log whose fetch failed is tried again by the next run`;
    `the start of the day is the sync zone's, also on a DST day`; `no other stream is ever skipped`. core
    `SyncServiceTest` (fakes): `a skipped stream makes no call, writes no sync state and leaves a run SUCCEEDED`; `a run
    whose only attempted streams all failed is FAILED, a skipped one not counted`. app (`@PersistenceTest`):
    `latestCompleted returns the newest SUCCEEDED or PARTIAL run and ignores RUNNING and FAILED`; `latestGarminFoodDate
    reads both tables, only the asking user's`. app scheduler: `a startup round skips a user whose last completed run
    ended 10 minutes ago and runs one whose run ended 40 minutes ago` (two users, one round); `a startup round runs a
    user whose last run was FAILED by the stale-run cleanup and nothing completed in 30 minutes`; `a startup round runs a
    user with an incomplete backfill`; `a skipped user gets no sync_run row and no hook call`; `startup-skip-within 0
    never skips`; `manual and scheduled rounds never skip by the startup rule`; the properties bind and a negative value
    fails at startup. End to end (Testcontainers + WireMock as Garmin, the owner's shape: all backfills complete, 0
    Garmin food rows, food log answering empty days): `with no Garmin food for 30 days, a day of scheduled runs asks the
    food log for 4 days once` (count of `/nutrition-service/food/logs/` requests over three runs on one local day = 4;
    today's code makes 12; as built, the seed sets the food log's `newest_synced_date` to today and the test says so);
    the natural flow: `the first scheduled run of a new local day asks the food log for 5 days` (newest = yesterday,
    after a day of skips); `a manual run in between asks it again`; `a restart 10 minutes after a completed run makes
    no Garmin call and no sync_run row` (today's code: a full run).

## Consequences

- Adding a stream = enum entry + `GarminDataSource` method + table + repository method; the planner is generic.
- Garmin's rate limits are unknown; conservative chunk sizes and the request interval may make the first backfill
  slow (minutes). That is acceptable for a one-off import.
- `jsonb` raw storage roughly doubles storage. At one user, irrelevant.
