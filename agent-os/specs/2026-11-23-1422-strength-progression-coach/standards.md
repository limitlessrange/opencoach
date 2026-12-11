# Standards for the strength progression coach

The following standards apply to this work. Design: `docs/design/v4/system.md` + `decisions.md` are binding for web and app (D2, D3, D6, D7, D12, D23, D24, D26; §4 controls, §6 charts, §10 per-platform).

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
- Single-tenant by design: no `user_id` (Garmin ToS: one key = one person = one instance).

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

## testing/garmin-fixtures

# Garmin Fixtures

- One JSON per endpoint in `garmin-client/src/test/resources/fixtures/`, synthesized values (never real ones).
- Every fixture must pass `FixtureContractTest`: schema/type validation against the effective spec (upstream + `garmin/spec-deviations.md`) plus a strict
  unknown-field walk (catches misspelled names, which the spec's open schemas would allow).
- The app's end-to-end test uses copies in `app/src/test/resources/garmin/`; keep them in sync.
- FIT files are generated in tests with the FIT SDK `FileEncoder` (`GarminStubs.fitFile()`), never binary blobs.
- JWTs in tests are unsigned `header.payload.sig` with an `exp` claim.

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
| `frontend` | formatting + component states | Vitest, Testing Library, mocked `fetch` | no |

- Prefer fakes over mocks in `core`; mocks only at framework seams.
- Fixed `Clock`, injected sleepers: no `Thread.sleep`, no real time, no real network, no real key.
- If Docker is unavailable, app tests cannot run: report that, never claim green.
- Test names state behaviour: `` `second run only fetches the incremental window` ``.

Test HTTP servers (WireMock and the like) bind **127.0.0.1 explicitly** via the module's `loopbackWireMock()` helper and
are addressed as `http://127.0.0.1:<port>` (never `localhost`, never `dynamicPort()`/`baseUrl()` directly). A wildcard
bind lets another process's 127.0.0.1 socket on the same port steal requests: retro 005's flaky 403/IOException.
One server per class, `resetAll()` + stubs per test.

---

## frontend/api-layer

# Frontend API Layer

- Browser calls only same-origin `/api/*`; `app/api/[...path]/route.ts` proxies to `process.env.BACKEND_URL` at
  request time (not `rewrites()`: those are frozen at build time).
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
- Plain CSS, light + dark via `prefers-color-scheme`; no UI library.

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
- Loading shown as a lone "Loading…" line that is then replaced by a page of a different height. It looks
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
- List-row stats as a wrapping, right-aligned run, so numbers never line up down the list. Use fixed-width stat
  columns with tabular numerals.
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
