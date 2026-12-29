# ADR 0019: Multiple users, each with their own Garmin data

- Status: accepted (2026-11-24; user: "Yes", after section 0 was put to them). Built as its own level after ADR 0018. Builds on ADR 0018 (login with users). The user chose "real multi-user": each
  person logs in to the same instance and sees only their own Garmin data, from their own key.
- Amended by ADR 0049, from the moment each step is built: a person downloads their own data and deletes their own account (#45), chooses how long it
  stays (#46), and an admin can turn off someone's second step (#47).

## 0. This reverses a deliberate rule, so it needs your explicit decision
- **Garmin Personal API terms** (`agent-os/product/garmin-api-research.md`): the key may be used only by you, for
  your own use. It may not be shared, and the API is "not intended for commercial applications serving multiple end
  users". Several people's keys in one instance that you run is, at best, a grey zone: it is no longer "a tool you run
  for your own use". Garmin can revoke keys. The business program that does allow this is closed to new applications.
- **This project:** `CLAUDE.md` says "Never add multi-user features", and `agent-os/standards/database/migrations.md`
  says "single-tenant by design: no `user_id`".
- **If accepted:** both rules are rewritten (section 9). The instance stays non-commercial and invite-only (no
  sign-up). Every user brings and enters their own key, and a key is never shared between users.

## 1. A tenant column on every data table
- Every table that holds Garmin data, or data derived from or entered about it, gets
  `user_id bigint NOT NULL REFERENCES app_user (id) ON DELETE CASCADE`. That covers 28 tables in V1-V11:
  `daily_summary`, `sleep`, `hrv`, ..., `strength_*`, `exercise_done`, `journal_*`, `body_log`, `morning_checkin`,
  `sync_state`, `sync_run` and `garmin_connection`.
- Primary keys and unique keys become `(user_id, <natural key>)`. For example: `daily_summary (user_id,
  calendar_date)`, `activity (user_id, activity_id)`, `sync_state (user_id, stream)`. Upserts stay idempotent on the
  new key (`ON CONFLICT (user_id, ...)`). `garmin_connection` loses its `CHECK (id = 1)` single-row trick and is
  keyed by `user_id`.
- **Migration V13** (one file, in a transaction): add the column with the bootstrap admin's id as a temporary
  default, backfill, drop the default, then rebuild the keys and foreign keys. Existing data becomes the admin's data,
  so nothing is lost. If V13 runs when `app_user` is empty (a fresh install), it only changes the structure.
- Deleting a user deletes all of their data (cascade). The admin UI says so before it happens.

## 2. Isolation: explicit, tested, and enforced by the database
- **Core:** every port and use case that touches user data takes a `UserId` parameter (a value class in `core`). There
  is no ambient or thread-local user in `core`; it stays free of Spring and HTTP, and can be tested with in-memory
  fakes.
- **App:** the web layer passes `CurrentUser.id` (ADR 0018) down. The scheduler passes the id of the user it is
  syncing. No query on a data table may lack `user_id = :userId`.
- **Database guard (defence in depth):** Postgres row-level security on every data table, with a policy of
  `user_id = current_setting('garmincoach.user_id')::bigint`. A small `UserScope` wrapper sets it per transaction
  (`SET LOCAL`). The application connects as a role that cannot bypass RLS; Flyway uses the owner role. A forgotten
  `WHERE` then returns nothing, instead of someone else's data.
- **Tests:**
  - A cross-user integration test seeds two users and calls every endpoint as user A: none of user B's rows may appear.
  - A schema test fails if a table has no `user_id` and no RLS policy, unless it is on a short allow-list
    (`app_user`, `auth_session`, `flyway_schema_history`).

## 3. A Garmin key per user (ADR 0002, per user)
- Key files per user: `<key dir>/users/<user id>/connect-personal-api-key`. The same single atomic writer and the
  same 0600/0700 rules apply. The one code path stays one code path, now with a user id.
- `GARMIN_PERSONAL_API_KEY` (the environment variable) applies only to the bootstrap admin. With multiple users,
  using the UI is recommended.
- The token cache is per user (a map keyed by `UserId`). Each key is used only for its own user's sync.
- Garmin's rejection of a key (`401`/`403`) marks only that user's connection as rejected.

## 4. Sync per user
- `sync_state` and `sync_run` are per user. The scheduler runs the same schedule (startup, 07:30, every 2 hours)
  over all enabled users that have a key, **one user at a time**, so the pacing and back-off of ADR 0001 still apply
  to all calls together. The process-wide lock stays (one run at a time), and a run is now for one user.
- "Sync now" only syncs your own data. When another user's run is busy, it returns the existing `ALREADY_RUNNING`.
- Snapshots (ADR 0005) are taken per user on the same schedule.

## 5. Time zone per user
- `app_user.zone` (IANA zone, default `garmincoach.sync.zone`). Everything that asks for "today" for a user uses that
  user's zone. Ports that need a date get it from the caller, which is already the rule (injected `Clock` plus zone),
  now chosen per user.

## 6. User management (ADMIN only)
| Method | Path | Body / response |
|---|---|---|
| `GET` | `/api/admin/users` | `[{id, username, role, createdAt, disabled, hasGarminKey, lastSyncAt, mustChangePassword}]`; never any key or hash |
| `POST` | `/api/admin/users` | `{username, initialPassword, role}` -> `201`; the user is asked to change the password at first login |
| `PUT` | `/api/admin/users/{id}/disabled` | `{disabled}` -> `204`; disabling ends the user's sessions and stops their sync |
| `PUT` | `/api/admin/users/{id}/password` | `{initialPassword}` -> `204` (U8) |
| `DELETE` | `/api/admin/users/{id}` | `204`; deletes the user and ALL of their data; you cannot delete yourself or the last admin |

- An admin cannot see another user's Garmin data, through the API or the UI. The admin role is for managing accounts,
  not for viewing data.
- `app_user.must_change_password`: when it is true, every endpoint except `/api/auth/*` returns
  `403 PASSWORD_CHANGE_REQUIRED` until the password is changed.

## 7. Clients
- **Web:** Settings -> Users (admin only), and the first-login password change. Everything else is unchanged, because
  the session decides whose data you see.
- **iPhone/iPad:** handles `PASSWORD_CHANGE_REQUIRED` with its own password change form (ADR 0021 R33, 2026-11-29;
  originally: sending you to the web app). Users (admin) are managed in the app too (R32).

## 8. Stub and tests
- The garmin-stub accepts any key and serves the same synthetic data, so two stub users both get data. The stub
  stack seeds two users, so the isolation can be seen in the UI.
- Every existing test that touches user data gets a user. The fakes in `core` key by `UserId`.

## 9. Rules to rewrite on acceptance
- `CLAUDE.md` "Never": replace "multi-user features" with "sharing one Garmin key between users, sign-up, or
  commercial use".
- `agent-os/standards/database/migrations.md`: replace "single-tenant by design" with "every data table has
  `user_id`, is part of the key and is covered by RLS (ADR 0019)".
- `agent-os/standards/global/secrets.md`: key files per user.

## Rulings from the gap review (2026-11-24, before the first brief)
The full review with code references: `docs/adr/0019-gap-review/review.md`. These rulings override the sections above
where they differ. User decisions: U8 (admin password reset), U7 (zone deferred), U13 (release).

- **U1 Owner and V13 on any database.** The owner is the user with the lowest id. In V13: if `app_user` is empty and
  any data table has a row, first insert a placeholder owner (`username 'owner'`, `password_hash '!'`, `ADMIN`). Then
  for each table, `ADD COLUMN user_id bigint`, `UPDATE ... SET user_id = (SELECT min(id) FROM app_user)`, then
  `SET NOT NULL` (no DEFAULT on the column).
  - At startup with auth off and an empty `app_user`, the same placeholder is created. With auth off, every request and
    every sync acts as the owner.
  - With auth on, the bootstrap claims a placeholder that is the only user: it sets the username and password from the
    environment and `must_change_password=false`.
  - The placeholder is treated like an unknown user at login (dummy hash), so it never logs a BCrypt WARN.
  - Migration test with three V12 states: (a) 1 admin and rows in all 28 tables; (b) no user, with rows; (c) empty.
- **U2 RLS mechanism.**
  - Policy: `USING/WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)`.
  - `UserScope.run(userId) {}` is thread-bound and lives in `app` only. `core` stays explicit with `UserId`.
  - The app DataSource sets `set_config('garmincoach.user_id', <scope or ''>, false)` on EVERY connection checkout.
  - A connection already bound to the thread (a Spring or test transaction) is set when a scope starts and restored
    when it ends.
  - Without a scope, no rows are visible; an INSERT fails, an UPDATE or DELETE changes 0 rows.
  - Scopes are set by: a filter after AuthFilter (requests); the scheduler per user (runs, snapshots,
    `failStaleRuns`); the admin service per user.
  - Tests:
    - no scope gives 0 rows on SELECT and a failing INSERT;
    - a scope inside a `@PersistenceTest` transaction works;
    - a nested scope restores the outer user.
- **U3 App role.**
  - V13 creates the NOLOGIN role `garmincoach_app` idempotently (DO block, `IF NOT EXISTS` +
    `EXCEPTION WHEN duplicate_object`).
  - Grants: SELECT/INSERT/UPDATE/DELETE on all tables, USAGE/SELECT on sequences, and ALTER DEFAULT PRIVILEGES for
    future tables. No TRUNCATE.
  - The app pool runs `SET ROLE garmincoach_app` at checkout (the same hook as U2).
  - RLS guards against a forgotten filter, not against injected SQL (`RESET ROLE` or `set_config` undo it); a separate
    LOGIN role needs an env var and a deploy change and is deferred (next-levels).
  - Flyway gets its own DataSource without the hook, so it migrates as the owner.
  - No new env var and no deploy change.
  - The schema test fails on a table that has no `user_id` OR no policy, or where `relrowsecurity` is false.
  - Tests:
    - `current_user` on the app pool is `garmincoach_app`;
    - the role is not superuser, not BYPASSRLS, and owns nothing;
    - a fresh database starts;
    - deleting a user cascades through all 28 tables (counted over the owner connection).
- **U4 Existing tests under RLS.** Test setup and inspection SQL goes through the owner connection (`TestDatabase`).
  Every zero or absence assertion is paired with a positive assertion on the same table. Exception: inside a rolled-back
  `@PersistenceTest` transaction the inspection runs on the test's connection in the owner scope (the owner connection
  cannot see uncommitted rows); the pairing rule still applies.
- **U5 Garmin keys.**
  - The owner uses the existing key file plus `GARMIN_PERSONAL_API_KEY` (the env var still wins).
  - Every other user: `<parent of that file>/users/<id>/connect-personal-api-key`, written by the same
    `EnvironmentOrFileApiKeySupplier` with an empty env map. The single writer stays single.
  - `garmin-client` is unchanged. `app` keeps one `GarminPersonalApiClient` per user (own token and pacer), dropped when
    that user's key is saved or deleted, or the user is deleted.
  - Deleting a user removes their key file and directory.
  - Only a 401/403 from the token endpoint, or a 401 that persists, marks that user's key as rejected. A 403 on a data
    request stays Forbidden.
  - A non-owner's `disabledReason` never mentions env vars or server paths.
  - `TestIsolationTest`:
    - per-user paths for ids 1..3 resolve under `build/no-garmin-key/`, and those suppliers return null;
    - the path builder accepts only a positive Long;
    - a Gradle `doFirst` wipes that directory.
- **U6 Sync and snapshots per user.**
  - A round (startup, daily, frequent) is one executor task over the enabled users that have a key, ordered by id.
  - On a user's Unauthorized, that connection becomes INVALID and the round continues. RateLimited or an interrupt
    ends the round.
  - Availability is checked again before each stream, so disabling or deleting a user stops their run at the next
    stream.
  - A scheduled tick while any run is busy is skipped for everyone. `POST /api/sync` returns `409 ALREADY_RUNNING`
    when any run is busy (the existing copy still fits).
  - `status.running` is true only for this user's run. `failStaleRuns` runs for every user.
  - The snapshot tick loops over users, and `lastAttempt` becomes a map per user.
  - The cron zone stays `garmincoach.sync.zone`.
- **U7 Zone per user: deferred (user decision).** Section 5 is not built. There is no `zone` column; everyone uses
  `garmincoach.sync.zone`.
- **U8 Admin contract** (user decision: include the password reset).
  - Common to every admin endpoint:
    - auth off -> `404 AUTH_DISABLED`;
    - not an admin -> `403 ADMIN_REQUIRED`;
    - unknown id -> `404 USER_NOT_FOUND`.
  - `POST`:
    - the username is normalised as at login, else `400 INVALID_USERNAME`;
    - a taken username -> `409 USERNAME_TAKEN`;
    - password rules -> `400 PASSWORD_TOO_SHORT|PASSWORD_TOO_LONG`;
    - a bad role or shape -> `400 INVALID_USER`;
    - success -> `201` with the list item.
  - `GET`: users ordered by id, each with `mustChangePassword`.
    - `lastSyncAt` is the `finishedAt` of the newest SUCCEEDED or PARTIAL run, else null.
    - `hasGarminKey` is true when a key source exists.
  - `PUT .../disabled` and `DELETE`:
    - your own account -> `409 CANNOT_CHANGE_SELF`;
    - no enabled ADMIN would be left -> `409 LAST_ADMIN`;
    - the owner -> `409 OWNER_PROTECTED` (the owner cannot be disabled or deleted, so the env key and the legacy key
      file never pass to someone else).
    - Disabling ends that user's sessions. Re-enabling returns `204`.
  - New: `PUT /api/admin/users/{id}/password {initialPassword}` -> `204`. It sets `must_change_password`, ends that
    user's sessions, and uses the same password rules.
- **U9 Password change required.**
  - The `user` object in `/api/auth/session` gains `mustChangePassword` (a missing field means false, as R9).
  - Order: ADR 0002 filter -> AuthFilter -> UserScope -> gate -> endpoint. The gate applies only with auth on and
    exempts `/api/auth/*`. It returns `403 PASSWORD_CHANGE_REQUIRED`.
  - The flag is set to false by bootstrap, reset, claim and a successful password change. It is set to true by admin
    create and admin password reset.
  - A new password equal to the current one -> `400 PASSWORD_UNCHANGED`.
  - **Web:** the login page and `apiFetch` (on that 403) go to `/password?next=`, a page outside the app shell. A 404
    on `/api/admin/users` hides "Users".
  - ~~**App:** on the flag or the 403, show a blocking screen with the text and "Log out". It has no link, because the
    app may talk to the backend port, where there is no web app.~~ Amended 2026-11-29 by ADR 0021 R33: the app shows
    the password change form itself (the web's `admin.password.*` words, "Uitloggen" as the bar's cancel); the server
    gate is unchanged; the app opens only after the session reports `mustChangePassword=false`.
- **U10 Keys and foreign keys.**
  - Every unique or primary key in the 28 tables gets `user_id` first, including:
    - `journal_moment(moment_id)` (ids collide across users);
    - `strength_advice_state(advice_id)`, `strength_exercise_setting(exercise_key)`;
    - `heart_rate_zones(sport)`, `vo2_max(calendar_date, sport)`;
    - `daily_progress`, `exercise_done`.
  - The five activity child tables reference `(user_id, activity_id)`. `body_battery_sample` and `body_battery_event`
    reference `(user_id, calendar_date)`.
  - `body_log` uses `ON DELETE SET NULL (rating_tag_activity_id)` (PG15+).
  - Indexes lead with `user_id`. `sync_run` keeps its id PK and gets `user_id`.
  - Another user's id in a path behaves exactly like an unknown id (404, never 403).
- **U11 Cross-user test.**
  - Seed user B with data that A can tell apart: different values, plus dates and ids A does not have.
  - A's responses must equal A's responses when A is the only user.
  - Endpoints are enumerated from RequestMappingHandlerMapping. The test fails on any endpoint that is neither covered
    nor on the allow-list.
  - Path variables carry B's ids.
  - Mutations made as A leave B's rows byte-identical.
  - Runs with auth on.
- **U12 Stub.** Drop "the stub stack seeds two users" (section 8). The stub runs with auth off as the owner, and U11
  is the proof of isolation.
- **U13 Release (user decision).** The level is merged to `main` only when complete and verified. Never merge or push
  `main` while it is half done: Dockwatch pulls `main` images at night. User decision (2026-11-24, later): a backup
  before the merge is NOT required and losing data is accepted as a risk; `deploy/README.md` keeps one optional
  `pg_dump` line. The migration design (U1: existing data becomes the owner's) is unchanged.
- **U14 Security controls** (secrets.md, retro 019 P2). The UserScope filter, the gate and the admin check are always
  registered and read a typed flag. Each has a test that sets a non-canonical true value. After all slices are in,
  a source-hygiene test checks that every SQL string in `app/persistence` that touches a data table mentions `user_id`.

- **U15 Staging default stays (clarifies U1).** `user_id` keeps `DEFAULT NULLIF(current_setting('garmincoach.user_id',
  true), '')::bigint` (owner-connection tooling and the stub seeds rely on it). It is a safety net only: the U14
  source-hygiene test requires every SQL string in `app/persistence` that touches a data table, INSERT column lists
  included, to name `user_id`, and it fails on `RESET ROLE`, `SET ROLE`, `SET SESSION AUTHORIZATION`,
  `set_config('role'` or `garmincoach.user_id` outside `UserScope`.
- **U16 Role setup repairs itself.** The role and its grants are (re)applied by a Flyway `afterMigrate` callback on every
  start as the owner (a restored `pg_dump` into a new cluster has no role). The grant uses `WITH SET TRUE` and works
  for a superuser or CREATEROLE login; `flyway_schema_history` is not granted to the app role.
- **U17 Admin details.** Malformed JSON on `/api/admin/*` is `400 INVALID_USER`. `OWNER_PROTECTED`/`LAST_ADMIN` apply to
  disabling and deleting (re-enabling is allowed); `CANNOT_CHANGE_SELF` applies to `PUT .../disabled` on yourself; the password
  reset on your own row or the owner is allowed by the API (the web disables it on your own row). Check order: auth off,
  401, `ADMIN_REQUIRED`, `USER_NOT_FOUND`, shape, username, password, taken. `GET` items and `/api/auth/session`
  carry `mustChangePassword`. Backend `disabledReason` texts stay English (existing practice); `sync.noKeyNonOwner`
  uses the EN text. With auth off a sync round syncs the owner only.
- **U18 Snapshot tick.** A RateLimited failure of one user's snapshot ends the snapshot tick like it ends a round (U6).
  Deleting a user: sessions end and the row is deleted first, then the key directory is removed (a concurrent key save
  cannot leave an orphan file: the key write and the removal share one lock, and the write checks under it that the
  row still exists; Garmin's key check runs outside the lock, a save for a deleted user answers 401).
- **U19 Hardening (backlog batch 2, lead 2026-12-02; `docs/user-tests/2026-12-02-backlog-plan.md` Z2-Z7).**
  1. **A separate LOGIN role (Z2).** Optional env `GARMINCOACH_DB_APP_USERNAME` / `GARMINCOACH_DB_APP_PASSWORD`
     (password also as `_FILE`). When set, the runtime pool connects as that login role: not the owner, no
     `BYPASSRLS`, member of the U16 app role only, so an injected `RESET ROLE` gains no owner rights (no DDL, DROP,
     `COPY … PROGRAM`, Flyway history); RLS still depends on the user setting, see the U19.6 residual. Flyway keeps the
     owner credentials; the U16 `afterMigrate` callback creates/repairs the login role and its membership when the
     name is configured (the password is set from the env, never logged). When unset, everything works as today and
     one WARN at start says RLS is not an injection boundary. `deploy/compose.yml` passes the vars;
     `deploy/README.md` gets the exact server steps (a user-side step; the deploy must not break before it is done).
     *Since 2026-12-17 the image always uses a login role and runs Flyway in a process of its own (ADR 0046 §1.4).*
  2. **Drop the staging default (Z3).** A new migration removes the `user_id` column defaults (V13-V22); the stub seeds
     and owner tooling name `user_id`. The U14 source-hygiene test stays.
  3. **Orphan key sweep (Z4).** At start, key directories under the key root without an `app_user` row are removed
     through `UserKeyStore.removeUser` (logged as ids only, never key content); the owner's key path is never touched.
  4. **U17 order (Z5).** For `PUT /api/admin/users/{id}/{disabled,password}` the id is checked before the body:
     an unknown id answers `404 USER_NOT_FOUND` even with an unparseable body.
  5. **Test hygiene and U18 follow-ups (Z6, Z7):** the MockMvc classes that still use `OwnerScopeExtension` get
     `@NoOwnerScope` where they need no owner scope; wiring tests for the `forgetUser`/`removeUser` cleanup and for the
     production `userExists` lambda; a save refused for a deleted user drops (does not re-create) that user's key
     source and client; a DELETE committed between `storeKey` and `markKeySet` answers 401 (not 500) and leaves no
     file.
  6. **Build readings (accepted):** the login role is set up by a Kotlin Flyway callback after `afterMigrate.sql` (the
     password travels only as a SCRAM hash, never in SQL text or placeholders); it is `NOINHERIT` and a member of the
     app role `WITH INHERIT FALSE, SET TRUE`, so after an injected `RESET ROLE` it holds no table privileges at all; V38
     drops the `user_id` defaults; the stub seeds name `user_id` and refuse to run with zero or several users.
     **Accepted residual:** an injected `set_config('garmincoach.user_id', …)` can still change the scope, because
     any role may set that setting. Injection itself is prevented by parameterised SQL and the U14 hygiene test; a
     scope the connection cannot forge (signed token or per-user roles) is not planned.
- **U20 A screenshot sent as feedback (architect 2026-12-04, ADR 0032 §3; backlog B26).** §6 "an admin cannot see
  another user's data" stands. A screenshot the person chose to attach to their feedback, after the warning next to
  the picker, is a message to the admins like the feedback text, not data an admin browses. The one admin read is
  `GET /api/admin/feedback/{userId}/{id}/screenshot`: a single `feedback` row by sender id and its random id from the
  issue link, in the sender's `UserScope`; no list endpoint, no other table. The row is deleted after 30 days and with
  the user.
- **U21 Onboarding, functions and manual entries (architect 2026-12-05, ADR 0033 §8).** Five new user tables:
  `user_onboarding`, `user_functions` (V46) and `manual_weigh_in`, `manual_workout`, `body_profile` (V47), each with
  `user_id` first in the key, `ON DELETE CASCADE`, the `user_isolation` policy, the V45 grant and no `user_id` default
  (U19.2). V46 backfills rows for existing users across users (precedent V37). `CrossUserIsolationTest` covers every new
  endpoint and `DataTables.kt` gains `ONBOARDING_TABLES` and `MANUAL_TABLES` (ADR 0033 I6). Body data (height, birth
  year, sex, activity) never leaves the server.
- **U22 Energy (ADRs 0034 EB6 and 0035; written down here 2026-12-25).** Seven more user tables, `ENERGY_TABLES`:
  `energy_settings`, `user_display` (V50), `energy_category`, `energy_moment`, `fatigue_check` (V51),
  `energy_battery_day` and `energy_battery_answer` (V53), each under the same rules as in U21. Since then `energy_question` (V73, ADR 0034 §20.8) and
  `energy_exercise` (V75, ADR 0035 §12.8).

### Words (NL / EN; clients copy verbatim, retro 019 E3)
| Key | NL | EN |
|---|---|---|
| users.title | Gebruikers | Users |
| users.col.username | Gebruikersnaam | Username |
| users.col.role | Rol | Role |
| users.role.ADMIN | Beheerder | Admin |
| users.role.USER | Gebruiker | User |
| users.col.created | Aangemaakt | Created |
| users.col.status | Status | Status |
| users.status.active | Actief | Active |
| users.status.disabled | Uitgeschakeld | Disabled |
| users.col.garmin | Garmin-sleutel | Garmin key |
| users.garmin.linked | Gekoppeld | Linked |
| users.garmin.none | Niet gekoppeld | Not linked |
| users.col.lastSync | Laatst opgehaald | Last sync |
| users.lastSync.never | Nog nooit | Never |
| users.badge.mustChange | Heeft het beginwachtwoord nog niet gewijzigd | Has not changed the initial password yet |
| users.add.title | Gebruiker toevoegen | Add user |
| users.add.password | Beginwachtwoord | Initial password |
| users.add.usernameHint | 3-40 tekens: kleine letters, cijfers en . _ - | 3-40 characters: lowercase letters, digits and . _ - |
| users.add.submit | Aanmaken | Create |
| users.add.done | Geef {name} het beginwachtwoord. Bij de eerste keer inloggen kiest {name} een eigen wachtwoord. | Give {name} the initial password. They choose their own at first login. |
| users.disable | Uitschakelen | Disable |
| users.enable | Inschakelen | Enable |
| users.disable.confirm | {name} kan niet meer inloggen en wordt niet meer opgehaald. | {name} can no longer log in and is not synced. |
| users.delete | Verwijderen | Delete |
| users.delete.confirm | Verwijdert {name} en AL diens gegevens. Dit kan niet ongedaan worden. | Deletes {name} and ALL their data. This cannot be undone. |
| users.resetPassword | Nieuw beginwachtwoord | New initial password |
| users.resetPassword.done | {name} is overal uitgelogd en kiest bij de volgende keer inloggen een eigen wachtwoord. | {name} is logged out everywhere and chooses their own password at next login. |
| err.INVALID_USERNAME | Gebruik 3-40 tekens: kleine letters, cijfers en . _ - | Use 3-40 characters: lowercase letters, digits and . _ - |
| err.USERNAME_TAKEN | Die gebruikersnaam bestaat al. | That username already exists. |
| err.INVALID_USER | Controleer de gegevens en probeer het opnieuw. | Check the details and try again. |
| err.CANNOT_CHANGE_SELF | Dit kan niet bij je eigen account. | You can't do this to your own account. |
| err.LAST_ADMIN | Er moet minstens één actieve beheerder blijven. | At least one active admin must remain. |
| err.OWNER_PROTECTED | De eigenaar van deze server kan niet worden uitgeschakeld of verwijderd. | The owner of this server can't be disabled or deleted. |
| err.USER_NOT_FOUND | Deze gebruiker bestaat niet meer. | This user no longer exists. |
| err.ADMIN_REQUIRED | Alleen een beheerder kan dit. | Only an admin can do this. |
| password.title | Kies een nieuw wachtwoord | Choose a new password |
| password.intro | Je wachtwoord is ingesteld door de beheerder. Kies er nu zelf een. | Your password was set by the admin. Choose your own now. |
| password.current | Beginwachtwoord | Initial password |
| password.new | Nieuw wachtwoord | New password |
| password.repeat | Nieuw wachtwoord herhalen | Repeat new password |
| password.wrongInitial | Het beginwachtwoord klopt niet. | The initial password is wrong. |
| password.mismatch | De twee nieuwe wachtwoorden zijn niet gelijk. | The two new passwords do not match. |
| err.PASSWORD_UNCHANGED | Kies een ander wachtwoord dan je huidige. | Choose a different password from your current one. |
| app.mustChange.logout | Uitloggen | Log out |
| users.you | jij | you |
| users.col.actions | Acties | Actions |
| users.empty | Er zijn nog geen gebruikers. | There are no users yet. |
| common.cancel | Annuleren | Cancel |
| sync.noKeyNonOwner | Nog geen Garmin-sleutel: vul de jouwe in bij Instellingen. | No Garmin key yet: enter yours in Settings. |

Existing words stay as they are (the password minimum, the "too many attempts" text, "Er loopt al een synchronisatie.").

## Order and size
1. ADR 0018 (login with users), delivered and running first.
2. Then this ADR, as its own level. It touches every repository, port, query and use case in `core` and `app`, all of
   the backend tests, the stub and the web settings. It is the largest change since Level 1, and it is done by the
   backend-lead with several implementers, plus a full review.
