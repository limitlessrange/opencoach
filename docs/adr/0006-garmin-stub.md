# ADR 0006: Synthetic Garmin stub for local development, integration and design

- Status: accepted
- Date: 2026-11-19
- Owners: architect (this ADR); backend-lead (build)

## Context
We need to run the full app with realistic data without the user's key and without their personal data:
- the designer needs every dashboard state, with no personal health data in agent context or screenshots;
- the 203-day integration check must run in a fresh clone or in CI;
- other people should be able to try GarminCoach without a key.

## Decisions

### 1. A small stub server, not static WireMock mappings
- New Gradle module `backend/garmin-stub`, package `dev.garmincoach.stub`. It is a JDK `HttpServer` app with no
  Spring. It depends on `garmin-client` only for the **generated models** and the FIT SDK.
- **Why not static WireMock mappings** (the initial proposal):
  - the data must always cover "about 90 days ending today", relative to the moment it is served;
  - today's running totals must grow during the day, so `daily_progress` snapshots (ADR 0005) differ hour to hour;
  - ranges and activity paging must behave like Garmin.

  Static mappings would need regenerating and can't do the second point.
- **Data generation is deterministic:** the same `(seed, calendarDate, today)` gives the same response, plus the time
  of day for today's partial totals. Scenarios are keyed relative to today, so the onboarding window is always about
  90 days back. As a result a stored calendar date changes character as days pass. With the persistent `postgres-stub`
  volume, re-seed by removing ONLY the stub volume when the layout looks shifted (README). **Never `down -v`**: in the user's
  compose project that also deletes `postgres-data`, the real data. The default seed is fixed and can be overridden
  with `STUB_SEED`.
- **Responses are built with the generated models** (effective spec) and serialized with Garmin's real shapes:
  - D1: date-times without an offset, `yyyy-MM-dd'T'HH:mm:ss.S`;
  - D2: epoch ms for the sleep timestamps;
  - D3/D5: string dates;
  - D4: a single fitness-age object;
  - D6: null heart-rate cells.

  The stub therefore speaks exactly the observed reality.
- **Endpoints:**
  - the token endpoint: any `ApiKey <non-empty>` returns an unsigned JWT that expires in 24 h;
  - every data endpoint the client calls (`GarminPersonalApiClient`), with the same paths, parameters and range
    behaviour;
  - activity search with paging;
  - activity detail;
  - the FIT download, as a ZIP holding a FIT file encoded with the SDK, with an HR series that matches the
    activity's average and max HR.

  Unknown paths return 404.

### 2. Synthetic data and scenarios
- Values are plausible and **obviously synthetic**.
  - Never derive them from the user's data, including its distributions. No agent reads the user's DB for this.
  - Use round, textbook ranges: sleep score 60–90, HRV 40–80 ms, resting HR 48–60, and so on.
  - Activity names make the origin clear, e.g. "Stub basketball", "Stub yoga".
- Window: about 130 days ending today (amended 2026-11-22, ADR 0011: trends need 90 values in a 180-day window; was 90). Today is day 0. The start-of-history onboarding rows below are therefore -129..-122 (were -89..-82), and the sync backfill of 180 days covers all of it.
- `STUB_SCENARIO` (amended 2026-11-22, ADR 0011): `default`, or `rest-paid-off`, which makes yesterday (day -1) a TAKE_IT_EASY day with no activity and today (day 0) a clearly good day with no worse sign, so `GET /api/home` shows the `REST_PAID_OFF` reason. In the default scenario today stays EASY (ADR 0009 H7). Amended 2026-12-02 (backlog N14, B5 proposal §10):
  `long-day` puts one 210-minute ride on every Sunday at 08:00 (no jitter) and no activity on every Monday (REST);
  other days follow the default history. The weigh-day seed `tools/stub/weigh-days-seed.sql` sets planned weigh days.

| Days (relative to today) | Scenario |
|---|---|
| -89..-82 | Start of history (onboarding). Our baselines aren't ready, **and** the stub, like Garmin during onboarding, omits the daily summary's `restingValue` and the HRV baseline band (HRV status `NONE`). Coverage is 0.45, so readiness is INSUFFICIENT_DATA. Baselines alone would leave coverage at 0.70, which gives OK. |
| -60..-54 | Gap week: no data on any endpoint (empty arrays or empty bodies). |
| -45..-40 | No Body Battery reports. BODY_BATTERY is MISSING. |
| scattered | `heartRateValues` with null cells (D6). |
| -20..-14 | Basketball streak: daily high training load, so the load ratio goes above 1.3. |
| -10..-4 | Yoga/recovery week: low load, high sleep scores, HRV above baseline. |
| -2 | Late ride 21:30, ends about 00:10 on day -1, with HR samples past the end: morning 1 = day -1 (ADR 0007 §1, after-midnight case), non-null `drop60s`/`drop120s`. Added for ADR 0007; the stub dashboard numbers for days -2 and -1 changed with it. |
| -1 | Basketball 19:00 with an HR tail past the end; morning 2 (today+1) is `NOT_YET`. Added for ADR 0007. |
| ADR 0008 §5 | Effect-card scenarios S1-S6: Sunday dip after the Saturday run, Tuesday 19:30 strength, 3 Friday hikes, today's 07:40 walk (both mornings `NOT_YET`). Defined in ADR 0008. |
| 0 (today) | Partial running totals that grow with the local time of day. Sleep, HRV, resting HR and Body Battery at wake are complete. |

### 3. Contract safety
- A test serves every endpoint for every day in the window (and a few out-of-range requests) and validates each
  response against the **effective spec**, reusing the `FixtureContractTest` validator. That includes the strict
  unknown-field walk.
- The stub can't drift from what has been observed live. A new deviation goes into the patch first, and the stub
  follows automatically through the generated models.
- A second test runs the real `GarminPersonalApiClient` against the stub for the whole window: every stream maps
  without error.

### 4. Running it
- **Docker** (amended 2026-11-19, backend-lead's proposal): compose can't override a service's env per profile, so
  profile `stub` has its **own four services**:
  - `garmin-stub` on 127.0.0.1:`${STUB_GARMIN_PORT:-18090}` (container port 8090);
  - `postgres-stub` with volume `postgres-stub` and no host port;
  - `backend-stub`: same image, `GARMINCOACH_GARMIN_BASEURL=http://garmin-stub:8090`,
    `GARMIN_PERSONAL_API_KEY=stub-key`, datasource -> `postgres-stub`, no key-file volume, on 127.0.0.1:`${STUB_BACKEND_PORT:-18081}`;
  - `frontend-stub`: `BACKEND_URL=http://backend-stub:8080`, on 127.0.0.1:`${STUB_FRONTEND_PORT:-13001}`.

  Host ports default to 18xxx/13001 and are configurable (amended 2026-11-19: :8090 clashed with an unrelated container
  on the user's machine).

  `backend-stub` sets its own `GARMINCOACH_SECURITY_ALLOWEDHOSTS`/`ALLOWEDORIGINS` (`backend-stub` and the stub frontend/backend host ports). The
  real `backend` is unchanged, so ADR 0002 §6 isn't weakened.
  `docker compose --profile stub up -d --build garmin-stub postgres-stub backend-stub frontend-stub` runs next to the
  real stack (:8080/:3000) and never touches its volumes. Name the four services: a bare `--profile stub up` also starts
  the unprofiled real `postgres`. This beats env-interpolating the real services, where one forgotten variable would point the real DB at
  the stub.
- **Binding:** outside a container the stub binds **127.0.0.1** by default (`STUB_BIND`). Inside its container it binds
  0.0.0.0, and compose publishes it on loopback only. See the retro 005 flaky-test root cause: wildcard binds on
  shared ports.
- **Without Docker:** `./gradlew :garmin-stub:run` (port from `STUB_PORT`, default 8090). Point a local backend at it
  with `GARMINCOACH_GARMIN_BASEURL=http://localhost:8090`.
- The backend base URL property already exists (`garmincoach.garmin.base-url`).

### 5. Policy
- UI and design work runs against the stub **by default**.
- Real data is used only for the integration check, and only with the user's consent. Even then, output is counts
  and structure only (verification standard).

## Consequences
- The designer, CI and new users get a complete and safe dataset, and every dashboard state is reachable on demand.
- One more module to maintain. The generated models keep it aligned with the spec automatically.
- Synthetic data can't reveal new real-world deviations. Only live syncs and `tools/garmin-shape-check.sh` can.

## Verification (2026-11-19, merge 892fc10 + 70804b7, architect as integrator)
*(Snapshot as of 892fc10. Later stub changes shift the band counts; e.g. 26c7ef6 pins TAKE_IT_EASY on days -15/-14,
scores 37-44 across seeds. The tests, not these numbers, are the reference.)*
- `clean build --rerun-tasks`: garmin-client 104, core 119, app 211, garmin-stub 128; all executed, 0 failures.
- Docker smoke, own compose project, on 18090/18081/13001: the startup sync SUCCEEDED (10 streams). The contract
  checker over 96 days through frontend-stub found 0 problems (READY 52, MODERATE 21, TAKE_IT_EASY 2,
  INSUFFICIENT_DATA 21). `tools/screenshot.mjs` on `/`: no overflow at 360/1440 in light and dark.
