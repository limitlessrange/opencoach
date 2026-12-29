# Standards for Food log

---

## backend/kotlin-style

# Kotlin Style

- Constructor injection; `private val` dependencies; no field injection, no `lateinit` in production code.
- Immutable `data class`es; state transitions return copies (`state.covering(range, now)`).
- Nullable = "Garmin did not report it". Never `!!`; use `checkNotNull` with a message for real invariants.
- Errors: sealed exception hierarchies at module edges (`GarminApiException` in the client,
  `GarminSourceException` at the core port). Translate at the adapter, never leak client exceptions into core.
- `allWarningsAsErrors = true`. Fix warnings, don't suppress them.
- KDoc explains *why*, not what. No commented-out code.
- Small functions; a `when` over a sealed type/enum beats a class hierarchy for simple dispatch.

---

## backend/rest-api

# REST API

- All endpoints under `/api`; each endpoint's contract (example payload + nullability) lives in the ADR that introduced
  it (ADR 0001 §6 covers Level 1 only). Update the ADR, the controller and `frontend/lib/api.ts` together.
- In that contract every derived field (status, strength, a verdict such as `recoveredBy`) names its exact inputs and
  sample rule, and every field read from a nullable column is `null` in an example or has its fallback stated
  (retro 008: I11, I12).
- JSON field names are camelCase; dates ISO-8601 (`2026-11-18`, `2026-11-18T07:30:00Z`).
- Errors are RFC 9457 `ProblemDetail` (`application/problem+json`); never stack traces or secrets.
- Validate query params (`limit` 1..366) and return 400 ProblemDetail on violation.
- Long work (sync) is asynchronous: `POST /api/sync` -> 202/409/503, poll `/api/sync/status`.
- Controllers are thin: map request -> port/service call -> response DTO.

---

## backend/time-and-clock

# Time and Clock

- Inject `java.time.Clock` (one `Clock` bean in `app`). Never call `Instant.now()` / `LocalDate.now()` without it.
- Garmin calendar dates (`calendarDate`) are local dates of the watch's zone: "today" =
  `LocalDate.now(clock.withZone(settings.zone))`, zone from `garmincoach.sync.zone`.
- Persist instants as `timestamptz`, local wall-clock times (`startTimeLocal`) as `timestamp`, days as `date`.
- `startTimeGMT` from Garmin is `yyyy-MM-dd HH:mm:ss` in UTC; parse it as UTC.
- Tests use `Clock.fixed(...)` or a mutable test clock; never sleep.

---

## database/migrations

# Migrations

- Flyway, `backend/app/src/main/resources/db/migration/V<n>__<snake_description>.sql`.
- Never edit an applied migration; add a new one. Every schema change ships with a Testcontainers test.
- snake_case names; `timestamptz` for instants; `date` for Garmin calendar days; `CHECK` constraints for enums.
- Natural keys from Garmin are primary keys (`calendar_date`, `(calendar_date, sport)`, `activity_id`).
- Multi-user (ADR 0019): every data table has `user_id bigint NOT NULL REFERENCES app_user(id) ON DELETE CASCADE`, which
  leads its primary/unique keys and indexes, and is covered by one RLS policy
  `user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint`. Exempt only `app_user`, `auth_session`,
  `flyway_schema_history` (a schema test enforces it). Every SQL string in `app/persistence` names `user_id` itself
  (a hygiene test enforces it); RLS is the second layer. New table = user_id + policy + grants in the same migration.
  App connections run as `garmincoach_app` (set by the pool hook); test setup and inspection SQL uses the owner connection.
  One Garmin key per user, never shared (ToS risk accepted by the user, ADR 0019 section 0).

---

## database/raw-plus-parsed

# Raw + Parsed Storage and Idempotent Upserts

Every Garmin record = parsed columns + the untouched JSON fragment + `synced_at`:

```sql
raw        jsonb       NOT NULL,   -- exactly what Garmin returned for this record
synced_at  timestamptz NOT NULL
```

Writes are upserts on the natural key, batched:

```sql
INSERT INTO sleep (calendar_date, ..., raw, synced_at)
VALUES (:date, ..., CAST(:raw AS jsonb), :syncedAt)
ON CONFLICT (calendar_date) DO UPDATE SET ... = EXCLUDED...., raw = EXCLUDED.raw, synced_at = EXCLUDED.synced_at
```

- Re-syncing must be a no-op apart from refreshed values: that is what makes sync idempotent and resumable.
- Only parse columns a feature needs; new needs can backfill columns from `raw` in a migration, no re-fetch.
- Activity upserts must not reset enrichment state (`detail_*`, `file_*`).
- Plain SQL via `NamedParameterJdbcTemplate`/`JdbcClient` in `app/persistence`; no JPA. Nullable ints via
  `rs.getObject(col, Integer::class.java)` (helpers in `ResultSetExtensions.kt`), never `getInt` (null -> 0).

---

## garmin/adding-an-endpoint

# Adding a Garmin Endpoint or Stream

DTOs are generated from Garmin's spec (ADR 0003). Never hand-write or edit a DTO.

1. Look up path, params, range limit and schema in `docs/garmin/personal-api-schemas.txt` (or the spec in
   `garmin-client/src/main/openapi/`).
2. `./gradlew :garmin-client:compileKotlin` generates the models; add a client method returning `Fetched<Model>`.
3. Fixture `garmin-client/src/test/resources/fixtures/<name>.json` (synthesized values) + entry in
   `FixtureContractTest` (must pass the effective spec) + client test. Copy it to `app/src/test/resources/garmin/`.
4. `core`: domain record (with `raw: RawJson`), `GarminDataSource` method, repository method, `SyncStream` entry with
   `kind` and `maxChunkDays` (documented limit, else conservative <= 31).
5. `app`: mapping in `GarminClientDataSource`, Flyway table (parsed + `raw` + `synced_at`, natural PK), upsert.
6. Tests at each level; extend `SyncEndToEndTest` stubs (`GarminStubs.FIXTURE_ENDPOINTS`).

Real data contradicts the spec? Only when OBSERVED: add the case to `spec-deviations.md` and the patch file, with a
fixture that fails the upstream spec and passes the effective one. Never preemptively. Never call the real API.
PER_DAY endpoints (1 request per day) use the short `perDayBackfillDays` window.

---

## garmin/sync-model

# Sync Model

- One `sync_state` row per `SyncStream`. Coverage is ONE contiguous interval `[oldest, newest]`.
- Plan per run (`SyncPlanner`, pure): incremental `[newest - overlapDays, today]` forward, then backfill from
  `oldest - 1` down to the window floor, newest chunk first. SNAPSHOT streams: once per run.
- Save state after every chunk (resumable). Never advance state for data that was not stored.
- `overlapDays >= 1` (the zone of "today" can differ from Garmin's calendar zone).
- Failures: `Unauthorized`/`RateLimited`/interruption abort the run (FAILED); anything else, including `Forbidden`
  (403 on a data request), fails one stream (run PARTIAL). Record the error on the stream; never swallow.
  Exception: on interruption write NO per-stream error, end the run FAILED "interrupted".
- Startup: `SyncService.failStaleRuns()` marks leftover RUNNING `sync_run` rows FAILED before the first run.
- Activities: page search per chunk, upsert summaries, then enrich pending (detail + FIT) up to a per-run limit.
  Paging uses the RAW element count (`ActivityPage.fetched`): offset += fetched, stop on an empty page.
  Detail and file each have `*_status` PENDING/DONE/UNAVAILABLE/FAILED + `*_attempts`. NotFound/Forbidden ->
  `UNAVAILABLE` (final); `Unavailable` or any other non-abort exception (bad ZIP/FIT) -> failed attempt, `FAILED`
  after `maxActivityEnrichmentAttempts`; then continue with the next activity. Never leave an item pending forever.
- One run at a time (lock in `SyncService`); runs execute on the single `syncExecutor` thread, never on request threads.
  Exception: `snapshotToday` (ADR 0005) runs on the scheduler thread as a lock holder: 1 request, `tryLock`, no
  `sync_run`/`sync_state` writes; skipped while a run holds the lock.

---

## garmin/spec-deviations

# Known Garmin Spec Deviations

We trust Garmin's published spec; DTOs are generated from it (ADR 0003). An entry is added ONLY for a deviation
observed in real responses, with evidence, implemented in exactly one place:
- field/response-specific: RFC 6902 op in `garmin-client/src/main/openapi/garmin-personal-api.deviations.json`
- spec-wide type: generator `typeMappings` in `garmin-client/build.gradle.kts`

Each entry needs a synthesized fixture that FAILS the upstream spec and PASSES the effective spec
(`FixtureContractTest`); that test must assert the violation names the deviating field. Mutation check: remove the
entry and confirm its test fails. Never copy real values into fixtures.

| ID | Endpoint / schema | Field | Spec | Garmin returns (observed 2026-11-18) | Mechanism |
|---|---|---|---|---|---|
| D1 | all | every `format: date-time` | with offset | local date-time without offset | `typeMappings DateTime=LocalDateTime` |
| D2 | `dailySleepSummariesByDate` / `DailySleepDTO` | `sleep{Start,End}Timestamp{GMT,Local}` | string date-time | integer epoch ms (180/180) | patch -> `integer int64` |
| D3 | `dailyHeartRate` / `DailyHeartRateDTO` | `calendarDate` | `ConnectDate` object | `"2026-11-18"` string | patch -> `string date` |
| D4 | `fitnessage/v2/{date}` | 200 body | array | single object | patch response schema; client reads one object |
| D5 | `dailyHeartRate` / `DailyHeartRateDTO` | `{start,end}Timestamp{GMT,Local}` | `ConnectTimestamp` object | date-time strings, no offset (2026-11-19, shape log) | patch -> `string date-time` |
| D6 | `dailyHeartRate` / `DailyHeartRateDTO` | `heartRateValues[][]` | `[[object]]` | `null` cells (minute without a reading) | patch `items.nullable` + `items.items.nullable` (outer one for Kotlin StrictNullChecks, see ADR) |
| D7 | `stats/stress/daily` / `MultiValueWellnessChartItemDTO` | `values{}` entries | `additionalProperties: number` | `null` entries (`highStressDuration`, `lowStressDuration`, `mediumStressDuration`; 2026-11-23, shape log) | patch `additionalProperties.nullable` -> `Map<String, BigDecimal?>`; null = not reported, stored as NULL |

Validation conventions (not deviations): JSON `null` counts as an absent property (optional fields are nullable);
fields not in the spec are ignored. Generator naming (not deviations, also in the patch file / build script): schema `UUID` -> `ConnectUuid` (patch `move`;
clashes with `java.util.UUID` used for `format: uuid` strings), `LocalTime` -> `ConnectLocalTime` (`modelNameMappings`).
Before registering a deviation, check the UPSTREAM property in the spec first: a value can look odd yet match the spec.

Evidence for a stream that never mapped (no raw row stored): the WARN "Cannot map <Type>; path: ...; shape: ..."
line from `garmin-client` (values-free shape, ADR 0003 §2a). Register only the fields the shape/error shows.
Watch (not patched, unobserved): `BodyBatteryDailyReportDTO.bodyBatteryValuesArray` has the same nested shape; a null cell
would fail clearly (`last_error` path `...bodyBatteryValuesArray->ArrayList[n]->ArrayList[i]` + WARN shape) -> same fix as D6.

Reading a shape line (WARN "Cannot map"): check every field type AND every `|null` / array element type against the spec
before patching, so one live run yields all deviations of that record (retro 004).

---

## garmin/http-failure-modes

# Garmin HTTP Failure Modes

Every Garmin-facing change names and tests these. Level 1's three must-fix bugs were all on this list.

| Situation | Client (`GarminApiException`) | Core (`GarminSourceException`) | Sync effect |
|---|---|---|---|
| 401 on data call | drop token, re-exchange, retry once | `Unauthorized` if it persists | abort run |
| 401/403 on token endpoint, no key | `Unauthorized` / `NoApiKey` | `Unauthorized` | abort run |
| 403 on a data call (per resource) | `Forbidden` | `Forbidden` | stream fails (PARTIAL) / activity item UNAVAILABLE |
| 404 | `NotFound` | `NotFound` | activity item UNAVAILABLE |
| 429 / 503 | back off (`Retry-After` seconds or HTTP-date), bounded | `RateLimited` when exhausted | abort run |
| Other 4xx/5xx, bad JSON/ZIP/FIT | `HttpStatus` / `InvalidResponse` | `Unavailable` | stream PARTIAL / item attempt++ -> FAILED |
| Connect/read stall | overall deadline (headers AND body) -> `Transport` | `Unavailable` | as above |
| Thread interrupt | `Interrupted`, flag re-set | `Interrupted` | abort run, no error on later streams |

- Per-item failures never block other items: enrichment counts attempts per activity (`detail_*`, `file_*` status).
- Paging advances on the RAW element count and ends on an empty page (Garmin may cap `limit`; adapters drop id-less
  records). A safety cap prevents endless paging.
- `HttpRequest.timeout` covers headers only: always use the client's `sendWithin` deadline.
- Tests: one WireMock or fake test per row that the change touches.

---

## global/module-boundaries

# Module Boundaries

Hexagonal. Allowed dependencies: `app -> core`, `app -> garmin-client`, `garmin-stub -> garmin-client` (models + FIT
SDK; tests also its `testFixtures`, the shared `ContractSpec` validator). Nothing else; nothing depends on `garmin-stub`.

| Module | May contain | Must not contain |
|---|---|---|
| `core` | domain model, ports (`core/port`), sync logic | Spring, JDBC, HTTP, Jackson, Garmin DTOs |
| `garmin-client` | HTTP, auth, generated DTOs (from the spec), FIT decoding | Spring, domain types, handwritten DTOs |
| `garmin-stub` | synthetic Garmin HTTP server (ADR 0006) | Spring, domain types, anything derived from real data |
| `app` | adapters: `garmin/`, `persistence/`, `web/`, `scheduling/`, `config/` | business rules |

- Garmin DTO -> domain mapping happens only in `app/garmin/GarminClientDataSource`.
- Web responses are web-package DTOs; never serialize core types directly (API contract != domain model).
- Reads for the API: `OverviewQueries`. Writes: repository ports. Don't mix.
- Needing to break a boundary is a design question: stop and write it down (ADR) instead.

---

## global/secrets

# Secrets

The Garmin Personal API key and bearer token are secrets.

- Sources: env `GARMIN_PERSONAL_API_KEY` (wins), else the key file `GARMIN_PERSONAL_API_KEY_FILE`, default
  `~/.config/garmin/connect-personal-api-key` (0600, dir 0700). Resolved lazily per token exchange.
- Per user (ADR 0019 U5): the owner (lowest user id) uses the file above and the env var; every other user
  `<parent of that file>/users/<id>/connect-personal-api-key` (positive Long id only), written by the same single writer
  with an empty env map. One client and token cache per user; a user's key is never used for another user's sync.
  Deleting a user removes their key dir. Tests resolve all of these under `build/no-garmin-key/`.
- One writer: `PUT /api/garmin/key` (ADR 0002) validates via token exchange, then writes the file atomically (temp file
  created 0600 in the same dir, fsync, ATOMIC_MOVE). `DELETE` removes it. Both refuse (409) when env-managed.
- Write-only: no endpoint returns the key or any part of it. Never in logs, exception messages, ProblemDetail, the DB,
  browser storage or the Next proxy logs. Validation errors never echo the value. Log the *source*, not the value.
- Token cache is in memory only; `invalidateToken()` after the key changes.
- `/api/**` is protected against CSRF and DNS rebinding: Host allowlist (all methods), Origin allowlist (mutations),
  JSON-only bodies, no CORS headers. Any change here needs an ADR.
- A security control (auth filter, bootstrap, user scope/RLS, password-change gate) is always registered and reads its
  typed `@ConfigurationProperties` flag; never gate it with `@ConditionalOnProperty`, which string-matches `"true"` while
  the binder also reads `1`/`yes`/`on` as true (retro 019: `enabled=1` served every `/api` endpoint without a session).
  Its test sets a non-canonical true value.
- Tests: fake keys and unsigned JWTs against WireMock; assert the key string never appears in responses or captured
  logs, including for a key the HTTP client itself rejects (e.g. containing U+200B); mutation-check the security
  filter. Never the real API.
- Agents never read, print or store a real key, even though the app now writes the file. Secret patterns in
  `.gitignore` get no `!` exceptions: rename the file instead (then grep for the old name).
- Mapping-failure logs carry a values-free JSON shape only (field names + types); never log Jackson's message for a
  Garmin record (it quotes values).
- Missing key is a normal state: the app starts, status reports `enabled=false` with the reason.

---

## frontend/api-layer

# Frontend API Layer

- Browser calls only same-origin `/api/*`; `app/api/[...path]/route.ts` proxies to `process.env.BACKEND_URL` at
  request time (not `rewrites()`: those are frozen at build time). The proxy passes back every response header a client
  reads (`content-type`, `set-cookie`, `retry-after`); an ADR that adds one names it, and `tests/proxy.test.ts` asserts
  it, because client tests stub `fetch` above the proxy (retro 019: Retry-After was dropped).
- `lib/api.ts` holds the fetch helpers and TypeScript types that mirror the ADR's REST contract exactly; change them
  together with the backend controller. Every field the ADR marks nullable is `| null` (never narrowed), every enum
  value is in its union. The contract fixtures have one payload per null or enum branch the ADR names (e.g.
  `typical: null`, `NOT_YET`, `zones: null`) and a test renders each. The brief's Acceptance lists these branches
  (retro 007: `typical` typed non-null, the fixture hid it, the detail page crashed).
- The UI renders what the backend derived (status, strength, headline metric, ranking) and never re-derives a backend
  rule; a sentence that needs a value the contract lacks is a contract question for the lead (retro 008:
  `lib/insights.ts` recomputed CLEAR and chose its own recovery metric).
- No data-fetching libraries (SWR/React Query) unless an ADR says so; plain `fetch` + state.
- Next.js 16 differs from older docs: check `frontend/AGENTS.md` / `node_modules/next/dist/docs/`.

---

## frontend/ui-states

# UI States and Formatting

- Every data view handles: loading, empty, error, backend unreachable (502 from the proxy).
- `null` from the API renders as an em dash (`DASH` in `lib/format.ts`), never `0`.
- Formatting only through `lib/format.ts` helpers (`formatHoursMinutes`, `formatDuration`, `formatNumber`, ...),
  each unit-tested.
- Plain CSS, light + dark via `prefers-color-scheme`; no UI library. A component's class prefix is unique across
  `frontend/**/*.css`: global CSS stays loaded after client navigation (retro 017: `st-` restyled settings).

Design: follow `docs/design/direction.md` and avoid `agent-os/standards/frontend/design-anti-patterns.md`; check layouts with
`tools/screenshot.mjs` (360/1440, light/dark).

---

## frontend/design-anti-patterns

# Design Anti-Patterns ("looks AI-generated")

Avoid at all costs. `ui-ux-designer` proposes entries (verbatim text, plus why it reads as generic) in its hand-back; the architect adds them at the retro.
The Level 1-2 UI shows most of these (screenshot 2026-11-19), so the first design deliverable removes them.

- Slate/near-black background with an orange/coral accent (our current palette).
- A uniform grid of identical rounded cards with thin borders; every section boxed the same way.
- Small UPPERCASE letter-spaced labels everywhere.
- Default system/Inter type with no typographic voice; no type scale.
- Every number the same size and weight; no clear first read.
- Generic sparklines in the accent colour, no reference line or labels.
- Page titles like "Daily dashboard" that describe the widget instead of speaking to the user.
- Emoji, decorative gradients, glow, glassmorphism.
- Pill badges for everything.
- Centred empty states with generic copy ("No data yet").
- Equal visual weight for everything; the morning question ("can I train hard today?") isn't answered first.
- Green/red "better/worse" colouring on every metric regardless of whether direction matters.

Added 2026-11-19 (design direction phase 1, `docs/design/direction.md`):
- Semantic colours (good/warn/bad/accent) reused as series colours, e.g. factor segments or sleep stages painted
  green/amber/orange. Generic because it is what a kit's palette offers. It also makes a series look like a verdict
  (HRV "green", REM "warning"). Use one ordered ramp and direct labels.
- A rainbow composite bar with a colour legend to explain a score. It is the default "breakdown" widget, and it
  forces legend lookups. Position, labels and "points of the possible" explain more.
- Today's partial running total plotted as the last point of a full-day trend line. Every morning it looks like a
  collapse. Charts that ignore what the data means are a sign of a template, not of a designed product.
- Rendering every field the API returns with the same prominence (value, delta, 7-day, 28-day, sub-score, weight,
  effective weight). Dumping the contract onto the page is the typical generated-UI move. Choose a first read and
  put the arithmetic behind disclosure.
- The same templated phrase on every metric ("· better than usual", "· worse than usual"). Repeated boilerplate reads
  as machine-made. Say the specific fact ("5.6 bpm above your 7-day average").
- A two-tone wordmark with the second half in the accent colour ("Garmin**Coach**"). It is the stock logo of
  generated landing pages.
- Tinted alert boxes for routine information (a green "OK" box, a coloured "last synced" box). Generic
  component-library output, and it dilutes the boxes that matter (errors).
- Loading shown as a lone "Loading…" line, or as the app-wide skeleton on a page with its own layout, that is then replaced by a page of a different height. It looks
  unconsidered and shifts the first read. Reserve the answer area at its final size.

Added 2026-11-19 (design phase 2, stub screenshots):
- Raw API enum codes shown as text ("STARTUP", "SUCCEEDED", "DAILY_SUMMARY", "strength_training"). They are
  UPPERCASE labels by the back door and read as a dumped contract. Map them to words.
- A rounded colour block with a heavy border on one edge only (e.g. a 3 px bottom line under 12 px corners). The
  curved edge reads as a drop shadow. Keep a single-edge rule straight: square that edge's corners.

Rule: every visual change names which of these it removes and must not introduce one. Check with
`tools/screenshot.mjs` at 360/1440 in light and dark.

Added 2026-11-20 (retro 007, Level 3 workout views):
- Chart labels as SVG `<text>` inside a viewBox that scales with its container: 7 px on a phone, poster-size at 3440.
  It is the chart-kit default and shows nobody looked at the chart at real widths. Put labels in HTML at a fixed
  type size.
- Side-by-side panels (A/B, before/after, morning 1/2) whose rows don't line up, so the comparison can't be read
  across. Stacked independent cards are the template layout. Share rows (subgrid).
- List-row stats as a wrapping, right-aligned run, or rows that each size their own `auto` columns, so numbers and
  words never line up down the list. Use one shared column set (subgrid) with tabular numerals.
- Every bar of an ordered breakdown (HR zones) in the same mid accent: the kit default, as generic as semantic
  colours reused as series colours, and the order becomes invisible. Use the ordered ramp.

Added 2026-11-20 (retro 008, Level 4 insights + check-in):
- Insufficient or disabled items dimmed with `opacity`: the kit default for "muted"; it fails text contrast and reads
  as broken. Use the ink ramp.
- Mood scales drawn as faces, stars or emoji: the stock wellness-app check-in; it hides that the scale is ordinal and
  equal-step.
- "AI insight" framing (sparkle glyphs, "We noticed…", confidence badges): generated-product boilerplate that
  overstates an association; state the pattern, the size and N.

Added 2026-11-21 (Level 6 UI/UX overhaul, `docs/design/system.md`):
- One block per item for a list that grows (a follow-up card with its own Save per sore spot, a row per "not enough
  data" pattern, a card per workout). It is what each level's component does in isolation, and on real data it made
  the home 5,734 px tall. Use one compact list with a cap, "Show all N" and one action for the group.
- No page-length budget. Every screen has a height budget at 390 px on worst-case data, plus a first-screen rule for
  home (system.md section 5). A page that only grows was never designed as a whole.
- A row per item that cannot say anything yet ("not enough data yet (1 of 5)" x 30). Collapse into one progress line
  that names the closest item.
- Pre-picked answers in a check-in ("Same" selected for every spot). It saves a tap and silently writes fake data into
  the patterns. Start unanswered; offer "All spots since yesterday" as one deliberate tap.
- Every summary in the same rounded, bordered box (call, body, workout, form). The uniform-card grid again, just
  larger. Give tiers different forms: headline on the page, flat tiles for links, one ruled panel for the form.
- Numbered reasons under a verdict ("1. 2. 3.") when they are not ranked. Numerals claim an order nobody computed.
- Two navigation systems at once (a bottom tab bar AND a header nav at the same width). Pick one per breakpoint.

Added 2026-11-23 (strength coach, retro 017; web and app):
- A dashed reference line drawn exactly under the data line, with a key for it. Chart-kit output nobody looked at: the
  key points at something invisible. When plan and data coincide, say so in the key ("gelijk aan wat je tilde").
- A domain glossary only half applied: exercise names partly translated ("Dumbbell zijwaarts heffen"), the plan and
  the record called by the same word. Reads as machine-translated. Follow `docs/design/glossary-nl.md`.
- End labels vertically centred in the chart box instead of on the last value. The layout default (`CenterEnd`), not
  a designed label.

Added 2026-11-24 (retro 020, ADR 0020):
- Copy that contradicts the call it sits under: a status and a warning stacked as two sentences ("Je conditie is
  stabiel." / "Deze week vraagt nu al om rust."), or a severity word beyond the action ("vraagt om rust" on a day
  capped at Gewone dag). Generated UIs render every state the API returns, written per feature. Show the effective
  state in one sentence; history carries the other.
- A multi-column page switched on the viewport width while it sits beside a sidebar or in a split view: at medium
  windows a column is one word wide. Switch on the page's own width (container query; `BoxWithConstraints` in the
  app), same numbers on web (px) and app (pt).

---

## testing/test-levels

# Test Levels

| Module | Kind | Tools | Docker |
|---|---|---|---|
| `core` | unit, in-memory fakes (`core/src/test/.../Fakes.kt`) | JUnit 5, AssertJ | no |
| `garmin-client` | HTTP behaviour + fixture contract | WireMock, `FixtureContractTest` vs official spec | no |
| `app` persistence | SQL against real Postgres | `@PersistenceTest` (JdbcTest slice + `PostgresTestContainer`) | yes |
| `app` web | controller contract | `@WebMvcTest` | no |
| `app` end-to-end | full sync Garmin -> DB -> REST | `@SpringBootTest` + `PostgresTestContainer` + WireMock (`GarminStubs`) | yes |
| `frontend` | formatting + component states | Vitest, Testing Library, `fetch` mocked per URL, never by call order (retro 017: a new read broke WorkoutList/TodayView tests) | no |

- Prefer fakes over mocks in `core`; mocks only at framework seams.
- Fixed `Clock`, injected sleepers: no `Thread.sleep`, no real time, no real network, no real key. Enforced for every
  backend test JVM by `backend/build.gradle.kts` (`jdk.net.hosts.file` = `gradle/test-hosts`, dead Garmin base URL, key
  env removed, key file under `build/`) and proved by `TestIsolationTest`; never override or bypass it. Set test
  properties with `@SpringBootTest(properties)`, `@DynamicPropertySource` or `--` args, never
  `SpringApplicationBuilder.properties()` (lowest precedence: application.yml won and sync likely made one real token
  call, retro 019).
- If Docker is unavailable, app tests cannot run: report that, never claim green.
- Postgres in tests: import `PostgresTestContainer` (Spring) or call `TestPostgres.newDatabase()` (plain tests, e.g.
  migrations). Never start your own `PostgreSQLContainer`: there is one container per test JVM and every context or
  call gets its own fresh database in it (a container per context made `:app:test` start ~30 containers).
- Test names state behaviour: `` `second run only fetches the incremental window` ``.

Test HTTP servers (WireMock and the like) bind **127.0.0.1 explicitly** via the module's `loopbackWireMock()` helper and
are addressed as `http://127.0.0.1:<port>` (never `localhost`, never `dynamicPort()`/`baseUrl()` directly). A wildcard
bind lets another process's 127.0.0.1 socket on the same port steal requests: retro 005's flaky 403/IOException.
One server per class, `resetAll()` + stubs per test.

## Safety invariants (a rule must bound untrusted output: model replies, user input)
Ruled by the lead BEFORE the first brief, in the ADR, per invariant:
1. one predicate over the WHOLE resulting state ("the accepted week after the change: the changed item has no
   violation; no other item gains one"), not a list of per-case checks;
2. the ONE function that enforces it and every entry point that calls it (create, accept, retry, scheduled job);
3. a property test written WITH that function, not after review: seeded random states that include states already
   violating other rules; soundness (whatever passes satisfies the predicate) AND liveness (named safe changes, e.g. a
   pure lowering in an overloaded week, always pass); a non-vacuity count; an oracle that does not call the code
   under test (pairwise overlap, time and range checks written in the test).
A reviewer's counterexample becomes a seed or named case in that test; the fix changes the one function, never a
special case beside it (retro 022: ADR 0021 R24-R27 + P6 took five rounds; the R26 property test used
`Guardrails.check` as its own oracle and could not see a masked G7 overlap).

---

## testing/garmin-fixtures

# Garmin Fixtures

- One JSON per endpoint in `garmin-client/src/test/resources/fixtures/`, synthesized values (never real ones).
- Every fixture must pass `FixtureContractTest`: schema/type validation against the effective spec (upstream + `garmin/spec-deviations.md`) plus a strict
  unknown-field walk (catches misspelled names, which the spec's open schemas would allow).
- The app's end-to-end test uses copies in `app/src/test/resources/garmin/`; keep them in sync.
- FIT files are generated in tests with the FIT SDK `FileEncoder` (`GarminStubs.fitFile()`), never binary blobs.
- JWTs in tests are unsigned `header.payload.sig` with an `exp` claim.
- Rule-outcome fixtures (`docs/adr/00NN-fixtures`) come from `StatusScenariosTest` (`GARMINCOACH_WRITE_FIXTURES=1`, run
  alone, output to a file). Its stub clock never goes back, so a new scenario day comes after T1–T8 under `@Order`.
  Day-relative stub data makes verdicts weekday-dependent: pin the day (ADR 0020 W12; retro 020: 15 min lost to a hang).

---

## process/delegation

# Delegation

The lead that owns the area decides (see Three-lead setup); implementers implement; reviewer and agentic-specialist only read.

## Brief template (all seven sections, every time; point to files, paste only the fixed contract, ≤ 600 words; one ADR task or one client screen group per brief, never a fix round plus a new task (retro 022); `Agent` calls without a `name` parameter, track by the returned agent ID)
```
Goal:            one paragraph, the outcome
Read first:      exact files (ADR sections, ports, standards from index.yml)
Contract:        signatures / schema / endpoints that are FIXED; what the agent may add or change internally;
                 rulings on edge cases the ADR leaves open (precedence, boundaries, error-check order, UI wording);
                 a guarantee the code must keep (guardrail, limit, isolation) as in test-levels.md "Safety invariants";
                 also in resume messages: a ruling or claim that rests on a fact (what the spec says, what a tool
                 can do, live state such as a DB's schema version or a running process) cites the spec line read or
                 the command run (live state: run now, not remembered), else "verify X; if so do Y, else report"
Acceptance:      observable criteria, incl. failure modes to test (4xx/5xx, timeouts, interrupts, empty pages),
                 each citing the http-failure-modes.md row or ADR line its test must assert
Verify with:     the verification.md row of EVERY module the agent may write, verbatim (retro 017: a designer allowed
                 in mobile/ got only `:shared:jvmTest`; iOS compile broke)
Out of scope:    paths/modules not to touch; decisions reserved for the lead. If shared fixtures must change, say so
                 and name every copy (e.g. garmin-client + app fixtures)
Lead:            your name for the fallback SendMessage (e.g. `architect`), never `main`
```

## Hand-back = `SubagentHandback`
- The subagent's last call is `SubagentHandback({message: <hand-back>})`. Plain closing text is not delivered.
- `.claude/hooks/save-handback.sh` (PreToolUse) writes the message to `.claude/handbacks/<agent_type>-<agent_id>.md`
  before delivery; `require-handback.sh` (SubagentStop) blocks a project agent that stops without one.
- For a TEAMMATE lead, delivery never reaches the lead (confirmed in retro 002): it goes to the main session or
  fails ("the agent that spawned you is no longer running"). The saved file is the delivery channel. Main may get
  copies; it only relays one if the file is missing. A spawn result saying "ended without SubagentHandback" or "no
  longer running" is this quirk, not a missing hand-back: first `ls .claude/handbacks/*-<agent_id>*.md`; nudge or
  resume only if that finds nothing (retro 007: 5 needless nudges).
- Every brief names the lead: "Lead: <name>". If the call errors, the subagent `SendMessage`s that name (never `main`,
  which is the team-lead) one line: "hand-back saved in .claude/handbacks/ (<agent type>)", then stops. On a re-prompt it resends the same full report; the save hook keeps the longest copy per run.
- Lead: run blocking steps (review) in the foreground. When any spawn completes, read `.claude/handbacks/*-<agent_id>.md`
  using the returned agent ID; a resumed agent's earlier reports are `*-<agent_id>.<epoch>.prev.md` (`ls -tr`). A review
  brief lists EVERY hand-back path of the reviewed work and quotes the implementer's Open issues/risks for the reviewer
  to judge one by one (retro 021 F1; retro 022: the real A2/A3 bugs were there; the A4 reviewer missed the `.prev.md`).
  The prefix is the recorded type. `Explore` writes no file: its answer is the Agent tool result.
- Project agent types are not offered to a teammate lead: spawn `general-purpose` with the agent's `model`, first
  brief line "Act as `<agent>` (`.claude/agents/<agent>.md`). Follow that file, incl. Read first and Hand-back."
  Frontmatter `tools` then don't apply: after a read-only role, the lead checks `git status` is unchanged.
  Recover from worktrees or git status only if no file exists.
- A teammate lead's `Agent` call blocks until the agent ends: read its file right after. Resumed agent:
  `touch .claude/handbacks/.req-<agent_id>`. Any wait (hand-back, background job, stub start, flake loop, reply)
  happens in the FOREGROUND; never end the turn on a background event (retro 007: 2 stalls of about 25 min). Repeat
  `timeout 590 bash -c 'until <condition>; do sleep 30; done'` (resumed agent: `[ <file>.md -nt .req-<id> ]`). After
  50 min, check the job or agent, then continue or report to your lead.
```
Summary:           what was done, 3-6 lines
Files changed:     path - one line why
Verification:      command -> real outcome, test counts per module, anything not run and why;
                   per fix/failure-mode test: "reverted X -> test Y failed"
Open issues/risks: incl. proposed contract/ADR changes (not applied)
Self-assessment:   what slowed me down; what the brief lacked; what I'd change
```

## Three-lead setup (since Level 2)
- architect: ADR + exact REST contract first (with example payloads), commits it, then messages `backend-lead` and
  `frontend-lead` by name with the ADR path and their scope. Answers contract questions; any contract change is made
  in the ADR by the architect and announced to both leads in one message.
- backend-lead / frontend-lead: own their module; brief their own implementers with this template (`Lead: <their
  name>`), run a reviewer on their diff, verify, merge their own work into `main` (`--no-ff`, only their paths), and
  hand off to the architect in `.claude/handbacks/<lead>-<deliverable>.md` (commit, verification commands + counts,
  open issues); merge acks and blocking questions go to `.claude/handbacks/<lead>-merging.md` / `<lead>-Q<n>.md`,
  with a one-line SendMessage pointer; the architect's wait loops include `ls .claude/handbacks/<lead>-*` (E15). Cross-module or
  cross-cutting files (`CLAUDE.md`, `agent-os/`, `.claude/`, `docker-compose.yml`, `tools/`, ADRs) are the architect's.
- Own worktree per lead: backend-lead and frontend-lead do ALL their edits, builds and tests (and their implementers')
  in their own worktree (`.claude/worktrees/<lead>/` on branch `lead/<lead>`, or sub-worktrees). Agent cwd resets
  between Bash calls: use `git -C <worktree>` and explicit SHAs, never a bare `HEAD` (retro 005: `worktree add ...
  HEAD` resolved to main's HEAD). Worktrees see only committed files: `git show --stat <sha>` must list every file a
  brief says to read (gitignore can drop one silently).
- Merge checklist (each step's output goes in the hand-off to the architect):
  1. `git log --oneline <last-seen-sha>.. -- docs/adr docs/design`; apply every new ruling; write `.claude/handbacks/<lead>-merging.md`
     "merging <branch>, rulings seen to <sha>" (+ one-line SendMessage pointer), then merge. A ruling committed after that ack is a follow-up
     (retro 007: W1 sat in the ADR 1 h before ba3042f merged without it). Re-run the same `git log` as the last
     command before `git merge`; a new ruling = apply it first (retro 008: I10 landed between check and merge).
  2. `git merge --no-ff lead/<lead>` in the main dir.
  3. Verify in a detached worktree AT the merge SHA, never the branch tree; the hand-off quotes
     `git -C <wt> rev-parse HEAD`. Never build in the main copy: the user's `next dev` runs from it, and `next build`
     clobbers `.next`. Then remove merged worktrees and branches.
  4. Map each plan task's acceptance item to its test file (retro 007: the planned e2e test was missing).
- Time-sensitive merge, lead blocked: when a reviewed change (no open must-fix) is waiting on a lead that is blocked in
  its own agent calls and delay costs something real (e.g. unrecoverable data), the architect merges it as integrator:
  merge in a detached worktree, full verification there, then `git merge --ff-only <sha>` in main; tell the lead,
  which delivers should-fixes as a follow-up (retro 006: ADR 0005 phase 1, ada3700).
- Anyone committing in the main copy (the architect always does) uses EXPLICIT paths (`git add <paths>`,
  `git commit -- <paths>`), never `-A`, `.` or `-a` (retro 005: 730372e swept up frontend-lead's `lib/api.ts`).
- UI/UX: frontend-lead involves `ui-ux-designer` for every visual or UX change; a UI change is accepted only after BOTH the designer's design review and the code `reviewer`
  (sonnet). Run the design review on the same commit as the code review (as soon as a stack can serve it) and send the
  implementer ONE combined fix list (retro 019: the app took 3 rounds). A fix round re-reviews only the routes/widths of its findings; a non-visual change needs no design review. The designer edits only `frontend/` styles/tokens/markup and `docs/design/`, in the lead's worktree.
- architect integrates: real frontend against real backend on the merged `main` (own ports/containers), final review,
  retro.
- main (team-lead): user decisions, the hand-back stall guard, the browser check on the user's real stack. Main sends
  FINDINGS (observation + evidence, no fixes or wording) only to the architect; the architect FIRST commits numbered rulings to the ADR (§ "Rulings") or docs/design, then sends the lead one line:
  "R<n>-R<m> in <file>@<sha>". Only the architect numbers rulings; leads number their questions Q<n>.
  A ruling still being drafted for a lead that may merge: the architect first sends "hold merge of <branch>". Before
  each brief the lead runs `git log --oneline <last-seen-sha>.. -- docs/adr docs/design` and applies new rulings;
  before a merge see the Merge checklist step 1. Module leads act on rulings, not on main's suggestions
  (retro 005: two voices changed the 28-day label 3 times). A point a standard already settles (e.g. flaky = fix) main
  may state directly.
- Parallel implementers (E4, graduated in retro 005: 0 conflicts, 0 lost hand-backs): the lead first commits a
  foundation (contract types, fixtures, seam stubs, shared helpers); each implementer owns disjoint files (CSS class
  prefix per component); ALL parallel spawns go in ONE message; review commit N in a detached worktree while N+1 is
  built. Fixtures whose content is a rule outcome (what is held, picked, ranked) are produced by the backend's STRICT
  shape test, never by a hand re-implementation of the rules; client briefs treat them as shape-only until then. A
  fixture change reaches the clients in ONE batched re-copy round, after the backend shape test is green against it
  under all new rulings. An open real-data calibration (e.g. ADR 0020 W6) is an open ruling: it runs before the
  clients start (retro 018: 3 rounds, 2 ran ahead of that check; retro 020: W15 after client start cost a web round
  and a mobile rebuild).

## Teammate names (retro 009)
- Each level's teammates get UNIQUE names with the level in them (`architect-l6`, `backend-lead-l6`,
  `frontend-lead-l6`); main lists the exact names in every teammate brief. A SendMessage to an ended teammate's name
  WAKES it (retro 009: five wakes, one duplicate backend build, one fix merge by an ended lead).
- Before briefing implementers, a lead runs `git log --oneline -5 lead/<own-branch>` and `git worktree list`: commits
  or worktrees it did not make = another instance; stop and report.

## Usage efficiency (user priority, retro 006; measured with `tools/usage-report.py`)
- Teammates live for ONE deliverable (an ADR phase, a design step, a level). At its end the lead writes state to files
  (ADR, `docs/next-levels.md` "Now", hand-backs) and ends; main spawns fresh teammates for the next one. Retro 006:
  the 19 h architect reached 817k context, 37% of all usage.
- Idle: `subagentPromptCacheTtl: "1h"` keeps teammate caches for 1 h (retro 007, E10: 100% 1 h writes, idle
  re-writes 1.6M vs 33M). Batch messages; never sit idle with work queued.
- Only the architect reports to main: ≤ 10 lines, milestones only. Leads report to the architect. Messages are
  outcome + commit + counts. Fix rounds cite findings by reference (`<hand-back path> items 1–9, skip 10`;
  `W17–W18 in <ADR>@<sha>`) plus only the lead's changes; never re-paste a hand-back. Main runs one session per
  deliverable and leaves code reading during shaping to `Explore` (file:line answers) (retro 020: 318k, ~25k of it
  main reading ADRs and Kotlin itself).
- Only the designer and reviewer Read PNGs. Leads, architect and main use the hand-back's overflow result and paths;
  at most 1 PNG, only on a dispute.
- Main never loads the `update-config` skill: a settings change is one exact JSON snippet for the user to paste (retro
  019: one call added ~96k tokens to main for its remaining ~400 turns).

## Rules
- Contract-first, FE and BE in parallel: once a feature's REST contract is fixed in its ADR, start the
  frontend-implementer (against the contract, mocked `fetch`) in parallel with the backend work; don't wait for the
  backend. After both merge, the lead runs an integration check of the real frontend against the real backend.
- Implementers never edit ADRs, port signatures or applied migrations unless the brief says so: stop and report.
- A new value in an existing code set (call/advice reason, verdict, push): the foundation greps every consumer of that
  type (backend, web, app) and the ADR says how each treats the value (counts, ledes, movers, receipts). Client and
  reviewer briefs list those files even when the diff does not touch them (retro 020: WEEK_CAREFUL reached the Alle
  cijfers receipt (W17, must-fix), the Kracht lede (W18) and the after-session because-line; the diff-scoped web
  review missed W17).
- Words (UI deliverables): the foundation ADR has a words table with every new NL/EN string AND every composed or
  spoken template with its separators and case (e.g. `{name}: {text}. {Push}.`, `{title} · {sub}`). The designer
  signs it off before the clients start. Each client has a parity test that parses it, keeps every data row and fails
  (never skips) when the file is missing (retro 020: §7 said "telt niet mee", D28 "Telt niet mee.").
  After the clients start, a words change (incl. words for a new error code or reason from a backend review) reaches
  both clients in ONE batched re-copy per review round, announced as "§10 keys <list> @<sha>". No client-only "extra"
  strings: a missing string is a question to the lead (retro 022: R20.4 allowed extras, R24.8 moved them; R21/R22
  codes arrived after client start; parity red 3x).
- Before the first brief, main asks the user once whether it may commit on the deliverable branch (CLAUDE.md "Commit
  only when asked" is enforced by the auto-mode classifier; retro 022: blocked until "You can do mainline
  development"). Then in every setup: rulings and words edits are committed BEFORE they are announced; never leave an
  ADR edit uncommitted while agents run; each brief and review brief names the ADR SHA; a reviewer reviews a committed
  SHA in a detached worktree, never the live tree (retro 022: three reviewers saw the ADR change under them; one saw
  grams and kg at once). Two agents writing the same module (a test-writer included) get separate worktrees.
- A ruling that replaces an earlier ruling or ADR prose rewrites that text in place and keeps one line "R<n> replaces
  R<m>"; the ADR states each current rule once (retro 022: the validator rule spread over R24.1, R25.3-4, R26, R27).
- Every code change gets a `reviewer` pass before it is accepted, the lead's own fixes too; prefer an implementer
  over fixing code yourself. Resume an implementer for at most ONE fix round of its own task; a later round or another
  task (A2 -> A3) goes to a fresh agent briefed by reference (retro 022: one backend agent ran A3, the A2 fixes and four
  A3 rounds, 7 hand-backs, 759k context, 32% of $eq). Do not fix code yourself (retro 019: d11d880, a throttle-key fix by the lead, merged with no review). Spawn it with `model: opus` only when
  the diff touches an ADR/REST contract, a migration, key/secret handling, sync scheduling, or > 400 changed lines
  incl. tests (`git diff --shortstat`); otherwise sonnet (retro 008: a 1,080-line core diff got sonnet; I11 passed as a
  should-fix). The final cross-module review of a level is opus.
- A must-fix of a CLASS (leak, injection, missing check) is fixed repo-wide: fixer and reviewer both grep for the
  pattern, not just the spot named (retro 003: the same value leak sat in 3 places).
- Must fix: fixed, then re-reviewed or re-verified by the lead. Should fix: fixed or deferred in
  `docs/next-levels.md` with the reason.

---

## process/verification

# Verification

A test only counts if it ran in this invocation.

Never run `./gradlew --stop`, `pkill`/`killall` (any pattern) or kill a process you did not start: Gradle daemons are
shared per machine (`--stop` killed the user's backend twice, retro 008) and other sessions run in sibling worktrees.
Stop your own process by its port: `kill $(lsof -t -iTCP:<own port> -sTCP:LISTEN)` (retro 017: `pkill -f` by main and
the designer). Never run a test or build through a pipe (`| tail`, `| grep`): it hides the exit code and cuts
failure names (retro 018: an unnamed web failure could not be classified). Write it to a file:
`<cmd> > <scratch>/<name>.log 2>&1; echo exit=$?`, then read or grep the file.

| Area | Command |
|---|---|
| Backend (all) | `cd backend && ./gradlew build test --rerun --console=plain`: `--rerun` forces every `test` task, compilation is reused when up to date (`--rerun-tasks` also redoes codegen and all compiles: slower, no extra evidence) |
| Backend module | `./gradlew :core:test --rerun` / `:garmin-client:test --rerun` / `:app:test --rerun` |
| Frontend | `cd frontend && npm run lint && npm run typecheck && npm test && npm run build` |
| Mobile | First `df -h /`: under 15 GiB free, prune your own `mobile/ui/build` and DerivedData or report. `cd mobile && ./gradlew build --rerun-tasks --console=plain -Dorg.gradle.jvmargs=-Xmx6g` (5–6 min warm; a cold build passes 600 s: `run_in_background`, output to a file, wait in the foreground, retro 020; the iOS framework link runs out of the default 2 GiB heap; jvm + `iosSimulatorArm64Test`; `:shared:jvmTest` alone is not a pass: Kotlin/Native rejects test names the JVM accepts, e.g. with `,`, retro 017). Swift shell or route change: `xcodegen` + `xcodebuild … build` as in `mobile/README.md`; then tap through the changed flow in the simulator against the stub via T3 device tools (`device_list`/`device_open`, launch args to the stub), else list it under "Not verified" (retro 018: 3 issues found that tests missed) |
| Stack smoke | First `lsof -nP -iTCP:8080,3000 -sTCP:LISTEN` + `docker compose ps`: if something you did not start is there, don't stop it; report the smoke blocked. Then `docker compose --profile app up -d --build`, `curl localhost:8080/actuator/health`, `/api/sync/status`; tear down only your services, never `down -v` |
| Integration | architect, after both leads merge: real frontend + real backend on own ports/containers against a COPY of the real DB, never the user's compose DB; contract checker over all days (counts only) + `tools/screenshot.mjs` per route. Auth on over plain HTTP: set `GARMINCOACH_AUTH_COOKIESECURE=false`, else curl and browsers drop the Secure cookie (retro 019: a false negative). Restarting the user's backend applies pending migrations to their real DB: main/user decide, naming the `V<n>`. At the end, remove the copy container and delete every dump (`docker rm -f <copy>`, `rm <scratch>/*.dump`) and say so in the done report (retro 020) |
| UI layout | `node tools/screenshot.mjs <url> --widths 360,1440,3440 --schemes light,dark --out <dir>`: own headless Chrome, PNG per combo + JSON line; exit 1 on horizontal overflow. Serve the route with the stub stack or `next build && next start`, never `next dev` (no data in headless Chrome). Use the exit code; any grep over its JSON must first match a known positive (retro 007: wrong field, always 0). Read the PNGs. Standard widths: phone 360, desktop 1440, ultrawide 3440 (user's monitor, U9). Screenshot only changed routes; 3440 only when the grid/layout changes (else 360,1440). Readers of PNGs: designer and reviewer only |
| Data for UI/design | Against the garmin-stub by default (`docker compose --profile stub up -d --build garmin-stub postgres-stub backend-stub frontend-stub`, :13001). Real data only for the architect's integration check, with the user's consent, counts only. Never `down -v` in the user's project (deletes real `postgres-data`). Never `down`, `rm`, `stop` or `restart` services of the DEFAULT project (`garmincoach-*`, the user's real `postgres`/backend): only your own `-p gc-<role>` stack, always with `-p` (retro 009: the real postgres container was removed) Concurrent stacks use a compose project and ports per role (`-p gc-<role>`, `STUB_FRONTEND_PORT`/`STUB_BACKEND_PORT`/`STUB_GARMIN_PORT`): architect 13001/18081/18090 (defaults), frontend-lead 13101/18181/18190, backend-lead 13201/18281/18290, designer (`-p gc-design`) 13501/18581/18590; `lsof` them first, a listener you did not start = stop and report (retro 008: a lead's smoke wrote into the other lead's stub DB) |
| Garmin real data | After a live sync (first, or after a spec/patch/endpoint change) the lead runs `tools/garmin-shape-check.sh`: every stored `raw` vs the effective spec, paths and counts only, never values; the export is deleted. Fixtures written from the spec prove spec conformance, not reality. A stream that never mapped has no raw rows: use its WARN shape log (ADR 0003 §2a) |

Test counts:
```bash
find backend/*/build/test-results/test mobile/*/build/test-results -name '*.xml' | xargs grep -ho 'tests="[0-9]*"[^>]*failures="[0-9]*" errors="[0-9]*"'
```

- `UP-TO-DATE` or `FROM-CACHE` on a `test` task = not run = no evidence. Level 1 had a "green" review built entirely
  from cache.
- Load (ADR 0007 W5): a frontend run counts only if the `uptime` 1-min load is below `sysctl -n hw.ncpu` at its start
  and the run is green with the default config; record the load with the result. A TIMEOUT failure under higher load
  is re-run on a quiet machine. An assertion failure is never excused by load: it is a flake (below).
- Docker down -> `:app:test` cannot run: report "app tests NOT run", never green.
- Report the exact command and the real outcome (pass/fail + counts). Paste failures, don't paraphrase.
- Never disable, `@Disabled`, or weaken a test to get green.
- A failure that does not reproduce is reported as FLAKY and fixed (N-run baseline that KEEPS the failing test XML,
  root cause before fix, N-run proof after; e.g. 30 runs of that class), never re-run away. A re-run is diagnosis, not verification (retro 005). An agent never calls a failure "unrelated": it names the test under Open issues. A test already recorded as possibly flaky that fails again is fixed (test-writer, the procedure above) before the next deliverable's first brief (retro 019: TodayView.test.tsx, second time).
