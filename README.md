# OpenCoach

A personal training coach you run yourself. Works with the Garmin Connect **Personal API**, and without a Garmin too
(ADR 0033). Formerly GarminCoach: config keys, the database and the compose project still use `garmincoach`; environment
variables are `OPENCOACH_*`, and the old `GARMINCOACH_*` names are still read (ADR 0039). It pulls your Garmin data into
PostgreSQL, runs an initial backfill, and keeps syncing on a schedule (Level 1). The home page (Level 5, ADR 0009) is a morning check-up: a body map you tap
when something is stiff, sore or hurts, a follow-up question the next day, one line that says what today means (with
its reasons), your last workout with its route (drawn locally from the FIT file, no map service) and patterns of which
workouts go with a part getting better or worse. The full daily dashboard (Level 2, ADR 0004: readiness score with
factor contributions, key numbers against your 7-day and 28-day baselines) is one click deeper at `/day`. Sync status and the Garmin key live under `/settings`.

- Backend: Kotlin 2.4, Spring Boot 4.2, JDK 25, Gradle 9 (`backend/`)
- Frontend: Next.js 16, React 19, TypeScript (`frontend/`)
- Database: PostgreSQL 18 with Flyway migrations
- Architecture: [`docs/adr/0001-architecture.md`](docs/adr/0001-architecture.md). What comes next:
  [`docs/next-levels.md`](docs/next-levels.md)

## Quick start

**Try it in two minutes, without a Garmin key** (synthetic data only, needs Docker; details in "Try it without a
Garmin key" below):
```bash
docker compose --profile stub up -d --build garmin-stub postgres-stub backend-stub frontend-stub
open http://127.0.0.1:13001
```

**Run it for yourself:** OpenCoach is self-hosted, one instance per person or household. Copy
[`deploy/compose.yml`](deploy/compose.yml) and [`deploy/server.env.example`](deploy/server.env.example) to a server
with Docker, fill in `backend.env`, put a reverse proxy with HTTPS in front, and log in. Step by step, with backups and
updates: [`deploy/README.md`](deploy/README.md). The coach model is your choice (any OpenAI-compatible server, a local
one keeps everything at home) and optional: without one the coach features are off and say so.

## Prerequisites

- JDK 25. You don't need a Gradle install, because the repo ships the wrapper.
- Node 24 and npm
- Docker, for Postgres and the Testcontainers tests

## Your Garmin key

1. Create a key in Garmin Connect (web): **Settings → Personal API Key**. Garmin shows it only once.
2. Give it to OpenCoach in **one** of these ways. OpenCoach never logs or stores the key; it only keeps the
   24-hour bearer token in memory.
   - Key file (recommended):
     ```bash
     mkdir -p ~/.config/garmin && chmod 700 ~/.config/garmin
     printf '%s' 'YOUR-KEY' > ~/.config/garmin/connect-personal-api-key && chmod 600 ~/.config/garmin/connect-personal-api-key
     ```
     To use a different path, set `GARMIN_PERSONAL_API_KEY_FILE=/path/to/file`.
   - Environment variable: `export GARMIN_PERSONAL_API_KEY=...`. This takes precedence over the file.

### Key via UI

You can also enter the key in the app, on the Garmin connection panel of the page. This needs no shell access.

- The app first asks Garmin to exchange the key for a token. A key Garmin rejects (`422 KEY_REJECTED`) or a Garmin
  that cannot be reached (`502 GARMIN_UNREACHABLE`) is not saved. A malformed key is `400 INVALID_FORMAT`.
- A good key is written to the same key file as above (`GARMIN_PERSONAL_API_KEY_FILE`, default
  `~/.config/garmin/connect-personal-api-key`): atomically, mode 0600, directory 0700. Sync is enabled at once, with
  no restart. Optionally enter the expiry date of the key (Garmin keys last 30 or 90 days, 6 months or 1 year), and
  the page warns 14 days before it. The connection state is `NOT_CONNECTED`, `CONNECTED`, `INVALID` (Garmin rejected
  the saved key) or `EXPIRED`.
- The key is write-only. No endpoint returns it, not even masked, and it is never logged.
- `GARMIN_PERSONAL_API_KEY` still wins. The page then says the key is managed by the environment, and `PUT` and
  `DELETE` return `409 MANAGED_BY_ENVIRONMENT`.
- In Docker the key file lives in the named volume `garmin-key`, so it survives `docker compose down` and container
  restarts. `docker compose down -v` deletes it.

Calling the API from curl or scripts: every `/api` request is checked against DNS rebinding and cross-site requests
(see [ADR 0002](docs/adr/0002-garmin-key-via-ui.md)). `POST`, `PUT`, `PATCH` and `DELETE` must send an allowed `Origin`
header, and a request body must be JSON:

```bash
read -rs GKEY   # prompt without echo, so the key stays out of your shell history
printf '{"apiKey":"%s","expiresOn":"2027-01-31"}' "$GKEY" | curl -X PUT localhost:8080/api/garmin/key \
  -H 'Origin: http://localhost:8080' -H 'Content-Type: application/json' --data-binary @-; unset GKEY
curl -X POST   localhost:8080/api/sync        -H 'Origin: http://localhost:8080'
curl -X DELETE localhost:8080/api/garmin/key  -H 'Origin: http://localhost:8080'
```

Allowed hosts and origins are configurable (`garmincoach.security.allowed-hosts` and `allowed-origins`). By default
the hosts are localhost, 127.0.0.1, [::1] and `backend`, and the origins are ports 3000 and 8080 on localhost and
127.0.0.1. A request with another `Host` gets `403 ORIGIN_NOT_ALLOWED`.

Without a key the app still starts. `/api/sync/status` then reports `enabled: false` with the reason, and no sync
runs. A key file added later is picked up on the next run, without a restart.

## Run it locally (development)

```bash
docker compose up -d                                      # Postgres on :5432
cd backend && OPENCOACH_SYNC_ZONE=Europe/Amsterdam ./gradlew :app:bootRun   # API on :8080
cd frontend && npm ci && npm run dev                      # UI on http://localhost:3000
```

On startup the backend runs a sync. The first run backfills 180 days, or 14 days for the per-day heart-rate
endpoint. Each chunk is saved as soon as it is fetched, so an interrupted backfill resumes where it stopped. After
that, sync runs daily at 07:30 and every 2 hours, and you can start it from **Sync now** on the page.

## Run it for yourself on this Mac (phone and iPad on home Wi-Fi)
```bash
tools/run-local.sh            # Postgres + backend :8080 + web :3000 (builds once if needed)
tools/run-local.sh --rebuild  # after pulling new code
tools/run-local.sh status     # what runs; tools/run-local.sh stop to stop (data stays)
tools/run-local.sh install    # run backend + web as login services: start at login, restart when they stop
tools/run-local.sh uninstall  # remove those services again
```
It allows your Mac's LAN address for the web app and the iPhone/iPad app (server `http://<Mac-IP>:8080`). Logs are in
`~/.garmincoach/logs/`.

## Run the full stack in Docker

```bash
export GARMIN_PERSONAL_API_KEY=...          # optional; leave it unset to enter the key in the UI
export OPENCOACH_SYNC_ZONE=Europe/Amsterdam # the time zone your watch uses
docker compose --profile app up -d --build
open http://localhost:3000
```

## Run it on your server (ADRs 0017, 0018)

Every pull request is tested on GitHub. Every night GitHub tests `main` and, when green, publishes the backend and
frontend images to `ghcr.io`. Your server runs them with [`deploy/compose.yml`](deploy/compose.yml) and `backend.env` (from
[`deploy/server.env.example`](deploy/server.env.example)), a reverse proxy serves the web app over HTTPS, and you log
in with a username and password. For the one-time setup, the coach model, backups, updates, a forgotten password and
rolling back, see [`deploy/README.md`](deploy/README.md).

The public demo server (ADR 0044 §5: synthetic data, one shared account, wiped every night, the app's *Probeer de
demo*) is the same images plus the stub, in demo mode: [`deploy/demo/`](deploy/demo/README.md). Demo mode
(`OPENCOACH_DEMO_ENABLED`) wipes the database at every start; it refuses to start with a real Garmin address, a real
language model or a feedback token, so never set it on a server with your own data.

## Try it without a Garmin key: the synthetic stub (ADR 0006)

```bash
docker compose --profile stub up -d --build garmin-stub postgres-stub backend-stub frontend-stub
open http://127.0.0.1:13001          # dashboard on about 90 days of obviously synthetic data
```

- It runs next to the real stack and never touches its database. Host ports: `STUB_GARMIN_PORT` (18090),
  `STUB_BACKEND_PORT` (18081) and `STUB_FRONTEND_PORT` (13001).
- With a login: put `STUB_AUTH=true` before the command, then sign in as `tester` with the password in
  `docker-compose.yml` (`backend-stub`). Without it the stub has no login.
- The scenarios are relative to today (onboarding, a gap week, no Body Battery, a basketball streak, a yoga week,
  today's partial totals).
- Re-seed (stored days shift as time passes): stop the stub services, then remove **only** the stub volume:
  `docker compose rm -sf backend-stub postgres-stub && docker volume rm garmincoach_postgres-stub`. Never use
  `down -v`, which also deletes your real `postgres-data`.
- Without Docker: `cd backend && ./gradlew :garmin-stub:run`, then point a backend at it with
  `OPENCOACH_GARMIN_BASEURL=http://localhost:8090`.

- Body-log demo data (ADR 0009 section 9, H1-H4 and H7; the stub's FIT files carry a synthetic GPS loop for outdoor
  sessions, none for indoor ones). After the first stub sync, seed it into the **stub** database only (the script
  refuses to run if any non-stub activity exists; it is re-runnable; recreate postgres-stub when the stub history has shifted by more than a few days):
  `docker compose exec -T postgres-stub psql -v zone=UTC -U garmincoach -d garmincoach < tools/stub/body-log-seed.sql`
  (`zone` = `OPENCOACH_SYNC_ZONE`, default `UTC`).
- Journal demo data (ADR 0010 section 9, J1-J3; the two open moments of yesterday, J4, come from the stub's Garmin
  generator). Run it after the body-log seed, against the **stub** database only (same guards, re-runnable):
  `docker compose exec -T postgres-stub psql -v zone=UTC -U garmincoach -d garmincoach < tools/stub/journal-seed.sql`
- Weigh days (ADR 0022 F25; N9): sets the profile's weigh days to the weekdays of the two newest stub weigh-ins, the newest
  missed day and T+2, so Week shows "gewogen" and planned weigh lines. After the stub sync, **stub** database only, re-runnable:
  `docker compose exec -T postgres-stub psql -v zone=UTC -U garmincoach -d garmincoach < tools/stub/weigh-days-seed.sql`
- LONG-day and REST-day scenario (B5 proposal section 10; N14): `STUB_SCENARIO=long-day` makes every Sunday one 210 minute ride
  (done, with a training effect) and every Monday a REST day. Re-seed the stub volume after switching scenario.

UI and design work runs against the stub by default. Real data is used only for the integration check, with your
consent.

## Week planner and coach (ADR 0021)

After the first login, **Aan de slag** (`/setup`) walks you through the Garmin key, the Mealie address (admin), your
Mealie token, your calendars (secret ICS links), your language model and turning the coach on. Every step can be
skipped and stays reachable from Settings. Links, tokens and keys are entered on the web only, are stored encrypted
and are never shown again.

- **Language model, your own key:** Settings › Coach › Taalmodel. Presets: Google Gemini
  (`https://generativelanguage.googleapis.com/v1beta/openai/`), Local (Ollama, `http://<host>:11434/v1/`, no key), or
  any other OpenAI-compatible `/chat/completions` server. The server checks the key before saving. A key is only ever
  used for its own user. Without a model, or with the coach off, the week plan is built from rules only and nothing
  leaves the server.
- **What the model sees:** a computed summary (recovery words, load, check-in, spots, weight trend, free/busy times
  without titles, recipe names, what you tell the coach). Never Garmin data itself, keys, links, names or e-mail.
- **Encryption key:** generated on first use as `secrets.key` next to the owner's Garmin key file (the persisted
  `garmin-key` volume in `deploy/`). Set `OPENCOACH_SECRETS_KEY` (base64, 32 bytes) only if you want to manage it.
  Losing the key means re-entering links and tokens (they show "koppel opnieuw").
- **A hosted model receives the summary below** (not the raw Garmin data); Garmin restricts passing its data to other
  services, so whether you use one is the self-hoster's decision. A local model keeps everything at home.
- **Owner-only env shortcut:** `OPENCOACH_COACH_PROVIDER=openai-compatible`, `OPENCOACH_COACH_BASEURL`,
  `OPENCOACH_COACH_MODEL`, `OPENCOACH_COACH_APIKEY`, `OPENCOACH_COACH_PROVIDERNAME` configure the first user's model
  from `backend.env` (shown as "set in the server configuration"). Other users always link their own.
- Other settings: `OPENCOACH_MEALIE_URL` (default Mealie address; the admin can also set it in the UI),
  `OPENCOACH_FOOD_OFFCONTACT` (your e-mail or URL, sent to Open Food Facts in the User-Agent
  `OpenCoach/<version> (<contact>)`; unset gives `self-hosted`),
  `garmincoach.coach.timeout` (90s per model call), `garmincoach.coach.turn-deadline` (110s per chat turn),
  `garmincoach.coach.daily-chat-limit` (40),
  `garmincoach.coach.image-hosts` (hosts of the model's base URL whose models all read photos, ADR 0029; default
  `generativelanguage.googleapis.com`; Gemini models behind Perplexity read photos too; any other model gets 422
  `PHOTO_UNSUPPORTED` for a photo),
  `garmincoach.coach.sunday-cron` (Sunday 18:00, sync zone: a proposal for who turned on "Hulp bij plannen", ADR 0051;
  the app and the web always say 18:00, so leave it), `garmincoach.coach.monday-cron` (default `0 0 7 * * MON`, sync
  zone: once more for who got nothing on Sunday, for example because the server was down).
- The synthetic stub stack uses a fake model, a stub Mealie and a stub calendar (`docker-compose.yml`, `backend-stub`).

## Configuration (`backend/app/src/main/resources/application.yml`)

Every property can be overridden with an environment variable, using Spring's relaxed binding with the `OPENCOACH_`
prefix. For example, `garmincoach.sync.backfill-days` becomes `OPENCOACH_SYNC_BACKFILLDAYS`. The older
`GARMINCOACH_SYNC_BACKFILLDAYS` spelling still works (the backend logs one line at start naming such old names); when
both are set, the `OPENCOACH_` one wins.

| Property | Default | Meaning |
|---|---|---|
| `garmincoach.sync.zone` | system zone | Time zone used for Garmin calendar dates ("today") |
| `garmincoach.sync.backfill-days` | 180 | How far back the first import goes |
| `garmincoach.sync.per-day-backfill-days` | 14 | Backfill window for endpoints that need one request per day |
| `garmincoach.sync.overlap-days` | 3 | Days re-fetched on every incremental run, to catch late sleep and HRV data (minimum 1) |
| `garmincoach.sync.max-activity-enrichment-attempts` | 3 | Failed attempts before an activity's detail, or its FIT file, leaves the normal queue (`FAILED`); after that it is tried again once a day, later once a week |
| `garmincoach.sync.max-activity-file-attempts` | - | Removed: renamed to `max-activity-enrichment-attempts` (it now covers detail and FIT file); the old name is ignored |
| `garmincoach.sync.max-route-decodes-per-run` | 200 | Stored FIT files re-decoded per sync run to backfill routes (local only, no Garmin call; ADR 0009 §6) |
| `garmincoach.garmin.request-timeout` | 30s | Overall deadline per Garmin request (headers and body) and connect timeout |
| `garmincoach.sync.daily-cron` / `frequent-cron` | `0 30 7 * * *` / `0 0 */2 * * *` | Sync schedule |
| `garmincoach.sync.enabled` | true | Master switch for sync |
| `garmincoach.retention.raw-days` | 90 | Garmin's raw JSON older than this is cleared every night (final; `0` = keep for ever; 1 to 29 counts as 30) |
| `garmincoach.retention.fit-file-days` | 1 | A decoded FIT file is deleted this many days after it was saved (`0` = keep) |
| `garmincoach.retention.failed-fit-file-days` | 30 | The same for a file a decoder failed on (`0` = keep) |
| `garmincoach.retention.garmin-cron` | `0 45 3 * * *` | When that job runs |
| `garmincoach.garmin.min-request-interval` | 250ms | Minimum time between requests to Garmin (rate limits are undocumented) |
| `spring.datasource.url` | `jdbc:postgresql://localhost:5432/garmincoach` | Database connection |

## REST API

| | |
|---|---|
| `GET /api/sync/status` | Whether sync is enabled, plus the last run and per-stream coverage |
| `GET /api/garmin/connection` | State of the Garmin key (`state`, `source`, `keySetAt`, `expiresOn`, `daysUntilExpiry`, ...), never the key |
| `PUT /api/garmin/key` | `{apiKey, expiresOn?}`: validate with Garmin, then save. 200, 400, 409, 422 or 502 |
| `DELETE /api/garmin/key` | Remove the saved key. 204, or 409 when the environment manages it |
| `POST /api/sync` | Start a sync. Returns 202 when started, 409 when a sync is already running, 503 when sync is disabled |
| `GET /api/dashboard?date=YYYY-MM-DD` | Daily dashboard: readiness score with factor contributions, baselines (7/28 days), sleep, HRV, Body Battery, resting HR, stress, activity, load (ADR 0004); plus that day's workouts, the top 3 effect cards (today only), the check-in and 14 days of you vs. Garmin (ADR 0008). `date` defaults to today |
| `GET /api/workouts?type=&before=&limit=` / `GET /api/workouts/{id}` | Workout list and per-workout response: the two mornings after, heart rate, comparison (ADR 0007) |
| `GET /api/insights` | What works for you: ranked personal effect cards (per type, recovery, time of day, back-to-back), with sample sizes and "not enough data yet" (ADR 0008) |
| `GET /api/checkin/today`, `PUT /api/checkin/today` | Today's energy check-in `{energy}` (1-5). Local data only, never sent to Garmin (ADR 0008, changed by ADR 0009) |
| `GET /api/home` | The home: today's body log, open parts, follow-ups due, today's call with reasons and recovery signs, last workout with route, pain patterns (ADR 0009) |
| `PUT`/`DELETE /api/body/today/{part}`, `PUT /api/body/today/{part}/follow-up` | Rate a body part today (`{kind, severity, tagActivityId?}`) or answer its follow-up (`{answer, tagActivityId?}`). Local data only (ADR 0009) |
| `GET /api/strength`, `GET /api/strength/exercises/{key}?days=` | Strength coach: open advice ("update Garmin workout X 18 → 20 kg", "add weight") and per-exercise progress, from the sets and Garmin workout in the stored FIT files. Nothing is written to Garmin (ADR 0015) |
| `PUT`/`DELETE /api/strength/exercises/{key}/settings`, `PUT /api/strength/advice/{id}/done\|dismiss`, `DELETE /api/strength/advice/{id}` | Rep range/sets/step per exercise; mark advice done or dismissed. Local data only (ADR 0015) |
| `GET /api/body/suggestions`, `GET /api/body/suggestions/{part}` | Pain-aware coach: stretches, mobility and strength exercises per open body-log spot (STRETCH / GENTLE / REST), physio line, strength advice held back where it hurts (ADR 0016) |
| `GET /api/exercises/{id}`, `GET /api/exercises/{id}/photos/{n}`, `PUT`/`DELETE /api/exercises/{id}/done` | Curated exercise library (free-exercise-db, bundled; `tools/library/`); Done also writes today's STRETCHING journal entry (ADR 0016) |
| `GET /api/days?limit=14` | Recent days: sleep, HRV, resting HR, Body Battery, stress, steps |
| `GET /api/activities?limit=20` | Recent activities, with their FIT and heart-rate sample status |
| `GET /api/activities/{id}/heart-rate` | Heart-rate series decoded from the FIT file |

## Tests

```bash
cd backend && ./gradlew build         # all backend tests; the app tests need Docker
cd frontend && npm run lint && npm run typecheck && npm test && npm run build
```

No test calls the real Garmin API. The HTTP behaviour is tested against WireMock. Every JSON fixture is validated
against Garmin's official OpenAPI spec (fetched from Garmin's docs at build time and pinned by checksum; never
committed), so the mocks cannot
drift from the real contract.

## Working with Claude Code

`CLAUDE.md` describes the architecture, the commands and the rules agents must follow. `agent-os/standards/` holds
the coding standards, and `.claude/agents/` defines the subagents (explorer, backend and frontend implementers,
test-writer, reviewer).
