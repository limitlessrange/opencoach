# ADR 0046: Less data to leak: safe defaults, short retention, encrypted backups

Status: accepted (owner, 2026-12-17: the four steps, their order and the periods in §2; step 4 dropped by the owner on 2026-12-26). Built, all on
2026-12-17: §1.1, §1.3 (`ServerComposeTest`), §1.2 (`deploy/backup.sh`, `tools/backup-test.sh`) and §1.7, which reach an existing
install only when its host takes the new `compose.yml` and `backup.sh`; §1.4 (`StartScriptTest`, `DatabaseSetupTest`) and §1.6,
which come with the images. §1.5 (contract and words in §5) on 2026-12-18 (`AdminSecurityEndToEndTest`, the words' parity tests), which comes with
the images and needs the new `backup.sh` for its backup item. So step 1 is done. Ruled for the build on 2026-12-22: §2.1 to §2.4 here,
§2.5, §2.6 and §3 in ADR 0049. #40 and #41 remove existing data: they stay on their branches until the owner has answered §7.1 and §7.2. Details marked "lead" were filled in while writing and may be changed by the build's ruling; §7 lists what the owner still decides.

Amends ADR 0001 (raw JSON and FIT files are kept for good), ADR 0009 (routes are always stored) and ADR 0018 (§6 and §8:
both ports open on the own network, no variables; "Not doing (here)": no 2FA) and ADR 0019 (U19.1: the login role is optional),
each from the moment its step is built.

## Context
The owner (2026-12-17): we handle very personal data, leaks happen every day, and "ik voel me verantwoordelijk voor mensen
die dit zelf hosten en er niet goed mee omgaan". So the measure is not what a careful host can do, but what a careless host
gets without doing anything.

What each kind of loss gives away today (read from the code, 2026-12-17):

| What is lost | What is readable |
|---|---|
| A database dump or a copy of the volume | Health data, journal, sore spots, food, coach chats, GPS routes (often the home address). Not: passwords (bcrypt), sessions (hashed), links and model keys (AES-GCM) |
| The `garmin-key` volume as well | Also the Garmin keys (plain text, 0600) and `secrets.key`, which opens every stored link |
| `backend.env` | The database passwords, the first admin password, and every model key, feedback token or secrets key set there (plain text) |
| The running backend | Everything of every user; its environment also holds the database owner's password |
| One account | That person's data; a password is the only factor |
| Our images or CI | Every host that follows `:latest` |

What makes it worse than it has to be:
- `deploy/compose.yml` publishes 30233 and 30234 on every network address, over plain HTTP. Docker's published ports
  bypass ufw, so a host can believe the firewall closes them.
- The backup recipe in `deploy/README.md` writes the data and the keys unencrypted, next to each other.
- No health data is ever removed: raw JSON, the FIT file and the route points stay next to the parsed columns.
- People cannot export their data or delete their own account.
- `SECURITY.md` says Garmin keys are encrypted at rest. They are not.

## Decision

### 1. Safe without thinking (before "live")
"Live" (ADR 0044) does not happen before this step is done. The beta does not wait for it.

1. **Ports.** Both published ports bind to `127.0.0.1` unless the host sets another address: `OPENCOACH_BIND` (web) and
   `OPENCOACH_BACKEND_BIND` (backend) (names: lead). `deploy/README.md` says which value a proxy in Docker or a LAN client
   needs. This breaks installs whose proxy reaches the port through another address, so it ships in a release whose notes
   start with it.
2. **Backups.** One backup and one restore command. A backup is one file with the database, the key volume and
   `OPENCOACH_SECRETS_KEY` when set, always encrypted; there is no unencrypted option. It encrypts to a public key; the
   recovery key is shown once at setup and is never stored on the server. Plain data never touches the disk on the way. Lose
   the recovery key and the backups are worthless: the setup says so. Existing tooling (`age`), no crypto of our own. The
   unencrypted recipe leaves the README. Build (lead): the host runs `deploy/backup.sh`, so the app needs no access to the
   dump or to Docker; a restore checks the whole file before it changes anything, first backs up what is there, refuses a
   backup of a newer OpenCoach, ends every session, and needs no password of the old server.
3. **Containers.** Backend and frontend get `read_only` with a tmpfs for `/tmp`, `cap_drop: ALL` and `no-new-privileges`.
   Postgres is on a network only the backend shares.
4. **Database rights.** The app's own login role (ADR 0019 U19.1) becomes the default, not an option. The owner's password
   leaves the running backend's environment, so migrations run in a separate short-lived step. How an existing install gets
   there without hand work is ruled before the build. Ruling and build (lead, 2026-12-17):
   - Both steps are in the image, not in `compose.yml`: its entrypoint (`backend/start.sh`) first runs the migrations, the
     grants and the login role as the owner (`DatabaseSetup`), in a process that ends, and then starts the server without that
     password and without Flyway. So every install gets it with the next image, also behind a watcher and with an old compose file.
   - Without a login role in `backend.env` the entrypoint uses `opencoach_login` with a new password at every start, which is
     stored nowhere. A role the host set keeps working. Two installs in one Postgres must each set their own role.
   - The jar and the entrypoint belong to root, so a running app cannot change what the next start runs as the owner. A start
     takes 1 to 2 seconds longer (measured on an M-series Mac; more on a small server). The owner must be allowed to make roles,
     which `compose.yml`'s is; with a Postgres of your own and a lesser owner the backend does not start. From the IDE or the bare jar it is one process as the owner, as before, with the WARN.
   - **Not covered:** the container's own settings still hold the password, for the next start. Who can already run commands
     inside the backend's container can catch it there, for example from the health check, which Docker starts with those
     settings. A separate `migrate` service would close that, but a watcher that renews only the backend would then leave it on
     an old schema and down, and no existing install would get it. Such an intruder reads everyone's data without it anyway
     (ADR 0019 U19.6).
5. **A "Veiligheid" page for admins**, web and app: the state of each item the server can know (login role, address over
   https, age of the last encrypted backup, admins without a second factor, server version) and what to do about it. It
   names no secrets and does not claim what it cannot see, such as disk encryption. Ruling and build (lead, 2026-12-18;
   contract and words in §5):
   - One read, `GET /api/admin/security`, for admins; one page, *Instellingen › Beheer › Veiligheid*, in the web
     (`/settings/veiligheid`) and the app, directly below *Gebruikers*. Read only: nothing on it changes the server, so
     it needs no demo rule (`DemoReadOnlyFilter` refuses writes only) and the app keeps parity without a form. What must
     change, changes on the host; each item says where in `deploy/README.md`.
   - Five items, always in this order, each a state and one or two sentences: **Verbinding** (https), **Rechten in de
     database**, **Back-up**, **Tweede stap bij inloggen**, **Versie**. States: `OK` (in orde), `ACT` (actie nodig),
     `UNKNOWN` (onbekend: the server or the client cannot tell, and says why), and for the second factor
     `NOT_AVAILABLE`. A check that fails gives `UNKNOWN` for that item and one WARN line, never a failed page. Except the count of
     admins: it reads the users table that the admin check itself has just read, so if it fails the request fails too.
   - **Verbinding** is judged by the client, not the server: the server cannot see it (`forward-headers-strategy: none`,
     `application.yml:33`; the TLS ends at the host's proxy, and the app and a same-origin GET send no `Origin`). The web
     reads the browser's own address (`location.protocol`), the app its configured server address
     (`AppSettings.serverUrl`). `https` = OK, `http` = ACT, a loopback host (`localhost`, `127.0.0.1`, `[::1]`) = UNKNOWN:
     the admin is on the server itself and the page cannot see how others reach it. So it is not in the response.
   - **Rechten in de database**: the app pool's own `session_user` (the pool runs `SET ROLE garmincoach_app` on every
     checkout, `UserScope.kt:79`, so `session_user` stays the role it logged in with). ACT when that role is a superuser,
     may create roles, owns the database or owns `flyway_schema_history`: that is a start from the IDE or the bare jar, or
     a host's own role with too many rights. Else OK (`opencoach_login`, `AppLoginRole.kt:184`). The role's name is not shown.
   - **Back-up**: `deploy/backup.sh now`, after the file is complete, notes the time in `server_setting` key
     `backup.lastEncryptedAt` (ISO-8601 UTC, the database's own clock), as the owner, through its `sql()` helper. No
     migration: `server_setting` (V17) is the global admin table the app role already reads. If the note fails, the
     backup still succeeds; one line on stderr says the page keeps the previous time. OK when that time is at most 48 hours
     old (the README advises every night), ACT when older, UNKNOWN when there is no note, it does not parse, it lies more
     than 5 minutes ahead (a wrong clock would otherwise say OK for ever) or reading it fails: a
     `backup.sh` from before this build notes nothing, so "never seen" is never "none". The page says the server knows only
     that `backup.sh` said so: not whether the file still exists, is off the machine, or whether the recovery key is kept.
     After a restore the restored database holds the time of the backup before it, until the next backup. The demo's
     nightly wipe (ADR 0044 D5) and the owner's server until BL-256 show UNKNOWN; correct for both. An SQL injection could
     write this row (the app role may), but such an injection already reads every row (ADR 0019 U19.6).
   - **Tweede stap bij inloggen**: §3 is not built, so the state is `NOT_AVAILABLE` with the number of active admins, and
     the text says OpenCoach has no second step yet and what helps until then. §3 adds `OK`/`ACT` and `adminsWithout`;
     clients that meet a state they do not know show it as UNKNOWN with the word `security.unknownState`.
   - **Versie**: `AppVersion.serverVersion()` (the version and the first 7 characters of the image's commit), shown as
     information without a state. The server does not look online for a newer one, so the page does not say "up to date".
   - Left out: disk encryption, the firewall, open ports, the owner's password in the container's settings (§1.4 "Not
     covered"), the recovery key, the GitHub organisation's two-factor: the server cannot see them. The intro says so and
     points at "Encrypt the server's disk".
6. **The way to the hosts.** Actions pinned to a commit SHA, base images to a digest, Dependabot alerts and updates on, an
   image scan in the nightly gate, build provenance attestations on every published image, and two-factor login required in
   the GitHub organisation. The README shows how to verify an image. Build (lead):
   - `tools/public-check.sh` refuses an action without a commit or a base image without a digest.
   - A pinned base image gets old, and the newest one is already behind on its distribution's fixes (2026-12-17: fixable
     high or critical vulnerabilities in all four images). So the runtime stage also installs today's packages, and drops what
     it does not use (npm, pebble). The price: the same commit does not build the same image twice.
   - The scan (`tools/image-scan.sh`, grype by digest) fails on high or critical with a fix. An image is pushed as `:<sha>`,
     scanned, attested (public repo only: GitHub does not offer it for our private one), and only then `:latest`. At night a published image with such a vulnerability is rebuilt; what
     a rebuild does not solve stays red until somebody does. The site is rebuilt and scanned weekly.
   - Dependabot's update pull requests are made in the private repo only, because the public one is written from it; weekly,
     and for versions at least a week old. Postgres in `deploy/compose.yml` keeps its tag: a host's file is never
     updated, so a digest there would stop its security fixes.
7. **Honest documents.** `SECURITY.md` says what is and is not encrypted. The README explains disk encryption: it helps
   against a stolen disk, not against someone on the running server.

### 2. Keep less
1. **FIT files** are deleted as soon as every decoder (heart rate, route, strength) is finished with them. A file whose
   decoding failed is kept for at most 30 days (lead). A deleted file is not fetched again. Build (lead, 2026-12-22; #40):
   - Heart rate is decoded when the file is saved; only `RouteBackfill` and `StrengthBackfill` read a stored file later. So **finished** is
     `file_status = 'DONE'` and neither `route_status` nor `strength_status` is `PENDING`. A finished file is deleted when it is
     `garmincoach.retention.fit-file-days` old (`activity_file.stored_at`, default 1), one with a `FAILED` status after
     `garmincoach.retention.failed-fit-file-days` (default 30). Only the `activity_file` row goes; every status stays. `JdbcActivityRepository`
     looks for `PENDING` only, so nothing is fetched again.
   - **A missing file never costs a result.** Today both backfills mark an activity without bytes `FAILED`, and `markRoute` then removes the
     points there are. Both `pending…Ids` queries get `EXISTS (SELECT 1 FROM activity_file …)`.
   - There is no decoder version, and none comes. A new or better decoder sets its status to `PENDING` in its own migration,
     only where the `activity_file` row still exists; older activities keep what they have.
2. **Raw Garmin JSON** is cleared after 90 days. The parsed columns stay. Three values are read from `raw` today and get
   their own storage, with a backfill, before anything is cleared: `sleepScoreFeedback`, `sleepScoreInsight`
   (`JdbcDashboardInputs`) and `heartRateValues` (`JdbcJournalQueries`). The build searches for others first. Whether the
   heart-rate series itself needs to be kept longer than 90 days is part of that ruling. Product and recipe data (Open Food
   Facts, Mealie) is not personal and is left alone. Build (lead, 2026-12-22; #40; searched in core, app and SQL):
   - These three are the only reads of personal `raw` at runtime. `heartRateValues` needs **no** storage of its own: its one caller
     (`JournalService.kt`) reads it for open moments of today and yesterday with a usual value over 14 days
     (`MomentRules.HR_USUAL_DAYS`), so at most 17 days back. The series is not kept longer than the rest.
   - **V64** (after ADR 0049's V62 and V63): `sleep.score_feedback text` and `sleep.score_insight text`, filled from `raw` in the same migration; `raw` (and
     `activity.summary_raw`) loses `NOT NULL` where it has it. `SleepRecord`, its mapping, the upsert and `JdbcDashboardInputs` use the columns. V64 clears nothing.
   - Cleared = set to `NULL`, never `{}`. By `calendar_date`: `daily_summary`, `sleep`, `hrv`, `body_battery`, `stress`, `vo2_max`, `daily_heart_rate`,
     `fitness_age`, `weight_entry`, `garmin_food_day`, `food_entry`. `activity.summary_raw` and `detail_raw` by `start_time`, else `first_synced_at`.
     `heart_rate_zones` and `weight_goal` by `synced_at` (they are fetched anew every day). `detail_status` stays, so no detail is fetched again.
   - `garmincoach.retention.raw-days`, default 90. 1 to 29 counts as 30, with one WARN at the start: the journal needs 17 days. A first import of 180 days loses its older half
     the next night; the columns were filled when it was saved.
   - **The job**, `scheduling/GarminDataRetention.kt`: the shape of `FeedbackRetention`, `garmincoach.retention.garmin-cron`, default `0 45 3 * * *`; per person in their own
     `UserScope`, 200 rows per transaction, at most 20 000 rows per person per night, so a small server does its first clean-up over some nights. Idempotent (`raw IS NOT NULL`). One INFO with counts.
   - All three settings also as `OPENCOACH_RETENTION_RAW_DAYS`, `…_FIT_FILE_DAYS`, `…_FAILED_FIT_FILE_DAYS`; `0` = keep for ever.
   - PostgreSQL does not shrink its files by itself; the next backup is smaller. No `VACUUM FULL`: it locks the tables.
   - The same commit changes `CLAUDE.md`, `raw-plus-parsed.md` and ADR 0001's words on `raw`.
   - Tests: the dashboard and the journal give the same answer before and after the job; twice is once; a re-sync of the last 3 days works; a finished, a failed and a pending file; a removed file and a status set to `PENDING` leaves the route standing; `0` keeps; two people.
3. **Routes are off for new users.** Someone who has not turned them on gets no stored points, and no coordinates in `raw`
   either, if Garmin's activity JSON turns out to hold them. Existing users keep their setting on. Build (lead, 2026-12-22; #41, after #40: a
   kept FIT file holds the whole track):
   - It does hold them: `startLatitude`, `startLongitude`, `endLatitude`, `endLongitude` and `locationName` in the search result, and in the detail also inside
     `summaryDTO` and every `splitSummaries[]`. Nothing reads them, and with routes **on** they would give away the very start that §2.4 cuts off. So they are taken out
     of the JSON **for everyone**, before it is stored: every key, at any depth, whose name contains `latitude` or `longitude`, and `locationName`. What is stored already is done by the
     nightly job, with the same function, for rows whose JSON still has such a key.
   - **V65**: `route_settings` (`user_id` primary key, `routes boolean NOT NULL`, `updated_at`; RLS and grant as V46), a row with `true` for every existing user; no row = off. `activity.route_status` also
     allows `OFF`; `activity.route_trimmed boolean NOT NULL DEFAULT false` (§2.4). `DataTables.kt` and `OwnTables.kt` gain the table (exported, never cleared).
   - **Off:** the route decoder does not run, status `OFF`, no points. The FIT file goes in the first night after its other decoders are done, also when one failed and also when the host keeps files (`0`).
   - `GET` / `PUT /api/account/routes` `{"on":bool}`; turning off needs `"confirmed": true`, else `409 ROUTES_CONFIRM_REQUIRED`; the demo refuses the PUT. **Turning off** removes all stored points and sets
     `DONE`, `PENDING` and `FAILED` to `OFF`, in that request, for good. **Turning on** sets `OFF` to `PENDING` where the file is still there; otherwise it counts from the next workout.
   - Clients: a switch "Routes bewaren" on the page *Hoe lang bewaren* (ADR 0049 §2.6), and nothing else: a workout without a route already draws none.
     It reads and draws on its own: when the periods of that page cannot be read, the switch still stands there under the error, because it is the only way to turn routes off.
4. **Start and end are cut off** every stored route, 200 m each (lead), also from the routes that are there already.
   Distance and time come from the activity and do not change. Limit: many routes from one door still point at a
   neighbourhood. Build (lead, 2026-12-22; #41):
   - One pure function, `RouteTrim` in `core/route`, for new and stored routes, on the points before thinning out. It adds up the straight distance from point to point and drops
     every point less than 200 m from the start and less than 200 m from the end, along the route. The cut never falls inside a pair of points, so it is 200 m or a little more. The number is a constant, not a setting.
   - A **gap** counts as the straight line across it. A hop faster than 50 m/s is a GPS jump and counts as 0; otherwise one wrong first point would use up the 200 m and leave the front door in.
   - Fewer than two points left (**shorter than about 400 m**, laps in a hall): no route, status `NONE`.
   - **Sharpened after the review of the build (lead, 2026-12-22): distance along the route alone does not hide a door.** Mowing the lawn, laps round the block or ten minutes of
     GPS noise at the door use up 200 m without leaving. So a point is kept only when it is **also 200 m in a straight line** from the start and from the end, everywhere on the route:
     a loop that passes the door halfway gets a gap there too. The start is the first point that is not a GPS jump: over 50 m/s, or over 3 times the fastest speed the points carry.
     When that is in doubt, all candidates count as the door: every point that comes right after a jump within the first 200 m along the route, and mirrored at the end (a wrong position is often recorded twice).
     New routes are cut before thinning out. Price, accepted: laps on a 400 m track lose their route.
   - **A stored route was thinned out, and thinned hops can hide a wrong first position.** So while its FIT file is still there, the night cuts it from the file (the full track, then thinned out as a new one), and a file
     never goes before its route is cut. At most 200 files per person per night, a constant; the rest waits with its file. Without a file, or when it does not decode, the stored points are cut, with the first two and the last two all counting as the door.
   - Limits, told to the owner: a position that drifts slowly from an indoor start looks like walking, so the door can stay closer by than 200 m; a route that starts and ends elsewhere and passes home still shows it.
   - A **loop** is cut on both sides of the door. Limit: the hole in the drawing then lies around the home. Accepted: the API gives metres, no coordinates (ADR 0009 §6).
   - Turning routes off lets the FIT files of that person go whatever the route's status is, also `NONE` and `FAILED`. The cut takes the settings row before the activity (one lock order).
   - The name of a workout is not changed: Garmin often puts the place in it, and people know the workout by it. The release note says so. The demo user and the stub's people have routes on.
   - `route_trimmed` makes it once only: new routes are saved cut and `true`; the nightly job does the stored ones (`DONE` and `false`), one activity per transaction.
   - Distance, time, heart rate and `t` of every point do not change; the first point simply has a later `t`. Under the map, both clients: `route.cut`.
   - **The line is broken where the route was cut halfway**, else it runs straight through the hole around the home, over a road nobody took. Both clients: no line between two points whose `t` differs more
     than the larger of 20 s and 3 times the median step of that route (an even number of steps: the lower one of the two in the middle). No direction arrow there, a part of one point draws nothing. Cases: `0046-fixtures/route-breaks.json`.
   - Tests: straight, loop, 399 m, 401 m, 450 m, a gap of 300 m at the start, a jump, two points, twice is once; no `latitude` in any stored JSON; off, on, off again; a new user has no row.

   | Key | NL | EN |
   |---|---|---|
   | route.cut | Binnen 200 meter van je start en einde staat je route er niet op. | Your route is left out within 200 metres of where you started and finished. |
   | routes.title | Routes bewaren | Keep routes |
   | routes.note | De kaart van je buitentrainingen. Uit betekent dat deze server geen routes van je bewaart. | The map of your outdoor workouts. Off means this server keeps no routes of yours. |
   | routes.confirm | Al je bewaarde routes worden nu verwijderd. Dit kan niet ongedaan worden. | All your stored routes are deleted now. This cannot be undone. |
   | routes.confirmVerb | Routes verwijderen | Delete routes |
5. **A period per person** for their own history and, separately, coach chats. The default is "keep everything": comparing
   over years is what the product is for. Build: ADR 0049 §2 (#46).
6. **Export and delete.** Everyone can download their own data (never a key or token) and delete their own account, both
   after entering the password again. Deleting covers what deleting by an admin covers today; the owner account stays
   protected (ADR 0019 U8). The page says that older backups still hold the data. Build: ADR 0049 §1 (#45).

Clearing is final, also on existing installs. The release notes say so first, advise a backup, and name the setting that
turns the 90 days off (`0` = keep). The first clean-up runs after that release is installed, never as part of a migration.

### 3. Accounts
A second factor (TOTP with recovery codes, or passkeys: ruled at the build) and a list of signed-in devices that can be
ended one by one. Optional per person; the Veiligheid page shows admins without one. Ruled 2026-12-22: TOTP with recovery codes,
no passkeys. Build, contract and words, also of the Veiligheid item: ADR 0049 §3 (#47).

### 4. Encrypt the most sensitive fields: dropped
**Not built (owner, 2026-12-26, #224).** The plan was to seal coach chats, free text and route points in the database with
the server's key (`SecretCipher`), as the last step, if it was then still worth its cost. It is not: the key stands on the
same machine as the database, so it would protect only a database file or dump that leaves without the key, and it would
rewrite stored data for good. What leaves the machine is protected by encrypting the backup instead: §1.2.

### 5. The Veiligheid page: contract and words (§1.5)
| Method | Path | Response |
|---|---|---|
| `GET` | `/api/admin/security` | `200 {loginRole: {state}, backup: {state, lastAt}, secondFactor: {state, admins}, version}`; never a password, key, token, role name or path |

- Checks in the order of `/api/admin/users` (`AdminUsersController.kt`): auth disabled -> `404 AUTH_DISABLED`, no session ->
  `401 UNAUTHENTICATED`, not an admin -> `403 ADMIN_REQUIRED`. Always registered. Allowed in the demo (a GET).
- `loginRole.state`: `OK` | `ACT` | `UNKNOWN`. `backup.state`: `OK` | `ACT` | `UNKNOWN`; `backup.lastAt`: ISO-8601
  instant, `null` exactly when the state is `UNKNOWN`. `secondFactor.state`: `NOT_AVAILABLE` (§3 adds `OK` | `ACT` and a
  field `adminsWithout`); `secondFactor.admins`: active (not disabled) admins, an integer. `version`: a string, shown as is.
- Example: `{"loginRole":{"state":"OK"},"backup":{"state":"ACT","lastAt":"2026-12-14T02:15:04Z"},"secondFactor":{"state":"NOT_AVAILABLE","admins":2},"version":"0.1.0 461a6a8"}`
- Clients ignore fields they do not know, and show a state they do not know as UNKNOWN with `security.unknownState`.
  `{date}` is `lastAt` in the device's zone, formatted as the users page's "Laatst opgehaald". `{n}` is `admins`. A
  failed read shows the client's usual load error with a retry; `403` shows `err.ADMIN_REQUIRED` (ADR 0019 words).

Overview and guides (lead, 2026-12-21; #42, #44; replaces "nothing links"):
- **Overview line**, under the intro and the intro's guide link (they belong together; design review 2026-12-22), on a loaded page only: the number of items with state ACT (the client's own
  *Verbinding* included): one `security.summary.actOne`, more `security.summary.act`; none, but an UNKNOWN or a state the
  client does not know: `security.summary.unknown`; else `security.summary.ok`. NOT_AVAILABLE and *Versie* do not count.
- **The "Veiligheid ›" row in Beheer** carries the same verdict as its value: `security.state.act`, `security.state.unknown`
  or `security.state.ok`. It is one more read when Beheer is drawn (admins only); while it loads or when it fails the row has no
  value and still opens the page. Nothing announces it.
- **Guides.** What the text used to call "zie deploy/README.md, het stuk …" is one link under the text, to the public README
  (`https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md` + anchor; a new tab on the web, the in-app Safari
  page in the app, whose hosts gain `github.com`), with the clients' existing mark for an outside link: intro `guide.disk`
  `#encrypt-the-servers-disk`; https ACT `guide.https` `#one-time-setup`; loginRole ACT and UNKNOWN `guide.loginRole`
  `#the-apps-rights-in-the-database`; backup ACT and UNKNOWN `guide.backup` `#backups`; version `guide.version` `#day-to-day`.
  An item that is OK, or whose state the client does not know, has no link.
- **Login off (#43).** On `404 AUTH_DISABLED` there are no users to manage and no page to read: the *Gebruikers* and *Veiligheid*
  rows are not drawn, in both clients. The app's Mealie server row stays; the web draws no Beheer then, as before.

### Words (§5; NL / EN; clients copy verbatim)
| Key | NL | EN |
|---|---|---|
| security.title | Veiligheid | Security |
| security.intro | Wat deze server over zijn eigen veiligheid kan zien, en wat je kunt doen. Wat hij niet kan zien, staat hier niet, zoals of de schijf versleuteld is. | What this server can see about its own safety, and what you can do. What it cannot see is not here, such as whether its disk is encrypted. |
| security.guide.disk | Lees hoe je de schijf versleutelt | Read how to encrypt the disk |
| security.guide.https | Lees hoe je https instelt | Read how to set up https |
| security.guide.loginRole | Lees over de rechten in de database | Read about the rights in the database |
| security.guide.backup | Lees hoe je back-ups maakt | Read how to make backups |
| security.guide.version | Lees hoe je bijwerkt | Read how to update |
| security.summary.ok | Alles wat hier staat, is in orde. | Everything shown here is OK. |
| security.summary.actOne | 1 punt vraagt actie. | 1 item needs action. |
| security.summary.act | {n} punten vragen actie. | {n} items need action. |
| security.summary.unknown | Geen punt vraagt actie, maar niet alles is te zien. | No item needs action, but not everything can be seen. |
| security.state.ok | In orde | OK |
| security.state.act | Actie nodig | Needs action |
| security.state.unknown | Onbekend | Unknown |
| security.state.notAvailable | Nog niet in OpenCoach | Not in OpenCoach yet |
| security.unknownState | Deze versie van de app kent dit antwoord van de server nog niet. Werk de app bij. | This version of the app does not know this answer from the server yet. Update the app. |
| security.https.title | Verbinding | Connection |
| security.https.ok | Je verbinding met deze server is versleuteld (https). | Your connection to this server is encrypted (https). |
| security.https.act | Je verbinding met deze server is niet versleuteld: wie op hetzelfde netwerk zit, kan je wachtwoord en gegevens meelezen. Zet er een reverse proxy met https voor en gebruik daarna het adres met https://. | Your connection to this server is not encrypted: anyone on the same network can read your password and data. Put a reverse proxy with https in front of it and then use the address with https://. |
| security.https.unknown | Je opent OpenCoach op de server zelf. Of anderen het via https bereiken, is hier niet te zien. | You are opening OpenCoach on the server itself. Whether others reach it over https cannot be seen here. |
| security.loginRole.title | Rechten in de database | Rights in the database |
| security.loginRole.ok | De server werkt met een eigen databaserol die alleen gegevens mag lezen en schrijven. | The server uses a database role of its own that may only read and write data. |
| security.loginRole.act | De server werkt met de rechten van de eigenaar van de database. Start hem met het image van OpenCoach, zonder eigen startcommando. | The server runs with the rights of the database's owner. Start it with the OpenCoach image, without a start command of your own. |
| security.loginRole.unknown | De server kon zijn eigen rechten in de database niet nagaan. | The server could not check its own rights in the database. |
| security.backup.title | Back-up | Backup |
| security.backup.ok | De laatste versleutelde back-up is van {date}, gemeld door backup.sh. Of dat bestand en je herstelsleutel er nog zijn, kan de server niet zien. | The last encrypted backup is from {date}, as reported by backup.sh. Whether that file and your recovery key still exist, the server cannot see. |
| security.backup.act | De laatste versleutelde back-up is van {date}, meer dan twee dagen geleden. Kijk of backup.sh nog elke nacht draait. | The last encrypted backup is from {date}, more than two days ago. Check that backup.sh still runs every night. |
| security.backup.unknown | Deze server heeft nog geen versleutelde back-up gemeld gekregen. Maak je nog geen back-ups, of gebruik je een oudere backup.sh die dit niet meldt? | This server has not been told of an encrypted backup yet. Are you not making backups yet, or using an older backup.sh that does not report it? |
| security.secondFactor.title | Tweede stap bij inloggen | Second sign-in step |
| security.secondFactor.notAvailable | OpenCoach kent nog geen tweede stap bij inloggen. Beheerders op deze server: {n}. Zij loggen in met alleen een wachtwoord: geef elk een lang wachtwoord dat nergens anders wordt gebruikt, en maak niet meer beheerders dan nodig. | OpenCoach has no second sign-in step yet. Admins on this server: {n}. They sign in with a password only: give each a long password used nowhere else, and make no more admins than needed. |
| security.version.title | Versie | Version |
| security.version.text | {version}. De server kijkt niet zelf of er een nieuwere is. | {version}. The server does not check for a newer one by itself. |

## Not chosen
- **Data the server itself cannot read** (a key derived from the password, or end to end). Sync, the coach, the daily note
  and push all compute on the server, also when nobody is signed in; those would mostly stop. A forgotten password would
  lose the history. Revisit only for old history that nothing computes on.
- **Encryption inside Postgres** (`pgcrypto`): the key passes through the database server, so it protects less than sealing
  in the app. Core Postgres 18 has no transparent encryption of its data files.
- **Only better documentation**: it reaches the careful host, not the one this ADR is about.

## Who is responsible
Not legal advice. As a rule the host is the controller (GDPR art. 4(7)), and a purely personal or household server falls
outside the GDPR (art. 2(2)(c)). The maker receives no data; recital 78 encourages makers to build in data protection. What
does rest with the project: safe defaults, and images people can trust.

## Consequences
- A new feature can no longer re-read years of raw JSON or FIT files. It starts from the last 90 days, or fetches again from
  Garmin where Garmin still has it (not verified). This is the price of §2, accepted by the owner.
- `CLAUDE.md` ("every Garmin record is stored as parsed columns + the untouched JSON") and
  `agent-os/standards/database/raw-plus-parsed.md` change in the commit that builds §2.2, not before.
- `PRIVACY.md` and the site's privacy page get the periods and the export when those are live.
- Tests that hold the promises: no port on another address by default (compose file), no plain data in a backup, nothing
  older than its period after a clean-up, no coordinates for a user with routes off, an export without secrets.
- The owner's server runs its own compose file in the homelab repo. §1.1 to §1.3 do not reach it by themselves, and its
  nightly updater makes its own `pg_dumpall`: both need a separate change there (BL-256). Done 2026-12-21 (#27, homelab
  a13145b): §1.1 and §1.3 as in `deploy/compose.yml` (the backend port on 127.0.0.1, the database on an internal network,
  read-only containers without capabilities; the frontend port stays open for the proxy, and the firewall lets only the
  home network reach it). The updater's dumps stay unencrypted (0700); it keeps the newest 3 per stack, and older ones are
  only in the encrypted nightly backup.

## 7. Open, for the owner
1. May the clean-up (§2.1, §2.2) and the cut-off (§2.4) run on the existing data of existing installs? Written as yes.
2. 200 m, or more?
3. Who signs in with a second factor: optional for all (as written), or required for admins?

## Sources
Read 2026-12-17: [Docker, packet filtering](https://docs.docker.com/engine/network/packet-filtering-firewalls/) ·
[PostgreSQL 18, encryption options](https://www.postgresql.org/docs/18/encryption-options.html) ·
[Home Assistant, encrypted backups](https://www.home-assistant.io/blog/2025/01/03/3-2-1-backup/) ·
[GitHub, artifact attestations](https://docs.github.com/en/actions/how-tos/secure-your-work/use-artifact-attestations/use-artifact-attestations) ·
GDPR [art. 2](https://gdpr-info.eu/art-2-gdpr/), [art. 4](https://gdpr-info.eu/art-4-gdpr/),
[recital 78](https://gdpr-info.eu/recitals/no-78/)
