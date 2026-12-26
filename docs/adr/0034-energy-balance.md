# ADR 0034: Energie, energy balance through the day (energy pacing)

Status: **Accepted** (architect, 2026-12-06; owner go the same evening: the owner asked for it to be built as a Whoop
replacement for energy level). The open questions at the end each carry a default that applies until the owner
overrules it; none blocks a batch. Owner wish (paraphrased): `agent-os/specs/2026-12-06-2242-energy-balance/wish.md`.
Feasibility, owner decisions 1-8 (binding) and lead rulings L1-L5: `shape.md` in the same folder. Build plan: `plan.md`
there. Words: §12 (the only source; parity tests parse it).

**Owner update (2026-12-06, binding):** the scope is a Whoop replacement for energy. The association analysis (story 5)
moves from "later" into the build, right after the web MVP, together with a **morning outlook** (a Whoop-style recovery
read from the person's own baseline) and the **effect of each logged moment on the curve** (§10). Family view, week report
and share link stay "owner decides later" and are not built. No new Garmin data beyond the Personal API; no population
norms.

## Context
Energie is for people with limited energy (e.g. after an illness or injury). Energy runs out faster and they notice
too late. The wish: see the day's energy at a glance (Garmin Body Battery), log what they did with one tap, rate their
fatigue once a day, get a push below a threshold they set, and after a few weeks see which activities go with a better
or worse next day. The first Energie users use the iPhone home-screen web app (PWA), each with their own Garmin key as
an invite-only user (ADR 0018, 0019).

What exists and what this ADR builds on (read in the code, 2026-12-06):
- **Body Battery report:** `GarminPersonalApiClient.bodyBatteryReports` sends only `startDate`/`endDate`
  (`backend/garmin-client/src/main/kotlin/dev/opencoach/garmin/GarminPersonalApiClient.kt:67-68`). The spec's `chunks`
  query param ("Number of time intervals each day is divided into; the response includes the lowest and highest Body
  Battery readings from each interval", `backend/garmin-client/src/main/openapi/garmin-personal-api.json:1417-1418`,
  `docs/garmin/personal-api-schemas.txt:124-126`) was never sent. Observed without it: 6 points a day (ADR 0004
  Evidence; ADR 0005 Context), which fits "low and high of 3 intervals" but is not proven. The adapter maps the values
  array to `body_battery_sample` and the events to `body_battery_event`
  (`backend/app/.../garmin/GarminClientDataSource.kt:147-163`, `:480-516`); the write replaces a day's samples
  (`backend/app/.../persistence/JdbcWellnessRepository.kt:203-245`, delete + insert).
- **Latest value:** the daily summary we fetch is `UserDailySummaryV2DTO` (`/usersummary-service/v2/dailysummaries`,
  `personal-api-schemas.txt:109-112`, `:1200-1217`). Its `bodyBattery` (`BodyBatteryV2DTO`, `:1274-1284`) carries
  `latestValue`; the adapter does not map it (`GarminClientDataSource.kt:72-102`). (`bodyBatteryMostRecentValue` and
  `lastSyncTimestampGMT` named in `shape.md` belong to the v1 `UserDailySummaryDto` of `/usersummary-service/usersummary/daily`,
  `:104-107`, `:1091-1166`, an endpoint we do not call.) The stub already fills `latestValue`
  (`backend/garmin-stub/src/main/kotlin/dev/opencoach/stub/Wellness.kt:99-106`).
- **The light tick:** every 5 minutes `SyncScheduler.snapshotRun` (`backend/app/.../scheduling/SyncScheduler.kt:239-282`)
  runs, per ready user, the ADR 0005 snapshot check (`snapshotFor`, `:314-329` → `SyncService.snapshotIfDue`,
  `backend/core/.../sync/SyncService.kt:287-297`, max age 55 min, `application.yml:74-75`) and the ADR 0001 A1 activity
  poll (`pollFor`, `:289-311`). The poll and the weigh-in refresh obey the shared light-call pause
  (`SyncService.kt:85-91`); the snapshot does not (`snapshotToday`, `:151-166`). `daily_progress` (V5) keeps a row per
  changed snapshot (`ProgressRecorder.record`, `backend/core/.../sync/ProgressRecorder.kt:41-61`).
- **Functions:** `FunctionName { WEEK, FOOD, WEIGHT }` and `ActiveFunctions` (`backend/core/.../onboarding/OnboardingModels.kt:15-29`),
  one writer `FunctionsService` (`.../onboarding/FunctionsService.kt:40-80`), table `user_functions` (V46). Tabs: web
  `frontend/components/ui/AppShell.tsx:25-29`, app `mobile/ui/.../ui/App.kt:62-95` ("five, so the iPhone never shows Meer").
- **Push:** `PushType` order = priority T4 > T1 > T3 > T2 > T5 (`backend/core/.../notify/NotificationModels.kt:16-31`),
  `NotificationScope` (`:43-56`), the planner's gates and loop (`NotificationPlanner.kt:35-56`), defaults quiet 21:30-07:00,
  cap 2 (`NotificationModels.kt:167-170`), ledger `notification_sent` (V36).
- **Journal and effects:** ADR 0010 §2 (one row per day and item, `time_local` display only, today/yesterday writes),
  §3 (WITH/WITHOUT effects, `MIN_DAYS` 5); morning check-in `energy` 1-5, higher = more energy (V6, ADR 0008 §3), read by
  the day call (`ENERGY_LOW` caps, ADR 0033 §5.2).
- **Contrast:** the web has a `prefers-contrast: more` palette (`frontend/app/globals.css:110-140`); the app has the
  Increase Contrast colour sets (`mobile/ui/.../theme/Colors.kt:33-69`).

The next free migration is **V49** (last: `V48__coach_note_feel_ask.sql`).

## Decision

### 1. Energie as a function, and how it is shown
1. **A fourth switch, `energy`** (ADR 0033 §3): `FunctionName.ENERGY`, `ActiveFunctions.energy`. Default **off** for
   every user and every mode (L1: health consent is explicit), also for existing users (V50 adds the column with
   `DEFAULT false`). `FunctionsService.set(ENERGY, true)` is refused with `409 ENERGY_CONSENT_REQUIRED` unless the
   current consent version is stored (§2). Offered in Instellingen › Functies and in step 2 of the first-login flow, as a
   row like the other three (name, consequence line, switch); tapping "on" opens the consent sheet first.
2. **Tabs.** Order: Vandaag · [Energie] · Coach · [Eten] · [Week] · Verloop. When the start screen is Energie (below),
   Energie is the first tab. ⌘1-n follow the visible tabs. Six tabs (Energie, Eten and Week all on) would break the
   iPhone's five-tab rule (`App.kt:62-65`): on compact width (iPhone app, web below 700 px) **Week leaves the tab bar**
   and is reached from Vandaag's "Gepland" row; regular width shows all six, in the iPad app from a window of
   1000 pt wide; under that the same five as compact (#93, 2026-12-22, `docs/design/v5/p1-app-rulings.md`).
3. **Start screen** (owner decision 2). `user_display.start_screen` `TODAY | ENERGY`, set in Instellingen › Weergave
   and as a row "Begin de app met Energie" that appears under the Energie row (Functies, flow step 2) once Energie is on.
   Effective value = `TODAY` while Energie is off (the stored value stays). App: the tab selected at launch and after
   login. Web: the PWA `start_url` becomes `/?launch=1` (`frontend/app/manifest.ts:8`); the root page redirects to
   `/energie` server-side when `launch=1` and the `gc-display` cookie (§1.5) says ENERGY; after login the default `next` is
   the start screen. Tapping the Vandaag tab always shows Vandaag. (A home-screen icon added before this change keeps
   `/`: it opens Vandaag; the first Energie users install after the change.)
4. **What "Uit" means for Energie** (extends the ADR 0033 §3.3 table): no Energie tab, no start screen Energie, no T6
   push (§7), no 15-minute pull (§3.5: the hourly snapshot stays), no insights page. Consent, flag, threshold,
   logs and checks are kept; the Energie REST keeps answering (old clients). The coach never receives Energie data,
   on or off (§2.4), so no coach keys, tools or consent parts change (ADR 0033 I4 unchanged).
5. **"Grote letters en veel contrast"** (owner decision 2), for everyone, any function state. Stored server-side in
   `user_display.large_text` (§9), so it follows the person to every device (settings parity: editable in Instellingen ›
   Weergave on both clients, and as one row on the flow's Welkom screen so the rest of the flow is readable). It changes
   **tokens only**, never layouts (one exception, 2026-12-17, BL-210, owner: on Vandaag the check-in card comes directly under the
   advice; `docs/design/v5/system.md` §13.1. This also holds for D1):
   - Web: the server sets `<html data-display="large">` from the `gc-display` cookie (written by every
     `GET/PUT /api/display` response, like `gc-fn`, ADR 0033 E57; no flash). Under it: `--fs-text`/`--fs-body`/`--fs-title`
     21 px, `--fs-sub` 19, `--fs-foot`/`--fs-footnote` 17, `--fs-cap`/`--fs-caption` 16, `--fs-title3` 26, `--fs-readout` 40,
     `--fs-score` 96, a new `--tap-min` 56 px (44 otherwise), and the existing `prefers-contrast: more` palette
     (`globals.css:110-140`, light and dark) whatever the OS setting.
   - App: typography at least the AX1 Dynamic Type sizes (the system wins when larger), `GcColors.of(dark,
     highContrast = system || largeText)` (`Colors.kt:66-69`), tap targets 56 pt.
   - Screens that break at these sizes are fixed by the designer's review of each screen (D-batch, plan E7); no
     redesign of other screens is in scope.

### 2. Consent, medication, wipe
1. **Consent sheet** when switching Energie on (step 2 of the flow and Functies), words §12.2, version `energie-1`:
   not a medical device; what is stored (logs, fatigue check, the medication answer, Body Battery from Garmin); where (the
   home server this app runs on, not a cloud, behind login, encrypted connection); who can see it (only the person in the
   app; the server's administrator technically can, Q4); nothing goes to the coach or anyone else; how to stop and wipe.
   Buttons "Ik ga akkoord" / "Niet nu". Stored in `energy_settings.consent_version` + `consent_at` (from the Clock).
   `POST /api/energy/consent {version}` with a version other than the current one is `400 CONSENT_VERSION_MISMATCH`
   (stale client; it re-reads). A new consent version needs an ADR amendment; until accepted, `GET /api/energy/day`
   answers `CONSENT_MISSING`, writes are `409 ENERGY_CONSENT_REQUIRED`, T6 and the 15-minute pull stop; data is kept.
2. **Medication flag** (owner decision 6), asked right after "Ik ga akkoord" as one yes/no screen: "Gebruik je een
   bètablokker of een ander middel dat je hartslag verandert?" Stored `energy_settings.heart_rate_medication`
   (`null` = not answered, treated as no); changeable in Instellingen › Energie. No medication names. Effect, on the
   Energie screens only: resting HR and HRV rows are shown greyed (text colour `--ink-3`, no comparison word) with one
   explanation line (`energy.med.note`). Vandaag, readiness and Wat werkt are unchanged (Q7).
3. **"Wis mijn energiegegevens"** (Instellingen › Energie; a second explicit confirm step) = `DELETE /api/energy`, one
   transaction: deletes the user's `energy_moment`, `energy_category`, `fatigue_check`, `energy_settings` (consent,
   flag, threshold) rows and the T6 ledger rows (`notification_sent` type `ENERGY_LOW`); sets `energy_on = false`,
   `energy_chosen = true`; sets `start_screen = TODAY` when it was ENERGY. It does **not** delete Garmin data (any
   Garmin table, including `body_battery_sample` and `daily_progress` with its own Body Battery samples, §3.3): that
   belongs to the whole app and goes only with the account (ADR 0019 §1 cascade). It keeps `large_text` and
   `type_energy_low` (settings, not health data). The confirm screen says what stays (§12.2).
4. **Privacy rules.** Energie logs, own category names, checks, the flag and the threshold never leave the server: not in
   the coach context or a model request, not in feedback, not in a push (except T6's time and, with "details" on, its
   level: §7), not in a log line or exception message (`toString` of the request and domain classes redacts the category
   name). The never-list test of ADR 0031 §5 gains: category, check level, over-limit answer, medication.
  *Amended 2026-12-06 (lead, E2 proof round):* Spring MVC at DEBUG prints request bodies, so a server with Energie
  users never runs the root logger or `org.springframework.web` at DEBUG. Our own code logs nothing on these paths, and
  a test with `dev.opencoach` at DEBUG enforces that.

### 3. The curve (L2: "curve first")
1. **`chunks=96` on every Body Battery report request** (full runs and the energy refresh, every user: the full-run plan
   stays the same for every switch state, ADR 0033 I3). Why 96: the description promises the lowest and highest reading
   per interval, so N intervals give at most 2N points; 96 intervals are one per quarter hour, the same grid as the
   day chart (§6) and the 15-minute pull, so a dip of 15 minutes or longer shows with its low, and more intervals would
   add points the chart folds anyway. At most 192 points a day, about 6000 per 31-day request. Config
   `garmincoach.sync.body-battery-chunks: 96` (`0` = do not send the param), so a refusal can be switched off by an
   environment variable without a deploy. A 4xx caused by the param, or a response shape that differs, is an observed
   deviation: `spec-deviations.md` + patch, nothing speculative before.
2. **Mapping, unchanged consumers.** The adapter keeps `samples()` and `levels()` as they are (descriptor columns, D11
   null cells, last row wins per timestamp, sorted): the low and high of an interval are two rows with their own
   timestamps. `body_battery_sample` keeps only Garmin's report points with Garmin's timestamps, so every ADR 0004/0005
   consumer reads the same kind of data, only denser: Body Battery at wake (nearest point in [wake − 30 min, wake + 60
   min], ADR 0004 §1) gets closer to the real wake value; `highest`/`lowest` and the Slaap chart's `bodyBattery.today`
   (`backend/core/.../status/StatusService.kt:237-239`) get more points (the clients' snapshot tests gain a 192-point
   day). Days before the deploy keep 6 points until re-fetched. **Re-fetch (plan E1b, only after the count line shows
   more than 6 points a day):** one migration deletes every user's `BODY_BATTERY` row in `sync_state`, so the next run
   backfills that stream from today back over the usual window as a first run does (about 6 requests of 31 days per
   user; upserts replace each day's samples and events; the coverage invariant holds because the row restarts empty).
   The "usual at this time" band (§6.1), the moment effects (§10.3) and `likeToday` (§10.1) then have a fine history at
   once instead of after 4 weeks.
3. **Values-free count line** (the "shape log" of L2; ADR 0003 §2a's line only fires on a mapping failure). After each
   report call the adapter logs one INFO line: `Body Battery report: chunks={n}, days={d}, points per day min={a} median={m}
   max={b}`, plus once per user per local day, after a summary of today, `Daily summary of today: bodyBattery.latestValue
   {present|absent}`. Counts and the word only: never a level, a date, a timestamp, the user's key or a token. The lead
   reads these after the first deploy (and may run `tools/garmin-shape-check.sh` on the stored raw: paths and counts).
4. **Own samples (fallback, every user from batch 1).** `DailySummary` gains `bodyBatteryLatest` (= `bodyBattery.latestValue`);
   `daily_progress` gains `body_battery_latest smallint` (V49) and `ProgressSnapshot` the field, so the existing ADR 0005
   rule records it: a row is written when any value changed, `observed_at` = our fetch minute. Not written into
   `body_battery_sample` (its points are Garmin-timed). History only from the deploy on.
5. **The energy pull (users with Energie on and a current consent; batch E3).** Not a new call type: the existing
   snapshot check with a shorter max age, plus one conditional report call, both inside ADR 0001 A1's rules.
   - The scheduler (app, not core: the full-run code never reads a switch) passes `maxAge = energy-pull.max-age`
     (default 15 min) instead of 55 min for these users while the local time is in `[energy-pull.from, until)` (default
     06:00-23:00, sync zone, DST by local time); else the hourly snapshot as today. The attempt clause of ADR 0005 keeps
     an unchanged watch from causing more than one call per 15 minutes.
   - When a snapshot for such a user changed today's `body_battery_latest` (or it is the first of the local day), the
     same lock holder fetches today's Body Battery report (`DateRange.single(today)`, `chunks`) and upserts it as the
     stream does (`upsertBodyBattery`): `SyncService.refreshBodyBatteryToday(userId)`.
   - Rules (as the poll, ADR 0001 A1.5-A1.6): `tryLock`, `HELD` while a run/refresh/poll holds the lock (not an
     attempt); both calls make no Garmin call while `lightCallsPausedUntil` lasts (the hourly snapshot of other users is
     unchanged); a 429 starts that shared pause and ends the tick for later users; a 401 marks the key rejected; no
     `sync_run`, no `sync_state`; logs carry the user id and the outcome class only.
   - Budget (*amended 2026-12-07, E3 review:* counted as data-source calls; the client's bounded 429/503 back-off and
     its single 401 retry come on top, as for every light call): at most 2 calls per user per 15 minutes in the window: ≤ 68 summaries + ≤ 68 reports = **≤ 136 a
     day per Energie user**, fewer when the watch is not synced (the report is skipped when nothing changed). On top of
     the poll (~100) and the full runs. No 429 has been seen (ADR 0001 A1.9).
   - After a refresh that stored a new report point, the scheduler runs that user's push evaluation (as A1.7), so T6
     goes out in the same tick.
6. **Which source the day chart uses** (core, pure, `EnergyCurve.build(report, own, now)`): `G` = today's report points,
   `O` = today's own samples (rows with a non-null `body_battery_latest`).
   - `G` is **fine** when it has ≥ 3 points and the median gap between consecutive points is ≤ 60 min (chunks works).
     Then the line is `G`, plus the newest `O` point when it is ≥ 5 min newer than the last `G` point. `source: GARMIN`.
   - Otherwise the line is the `G` points before the first `O` point of today (night and wake from Garmin), then `O`.
     `source: MIXED`.
   - Display series: per 15-minute slot (local), the last point of the line in that slot; at most 96 points.
   - `now` = the last point of the line (level, timestamp); none when the line is empty.
   The timestamp of an own sample is when we first saw the value: the real reading is older, so every client word says
   "rond" (around), never an exact time.
7. **Stub and fixtures** (`backend/garmin-stub`, ADR 0006). With `chunks=N` the stub returns, for each of the N
   intervals of the day up to the stub's now, the low and the high of a deterministic smooth curve (night charge, the
   existing wake value at the wake sample, daytime decline with dips around the stub's activities and a nap on some
   days), so Body Battery at wake and the events stay what they are; without `chunks` the current 7-point output is
   unchanged (existing scenario and determinism gates stay green). `latestValue` of today equals the curve's last point.
   A new fixture `body-battery-report-chunks.json` (synthesized, 2N points) passes `FixtureContractTest`; its app copy
   goes to `app/src/test/resources/garmin/`; WireMock asserts `chunks=96` is sent. No real Garmin call anywhere.

### 4. One-tap log (story 3)
1. **A new table, not the journal.** `energy_moment` is a timestamped moment: several per day (two visits are two
   moments), a time for the chart marker, an optional duration, fixed or own categories. The ADR 0010 journal is one row
   per day and item with a display-only time and a fixed CHECK catalogue; widening it would change its effects, its
   moment labelling and its PK. The analysis (§10.2) derives the same day-level WITH/WITHOUT sets from moments, and the
   timestamps give each moment its own effect on the curve (§10.3).
2. **Fields:** `id` (uuid, made by the client: a retry or double tap writes the same row; `PUT` is create-or-update),
   `at` (timestamptz; default now on the client; editable), `local_date` (the sync-zone date of `at`, stored for reads),
   exactly one of `category` (fixed) or `own_category` (id), `minutes` optional 1-600. Writes only for `local_date` today
   or yesterday and `at` ≤ now + 5 min (`400 MOMENT_INVALID`, `field`). Delete any time.
3. **Fixed categories** (order = the grid): `VISIT` Bezoek, `GROCERIES` Boodschappen, `THERAPY` Therapie, `NAP` Dutje,
   `REST` Rust, `SCREEN` Schermtijd. `REST` (lying or sitting down without sleeping) is the one addition to the wish's
   five: planned rest is the main thing a person with energy-limiting fatigue is advised to do, and it is not a nap;
   the analysis needs it as its own signal (Q6). Words §12.4.
4. **Own categories:** per user, `name` 1-24 characters (trimmed, no control characters, unique per user among the
   active ones, case-insensitive), `icon` from a fixed set of 12 (`WALK, HOUSE, CAR, PEOPLE, PHONE, BOOK, MUSIC, PLANT,
   FOOD, SPORT, CALENDAR, STAR`), at most **5 active** (`409 CATEGORY_LIMIT`). Deleting one with moments archives it
   (`archived_at`; hidden from the grid, kept on old moments and in the analysis); without moments it is deleted.
5. **The tap:** "Wat deed je?" opens the grid (2 columns, fixed then own, then "Eigen activiteit toevoegen"); one tap
   stores the moment at now and shows `energy.log.done` with "Ongedaan maken" for 10 seconds (a mis-tap is one tap to
   undo). Time and duration are edited by tapping the marker or the row in "Vandaag gedaan".

### 5. Daily fatigue check (story 4)
1. **Its own table `fatigue_check`, not `morning_checkin.energy`.** The check-in's energy is a morning rating with the
   opposite direction (5 = most energy) that caps the day call (`ENERGY_LOW`, ADR 0033 §5.2) and requires a soreness
   answer (V6 `NOT NULL`). Fatigue over the day is a different question; mixing them would change Vandaag's advice.
2. **Question and scale** (direction stated on screen): "Hoe moe voel je je vandaag?" 1 Niet moe · 2 Een beetje moe ·
   3 Best moe · 4 Erg moe · 5 Uitgeput (**higher = more tired**). Five big buttons with the word, no colour meaning.
   Optional second line "Ging je vandaag over je grens?" Ja / Nee (`over_limit`, nullable; the wish's success measure,
   Q5). One row per local date; editable until the end of the next day (today or yesterday), last answer wins; `answered_at`
   from the Clock.
3. **When:** any time, once a day. The card sits low on the Energie screen until answered and moves up under the number
   from 16:00 local (a whole-day rating reads best late in the day). No push for it in this ADR.
4. **Next to the measurement:** the day view shows the feeling next to Body Battery at wake (ADR 0004 §1) and today's
   lowest level: "Gevoel: Erg moe · Energie bij opstaan 62 · Laagste vandaag 18".

### 6. Day view and personal baseline (story 1, L3)
1. **Own normal only.** Every comparison is against the person's own data; never a population norm, never Garmin's
   level bands as words.
   - **Usual at this time:** for each of the 28 previous local dates, the level at the same local time = the last point
     of that day's line (§3.6) at or before that time and at most 60 min before it. With ≥ 7 such days: `low`/`high` =
     the 25th and 75th percentile (nearest rank) of those levels; `comparison` = `BELOW` (now < low), `WITHIN`, `ABOVE`
     (now > high). Fewer days: `valid: false`, `comparison: null`, `days` = the count.
   - **At wake:** ADR 0004 §1's value and `baseline28d` (mean, valid with 14 days); `BELOW`/`WITHIN`/`ABOVE` by the
     margin rule of ADR 0008 §1 (28-day SD, else the fixed margin 5).
   - **Night and day rows** (sleep duration, resting HR, HRV last night, average stress): today's values and the same
     ADR 0004/0008 margin rule. Words are neutral ("lager dan je gewoon", "zoals gewoonlijk", "hoger dan je gewoon").
2. **Reads** through a new core query port `EnergyQueries` (implemented in `app/persistence`, every SQL names
   `user_id`), assembled by a core `EnergyDayService` (Clock injected; one `today`/`now` per request); the web layer maps
   to its own response DTOs (`web/EnergyResponse.kt`), never core types.
3. **States** (first match): `CONSENT_MISSING` (no current consent: only `state`, `consentVersion`; nothing else is read),
   `NO_GARMIN` (mode ≠ CONNECTED, ADR 0033 §1: logs and check work, no curve, no `now`, no rows), `NO_DATA_YET` (no line
   point today), `OK`. `now.stale` = older than 60 min (clients show the age prominently and `energy.stale`).
4. **Screen** (≤ 6 blocks, one primary action): (1) the number, "rond 14:20" + the age, one comparison sentence, and
   (from batch E9) one outlook line "Vanochtend: …" (§10.1); (2) the chart; (3) "Wat deed je?" button; (4) the check card
   (until answered); (5) "Vannacht en vandaag" (4 rows; resting HR and HRV greyed with the medication note when the flag
   is yes); (6) a quiet door: Instellingen › Energie in the MVP, "Wat je ziet in je gegevens ›" (§10.2) from batch E9 (the
   settings then sit behind a small settings button in the screen's header and in Instellingen). Yesterday is one tap
   away ("‹ Gisteren"), the same view without block 1.
5. **REST contract:** §9.

### 7. Low-energy push T6 (story 2, owner decision 7)
**T6** = the sixth push type of the ADR 0031 planner, `PushType.ENERGY_LOW`, wire `energyLow`.
1. **Threshold:** `energy_settings.threshold`, default **25**, range 5-60 in steps of 5 (`400 ENERGY_SETTINGS_INVALID`).
   Switch: `notification_settings.type_energy_low` (null = default **on** for a user with Energie on), shown on the
   Meldingen page and mirrored on Instellingen › Energie (one stored value). Held (`NotificationScope`) when Energie is off
   or the consent is not current; then it is in `hidden`.
2. **Due when all hold** (core `PushCandidates.energyLow`, pure): the newest line point (§3.6) is ≤ threshold; it is
   **fresh** (at most 45 min old at evaluation; a stale value never triggers, a later fresh one still can); it lies today
   after the end of quiet hours; the line has an earlier point today, after quiet end, **above** the threshold (a
   crossing: waking up low gives no push, the screen shows it); no T6 ledger row for today (subject `low:<local date>`).
3. **Once a day.** Recovering and dropping again the same day gives no second push. The next day starts fresh.
4. **Global rules unchanged:** quiet hours, pause, the daily cap, the 60-minute gap, a subscribed device. **Priority:
   T6 > T4 > T1 > T3 > T2 > T5** (`ENERGY_LOW` first in `PushType`): it is the only push that loses its value within the
   hour. A T1 sent 30 minutes before delays it by up to 30 minutes; accepted and covered by "rond".
5. **Words** (§12.5): title `push.energyLow.title`; body with the time always ("Rond 14:20 …"), the level only with
   "details" on (`bodyDetails`, Q3); tap url `/energie`. No push calls the model.
6. **Tests:** the ADR 0031 §2 property test gains T6 with an independent oracle (invariant EB1, §8).

### 8. Safety invariants (`agent-os/standards/testing/test-levels.md` "Safety invariants")
- **EB1 T6.** *Predicate:* for every world (lines with Garmin-timed and own points, thresholds 5-60, quiet hours incl.
  equal and across midnight, DST days, stored ledgers, Energie off, consent missing, stale points), a T6 is planned only
  when §7.2 holds and the ADR 0031 gates hold; never two T6 on one local date; never on a point older than 45 min; never
  without a crossing. *Function:* `NotificationPlanner.plan`. *Oracle:* §7.2 written in the test. *Liveness:* 40 at 13:00,
  22 at 14:20 seen at 14:30, threshold 25, quiet 21:30-07:00 → one T6. *Non-vacuity:* counts of stale-blocked,
  no-crossing-blocked and quiet-blocked worlds, each > 0.
- **EB2 Curve.** *Predicate:* `EnergyCurve.build` returns points in time order, at most one per 15-minute slot, levels
  0-100; `source` per §3.6; `now` = the last point; with fine `G` no own point older than the last `G` point appears.
  Property test with an oracle.
- **EB3 Wipe deletes exactly the Energie rows.** An app test seeds two users with every table of `DataTables.kt`, wipes
  user A and compares row counts: only A's rows of the four Energie tables and A's `ENERGY_LOW` ledger rows are gone;
  every Garmin table and user B are unchanged.
- **EB4 Light-call budget.** Core test with a fake source and a clock walking a day in 5-minute ticks: an Energie user
  gets ≤ 2 Garmin calls per 15 minutes inside the window and only the hourly snapshot outside it; no call during the
  shared pause; `HELD` calls nothing and is no attempt.
- **EB5 Consent gate.** Every Energie write and `PUT /api/functions/energy {on:true}` without the current consent is
  409; `GET /api/energy/day` reads nothing else.
- **EB6 Isolation.** `CrossUserIsolationTest` gains every endpoint of §9 (a `Foreign` case each); `DataTables.kt` gains
  `ENERGY_TABLES` (`energy_settings`, `energy_category`, `energy_moment`, `fatigue_check`, `user_display`).
- **EB7 Associations stay honest.** *Predicate:* for every seeded world (logging and non-logging days, journal-only
  days, archived own categories, Garmin events, checks with gaps): WITH and WITHOUT are subsets of the logging days and
  disjoint; no card is OK below 5/5; the result equals the ADR 0010 engine fed the same day sets (oracle: the sets
  written in the test, the engine's existing tests stay). A words test fails when any `energy.patterns.*`,
  `energy.effect.*` or `energy.outlook.likeToday` row of §12.6 contains "omdat", "doordat", "door", "zorgt",
  "veroorzaakt", "because", "due to" or "causes" (`energy.patterns.note`, which says "geen oorzaken", is the one
  exempt row and must stay on the page). *Function:* `EnergyPatterns.of`. *Liveness:* 8 visit days
  with next-day check 4 and 23 other days with 2 → a CLEAR WORSE `FATIGUE_NEXT` card.
- **EB8 Outlook from own data only.** *Predicate:* `level` is monotone (a better z for one signal never lowers it);
  with medication yes the result is the same for every HRV and resting HR value; READY needs the signals of §10.1;
  the output depends on the person's own history and the fixed margins only (oracle: §10.1 written in the test).
  *Function:* `EnergyOutlook.of`. *Non-vacuity:* each of LOWER, USUAL, HIGHER, LEARNING, WAITING occurs.

### 9. Schema and REST contract
**Migrations** (every new table: `user_id bigint NOT NULL REFERENCES app_user (id) ON DELETE CASCADE` first in the key,
the `user_isolation` RLS policy and the grant as `V45__feedback.sql`, no `user_id` default, V45-style comment header):
- **`V49__body_battery_latest.sql`** (E1): `daily_progress ADD body_battery_latest smallint` (nullable; no backfill:
  history cannot be rebuilt, ADR 0005). *Amended 2026-12-06 (lead, E1 review):* no CHECK. It stores what Garmin said,
  like V5's `body_battery_*` columns; a CHECK would fail the DAILY_SUMMARY stream and every snapshot on one
  out-of-range value. Readers (E5 `EnergyCurve`) ignore a value outside 0..100.
- **`V50__energy_function.sql`** (E2): `user_functions ADD energy_on boolean NOT NULL DEFAULT false, ADD energy_chosen
  boolean NOT NULL DEFAULT false`; `energy_settings (user_id PK, consent_version text, consent_at timestamptz,
  heart_rate_medication boolean, threshold smallint NOT NULL DEFAULT 25 CHECK (threshold BETWEEN 5 AND 60 AND threshold
  % 5 = 0), updated_at timestamptz NOT NULL, CHECK ((consent_version IS NULL) = (consent_at IS NULL)))`;
  `user_display (user_id PK, large_text boolean NOT NULL DEFAULT false, start_screen text NOT NULL DEFAULT 'TODAY' CHECK
  (start_screen IN ('TODAY','ENERGY')), updated_at timestamptz NOT NULL)`. No row = the defaults.
- **`V51__energy_log.sql`** (E4): `energy_category (user_id, id bigint GENERATED BY DEFAULT AS IDENTITY, name text NOT
  NULL CHECK (char_length(name) BETWEEN 1 AND 24), icon text NOT NULL CHECK (icon IN (…the 12…)), archived_at
  timestamptz, created_at, updated_at timestamptz NOT NULL, PRIMARY KEY (user_id, id))` + unique index `(user_id,
  lower(name)) WHERE archived_at IS NULL`; `energy_moment (user_id, id uuid, local_date date NOT NULL, at timestamptz NOT
  NULL, category text CHECK (category IN ('VISIT','GROCERIES','THERAPY','NAP','REST','SCREEN')), own_category bigint,
  minutes smallint CHECK (minutes BETWEEN 1 AND 600), created_at, updated_at timestamptz NOT NULL, PRIMARY KEY
  (user_id, id), FOREIGN KEY (user_id, own_category) REFERENCES energy_category (user_id, id), CHECK ((category IS NULL)
  <> (own_category IS NULL)))` + index `(user_id, local_date)`; `fatigue_check (user_id, calendar_date date, level
  smallint NOT NULL CHECK (level BETWEEN 1 AND 5), over_limit boolean, answered_at, updated_at timestamptz NOT NULL,
  PRIMARY KEY (user_id, calendar_date))`. Writes are `INSERT … ON CONFLICT (user_id, …) DO UPDATE` (idempotent).
- **`V52__energy_low_push.sql`** (E6): `notification_settings ADD type_energy_low boolean`; `notification_sent`'s type
  check gains `'ENERGY_LOW'` (V36 left it unnamed: check the name with `\d notification_sent`, drop and re-add).

**REST** (logged-in users, ADR 0018; the ADR 0002 §6 filter unchanged; no CORS; ProblemDetail errors with `field`;
unknown body fields ignored; check order: auth, shape 400, consent 409, field 400, not found 404). Times are ISO-8601
instants in UTC; dates are sync-zone dates; `null` = not reported / not answered.

*Functions and display*
- `GET /api/functions` gains `"energy": {"on": false, "why": null, "consent": "NONE"}` (`consent`: `NONE | CURRENT |
  OUTDATED`) and `"onCountAll": 3` (`onCount` keeps its ADR 0033 meaning, so the app before E11 never reads "5 van 4";
  the web reads `onCountAll` with `settings.functions.valueAll` "van 5"); `PUT /api/functions/energy {"on": true}` → 200 the view, or `409
  ENERGY_CONSENT_REQUIRED`. `GET /api/notifications/settings` gains `types.energyLow` and `energyLow` in `hidden` per §7.1.
- `GET /api/display` → `{"largeText": false, "startScreen": "TODAY", "storedStartScreen": "ENERGY"}` (effective and
  stored); `PUT /api/display {"largeText": true, "startScreen": "ENERGY"}` (absent key = keep) → 200 the same shape;
  `409 ENERGY_OFF` for `startScreen: ENERGY` while Energie is off; `400 DISPLAY_INVALID`.

*Consent, settings, wipe*
- `GET /api/energy/consent` → `{"version": "energie-1", "acceptedVersion": null, "acceptedAt": null}`.
- `POST /api/energy/consent {"version": "energie-1"}` → 200 the same shape; `400 CONSENT_VERSION_MISMATCH`. Idempotent
  (a second call keeps the first `acceptedAt`).
- `GET /api/energy/settings` → `{"heartRateMedication": null, "threshold": 25}`; `PUT` (absent key = keep;
  `"heartRateMedication": null` clears) → 200; `400 ENERGY_SETTINGS_INVALID`; `409 ENERGY_CONSENT_REQUIRED`.
- `DELETE /api/energy` → 204 (§2.3; also when nothing is stored).

*Log and check* (all writes `409 ENERGY_CONSENT_REQUIRED` without the current consent)
- `GET /api/energy/categories` → `{"fixed": ["VISIT","GROCERIES","THERAPY","NAP","REST","SCREEN"], "own": [{"id": 3,
  "name": "Wandelen", "icon": "WALK"}], "ownMax": 5}` (active only, oldest first).
- `POST /api/energy/categories {"name": "Wandelen", "icon": "WALK"}` → 201 the category; `PUT …/{id}` → 200;
  `DELETE …/{id}` → 204 (archive or delete, §4.4). `400 CATEGORY_INVALID` (`field` `name | icon`), `409 CATEGORY_LIMIT`,
  `409 CATEGORY_EXISTS`, `404 CATEGORY_NOT_FOUND` (also another user's id).
- `PUT /api/energy/moments/{uuid} {"category": "VISIT", "ownCategory": null, "at": "2026-12-07T13:05:00Z", "minutes":
  null}` → 200 `{"id": "…", "category": "VISIT", "ownCategory": null, "at": "…", "minutes": null, "date":
  "2026-12-07"}`; `DELETE …/{uuid}` → 204 (also when none). `400 MOMENT_INVALID` (`field` `category | ownCategory | at |
  minutes`); an archived own category is refused for new moments.
- `PUT /api/energy/check/{date} {"level": 4, "overLimit": null}` (date today or yesterday) → 200 `{"date", "level",
  "overLimit", "answeredAt"}`; `DELETE …/{date}` → 204. `400 CHECK_INVALID` (`field` `level | overLimit | date`).

*The day*
- `GET /api/energy/day?date=2026-12-07` (default today; today − 27 … today, else `400 INVALID_PARAMETER`) → 200:
```json
{ "date": "2026-12-07", "state": "OK", "consentVersion": "energie-1", "threshold": 25,
  "now": { "level": 22, "at": "2026-12-07T13:20:00Z", "ageMinutes": 35, "stale": false },
  "usual": { "low": 35, "high": 50, "days": 19, "valid": true, "comparison": "BELOW" },
  "wake": { "level": 62, "usualMean": 70.4, "days": 25, "comparison": "BELOW" },
  "lowest": { "level": 18, "at": "2026-12-07T12:45:00Z" },
  "curve": { "source": "MIXED", "points": [ { "at": "2026-12-07T05:45:00Z", "level": 62 } ] },
  "moments": [ { "id": "8f0c…", "category": "VISIT", "ownCategory": null, "at": "2026-12-07T10:00:00Z", "minutes": 90 } ],
  "ownCategories": [ { "id": 3, "name": "Wandelen", "icon": "WALK", "archived": false } ],
  "garminEvents": [ { "type": "NAP", "start": "2026-12-07T12:00:00Z", "end": "2026-12-07T12:40:00Z", "impact": 8 } ],
  "check": { "level": 4, "overLimit": null, "answeredAt": "2026-12-07T15:10:00Z" },
  "rows": { "sleepMinutes": 412, "sleep": "WITHIN", "restingHr": 58, "restingHrCmp": "ABOVE", "hrv": 31,
            "hrvCmp": "BELOW", "stressAvg": 34, "stress": "WITHIN" },
  "heartRateMedication": true, "greyed": ["RESTING_HR", "HRV"] }
```
  `now`, `usual.low/high/comparison`, `wake`, `lowest`, `check`, every row value: nullable. `curve.source` null with no
  points. `ownCategories` lists every own category a moment of that day uses (archived ones too). Past dates: `now` null.
  `CONSENT_MISSING` returns only `date`, `state`, `consentVersion`. `garminEvents`: the day's `body_battery_event` rows of
  types `ACTIVITY`, `NAP`, `RECOVERY` (end = start + duration; types `SLEEP`/`STRESS` and others are left out).
*Insights (batch E9; §10)*
- `GET /api/energy/day` gains `outlook` and, per moment, `effect`:
```json
"outlook": { "state": "READY", "level": "LOWER",
  "signals": [ { "key": "SLEEP", "cmp": "BELOW" }, { "key": "HRV", "cmp": null, "excluded": true },
               { "key": "RESTING_HR", "cmp": null, "excluded": true }, { "key": "BODY_BATTERY_AT_WAKE", "cmp": "BELOW" } ],
  "likeToday": { "days": 9, "lowestMedian": 20, "lowestAtMedian": "16:00" }, "learningDays": null },
"moments": [ { "id": "8f0c…", "category": "VISIT", "ownCategory": null, "at": "2026-12-07T10:00:00Z", "minutes": 90,
  "effect": { "before": 48, "after": 31, "delta": -17, "usualDelta": -8, "extra": -9 } } ]
```
  `outlook.state`: `WAITING` (no sleep or wake value of today yet), `LEARNING` (`learningDays` = days with a valid
  28-day baseline so far, of 14), `READY`; `level` `LOWER | USUAL | HIGHER`, null unless READY; `likeToday` null with
  fewer than 5 such days (lowestAtMedian is local "HH:mm"). `effect` null without a point on either side; `usualDelta`
  and `extra` null without 7 usual days. Past dates carry their own morning's outlook.
- `GET /api/energy/patterns` → 200:
```json
{ "state": "OK", "loggingDays": 31, "since": "2026-12-07",
  "cards": [ { "item": { "kind": "CATEGORY", "code": "VISIT", "ownCategory": null },
               "status": "OK", "strength": "CLEAR",
               "headline": { "metric": "FATIGUE_NEXT", "delta": 0.9, "effectSd": 0.8, "valence": "WORSE" },
               "sampleSize": 8, "withDays": 8, "withoutDays": 23 } ],
  "progress": [ { "item": { "kind": "OWN", "code": null, "ownCategory": 3 }, "sampleSize": 3 } ],
  "momentEffects": [ { "item": { "kind": "CATEGORY", "code": "VISIT", "ownCategory": null }, "extraMean": -7, "n": 6 } ] }
```
  `state`: `CONSENT_MISSING` (nothing else), `OK`. `item.kind`: `CATEGORY` (fixed), `OWN`, `JOURNAL` (`code` = the ADR
  0010 item), `GARMIN` (`code` `GARMIN_NAP | GARMIN_RELAX | GARMIN_STRESS | WORKOUT`). Cards are OK cards only, ranked
  as ADR 0010 §3; `progress` lists items with `NOT_ENOUGH_DATA`, largest `sampleSize` first, at most 5; `momentEffects`
  only with `n ≥ 3`.
- **Compatibility:** additive. Old clients ignore `energy`, `energyLow` and never call the new endpoints. A new client
  against an old server treats a non-200 `/api/display` or `/api/energy/*` as "no Energie, normal text".

### 10. Insights: the Whoop part (owner update; batch E9 backend, E10 web, E11 app)
Everything here is computed on read in core (pure, Clock injected), from the person's own data only, no language model,
no population norm, no new Garmin endpoint. It adds no table. Screens: the outlook line in block 1 of the day view
(tap → a detail with the four signal words), the moment effect in a marker's detail, and one page "Wat je ziet in je
gegevens" behind block 6. All L5 rules of §11 apply; the words of §12.6 say "samenhang", never "oorzaak".

1. **Morning outlook** ("Vanochtend", the counterpart of Whoop's morning recovery).
   - Signals (enum `OutlookSignal`, this order): `SLEEP` (last night's sleep score; its duration when no score),
     `HRV` (last night), `RESTING_HR` (lower is better), `BODY_BATTERY_AT_WAKE` (ADR 0004 §1). Each: `z = (value −
     baseline28d.mean) / margin`, signed so positive is better; margin per ADR 0008 §1 (28-day SD when valid and > 0,
     else the fixed margins 2 / 3 ms / 2 bpm / 5, sleep duration 1200 s). The 28-day mean (not the 7-day one) because
     the outlook compares with the person's settled normal. `cmp` per signal: `BELOW` (z ≤ −0.5), `ABOVE` (z ≥ 0.5),
     else `WITHIN`, valence-free words ("lager / zoals gewoon / hoger").
   - Medication yes (§2.2): `HRV` and `RESTING_HR` are **excluded** (listed with `excluded: true`, never counted).
   - Ready when `SLEEP` and `BODY_BATTERY_AT_WAKE` both have a z, plus (without medication) at least one of the other
     two. Else `LEARNING` (baselines need 14 of 28 days) or `WAITING` (no value of today yet).
   - `level` = the mean z of the counted signals, equal weights: `LOWER` ≤ −0.5, `HIGHER` ≥ 0.5, else `USUAL` (the
     ADR 0008 CLEAR threshold). No score number is shown: it would look like a population scale.
   - `likeToday`: among the previous 56 days with a READY outlook of the same `level`, the median of each day's lowest
     line level (§3.6) and of the local time it was reached; shown with ≥ 5 such days ("Op zulke ochtenden zakte je
     energie meestal tot rond 20, rond 16:00."). A description of his own days, never an instruction.
   - Vandaag's readiness (ADR 0004 §2) is unchanged; the outlook lives on the Energie screen only.
2. **What goes with what** ("Wat je ziet in je gegevens", story 5, L4). Reuses the ADR 0010 §3 engine unchanged
   (`MetricEffect`, z against the 7-day baseline with the 28-day SD or a fixed margin, `MIN_DAYS` 5 in both groups,
   CLEAR at a rounded |effectSd| ≥ 0.5, valence, ranking) with Energie items and metrics:
   - **Items** (one card each): the six fixed categories, every own category (archived ones too), every ADR 0010 journal
     item the person used, and four Garmin items that need no logging: `GARMIN_NAP` (a NAP event ≥ 10 min that day),
     `GARMIN_RELAX` (a RECOVERY event ≥ 20 min with impact ≥ 2) and `GARMIN_STRESS` (a STRESS event ≥ 15 min with impact
     ≤ −3), the ADR 0010 §5 thresholds, and `WORKOUT` (an activity with a type that day).
   - **Days:** logging days `L` = dates with a moment or a check (ADR 0010's journal start rule for journal items).
     WITH = days in `L` with the item, WITHOUT = days in `L` without it: a day he logged nothing says nothing about "no
     visit". `since` = the first logging day.
   - **Metrics** (enum `EnergyMetric`, this order): next day `FATIGUE_NEXT` (check level of D + 1, lower is better,
     fixed margin 1), `BB_WAKE_NEXT` (Body Battery at wake of D + 1, margin 5), `OVER_LIMIT_NEXT` (over-limit of D + 1
     as 0/1, lower is better, margin 0.5; only when Q5 is on); same day `LOWEST_SAME` (the day's lowest line level,
     only on days with a line point at least every 2 h between 08:00 and 20:00 local, margin 5) and `FATIGUE_SAME`
     (the check of D, margin 1).
   - **What the data needs:** a card needs 5 WITH and 5 WITHOUT days with the metric; with logging 4 days a week and a
     check most days, a weekly activity reaches that in about 5-6 weeks, the wish's horizon. The page always shows the
     progress line for the nearest items, so the person sees why logging matters.
3. **A moment's effect on the curve.** For each moment: `before` = the last line point in `[at − 30 min, at]`, `after` =
   the last line point in `[end, end + 30 min]`, `end = at + minutes` (60 when no duration), `delta = after − before`;
   `usualDelta` = the median over the 28 previous days of the level change between the same two local times (the §6.1
   "level at time" rule; valid with ≥ 7 days), `extra = delta − usualDelta` (Body Battery drops through every day, so
   only the difference from his usual drop says something). Garmin's own events keep Garmin's `bodyBatteryImpact`,
   shown as is. Per item, `extraMean` = the rounded mean of `extra` over moments that have one, shown with `n ≥ 3`
   ("Rond bezoek zakt je energie gemiddeld 7 meer dan gewoon rond die tijd (6 keer).").
4. **Not built (owner decides later):** the week report (story 6: a 7-day read, printable; needs an export decision),
   the family view (a second account reading another user's data: breaks ADR 0019's isolation, needs a delegation model
   and an RLS change) and a share link (a public unauthenticated route: an ADR 0018 amendment with a capability URL,
   expiry and revoke). Native push (APNs) for T6 needs a paid Apple account (ADR 0031 §1); the first Energie users use Web Push.

### 11. Platforms and accessibility (L5)
1. **Web first** (owner decision 4: the first Energie users use the PWA). ADR 0028 "the web follows the app" is reversed for this
   function: the web gets the whole MVP (E8a/E8b) and the insights (E10); the native app follows in E11 with the same
   words, screens and settings (settings parity, owner rule: every setting editable in the app). Until E11 the app
   ignores the `energy` switch and `largeText` (Energie is off by default; the owner uses the native app, the first Energie
   users the web); its Functies row keeps "{n} van 4 aan" from `onCount` (unchanged meaning, §9) until E11.
2. **Rules for every Energie screen** (both clients; design review by `ui-ux-designer` is required, L5):
   - Text at least 20 px/pt (body), 24 with large text; the number at least 64 (96 large); no text under 16.
   - Contrast at least 7:1 for text (WCAG AAA) and 3:1 for the chart line and markers against the background.
   - Tap targets at least 56 × 56 with 8 between; the log grid tiles at least 72 high.
   - At most 6 blocks and one primary action per screen (§6.4); no carousel, no hidden swipe actions, no long press.
   - The chart: one line, no grid, no y-axis numbers, three time labels (06:00, 12:00, 18:00), the threshold as one
     dashed line labelled "Jouw grens 25", logged moments as big markers (32 with the category icon) on the line, Garmin's
     events as a quiet strip under the time axis (the designer may drop it); a text alternative sentence for screen readers.
   - Plain Dutch at B1: short sentences (≤ 15 words), no jargon; "Body Battery" appears once, explained.
   - Meaning never by colour alone: always a word or shape (comparisons are words; markers have icons).
   - No motion beyond the existing 100 ms press; the poll (every 5 min while the screen is visible, plus on focus) never
     announces a changing number (ui-states standard).
   - Every log is undoable for 10 s; the wipe needs a second explicit step; nothing irreversible on one tap.

### 12. Words (NL / EN; clients copy verbatim; parity tests parse these tables, fail when missing)
The designer (plan E7) adds the remaining screen rows here as a dated amendment before E8; these rows are fixed now.
`{time}` = local "HH:mm"; `{n}`, `{level}`, `{low}`, `{high}` integers; `{age}` from `energy.age.*`.

#### 12.1 Function, display, start screen
| key | NL | EN |
|---|---|---|
| fn.energy | Energie | Energy |
| fn.energy.on | Zie hoe je energie door de dag gaat, en wat je deed. | See how your energy goes through the day, and what you did. |
| fn.energy.off | Uit: geen tab Energie en geen melding bij lage energie. | Off: no Energy tab and no low-energy notification. |
| fn.done.energy.on | Energie staat aan, met de tab Energie. | Energy is on, with the Energy tab. |
| fn.done.energy.onSixTabs | Energie staat aan, met de tab Energie. Week vind je nu onder Vandaag › Gepland. | Energy is on, with the Energy tab. You now find Week under Today › Planned. |
| fn.done.energy.off | Energie staat uit. Je gegevens blijven bewaard. | Energy is off. Your data stays saved. |
| fn.energy.start | Begin de app met Energie | Start the app with Energy |
| settings.functions.valueAll | {n} van 5 aan | {n} of 5 on |
| display.title | Weergave | Display |
| display.large | Grote letters en veel contrast | Large text and high contrast |
| display.large.sub | Voor alle schermen, op al je apparaten. | For every screen, on all your devices. |
| display.start | Beginscherm | Start screen |
| display.start.today | Vandaag | Today |
| display.start.energy | Energie | Energy |

#### 12.2 Consent, medication, wipe (consent version `energie-1`)
| key | NL | EN |
|---|---|---|
| energy.consent.title | Voordat je begint | Before you start |
| energy.consent.medical | Energie is geen medisch hulpmiddel. Het stelt geen diagnose en geeft geen behandeladvies. Twijfel je over je gezondheid? Vraag het je arts of therapeut. | Energy is not a medical device. It makes no diagnosis and gives no treatment advice. Unsure about your health? Ask your doctor or therapist. |
| energy.consent.what | We bewaren wat je vastlegt, hoe moe je je voelt, je antwoord over medicijnen en je energie uit Garmin. | We store what you log, how tired you feel, your answer about medication and your energy from Garmin. |
| energy.consent.where | Dat staat op de eigen server waar deze app draait, niet in een cloud. Alleen jij ziet het in de app. De beheerder van de server kan er technisch bij. | It is kept on the own server this app runs on, not in a cloud. Only you see it in the app. The server's administrator can technically access it. |
| energy.consent.none | We sturen het niet naar de coach en niet naar anderen. | We don't send it to the coach or to anyone else. |
| energy.consent.stop | Je kunt Energie altijd uitzetten, en alles wissen in Instellingen › Energie. | You can always turn Energy off, and delete everything in Settings › Energy. |
| energy.consent.agree | Ik ga akkoord | I agree |
| energy.consent.later | Niet nu | Not now |
| energy.med.question | Gebruik je een bètablokker of een ander middel dat je hartslag verandert? | Do you take a beta blocker or another medicine that changes your heart rate? |
| energy.med.yes | Ja | Yes |
| energy.med.no | Nee | No |
| energy.med.note | Je gebruikt een middel dat je hartslag verandert. Daardoor zeggen je rusthartslag en HRV minder. Kijk vooral naar je energie en hoe je je voelt. | You take a medicine that changes your heart rate. That makes your resting heart rate and HRV less telling. Look mostly at your energy and how you feel. |
| energy.wipe | Wis mijn energiegegevens | Delete my energy data |
| energy.wipe.what | Dit wist wat je vastlegde, je eigen activiteiten, hoe moe je je voelde, je antwoord over medicijnen en je toestemming. Energie gaat uit. | This deletes what you logged, your own activities, how tired you felt, your answer about medication and your consent. Energy turns off. |
| energy.wipe.keeps | Je Garmin-gegevens blijven. Die horen bij de hele app. | Your Garmin data stays. It belongs to the whole app. |
| energy.wipe.confirm | Ja, wis alles | Yes, delete everything |
| energy.wipe.done | Gewist. Energie staat uit. | Deleted. Energy is off. |

#### 12.3 Day view and check
| key | NL | EN |
|---|---|---|
| energy.title | Energie | Energy |
| energy.at | rond {time} | around {time} |
| energy.age.min | {n} min geleden | {n} min ago |
| energy.age.hour | {n} uur geleden | {n} h ago |
| energy.stale | Je horloge heeft een tijd niets doorgegeven. Open Garmin Connect op je telefoon. | Your watch hasn't sent anything for a while. Open Garmin Connect on your phone. |
| energy.usual.BELOW | Lager dan je gewoon hebt rond deze tijd ({low} tot {high}). | Lower than you usually have around this time ({low} to {high}). |
| energy.usual.WITHIN | Zoals je gewoon hebt rond deze tijd ({low} tot {high}). | As you usually have around this time ({low} to {high}). |
| energy.usual.ABOVE | Hoger dan je gewoon hebt rond deze tijd ({low} tot {high}). | Higher than you usually have around this time ({low} to {high}). |
| energy.usual.learning | Na 7 dagen zie je hier wat gewoon is voor jou. Nu: {n} van 7. | After 7 days you'll see here what's usual for you. Now: {n} of 7. |
| energy.none | Nog geen energie van vandaag. Draag je horloge en open Garmin Connect. | No energy from today yet. Wear your watch and open Garmin Connect. |
| energy.noGarmin | Zonder Garmin zie je hier geen energie. Vastleggen en de vraag hoe moe je bent werken wel. | Without a Garmin you see no energy here. Logging and the tiredness question do work. |
| energy.threshold.label | Jouw grens {n} | Your limit {n} |
| energy.log.ask | Wat deed je? | What did you do? |
| energy.log.done | Vastgelegd: {category} om {time}. | Logged: {category} at {time}. |
| energy.log.undo | Ongedaan maken | Undo |
| energy.check.ask | Hoe moe voel je je vandaag? | How tired do you feel today? |
| energy.check.1 | Niet moe | Not tired |
| energy.check.2 | Een beetje moe | A little tired |
| energy.check.3 | Best moe | Quite tired |
| energy.check.4 | Erg moe | Very tired |
| energy.check.5 | Uitgeput | Exhausted |
| energy.check.overLimit | Ging je vandaag over je grens? | Did you go over your limit today? |
| energy.side | Gevoel: {feeling} · Energie bij opstaan {wake} · Laagste vandaag {lowest} | Feeling: {feeling} · Energy at waking {wake} · Lowest today {lowest} |

#### 12.4 Categories
| key | NL | EN |
|---|---|---|
| energy.cat.VISIT | Bezoek | Visit |
| energy.cat.GROCERIES | Boodschappen | Groceries |
| energy.cat.THERAPY | Therapie | Therapy |
| energy.cat.NAP | Dutje | Nap |
| energy.cat.REST | Rust | Rest |
| energy.cat.SCREEN | Schermtijd | Screen time |
| energy.cat.add | Eigen activiteit toevoegen | Add your own activity |

#### 12.5 Push T6 (ADR 0031 §9 gains these rows)
| key | NL | EN |
|---|---|---|
| push.energyLow.title | Je energie is laag | Your energy is low |
| push.energyLow.body | Rond {time} was je energie laag. Rust even, als dat kan. | Around {time} your energy was low. Rest for a bit if you can. |
| push.energyLow.bodyDetails | Rond {time} stond je energie op {level}. Rust even, als dat kan. | Around {time} your energy was at {level}. Rest for a bit if you can. |
| notify.type.energyLow | Lage energie | Low energy |

#### 12.6 Insights (batch E9/E10; the designer may add rows, never a word of cause)
| key | NL | EN |
|---|---|---|
| energy.outlook.LOWER | Vanochtend: minder dan je gewoon hebt. | This morning: less than you usually have. |
| energy.outlook.USUAL | Vanochtend: zoals je gewoon hebt. | This morning: as you usually have. |
| energy.outlook.HIGHER | Vanochtend: meer dan je gewoon hebt. | This morning: more than you usually have. |
| energy.outlook.waiting | Je ochtend komt zodra je slaap binnen is. | Your morning shows once your sleep is in. |
| energy.outlook.learning | Na 14 nachten zie je hier je ochtend. Nu: {n} van 14. | After 14 nights you'll see your morning here. Now: {n} of 14. |
| energy.outlook.likeToday | Op zulke ochtenden zakte je energie meestal tot rond {level}, rond {time}. | On mornings like this your energy usually dropped to about {level}, around {time}. |
| energy.outlook.excluded | Je rusthartslag en HRV tellen niet mee. Je gebruikt een middel dat je hartslag verandert. | Your resting heart rate and HRV don't count. You take a medicine that changes your heart rate. |
| energy.patterns.title | Wat je ziet in je gegevens | What you see in your data |
| energy.patterns.note | Dit zijn samenhangen in je eigen gegevens, geen oorzaken. | These are links in your own data, not causes. |
| energy.patterns.progress | Nog niet genoeg dagen voor {item}: {n} van 5. | Not enough days yet for {item}: {n} of 5. |
| energy.effect.moment | Van {before} naar {after}. Gewoonlijk rond die tijd: {usual}. | From {before} to {after}. Usually around that time: {usual}. |
| energy.effect.none | Te weinig metingen rond dit moment. | Too few readings around this moment. |
| energy.effect.item.more | Na {item} was je energie gemiddeld {n} lager dan gewoon rond die tijd ({k} keer). | After {item} your energy was on average {n} lower than usual for that time ({k} times). |
| energy.effect.item.less | Na {item} was je energie gemiddeld {n} hoger dan gewoon rond die tijd ({k} keer). | After {item} your energy was on average {n} higher than usual for that time ({k} times). |

#### 12.7 Amendment (designer, plan E7, 2026-12-06): day view words
Rows added for the screens of `docs/design/energy/proposal.md` (§3; mocks and shots in the same folder). Rows only; no
row above is changed. `{list}` = the client's list join of category words; `{date}` from `Intl` (day and month).

| key | NL | EN |
|---|---|---|
| energy.yesterday | Gisteren | Yesterday |
| energy.backToday | Vandaag | Today |
| energy.now.label | Je energie nu | Your energy now |
| energy.unit.of100 | van 100 | of 100 |
| energy.unit.perMin | per min | per min |
| energy.unit.ms | ms | ms |
| energy.belowLimit | Onder jouw grens van {n}. | Below your limit of {n}. |
| energy.explain.1 | Dit getal is je Body Battery: de energie die je Garmin-horloge meet. 100 is vol, 0 is leeg. | This number is your Body Battery: the energy your Garmin watch measures. 100 is full, 0 is empty. |
| energy.explain.2 | Het zakt als je bezig bent en stijgt als je rust of slaapt. | It drops while you are active and rises when you rest or sleep. |
| energy.explain.3 | Je horloge stuurt het met wat vertraging. Daarom zie je hoe lang geleden het was. | Your watch sends it with some delay. That is why you see how long ago it was. |
| energy.chart.title | Je energie vandaag | Your energy today |
| energy.chart.titleYesterday | Je energie gisteren | Your energy yesterday |
| energy.chart.alt.start | Grafiek van je energie vandaag. | Chart of your energy today. |
| energy.chart.alt.startYesterday | Grafiek van je energie gisteren. | Chart of your energy yesterday. |
| energy.chart.alt.wake | Bij opstaan {level}. | At waking {level}. |
| energy.chart.alt.lowest | Laagste {level}, rond {time}. | Lowest {level}, around {time}. |
| energy.chart.alt.now | Nu {level}, rond {time}. | Now {level}, around {time}. |
| energy.chart.alt.limit | Jouw grens is {n}. | Your limit is {n}. |
| energy.chart.alt.moments | Vastgelegd: {list}. | Logged: {list}. |
| energy.marker.label | {category} om {time}. Aanpassen | {category} at {time}. Edit |
| energy.moments.title | Vandaag gedaan | Done today |
| energy.moments.titleYesterday | Gisteren gedaan | Done yesterday |
| energy.moments.none | Nog niets vastgelegd. | Nothing logged yet. |
| energy.moments.more | Nog {n} | {n} more |
| energy.dur.min | {n} min | {n} min |
| energy.dur.hour | {n} uur | {n} h |
| energy.dur.hourMin | {h} uur {m} min | {h} h {m} min |
| energy.rows.title | Cijfers van vandaag | Today's numbers |
| energy.rows.titleYesterday | Cijfers van gisteren | Yesterday's numbers |
| energy.row.wake | Energie bij opstaan | Energy at waking |
| energy.row.lowest | Laagste vandaag | Lowest today |
| energy.row.lowestYesterday | Laagste gisteren | Lowest yesterday |
| energy.row.sleep | Slaap | Sleep |
| energy.row.stress | Stress gemiddeld | Average stress |
| energy.row.restingHr | Rusthartslag | Resting heart rate |
| energy.row.hrv | HRV | HRV |
| energy.cmp.BELOW | lager dan je gewoon | lower than usual |
| energy.cmp.WITHIN | zoals gewoonlijk | as usual |
| energy.cmp.ABOVE | hoger dan je gewoon | higher than usual |
| energy.noGarmin.connect | Garmin koppelen | Connect Garmin |
| energy.consentMissing | Er zijn nieuwe afspraken over je energiegegevens. Lees ze om verder te gaan. | There are new terms for your energy data. Read them to continue. |
| energy.consentMissing.read | Afspraken lezen | Read the terms |
| energy.consentMissing.kept | Tot je akkoord geeft, bewaren we je gegevens, maar zie je ze hier niet. | Until you agree, we keep your data, but you won't see it here. |
| energy.error | Je energie laadt niet. Probeer het opnieuw. | Your energy won't load. Try again. |
| energy.retry | Opnieuw | Try again |
| energy.settingsDoor | Instellingen voor Energie | Energy settings |

#### 12.8 Amendment (designer, plan E7, 2026-12-06): logging, own activities, moments
| key | NL | EN |
|---|---|---|
| energy.log.askYesterday | Wat deed je gisteren? | What did you do yesterday? |
| energy.log.hint | Eén tik legt het vast, met de tijd van nu. Tijd en duur pas je daarna aan. | One tap logs it, with the current time. You can change time and duration afterwards. |
| energy.log.limit | Je hebt 5 eigen activiteiten. Haal er een weg in Instellingen › Energie om een nieuwe te maken. | You have 5 own activities. Remove one in Settings › Energy to make a new one. |
| energy.log.failed | Niet vastgelegd. Probeer het opnieuw. | Not logged. Try again. |
| energy.saveFailed | Niet opgeslagen. | Not saved. |
| energy.explain | Wat is dit? | What is this? |
| energy.log.undone | Weggehaald. | Removed. |
| energy.close | Sluiten | Close |
| energy.cancel | Annuleren | Cancel |
| energy.save | Opslaan | Save |
| energy.delete | Verwijderen | Delete |
| energy.next | Verder | Continue |
| energy.own.title | Eigen activiteit | Own activity |
| energy.own.name | Naam | Name |
| energy.own.nameHint | Hooguit 24 tekens. | At most 24 characters. |
| energy.own.icon | Plaatje | Picture |
| energy.own.icon.WALK | Wandelen | Walking |
| energy.own.icon.HOUSE | Huis | House |
| energy.own.icon.CAR | Auto | Car |
| energy.own.icon.PEOPLE | Mensen | People |
| energy.own.icon.PHONE | Telefoon | Phone |
| energy.own.icon.BOOK | Boek | Book |
| energy.own.icon.MUSIC | Muziek | Music |
| energy.own.icon.PLANT | Plant | Plant |
| energy.own.icon.FOOD | Eten | Food |
| energy.own.icon.SPORT | Sport | Sport |
| energy.own.icon.CALENDAR | Afspraak | Appointment |
| energy.own.icon.STAR | Ster | Star |
| energy.own.saveLog | Opslaan en vastleggen | Save and log |
| energy.own.after | Daarna staat {name} tussen je activiteiten. | Then {name} is among your activities. |
| energy.own.delete.note | Wat je al vastlegde, blijft bewaard. | What you already logged stays saved. |
| energy.own.error.name | Geef de activiteit een naam. | Give the activity a name. |
| energy.own.error.exists | Die naam heb je al. | You already have that name. |
| energy.own.error.icon | Kies een plaatje. | Pick a picture. |
| energy.own.listTitle | Eigen activiteiten | Own activities |
| energy.own.count | {n} van 5 | {n} of 5 |
| energy.own.limitHere | Je hebt 5 eigen activiteiten. Haal er een weg om een nieuwe te maken. | You have 5 own activities. Remove one to make a new one. |
| energy.moment.time | Hoe laat? | What time? |
| energy.moment.duration | Hoe lang? | How long? |
| energy.moment.duration.none | Weet ik niet | Not sure |
| energy.moment.delete.note | Daarna kun je het nog 10 seconden ongedaan maken. | You can still undo it for 10 seconds. |
| energy.moment.deleted | Verwijderd: {category}. | Deleted: {category}. |
| energy.moment.error.time | Kies een tijd van vandaag of gisteren, niet later dan nu. | Pick a time today or yesterday, not later than now. |

#### 12.9 Amendment (designer, plan E7, 2026-12-06): the check
| key | NL | EN |
|---|---|---|
| energy.check.askYesterday | Hoe moe voelde je je gisteren? | How tired did you feel yesterday? |
| energy.check.overLimitYesterday | Ging je gisteren over je grens? | Did you go over your limit yesterday? |
| energy.check.yes | Ja | Yes |
| energy.check.no | Nee | No |
| energy.check.answer | Gevoel vandaag: {feeling} | Feeling today: {feeling} |
| energy.check.answerYesterday | Gevoel gisteren: {feeling} | Feeling yesterday: {feeling} |
| energy.check.answer.overYes | Over je grens: ja | Over your limit: yes |
| energy.check.answer.overNo | Over je grens: nee | Over your limit: no |
| energy.check.change | Aanpassen | Change |
| energy.check.failed | Niet opgeslagen. Probeer het opnieuw. | Not saved. Try again. |

#### 12.10 Amendment (designer, plan E7, 2026-12-06): consent, medication, Instellingen › Energie
The consent labels sit beside the fixed `energie-1` texts of §12.2; they change no consent text, so no new version.

| key | NL | EN |
|---|---|---|
| energy.consent.h.medical | Geen medisch hulpmiddel | Not a medical device |
| energy.consent.h.what | Wat we bewaren | What we store |
| energy.consent.h.where | Waar het staat | Where it is kept |
| energy.consent.h.none | Wie het krijgt | Who gets it |
| energy.consent.h.stop | Stoppen | Stopping |
| energy.consent.changed | De afspraken zijn net veranderd. Lees ze opnieuw. | The terms have just changed. Read them again. |
| energy.consent.row | Afspraken | Terms |
| energy.consent.row.value | akkoord op {date} | agreed on {date} |
| energy.med.why | Zo'n middel verandert je hartslag. Dan zeggen je rusthartslag en HRV minder over je energie. | Such a medicine changes your heart rate. Then your resting heart rate and HRV say less about your energy. |
| energy.med.unsure | Weet ik niet | I don't know |
| energy.med.unsure.note | Vraag het je huisarts of apotheek. Je kunt het later invullen in Instellingen › Energie. | Ask your GP or pharmacist. You can fill it in later in Settings › Energy. |
| energy.med.label | Middel dat je hartslag verandert | Medicine that changes your heart rate |
| energy.med.none | Niet ingevuld | Not answered |
| energy.med.settingsNote | Bij ja tellen je rusthartslag en HRV op de Energie-schermen niet mee. | If yes, your resting heart rate and HRV don't count on the Energy screens. |
| energy.settings.pushGroup | Melding bij lage energie | Low-energy notification |
| energy.settings.push.sub | Een melding als je energie onder jouw grens zakt. Hooguit één keer per dag, nooit in de nacht. | A notification when your energy drops below your limit. At most once a day, not at night. |
| energy.push.setup | Meldingen aanzetten op dit apparaat | Turn on notifications on this device |
| energy.limit.title | Jouw grens | Your limit |
| energy.limit.sub | Op de grafiek zie je die als stippellijn. | On the chart it shows as a dashed line. |
| energy.limit.lower | Lager | Lower |
| energy.limit.higher | Hoger | Higher |
| energy.limit.edge | Kies tussen 5 en 60. | Choose between 5 and 60. |
| energy.wipe.failed | Niet gewist. Probeer het opnieuw. | Not deleted. Try again. |

#### 12.11 Amendment (designer, plan E7, 2026-12-06): functions, display, notifications
`notify.type.energyLow.sub` joins ADR 0031 §9 like the §12.5 rows.

| key | NL | EN |
|---|---|---|
| fn.energy.start.sub | Je ziet Energie als eerste als je de app opent. | You see Energy first when you open the app. |
| fn.hidden.energy | Energie staat uit. Aanzetten kan in Instellingen › Functies. | Energy is off. You can turn it on in Settings › Functions. |
| display.value.large | Grote letters | Large text |
| display.value.normal | Gewoon | Standard |
| display.start.sub | Welk scherm je ziet als je de app opent. | Which screen you see when you open the app. |
| display.start.needsEnergy | Zet Energie aan in Functies om met Energie te beginnen. | Turn on Energy in Functions to start with Energy. |
| display.failed | Niet opgeslagen. Probeer het opnieuw. | Not saved. Try again. |
| notify.type.energyLow.sub | Als je energie onder jouw grens zakt. Hooguit één keer per dag. | When your energy drops below your limit. At most once a day. |

#### 12.12 Amendment (designer, plan E7, 2026-12-06): insights (no word of cause, EB7)
`{item}` in the `energy.patterns.*` and `energy.effect.item.*` sentences is the in-sentence form `energy.item.*` (an
own category: its name as typed; a journal item: its existing ADR 0010 sentence name). Row labels use `energy.cat.*`,
the own name, or `energy.item.label.*`.

| key | NL | EN |
|---|---|---|
| energy.outlook.title | Vanochtend | This morning |
| energy.outlook.sig.SLEEP | Slaap | Sleep |
| energy.outlook.sig.HRV | HRV | HRV |
| energy.outlook.sig.RESTING_HR | Rusthartslag | Resting heart rate |
| energy.outlook.sig.BODY_BATTERY_AT_WAKE | Energie bij opstaan | Energy at waking |
| energy.outlook.cmp.BELOW | lager | lower |
| energy.outlook.cmp.WITHIN | zoals gewoon | as usual |
| energy.outlook.cmp.ABOVE | hoger | higher |
| energy.outlook.cmp.none | nog geen meting | no reading yet |
| energy.outlook.cmp.excluded | telt niet mee | doesn't count |
| energy.outlook.basis | Vergeleken met je eigen laatste 4 weken. | Compared with your own last 4 weeks. |
| energy.outlook.likeToday.none | Nog te weinig ochtenden zoals deze om iets over de dag te zeggen. | Too few mornings like this one yet to say anything about the day. |
| energy.effect.title | Je energie rond dit moment | Your energy around this moment |
| energy.effect.moment.noUsual | Van {before} naar {after}. | From {before} to {after}. |
| energy.effect.usual.lower | {n} omlaag | {n} down |
| energy.effect.usual.higher | {n} omhoog | {n} up |
| energy.effect.usual.same | gelijk | unchanged |
| energy.effect.extra.more | Daarna was je energie {n} lager dan gewoon. | Afterwards your energy was {n} lower than usual. |
| energy.effect.extra.less | Daarna was je energie {n} hoger dan gewoon. | Afterwards your energy was {n} higher than usual. |
| energy.effect.extra.same | Je energie ging zoals gewoon. | Your energy went as usual. |
| energy.effect.item.same | Na {item} was je energie gemiddeld zoals gewoon rond die tijd ({k} keer). | After {item} your energy was on average as usual for that time ({k} times). |
| energy.patterns.since | In de afgelopen 8 weken legde je op {n} dagen iets vast. | In the last 8 weeks you logged something on {n} days. |
| energy.patterns.cards.title | Wat vaak samen voorkomt | What often goes together |
| energy.patterns.count | {with} dagen met, {without} dagen zonder. | {with} days with, {without} days without. |
| energy.patterns.FATIGUE_NEXT.WORSE | De dag na {item} was je meestal meer moe. | The day after {item} you were usually more tired. |
| energy.patterns.FATIGUE_NEXT.BETTER | De dag na {item} was je meestal minder moe. | The day after {item} you were usually less tired. |
| energy.patterns.BB_WAKE_NEXT.WORSE | De ochtend na {item} was je energie bij opstaan meestal lager. | The morning after {item} your energy at waking was usually lower. |
| energy.patterns.BB_WAKE_NEXT.BETTER | De ochtend na {item} was je energie bij opstaan meestal hoger. | The morning after {item} your energy at waking was usually higher. |
| energy.patterns.OVER_LIMIT_NEXT.WORSE | De dag na {item} ging je vaker over je grens. | The day after {item} you went over your limit more often. |
| energy.patterns.OVER_LIMIT_NEXT.BETTER | De dag na {item} ging je minder vaak over je grens. | The day after {item} you went over your limit less often. |
| energy.patterns.LOWEST_SAME.WORSE | Op dagen met {item} zakte je energie meestal verder. | On days with {item} your energy usually dropped further. |
| energy.patterns.LOWEST_SAME.BETTER | Op dagen met {item} zakte je energie meestal minder ver. | On days with {item} your energy usually dropped less far. |
| energy.patterns.FATIGUE_SAME.WORSE | Op dagen met {item} was je meestal meer moe. | On days with {item} you were usually more tired. |
| energy.patterns.FATIGUE_SAME.BETTER | Op dagen met {item} was je meestal minder moe. | On days with {item} you were usually less tired. |
| energy.patterns.empty | Nog geen samenhang te zien. Leg vast wat je doet en vul in hoe moe je bent. | No links to see yet. Log what you do and say how tired you are. |
| energy.patterns.effects.title | Na je momenten | After your moments |
| energy.patterns.progress.title | Nog niet genoeg dagen voor een samenhang | Not enough days yet for a link |
| energy.patterns.progress.row | {n} van 5 | {n} of 5 |
| energy.patterns.how | Een samenhang verschijnt als iets op minstens 5 dagen wel en 5 dagen niet gebeurde. | A link appears once something happened on at least 5 days and did not happen on 5 others. |
| energy.item.VISIT | bezoek | a visit |
| energy.item.GROCERIES | boodschappen | groceries |
| energy.item.THERAPY | therapie | therapy |
| energy.item.NAP | een dutje | a nap |
| energy.item.REST | rust | rest |
| energy.item.SCREEN | schermtijd | screen time |
| energy.item.GARMIN_NAP | een dutje volgens Garmin | a nap according to Garmin |
| energy.item.GARMIN_RELAX | een rustig moment volgens Garmin | a calm moment according to Garmin |
| energy.item.GARMIN_STRESS | veel stress volgens Garmin | a lot of stress according to Garmin |
| energy.item.WORKOUT | een training | a workout |
| energy.item.label.GARMIN_NAP | Dutje (Garmin) | Nap (Garmin) |
| energy.item.label.GARMIN_RELAX | Rustig moment (Garmin) | Calm moment (Garmin) |
| energy.item.label.GARMIN_STRESS | Stress (Garmin) | Stress (Garmin) |
| energy.item.label.WORKOUT | Training | Workout |

### 13. Success measures (wish "Wanneer is het geslaagd?")
| Measure | Measured or asked |
|---|---|
| Opens the app daily | **Not measured** (no open tracking, no analytics). Proxy the app has anyway: days with a log or a check. |
| Logs ≥ 4 days a week | **Measured** from his own rows: logging days (§10.2), shown to him only on the patterns page (`loggingDays`, with the progress lines); the admin cannot see it (ADR 0019). |
| Names a pattern after 4-6 weeks | **Asked** (the owner talks with the person); the patterns page (§10.2) and the moment effects (§10.3) offer candidates, they do not decide. |
| Fewer "over my limit" days, own estimate | **Asked daily** if Q5 is yes (`over_limit`), then counted per week; otherwise asked by the owner. |

### 14. Amendments to other ADRs (appended as dated amendments on acceptance)
- **ADR 0001** A3: the energy pull (§3.5) on the light tick; `chunks` on the Body Battery report (§3.1).
- **ADR 0004**: Body Battery points are denser from the deploy on (§3.2); at-wake rule unchanged.
- **ADR 0005**: `daily_progress.body_battery_latest` (V49) is part of the snapshot equality.
- **ADR 0019** U22: five new user tables (EB6).
- **ADR 0028**: Energie is web-first (§11.1).
- **ADR 0031** §12: T6 `ENERGY_LOW`, priority T6 first, `types.energyLow`, the never-list additions (§2.4), §9 rows (§12.5).
- **ADR 0033**: the fourth switch (§1.1, §1.4), I3 reads "the full-run plan never reads a switch; the light tick's
  cadence for Energie users does (ADR 0034 §3.5)", `onCountAll` + `settings.functions.valueAll` "van 5", the Welkom
  large-text row, tab rules.
- **ADR 0008 / 0010**: the effect engine gains Energie items and metrics through a new caller (§10.2); its own cards,
  rules and tests are unchanged. ADR 0010 §5's event thresholds are reused for the Garmin items.

### 15. Lead rulings on the design (E7, 2026-12-06; source `docs/design/energy/proposal.md` §13)
The design in `docs/design/energy/` is accepted as the build spec for E8a, E8b, E10 and E11. Rulings on its questions:
- **D1 Large-text tokens (refines §1.5).** Under `data-display="large"` also: `--fs-subhead` 19, `--fs-tab` 16 (new; the tab
  label stops being a fixed 11 px), `--fs-takeaway` 21, `--fs-chart` 14 (new). Fixed px line heights become unitless
  ratios, and the shared 44 px `min-height` rules use `var(--tap-min)`. Still tokens and units only, no layout change. E8a
  confirms each fix with screenshots at 390 px with large text. Vandaag's fold budget is not kept with large text
  (accepted).
- **D2** Greyed rows (§2.2) use `--ink-2` plus the dropped comparison word and the note, not `--ink-3`: `--ink-3` misses
  the 7:1 contrast of §11.2.
- **D3** An answered check stays as one compact line with "Aanpassen". **D4** From E9 the Energie settings are a door
  row at the bottom, not a second gear in the header. **D5** No Garmin event strip under the chart (`garminEvents`
  stays in the contract for the analysis). **D6** `energy.side` is not drawn.
- **D7 Word: "Rusthartslag"**, as the glossary (`docs/design/glossary-nl.md:12`) and the rest of the app say. The §12
  rows are amended. The mocks still say "Rustpols"; the rows win. The rows block is titled "Cijfers van vandaag" (the
  §12.7+ row).
- **D8** The medication step gets a third answer, "Weet ik niet", which stores `null` (treated as no, §2.2).
  **D9** The sentence "Onder jouw grens van {n}." in block 1 is accepted. **D10** Tile labels are 22 px at 390 with large text.
- **D11 The `gc-display` cookie (E2 review, refines §1.3, §1.5).**
  - The value is two characters: character 1 is large text (`1`/`0`), character 2 the EFFECTIVE start screen (`1` = ENERGY,
    `0` = TODAY), e.g. `10`. A missing or malformed value reads as `00`. Since §17 (V5-2), two more characters follow,
    the mode `S`/`D`/`L` and the accent `V`/`F`/`P` (e.g. `10DV`). A 2-character value reads them as `S` and `V`.
  - Flags `Path=/; Max-Age=31536000; SameSite=Lax`, not HttpOnly (as `gc-fn`).
  - The server writes it on every 200 of `GET/PUT /api/display`, `PUT /api/functions/energy` and `DELETE /api/energy`,
    never on a 4xx. Source: `DisplayCookie` in `backend/app/.../web/EnergyResponse.kt`.
  - The web client calls `GET /api/display` after login and on app load (so a new device or a second account gets the
    right value), and clears `gc-display` on logout.
- **D12 T6 rulings (E6 review, 2026-12-07; refine §7 and §2.3).**
  - *Quiet end:* "after quiet end" means after the most recent end of quiet hours before `now`, and never before
    today's local midnight. For a daytime window such as 13:00-15:00, a morning before 13:00 counts.
  - *Wipe and the ledger:* the wipe deletes `ENERGY_LOW` ledger rows of earlier dates and keeps the row of today's local
    date. That row is pacing, not health data, so EB1 "never two T6 on one local date", the daily cap and the 60-minute
    gap still hold after a wipe and a new consent on the same day.
  - *PUT compatibility (amends ADR 0031 A1 "every value is required"):* `types.energyLow` is optional on
    `PUT /api/notifications/settings`; when it is absent, the stored value is kept (older clients).
  - *Never-list (§2.4):* it gains the medication words, the tiredness words of the check scale, "over je grens", and the
    category labels, except `REST` "Rust"/"Rest": the §12.5 T6 body says "Rust even" on purpose.
- **D13 Chart lines (E8b, 2026-12-07; design §3).** For `source: GARMIN` the line breaks at a gap over 60 minutes. For
  `MIXED` the Garmin night part (the points before the first own sample) is connected whatever its spacing, and
  breaks over 60 minutes apply only from the first own sample on. *Contract addition (E8b review):*
  `curve.firstOwnAt` (ISO instant, nullable) is the time of the first own sample in the line. It is null for
  `source: GARMIN` or when the line has no own point. Clients use it to find the boundary and never guess it. This is
  additive: old clients ignore it.
- **D14 Word for a failed edit (E8b review).** §12.3 gains `energy.saveFailed` "Niet opgeslagen." / "Not saved.". It is
  used for a failed delete, undo, move or own-activity save. `energy.log.failed` stays for a failed tap.
- **D15 Insight rulings (E9 review, 2026-12-07; refine §10).**
  - *Moment effect (§10.3):* "between the same two local times" means the local times of the actual `before` and
    `after` points. `usualDelta` is the person's usual change between exactly those two times, so a constant daily drain
    gives `extra` 0.
  - *The day's lowest (§10.1 `likeToday`, §10.2 LOWEST_SAME):* the minimum inside 08:00-20:00 local, and only on days
    with the coverage rule of §10.2. `likeToday` uses the same rule.
  - *Cards:* `cards` lists only CLEAR cards, the ones with a WORSE or BETTER word. SMALL results are not shown; the
    person sees no link the data does not carry.
  - *Progress:* `sampleSize` in `progress` (shown as "{n} van 5") is the number of logging days WITH the item. An item
    shows from its first logged day, so the list is never empty once something is logged. The card threshold stays
    5/5 observations.
  - *Journal base (EB7):* WITH/WITHOUT come from the logging days plus the journal dates from the first journal entry
    inside the 56-day window. EB7's "subsets of the logging days" reads "of the base days" accordingly.
  - *Outlook signals:* `cmp` is null while the outlook is not READY.
  - *`since`:* the first logging day ever, not the first day inside the window. `loggingDays` stays the count inside
    the 56 days.
  - *Patterns item name:* an item of kind `OWN` in `GET /api/energy/patterns` (cards, progress, momentEffects) carries
    `"name": "<the own category's name>"`, archived categories included, so an archived own category keeps its card
    (§10.2) and the web names it without a second request. For every other kind `name` is null.
- **D16 Effect words both ways (E10, 2026-12-07).** `energy.effect.extra.*` and `energy.effect.item.*` say "lager/hoger
  dan gewoon" instead of "zakte meer/minder", so a recharge (a nap) reads right. `.more` = `extra` < 0 (lower than
  usual), `.less` = `extra` > 0 (higher). No word of cause (EB7).
- **D17 E10 design review (2026-12-07).**
  - Words: `energy.patterns.progress.title` "Nog niet genoeg dagen voor een samenhang", `energy.patterns.effects.title`
    "Na je momenten", `energy.effect.usual.*` "{n} omlaag/omhoog", `energy.settings.push.sub` "nooit in de nacht" (no
    no-break space).
  - Icons: OWN, JOURNAL and GARMIN_STRESS pattern items draw no icon (the label alone) until the backend sends the own
    category's `icon` (deferred).
  - Block 1 shows no outlook LEARNING/WAITING line while `usual.valid` is false: one "still learning" counter at a time.
- **D18 App (E11a review, 2026-12-07).**
  - The app's Instellingen root shows an "Energie" row while Energie is on. It is the app's way in to
    Instellingen › Energie; the web reaches it from the Energie screen's door.
  - The app has no cookie: "launch" means that the first `/api/display` answer after login opens the Energie tab once,
    unless the person already chose a tab.
  - The app cannot subscribe to Web Push. The low-energy switch is still editable there (it is the same stored value as
    on Meldingen), with `notify.app.hint` under it.
- **Behaviour.** "Opslaan en vastleggen" on the own-activity form creates the category and logs it now (two calls: the
  POST, then the PUT moment). Deleting a moment gets the same 10-second undo as logging. The undo verb disappears after
  10 s, but the line stays.

### 16. Amendment (lead, 2026-12-07): ADR 0035 Lichaam, Gevoel, Hoofd replaces the daily check
ADR 0035 (Accepted 2026-12-07) is the contract; this section only points at it (ADR 0035 §10).
- **§2.1:** the current consent version is `energie-2`; its "what" text is ADR 0035 `battery.consent.what`. Every client
  posts its own built-in version, never the server's (ADR 0035 §7.9 B7).
- **§2.3:** the wipe also deletes `energy_battery_answer` and `energy_battery_day`; the confirm text is `battery.wipe.what`.
  Every Energie write takes the person's write lock before it reads the consent (ADR 0035 BT2 review), so a write queued
  behind a wipe answers 409 and leaves nothing.
- **§2.4 / D12:** the never-list gains the answer words and the part names of ADR 0035 §7.1.
- **§5:** replaced by ADR 0035 §1-§3. `fatigue_check` is read-only: no new rows; old rows stay, show on their dates
  (`battery.old.answer`) and are deleted only by the wipe or the account cascade.
- **§6.4:** block 4 is the "Lichaam, gevoel en hoofd" card (ADR 0035 §2.5, §3).
- **§8:** EB3, EB5, EB6, EB7 extended as ADR 0035 §8; EB9-EB11 added there.
- **§9:** `PUT/DELETE /api/energy/check/{date}` answer `410 CHECK_RETIRED`; `PUT /api/energy/batteries/{date}` is new; the
  day response gains `batteries`; `headline.metric` gains six values.
- **§10.2:** metrics and logging days as ADR 0035 §6.
- **§12:** these rows are no longer drawn by new clients and stay for the app before BT5 (never deleted):
  `energy.check.ask`, `energy.check.askYesterday`, `energy.check.answer`, `energy.check.answerYesterday`,
  `energy.check.change`, `energy.check.failed`, `energy.side`, `energy.consent.what`, `energy.wipe.what`,
  `energy.noGarmin`, `energy.patterns.empty`. `energy.check.1`-`5` stay in use (old days).
- **§13:** "days with a log or a check" counts battery days.

### 17. Amendment (lead, 2026-12-08): colour mode and accent in `user_display` (design v5 "Floodlight", batch V5-2)
Source: `docs/design/v5/system.md` §3. Owner decisions:
- 2026-12-07: the mode follows the phone by default; Flare and Pulse ship;
- 2026-12-08: V5-2 goes ahead.

Two more per-user display settings, server-side like `large_text`, so they follow the person to every device
(settings parity).
- **Schema:** one NEW migration, numbered the next free `V<n>` on main at merge (never editing V50):
  - `ALTER TABLE user_display ADD COLUMN colour_mode text NOT NULL DEFAULT 'SYSTEM' CHECK (colour_mode IN ('SYSTEM',
    'DARK', 'LIGHT'))`;
  - `ADD COLUMN accent text NOT NULL DEFAULT 'VOLT' CHECK (accent IN ('VOLT', 'FLARE', 'PULSE'))`.

  No row still means the defaults. These are display settings, not health data: they are kept with the account and
  deleted only with it (as `large_text`, §2.3).
- **REST:**
  - `GET /api/display` gains `"colourMode": "SYSTEM"` and `"accent": "VOLT"`.
  - `PUT /api/display` takes both (absent key = keep), and an unknown value gives `400 DISPLAY_INVALID`.
  - No other change; old clients ignore the keys.
- **Cookie `gc-display` (web, no flash):** the value grows from 2 to 4 characters.
  - Character 3 is the mode: `S` / `D` / `L`.
  - Character 4 is the accent: `V` / `F` / `P`.
  - A 2-character, missing or malformed value reads the missing characters as `S` and `V`.
  - The server writes it where it does today.
- **Web:** the server renders `<html data-mode="dark|light">` (absent for SYSTEM; `prefers-color-scheme` decides) and
  `data-theme="flare|pulse"` (absent for VOLT) from the cookie. `theme-color` follows the effective mode. Tokens are as
  in v5 §3.
- **App:**
  - `GcTheme(mode, accent, highContrast)`, where `highContrast` = system Increase Contrast or `largeText` (as §5 of
    the decision);
  - the last known values are cached on the device where the language setting is, so the start screen does not
    flash; they are refreshed from `GET /api/display` as `largeText` is;
  - the SwiftUI shell sets the colour scheme from the mode (SYSTEM = follow the phone) and `.tint(accentText)` for
    Flare and Pulse.
- **Settings UI:** Instellingen › Weergave on both clients gets two rows.
  - "Licht of donker" is a 3-choice control with `display.mode.sub` under it. Each label stays on one line at 393 pt
    (lead 2026-12-08, design review: "Zoals je apparaat" wrapped, so it became "Automatisch").
  - `theme-color` (web) follows a mode tap at once, as the attributes do.
  - "Kleur" shows three swatch radios with their names, each swatch drawn in that theme's accent for the current
    mode.
  - A change applies at once, with no restart.
- **Words** (both clients verbatim plus the parity test):

| Key | NL | EN |
|---|---|---|
| display.mode | Licht of donker | Light or dark |
| display.mode.system | Automatisch | Automatic |
| display.mode.sub | Automatisch volgt de instelling van je telefoon of computer. | Automatic follows your phone's or computer's setting. |
| display.mode.dark | Donker | Dark |
| display.mode.light | Licht | Light |
| display.accent | Kleur | Colour |
| display.accent.sub | Alleen knoppen en tabs; de kleuren van je dag en je cijfers blijven gelijk. | Buttons and tabs only; the colours of your day and your numbers stay the same. |
| display.accent.volt | Volt | Volt |
| display.accent.flare | Flare | Flare |
| display.accent.pulse | Pulse | Pulse |

## Consequences
- Every user's Body Battery curve gets finer after one deploy if `chunks` works; the owner's shape-log line answers the
  feasibility question. If it does not, own samples give a 15-minute line for Energie users from the day they start.
- Up to 136 extra Garmin requests a day per Energie user (two users expected).
- Four migrations (V49-V52), a new core area `core/energy/` (curve, day, outlook, patterns, moment effects), a web route
  `/energie` with one sub-page, a new settings group Weergave. The insights add no table and no Garmin call.
- The native app lags the web by three batches for Energie (E11 after the insights).
- Body Battery is never live: watch → Garmin Connect app → our pull. The screen and the push say "rond" and show the age.
- The insights are only as good as the logging: a weekly activity needs about 5-6 weeks of logging 4 days a week before
  its card shows. The outlook needs 14 nights of baseline (a new user's 180-day backfill gives that on day one).

## Rejected
- **The journal (ADR 0010) for the log:** one row per day and item cannot hold two visits or a marker time (§4.1).
- **`morning_checkin.energy` for the fatigue check:** opposite direction, feeds the day call, requires soreness (§5.1).
- **A new light call type next to the snapshot:** the snapshot already fetches today's summary; a second summary call
  would double the requests for the same data.
- **v1 `/usersummary/daily` for `lastSyncTimestampGMT`:** a new endpoint for a better age; only if the "rond" age proves
  misleading in use (an observed need, then an amendment).
- **Population norms or Garmin's level bands as words:** L3.
- **Pushing on every drop, or on waking low:** noise; the person already sees it (§7.2-7.3).
- **A recovery score number (0-100) for the outlook:** a number invites comparison with others' scales (Whoop's,
  Garmin's); three words against his own normal say the same without a fake scale (§10.1).
- **Weights for the outlook signals:** equal weights; any other weights would be a population-derived choice.
- **A push for the morning outlook or the check:** not asked; calm first (L5). Can be added later as a type.

## Open questions for the owner
Each has a default the lead applies tonight; the owner may overrule it later. **None blocks a batch.** Where a later
change touches built work, the batch it would touch is named.
- **Q1 Six tabs.** With Energie, Eten and Week all on, the iPhone has room for five. Default: Week leaves the compact tab
  bar and is reached from Vandaag's "Gepland" row (the first Energie users have Week off). Touches E8a/E11 (client rule only).
- **Q2 Kracht.** Decision 2 says the person switches "Kracht" off, but Kracht has no switch (ADR 0033 §3.1); it shows on
  Vandaag only with open strength advice (`frontend/components/status/TodayView.tsx:113-117`), which an Energie user
  rarely has. Default:
  no switch. A switch later is a small separate batch.
- **Q3 The level on the lock screen.** Default: T6 always says the time, and the level only with "details" on (ADR 0031
  §5: lock-screen safe by default). Touches E6 (one template choice).
- **Q4 Admin access sentence in the consent.** Default: keep "De beheerder van de server kan er technisch bij" (honest
  consent; the owner runs the server and the database). Removing it later is consent version `energie-2`, which asks
  everyone again (§2.1).
- **Q5 Daily "Ging je vandaag over je grens?"** Default: yes, optional, one tap, in the check (the wish's success measure
  and the `OVER_LIMIT_NEXT` metric). Built in E4/E8b; turning it off later hides the line and the metric.
- **Q6 The `REST` (Rust) category** next to the wish's five. Default: yes (§4.3). Removing it later archives it.
- **Q7 Medication only on the Energie screens.** Default: yes; Vandaag's readiness compares with his own baselines
  already, so a stable lower heart rate is his normal.
