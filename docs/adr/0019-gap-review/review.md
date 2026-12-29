ADR 0019 gap review (read-only). Base: worktree `<repo>`, branch t3/multi-user, HEAD 083be91. HEAD is origin/main including the ADR 0020 merge, not 1125ed5 as the brief says.

Verification:     Not run. The brief says read-only and no builds. Every finding below was checked against the code and line numbers cited, not inferred from the ADR text.

Must fix (ADR gaps, one proposed ruling each):

- G1 ADR 0019 l.25-27 vs AuthBootstrap.kt:20. V13 runs on a database that has data but an empty app_user.
  - Where this happens: with auth off (`tools/run-local.sh`, `--profile app`, the `postgres-stub` volume) the bootstrap returns early, so app_user is empty while the 28 tables hold real data.
  - What breaks: "only changes the structure" is false here. NOT NULL fails, or rows end up orphaned.
  - "bootstrap admin's id as a temporary default" cannot be a column DEFAULT (constants only), and nothing marks which user is the bootstrap admin.
  - RULING:
    - Owner = the user with the lowest id.
    - V13, when app_user is empty and any data table has a row: insert a placeholder owner (`username 'owner'`, `password_hash '!'`, ADMIN). Then backfill with `ADD COLUMN user_id bigint`, `UPDATE ... SET user_id = (SELECT min(id) FROM app_user)`, `SET NOT NULL`.
    - Startup with auth off and an empty app_user creates the same placeholder.
    - With auth on, the bootstrap "claims" a placeholder that is the only user: it sets the username and password from the environment and `must_change_password=false`.
    - With auth off, every request acts as the owner.
  - Acceptance: a migration test with three V12 states, checking user_id on every row and whether the placeholder exists:
    - 1 admin, and a row in each of the 28 tables;
    - no user, with rows;
    - empty.

- G2 l.37-38: the RLS mechanism does not work as written.
  - (a) `SET LOCAL` outside a transaction only prints a WARNING and does nothing. Most repository calls run in autocommit; only some methods are `@Transactional` (JdbcActivityRepository:30, JdbcJournalRepository:94). The sync cannot be one transaction, because state is saved per chunk so it can resume.
  - (b) `current_setting('garmincoach.user_id')` without missing_ok errors when the setting is unset. On a pooled connection after a SET LOCAL has ended, the value is `''`, and `''::bigint` errors. So "a forgotten WHERE returns nothing" is false: it errors.
  - (c) `@PersistenceTest` (PersistenceTest.kt, `@JdbcTest`) opens the rollback transaction before the test body runs.
  - RULING:
    - Policy: `USING/WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)`.
    - `UserScope.run(userId){}` is thread-bound and lives in `app` only. `core` stays explicit.
    - The app DataSource calls `set_config('garmincoach.user_id', <scope or ''>, false)` on EVERY connection checkout.
    - If a connection is already bound to the thread when a scope starts (a Spring transaction or a test transaction), it is set on that connection at entry and restored at exit.
    - Without a scope, no rows are visible and every write fails.
    - Who sets the scope: a filter after AuthFilter for requests; the scheduler per user (runs, snapshots, failStaleRuns); the admin reads per user.
  - Acceptance:
    - without a scope, SELECT returns 0 rows and INSERT fails;
    - a scope entered inside a `@PersistenceTest` transaction works;
    - a nested scope restores the previous user.

- G3 l.38: the app role.
  - All three composes connect as POSTGRES_USER `garmincoach` (docker-compose.yml:16,78; deploy/compose.yml:9). That user is a superuser, so it bypasses RLS completely.
  - No second role exists. A new required env var would crash the unattended Dockwatch update at night (deploy/README.md l.5, 42).
  - Roles are cluster-wide, and TestPostgres creates many databases in one container. A plain `CREATE ROLE` in V13 fails on the second database.
  - RULING:
    - V13 creates the NOLOGIN role `garmincoach_app` idempotently (DO block with IF NOT EXISTS plus `EXCEPTION WHEN duplicate_object`).
    - It grants SELECT/INSERT/UPDATE/DELETE on all tables, USAGE/SELECT on the sequences, and ALTER DEFAULT PRIVILEGES for future tables. No TRUNCATE.
    - The app pool runs `SET ROLE garmincoach_app` at checkout (the same hook as G2).
    - Flyway gets its own DataSource without that hook (`spring.flyway.user/password` = the datasource values), so it migrates as the owner.
    - No new env var and no deploy change. This needs superuser or CREATEROLE, which all three composes have.
  - Fix the ADR text at l.42: "no `user_id` AND no policy" must be OR, plus `relrowsecurity` true.
  - Acceptance:
    - `current_user` on the app pool = garmincoach_app;
    - the role is not superuser, not BYPASSRLS, and owns no table;
    - a fresh database starts (the role does not exist before V13);
    - deleting a user cascades through all 28 tables (counted over the owner connection).

- G4 Existing tests under RLS go silently vacuous.
  - Tests read raw tables through the injected JdbcTemplate, which is now RLS-bound. Absence assertions then pass without proving anything, e.g. SyncEndToEndTest.kt:260 `count("sync_state","backfill_completed_at IS NULL")).isZero()`.
  - TRUNCATE (SyncEndToEndTest:109) ignores RLS and needs a grant.
  - RULING:
    - Test setup and inspection SQL goes through the owner connection (`TestDatabase`, which already exists).
    - Every zero or absence assertion is paired with a positive assertion on the same table.

- G5 §3, l.46-52: key paths, env key, token cache.
  - The admin's existing key lives at GARMIN_PERSONAL_API_KEY_FILE. Under `users/<id>/` it would no longer be found, so the server's sync silently stops after the nightly update.
  - A move at startup would be a second writer, which CLAUDE.md forbids.
  - The "bootstrap admin" that the env key belongs to does not exist with auth off (stub `stub-key`, `--profile app`).
  - "map keyed by UserId" cannot live in garmin-client (module boundary).
  - RULING:
    - Owner = the existing key file plus GARMIN_PERSONAL_API_KEY (the env var still wins).
    - Every other user: `<parent of that file>/users/<id>/connect-personal-api-key`, written by the same EnvironmentOrFileApiKeySupplier with an empty env map. garmin-client is unchanged.
    - `app` keeps one GarminPersonalApiClient per user (its own token and pacer). It is dropped when that user's key is saved or deleted, and when the user is deleted.
    - Deleting a user removes their key file and directory through `remove()`.
    - The owner cannot be deleted or disabled: `409 OWNER_PROTECTED`. That way the env key and the legacy file never pass to another person.
  - Also define what counts as a "rejection": a 401/403 from the token endpoint, or a 401 that persists. A 403 on a data request is Forbidden (http-failure-modes) and never marks the key rejected.
  - For non-owners, disabledReason must not mention the env var or server paths (SyncConfiguration.kt:69-76).

- G6 §4: sync and snapshots per user are undefined.
  - RULING:
    - A round (startup, daily, frequent) is one executor task over the enabled users that have a key, ordered by id.
    - Unauthorized: that user's connection becomes INVALID, and the round continues.
    - RateLimited or interrupt: the round ends.
    - Availability (sync enabled, key present, user exists and is enabled) is checked again before each stream, so disabling or deleting a user stops their run at the next stream. The foreign key keeps orphaned rows out.
    - A scheduled tick while any run is busy is skipped for everyone, as today.
    - POST /api/sync returns 409 ALREADY_RUNNING when any run is busy.
    - `GET /api/sync/status.running` is true only for a run of THIS user.
    - failStaleRuns runs for every user.
    - The snapshot tick loops over users. SyncService.kt:61 `lastAttempt` becomes a map per user.
    - The cron zone stays `garmincoach.sync.zone`.

- G7 §5: the per-user zone has no way in.
  - No endpoint sets it, and SQL cannot default to an app property.
  - The zone is injected through the constructor in 14 places: SyncSettings and the scheduler cron, GarminConnectionService, DashboardController:38, the Workout/Status/Healing/Insights/BodyCoach/Home/Body/Journal/JournalInsights/History/Strength/Checkin services, and STUB_ZONE.
  - RULING: defer §5. No `zone` column. Everyone uses garmincoach.sync.zone. Record it in next-levels.

- G8 §6: the admin contract has no statuses.
  - RULING:
    - **Common:** auth off -> `404 AUTH_DISABLED`; not an admin -> `403 ADMIN_REQUIRED`; unknown id -> `404 USER_NOT_FOUND`.
    - **POST:**
      - the username is normalized as at login, else `400 INVALID_USERNAME`; taken -> `409 USERNAME_TAKEN`;
      - password rules -> `400 PASSWORD_TOO_SHORT|LONG`;
      - a bad role or shape -> `400 INVALID_USER`;
      - `201` with the list item.
    - **GET:**
      - users ordered by id;
      - plus `mustChangePassword`;
      - `lastSyncAt` = finishedAt of the newest SUCCEEDED or PARTIAL run, else null (needs a null example and fixture);
      - `hasGarminKey` = a key source exists.
    - **PUT disabled and DELETE:**
      - `409 CANNOT_CHANGE_SELF`;
      - `409 LAST_ADMIN` (no enabled ADMIN would be left);
      - `409 OWNER_PROTECTED`.
      - Disabling deletes the user's sessions. Re-enabling returns 204.
  - DECISION NEEDED: a user who forgets their password can only recover by being deleted, which loses all their data. Either add `PUT /api/admin/users/{id}/password {initialPassword}` (204; sets must_change_password and ends their sessions), or write it down as "not doing".

- G9 l.75: password-change-required. The clients have no way to find out about it.
  - RULING:
    - `/api/auth/session` user gains `mustChangePassword`.
    - Order: ADR 0002 filter -> AuthFilter -> gate -> endpoint. The gate applies only with auth on and exempts `/api/auth/*`.
    - Bootstrap, reset and claim set the flag false; admin create sets it true; a successful password change sets it false. Optional: `400 PASSWORD_UNCHANGED`.
    - **Web:** the login page reads the session and goes to `/password?next=`. `apiFetch` redirects on a 403 with this code. Today lib/api.ts:208 shows any 403 without a known code as "blocked". The `/password` page sits outside the app shell.
    - **App:** on the flag or the 403, show a blocking screen with text and Log out, no link. The app's server URL may be the backend port, where there is no web app.

- G10 §1: keys and foreign keys need a full table in the ADR.
  - `journal_moment` is keyed on moment_id = `<type>-<epochSecond>` (MomentDetector.kt:48), which collides across users, certainly on the stub.
  - These need `user_id` in the key: `strength_advice_state(advice_id)`, `strength_exercise_setting(exercise_key)`, `heart_rate_zones(sport)`, `vo2_max(date, sport)`, `daily_progress`, `exercise_done`.
  - Five activity children need foreign keys on `(user_id, activity_id)`. `body_battery_sample` and `body_battery_event` need `(user_id, calendar_date)`.
  - `body_log` must use `ON DELETE SET NULL (rating_tag_activity_id)` (PG15+). Otherwise it also sets user_id to NULL and the delete fails.
  - Indexes need `user_id` first. `sync_run` keeps its id PK.
  - Another user's ids in a path behave exactly like unknown ids (no 403).

- G11 l.41 + §8: the cross-user test cannot catch a leak as written.
  - The stub serves identical data for every key (StubServer.kt:156), so both users have the same ids and values.
  - RULING:
    - Seed user B with data A can tell apart (different values, plus dates and ids A does not have).
    - A's responses must equal A's responses when A is the only user.
    - Enumerate the endpoints from RequestMappingHandlerMapping. Fail on any endpoint that is neither covered nor on the allow-list.
    - Path variables get B's ids.
    - Mutations made as A leave B's rows byte-identical.
    - Run with auth on.

- G12 l.84-85: "the stub stack seeds two users" contradicts the stub setup.
  - The stub runs with auth off, so you cannot switch users.
  - Its data is the same for every key.
  - No seeding path exists, and adding one would be a second way to create users.
  - RULING: drop the sentence. G11 is the proof. Keep the documented override for manual checks.

- G13 V13 runs unattended (Dockwatch).
  - An older image cannot start after V13 (deploy/README.md l.67).
  - The web and backend images update separately.
  - RULING:
    - Push the level to origin/main only when it is complete. Never push main while it is half merged.
    - Run `pg_dump` before that push (one command in the deploy README).
    - The new web treats a 404 on `/api/admin/users` as "hide Users", and a missing `mustChangePassword` as false (like R9).

Should fix:
- UserScope filter, gate and admin check are security controls (secrets.md): always registered, typed flag, a test with a non-canonical true value.
- Extend TestIsolationTest:
  - per-user paths for ids 1..3 resolve under `build/no-garmin-key/`, and those suppliers return null;
  - the path builder accepts only a positive Long.
  - Tests that write keys keep using a temp dir. Both test forks share `build/no-garmin-key`, and every fresh database has user id 1, so a write there leaks between tests.
  - A Gradle `doFirst` wipes that directory.
- After the slices are merged: a source-hygiene test that every SQL string in `app/persistence` that touches a data table contains `user_id`. This enforces §2's "no query may lack `user_id`".
- The placeholder hash `!` makes BCrypt log a WARN on every login attempt as `owner`. Treat the placeholder like an unknown user (dummy hash).

Nits:
- The count of 28 tables in V1-V11 is correct; list all 28 by name in the ADR.
- The existing copy "Er loopt al een synchronisatie." is still true when another user's run is busy.

Checked and fine:
- no async or parallel work in core/app, so a thread-bound scope is safe;
- the web proxy needs no new headers;
- pacing is per client, but runs are serialized by the lock;
- `ON CONFLICT` under RLS is fine once the key includes `user_id`;
- the 28-table inventory is complete;
- CLAUDE.md's "Never" line is already rewritten.

Words (new strings and states; the lead writes NL+EN):
- **Settings -> Users:**
  - title; columns: username, role (Admin/User), created, status (Active/Disabled), Garmin key (Linked/Not linked), last sync (Never);
  - badge "Has not changed the initial password yet";
  - Add user: username, initial password, role, the username-rule hint, Create, and the success text "give X the initial password; they choose their own at first login";
  - Disable/Enable, with confirm "X can no longer log in and is not synced";
  - Delete, with confirm "Deletes X and ALL their data; cannot be undone";
  - error texts for INVALID_USERNAME, USERNAME_TAKEN, INVALID_USER, CANNOT_CHANGE_SELF, LAST_ADMIN, OWNER_PROTECTED, USER_NOT_FOUND, ADMIN_REQUIRED.
- **/password page:**
  - title "Choose a new password", with the explanation "set by the admin";
  - fields: initial password, new, repeat; plus the repeat-mismatch text;
  - PASSWORD_UNCHANGED, if adopted.
- **App:** PASSWORD_CHANGE_REQUIRED screen text plus Log out.
- **Non-owner disabledReason:** "No Garmin key yet: enter yours in Settings."
- **Admin password reset:** only if G8's reset is adopted.

Task split (on one level branch, pushed only at the end):
- T0 foundation (one backend implementer, serial; opus review):
  - V13 with everything except `zone`: column, keys, foreign keys, indexes, `must_change_password`, role, grants, RLS;
  - the column default `NULLIF(current_setting(...), '')::bigint` as a staging safety net;
  - UserScope and the checkout hook; Flyway on its own DataSource;
  - owner, placeholder and claim; resolving CurrentUser to the owner when auth is off;
  - every `ON CONFLICT` target updated;
  - the owner test connection;
  - schema, role and migration tests (3 states); fail-closed tests; the cascade test.
  - Acceptance: every existing test green with unchanged behaviour. With RLS and the default in place, adapters not yet migrated stay correct.
- Then in parallel. Each slice changes its own ports and every caller of them:
  - S1 sync and keys: rounds, per-user clients and key paths, ConnectionService, snapshots, failStaleRuns, stop on disable/delete. Tests use two WireMock keys matched on the Authorization header.
  - S2 read models: Overview, DashboardInputs, Workout, Status, Insights, History queries, their services and controllers.
  - S3 user-entered data: journal, body, check-in, exercise-done, strength settings and advice.
  - S4 admin API and the gate.
  - T3 cross-user test (test-writer), after S2 and S3.
  - Web: Users page, /password page, redirect.
  - App: the 403 handling and the flag.
  - Architect: standards §9 and the deploy README.
  - Conflicts are limited to the Configuration classes and HomeService call sites; the lead merges them in sequence.
- Too large for one implementer: T0 is at the limit. Splitting S2+S3 further, or doing all port changes in one task, would be over 150 files.

Self-assessment:
- The brief named the wrong base SHA.
- What took most time: the transaction and pool behaviour, and the superuser in the composes. These shape the RLS design more than the ADR suggests.
