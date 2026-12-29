# ADR 0049: Your own data, how long it stays, and a second step at login

Status: accepted (lead, 2026-12-22). Works out ADR 0046 §2.6 (#45), §2.5 (#46) and §3 (#47). Built in that order; main can
ship after each. The rulings for #40 and #41 stand in ADR 0046 §2.

Amends ADR 0018 (§6 login contract; "Not doing: no 2FA"), ADR 0019 (a person can delete their own account; the admin table gains
a field and an action), ADR 0044 (what the demo refuses) and ADR 0046 §5 (`secondFactor`).

## Context: what the code says (read 2026-12-22)
- `auth_session` already holds `label`, `created_at`, `last_used_at` and `client` (V12). The device list needs no migration. The web
  sends no label (`frontend/lib/auth.ts`, `login`), the app sends the model or device name (`deviceLabel()`, at most 60). `last_used_at`
  moves at most once an hour (`AuthService.TOUCH_INTERVAL`).
- The list of tables with personal rows is test code (`backend/app/src/test/.../support/DataTables.kt`), so the server cannot use
  it. §1.1 makes one in main code; a test compares the two.
- A login code that a client does not know is shown as "Er ging iets mis" (web, `loginErrorText`) or "Inloggen lukt nu niet. Probeer het later
  opnieuw." (app, `AuthStore.failure`). The server cannot change what an older client says. §3.3 gives such a client a way in.
- `/api/auth/*` is open to someone who must still choose a password (`PasswordChangeGate`); the rest is not. So export, delete and
  retention live under `/api/account/`.
- `SyncPlanner` fetches backwards only while a stream's backfill is unfinished, by default 180 days (weight 365), and afterwards re-reads 3 days.
- The app has no code to save or share a file. The web has no QR code library.

## Rules for all three
1. **Order of checks**, for every endpoint below: Host, Origin, JSON filter (unchanged) → `401 UNAUTHENTICATED` → `403 PASSWORD_CHANGE_REQUIRED`
   (only outside `/api/auth/`) → `413` → `403 DEMO_READ_ONLY` → `404 AUTH_DISABLED` (where the table says so) → `400` shape → the state
   of the account (`409`) → the password (rule 2) → the action.
2. **The password again** goes through one function, `AuthService.confirmPassword(user, password)`, taken out of `changePassword`: the
   username limit of `LoginThrottle` (10 wrong per hour, shared with login and password change) → `429 TOO_MANY_ATTEMPTS` with
   `Retry-After`; wrong → `401 INVALID_CREDENTIALS`. A right password gives its attempt back. #47 adds the code there, so every caller gets it.
3. Every answer that carries a ticket, secret or code has `Cache-Control: private, no-store`, and its class answers `toString()` with
   `(redacted)`. Nothing of it is logged. Log lines name a user id and counts, never a name, label, table content or file.
4. Unknown JSON fields are ignored, as everywhere. A field of the wrong type is `400 INVALID_PARAMETER`.
5. **An older server** answers `404` without a `code` on a path it does not know. The client then shows `account.oldServer` on that page;
   no version check, no change of `MIN_SERVER`.
6. **The demo** refuses, in `DemoReadOnlyFilter`: every POST, PUT and DELETE under `/api/account`, and with #47 every method (GET too: the
   sessions are other visitors' devices) under `/api/auth/sessions` and every POST under `/api/auth/second-factor`. Clients draw the rows and
   show `demo.readOnly` (ADR 0044 §5.2) on the refusal.
7. Password and code fields are cleared after every attempt and on leaving the page. They are never kept in a store, a URL or a log.
8. Confirmations follow the existing pattern: Annuleren first, then the verb; web `st-confirm`, app `ConfirmCard`.

## 1. Export and delete your account (#45)

### 1.1 One list of the person's tables
`backend/app/.../account/OwnTables.kt` (new package `account`): `OwnTable(name, omit: Set<String>, order: String)` for what is exported, and a map
table → reason for what is not. `OwnTablesTest` fails when a table of the migrated schema stands in neither, when a table of
`ALL_DATA_TABLES` is missing, when what is left out differs from `0049-fixtures/export-omitted.json`, or when an exported column is a
`bytea` or has a name that matches the file's `suspect` pattern and does not stand in its `allowed` list. So a new table or a new secret
cannot slip through.

| Left out | Why |
|---|---|
| `integration_secret`, `push_subscription` | sealed links and keys; the push address of a device is a key in itself |
| `calendar_feed.secret_ref`, `mealie_connection.secret_ref`, `coach_connection.api_key_ref` | point at a secret |
| `user_id`, in every table | the server's own number |
| `activity_file.fit`, `feedback.screenshot` | not in the JSON; they are files in the ZIP |
| `app_user`, `auth_session`, `server_setting`, `food_product`, `flyway_schema_history` (and with #47 `second_factor`, `recovery_code`) | login data, or not the person's; `account.json` has the name, role and date |

### 1.2 The ZIP
`opencoach-<yyyy-mm-dd>.zip` (the date in `garmincoach.sync.zone`), in this order:
- `LEESMIJ.txt` or `README.txt` (words below), in the language of the request;
- `account.json`: `{"username","role","createdAt","exportedAt","server"}`;
- `data/<table>.json`, alphabetical, every table also when empty: one JSON array, one object per row, the database's column names, times in
  UTC, `raw` as it is stored;
- `fit/<activity id>.fit` and `feedback/<id>.jpg` (always JPEG, `AdminFeedbackController.kt:39`).

**Streaming.** The controller writes to `response.outputStream` on the request's own thread, so `UserScope` holds. No `StreamingResponseBody` (another
thread, no scope) and no temporary file (`/tmp` is memory, ADR 0046 §1.3). One read-only transaction, `REPEATABLE READ`, `SET LOCAL TimeZone='UTC'`; rows come
as `row_to_json(t)::text` with a fetch size of 100; FIT files one at a time. Every statement also names `user_id`. An error halfway: stop without closing the ZIP and
let the exception end the connection, so the browser reports a failed download; one WARN with the class name. Bounds: at most two downloads
at once on the server and one per person; five tickets per person in 24 hours. All in memory, gone at a restart.

### 1.3 Contract
| Method, path | Request | Answer |
|---|---|---|
| `GET /api/account` | | `200 {"delete":"ALLOWED"\|"OWNER"\|"LAST_ADMIN"}` |
| `POST /api/account/export` | `{"password","lang":"nl"\|"en"}` | `200 {"ticket","expiresAt"}`; `409 EXPORT_BUSY`; `429 EXPORT_LIMIT` + `Retry-After` |
| `GET /api/account/export/{ticket}` | | `200 application/zip`, `Content-Disposition: attachment; filename="…"`, `private, no-store`, `nosniff`; `404 EXPORT_TICKET_GONE`; `409 EXPORT_BUSY` |
| `POST /api/account/delete` | `{"password"}` | `204`, and for the web the cleared cookie; `409 OWNER_PROTECTED`; `409 LAST_ADMIN` |

- Login off: all four `404 AUTH_DISABLED`. There is no password to ask then; `deploy/backup.sh` is the way.
- Two steps because a browser can only stream a GET to disk. The ticket is 32 random bytes (`SessionTokens`), kept as a hash, valid once and for 60
  seconds, for this session only. The GET needs the session as well; the ticket alone opens nothing. Used, expired, unknown or another
  session's: the same `404`. A `409` on the GET does not use the ticket up. `HEAD` on it: `405`, and the ticket stays good.
- **A refused download in a browser.** The web follows the link as a page, so a refusal would replace the app with JSON. The web's own proxy
  (`app/api/…`, not the backend) therefore answers any refusal of this GET (`401`, `404`, `409`, `5xx`, no backend) with `303` to
  `/settings/downloaden?failed=<code>` when `Accept` names `text/html`; the page shows `err.EXPORT_BUSY` or else `export.failed` once under the button and takes
  the mark out of the address. Another client gets the answer as it is.
- `EXPORT_BUSY` and `EXPORT_LIMIT` come after the password. `lang` missing or unknown: `nl`. Both `429` codes: a client reads `code` before the status.
- **Delete** is `UserAdminService.delete` without the "not yourself" rule: the same guards in the same place, the same row delete that cascades to every
  table and session, the same `keyCleanup`. `OWNER_PROTECTED` and `LAST_ADMIN` come before the password. A sync or coach turn under way
  fails on its next statement, as with an admin's delete. An export under way finishes: it reads one snapshot.
- A second tap after the answer was lost: `401 UNAUTHENTICATED`, which brings the client to the login page. Good.

### 1.4 Screens
**Where.** Instellingen › Gegevens, a row "Je gegevens downloaden" › page; Instellingen › Account, the last row "Account verwijderen" › page, below "Overal uitloggen". Web
`/settings/downloaden` and `/settings/account-verwijderen`; app `settings-export` and `settings-delete-account`. With login off neither row is drawn.

**Download page:** `export.intro`, `export.note`, field `account.password`, button `export.submit`.
**Delete page:** reads `GET /api/account`. `OWNER` or `LAST_ADMIN`: only that sentence. Else `delete.intro`, `delete.backups`, `delete.feedback`, a link to the download
page, field `account.password`, button `delete.submit`, then the confirmation `delete.confirm` / `delete.confirmVerb`.

| Action | idle | running | answer |
|---|---|---|---|
| Download | sends | button busy, a second tap does nothing | web: goes to the GET with a plain link click, line `export.started`; app: the button stays busy with `export.fetching` until the file is complete, then the share sheet, line `export.ready` |
| Download fails | | | line at the button (app under it; web above it, as in all its forms); the file so far is deleted (app); the next tap starts again with the password |
| Leaving the page | | app: the download is cancelled and the file deleted; web: the browser goes on by itself | |
| Delete | asks the confirmation | both buttons off | `204`: everything a logout clears (web `logout()`'s five resets and `clearDraft`; app the token and all stores), then the login page with `delete.done` once |
| Delete, no answer (network) | | | `account.unreachable`; nothing cleared. The next tap says whether it happened |

**App, new shell code.** `shared/commonMain`: `ExportFile` (expect; JVM actual for the tests) writes the body in chunks of 64 KB to `NSTemporaryDirectory()/export/` with
`NSFileProtectionCompleteUnlessOpen` (with `Complete` the write fails when the phone locks itself halfway), off the main thread; the call has no request timeout and a socket timeout of 60 s. `ui/iosMain/.../platform/ShareFile.ios.kt` shows
`UIActivityViewController` on the top view controller, on iPad with a popover anchored to the button. The file goes when the sheet is dismissed without a choice; after a choice it stays (the receiving app may still
read it) until the page is left, the next download, log-out or the next start.

**Large text (AX5):** fields and buttons under each other at full width, sentences never cut off; the confirmation card scrolls with the page.

### 1.5 Words (#45; NL / EN; clients copy verbatim)
| Key | NL | EN |
|---|---|---|
| account.password | Je wachtwoord | Your password |
| account.wrongPassword | Het wachtwoord klopt niet. | The password is wrong. |
| account.tooMany | Te veel pogingen. Probeer het over {n} minuten opnieuw. | Too many attempts. Try again in {n} minutes. |
| account.tooManyOne | Te veel pogingen. Probeer het over 1 minuut opnieuw. | Too many attempts. Try again in 1 minute. |
| account.unreachable | Kan de server niet bereiken. Probeer het zo nog eens. | Cannot reach the server. Try again in a moment. |
| account.failed | Er ging iets mis. Probeer het zo nog eens. | Something went wrong. Try again in a moment. |
| account.oldServer | Je server kent dit nog niet. Werk hem eerst bij. | Your server does not know this yet. Update it first. |
| export.title | Je gegevens downloaden | Download your data |
| export.intro | Je krijgt één zipbestand met je gegevens op deze server: metingen, trainingen, dagboek, eten, gesprekken met je coach en instellingen. Je trainingsbestanden van Garmin zitten er ook in. | You get one zip file with your data on this server: measurements, workouts, journal, food, chats with your coach and settings. Your workout files from Garmin are in it too. |
| export.note | Niet in het bestand: wachtwoorden, sleutels en de apparaten waarop je bent ingelogd. Wel alles over je gezondheid: bewaar het op een veilige plek. | Not in the file: passwords, keys and the devices you are logged in on. Everything about your health is in it: keep it in a safe place. |
| export.submit | Downloaden | Download |
| export.started | Het downloaden is begonnen. Je browser laat zien wanneer het klaar is. | The download has started. Your browser shows when it is done. |
| export.fetching | Bezig met downloaden. Laat deze pagina open. | Downloading. Keep this page open. |
| export.ready | Je bestand is klaar. | Your file is ready. |
| export.failed | Het downloaden is niet gelukt. Probeer het opnieuw. | The download did not work. Try again. |
| err.EXPORT_BUSY | Er loopt al een download. Wacht tot die klaar is. | A download is already running. Wait until it is done. |
| err.EXPORT_LIMIT | Je kunt vijf keer per 24 uur downloaden. Probeer het later opnieuw. | You can download five times in 24 hours. Try again later. |
| delete.title | Account verwijderen | Delete account |
| delete.intro | Je account en al je gegevens op deze server worden meteen verwijderd: metingen, trainingen, dagboek, eten, gesprekken met je coach en instellingen. Wat bij Garmin staat, blijft daar. | Your account and all your data on this server are deleted at once: measurements, workouts, journal, food, chats with your coach and settings. What Garmin holds stays there. |
| delete.backups | In oudere back-ups van de server staan je gegevens nog. De beheerder bepaalt hoe lang die blijven. | Older backups of the server still hold your data. The admin decides how long they are kept. |
| delete.feedback | Feedback die je stuurde, kan op GitHub staan en blijft daar. | Feedback you sent may be on GitHub and stays there. |
| delete.downloadFirst | Eerst je gegevens downloaden | Download your data first |
| delete.submit | Account verwijderen | Delete account |
| delete.confirm | Verwijdert je account en AL je gegevens. Dit kan niet ongedaan worden. | Deletes your account and ALL your data. This cannot be undone. |
| delete.confirmVerb | Verwijderen | Delete |
| delete.done | Je account is verwijderd. | Your account has been deleted. |
| delete.owner | Jij bent de eigenaar van deze server. Dat account kan niet worden verwijderd. | You are the owner of this server. That account cannot be deleted. |
| delete.lastAdmin | Jij bent de enige beheerder. Laat eerst iemand anders beheerder worden. | You are the only admin. Make someone else an admin first. |

README in the ZIP (server text; `{name}`, `{date}`, `{server}` filled in; plain text, UTF-8):
| Key | NL | EN |
|---|---|---|
| zip.1 | Dit zijn de gegevens van {name} op de OpenCoach-server, gemaakt op {date} met versie {server}. | This is the data of {name} on the OpenCoach server, made on {date} with version {server}. |
| zip.2 | data: per onderwerp een bestand met je gegevens, in JSON. Tijden zijn in UTC. | data: one file per subject with your data, in JSON. Times are in UTC. |
| zip.3 | fit: de trainingsbestanden van je horloge, voor zover de server ze nog heeft. Andere sportapps kunnen ze openen. | fit: the workout files of your watch, as far as the server still has them. Other sports apps can open them. |
| zip.4 | feedback: schermafbeeldingen die je bij feedback stuurde. | feedback: screenshots you sent with feedback. |
| zip.5 | Niet in dit bestand: wachtwoorden, sleutels, de geheime links van je agenda's, de apparaten waarop je bent ingelogd en de adressen voor je meldingen. | Not in this file: passwords, keys, the secret links of your calendars, the devices you are logged in on and the addresses for your notifications. |

## 2. How long your data stays (#46)

### 2.1 Decision
- Two choices per person, both "Alles bewaren" until they choose: **history** 1, 2 or 5 years; **chats with the coach** 3 months or 1 year.
- One year is the shortest because the longest reads need it: the fitness history and the list of own workouts look back 365 days
  (`WeekVerdictService.FITNESS_DAYS`, `ManualWorkoutService.LIST_DAYS`), strength 182, the usual values 28 to 56. Records and "all time" views count what is left; the
  confirmation says so.
- **Saving a period removes nothing by itself.** The nightly job does. Until then the person can turn it back.
- The first day kept is `today − n months` in `garmincoach.sync.zone` (`LocalDate.minusMonths`); everything before it goes, and the day moves on every night.

### 2.2 Which tables (a third column in `OwnTables.kt`; `OwnTablesTest` fails for a table without one)
| Group | Tables, by which date |
|---|---|
| History, by `calendar_date` | `daily_summary`, `sleep`, `hrv`, `body_battery` (takes `body_battery_sample`, `body_battery_event`), `stress`, `vo2_max`, `daily_heart_rate`, `fitness_age`, `daily_progress`, `morning_checkin`, `body_log`, `journal_entry`, `journal_moment`, `exercise_done`, `weight_entry`, `manual_weigh_in`, `food_entry`, `garmin_food_day`, `food_day`, `food_target_day`, `food_meal_skip`, `fatigue_check`, `energy_battery_day` (takes `energy_battery_answer`) |
| History, another date | `activity` by `start_time_local::date`, else `start_time` in the zone; without either it stays (takes its file, heart rate, route, sets and `activity_feel`); `manual_workout.workout_date`; `energy_moment.local_date`; `energy_question.local_date`; `plan_override.on_date`; `notification_sent.local_date`; `sync_run.started_at`; `week_plan` when its whole week is before the first day (takes its workouts, meals and proposals) |
| Chats | `coach_message.created_at` (takes `coach_action`) |
| Have their own period already | `coach_daily_note` 14 days, `coach_model_usage` 90, `feedback` 30, `calendar_busy` |
| Never | `coach_profile`, `body_profile`, `weight_goal`, `heart_rate_zones`, `coach_focus`, `workout_template`, `strength_exercise_setting`, `strength_pin`, `strength_advice_state`, `food_own_product`, `food_saved_meal`, `food_saved_meal_item`, `food_portion_memory`, `energy_category`, `energy_settings`, `energy_exercise` (one row, the last offer), `user_display`, `user_onboarding`, `user_functions`, `notification_settings`, `push_subscription`, `integration_secret`, `calendar_feed`, `calendar_device_removed`, `mealie_connection`, `mealie_recipe`, `coach_connection`, `garmin_connection`, `sync_state`, `data_retention` |

- **A spot that is still open** keeps its rows from `since` on, however old (`BodyEpisodes.of(rows, today).openToday`). Of a closed one the old rows go.
- `sync_state` stays: it is what says "already fetched".

### 2.3 Migration V62 `data_retention`
`user_id bigint` primary key, `REFERENCES app_user (id) ON DELETE CASCADE`; `history_months smallint` null or 12, 24, 60 (CHECK); `chat_months smallint`
null or 3, 12 (CHECK); `updated_at timestamptz NOT NULL`. RLS on, policy `user_isolation`, grant to `garmincoach_app`, as in V46. No backfill: no row = keep everything. `DataTables.kt` gains it.

### 2.4 The job
`scheduling/OwnRetention.kt`, the shape of `FeedbackRetention`: cron `garmincoach.retention.own-cron`, default `0 50 3 * * *`, zone as there; every user, disabled ones too,
each in its own `UserScope`; one person's failure never stops the next. It skips a row whose `updated_at` is less than an hour old, so a choice made at 3:45
still has a night to be turned back. Activities go 200 per transaction, the other tables each in one. Every statement names `user_id`. A second run finds
nothing; a run that broke off is finished the next night. One INFO per person: id and number of rows.
**Turning it back also stops a run that is going on:** every delete transaction takes the lock of the PUT and reads the row again; when it differs from the row the run began with, the run for this
person stops. A PUT waits for at most one table or one batch.
Accepted: of an open spot the link to the workout it came from goes with that workout; a push that comes "once" can come again after the period; the admin's "last sync" is empty when the last one is older than the period.

**A sync does not fetch it back.** `SyncPlanner.plan` gets `keepFrom: LocalDate?` (the first day kept, null = everything): the backfill's lowest day is the later of the
two, and the 3-day re-read never starts before it. `BackfillProgress` counts with the same day. It only matters when a host sets
`garmincoach.sync.backfill-days` above 365 or the first import is not done yet. Going back to a longer period fetches nothing again.

### 2.5 Contract
| Method, path | Request | Answer |
|---|---|---|
| `GET /api/account/retention` | | `200 {"history":null\|12\|24\|60,"chats":null\|3\|12}` |
| `GET /api/account/retention/preview?history=12&chats=3` | either or both; absent = not asked | `200 {"history":{"keepFrom","days","workouts"}\|null,"chats":{"keepFrom","messages"}\|null}` |
| `PUT /api/account/retention` | `{"history"}` or `{"chats"}` or both, and `"confirmed":true\|false`; null = keep everything, **an absent key leaves that choice as it is** | `200` as the GET; `409 RETENTION_CONFIRM_REQUIRED` |

- Works with login off too (the owner's data). No password: nothing goes before the night, and it can be turned back.
- A client sends **only the group the person tapped**. With both, a page that was open for a while would put back an old choice for the other group, and one
  `confirmed` would then delete what nobody confirmed (found in the review of the web, 2026-12-22).
- `400 INVALID_PARAMETER` for another number, or neither key (PUT and preview). The `409`: a period that was sent became shorter (from null or a larger number) and
  `confirmed` is not true. Judged against the stored row, inside the write.
- `days` = different days before `keepFrom` on which any History table of §2.2 holds something the job would remove, taken from `OwnTables` (a new table joins by itself; `body_log` with the
  open-spot rule), without `sync_run` and `notification_sent` (the server's own bookkeeping) and without the workouts; `workouts` = `activity` + `manual_workout`. So 0 and 0 means that nothing of the person's goes. `messages` =
  the person's and the coach's. Numbers of now; the job may find one day more.

### 2.6 Screens
**Where.** Instellingen › Gegevens, a row "Hoe lang bewaren" with the value (`keep.value.all` when both are null, else `keep.value.set`; none while it loads or when the read failed) › page. Web `/settings/bewaren`, app `settings-retention`. Above
"Je gegevens downloaden". Two groups of choice rows (one tap, as *Weergave*): `keep.history` and `keep.chats`, each longest first.

| Action | idle | preview running | confirmation open | saving | failed |
|---|---|---|---|---|---|
| Longer, or "Alles bewaren" | saves at once, no question; line `keep.savedLonger` | the preview is dropped | the card closes, then saves | taps do nothing | old choice back, `account.failed` under the group |
| Shorter | reads the preview; the old choice stays marked, the tapped row busy | the last tap wins; the first answer is dropped | the card makes way for the new one | taps do nothing | preview failed: old choice, `account.failed`; no card without numbers |
| Annuleren, leaving the page | | dropped | card gone, nothing saved | the save goes on | |
| Confirm | | | sends `confirmed: true` with the card's own group and value | | card stays, the line in it; `409`: read again and show the card anew |

The mark moves only when the server has answered `200`. The card stands under its own group and takes the focus. A re-read that lands while a card is open changes the mark, not the card.
**Large text:** choice rows with the mark in front, words on as many lines as needed; the card's two buttons under each other.

### 2.7 Words (#46)
| Key | NL | EN |
|---|---|---|
| keep.title | Hoe lang bewaren | How long to keep |
| keep.intro | Standaard blijft alles bewaard, zodat je jaren kunt vergelijken. Kies je een periode, dan wordt elke nacht verwijderd wat ouder is. | By default everything is kept, so you can compare years. Choose a period, and every night whatever is older is deleted. |
| keep.history | Metingen, trainingen en dagboek | Measurements, workouts and journal |
| keep.chats | Gesprekken met je coach | Chats with your coach |
| keep.never | Wat de coach van je weet, je doelen, eigen producten, maaltijden, workouts en instellingen blijven altijd staan. Ook een plek die nog niet over is. | What the coach knows about you, your goals, own products, meals, workout plans and settings always stay. So does a sore spot that has not healed yet. |
| keep.value.all | Alles bewaren | Keep everything |
| keep.value.set | Aangepast | Changed |
| keep.value.3 | 3 maanden | 3 months |
| keep.value.12 | 1 jaar | 1 year |
| keep.value.24 | 2 jaar | 2 years |
| keep.value.60 | 5 jaar | 5 years |
| keep.confirm.history | Alles van vóór {date} wordt komende nacht verwijderd: nu {days} dagen en {workouts} trainingen. Daarna schuift die datum elke dag op. Records en vergelijkingen gaan dan alleen over wat er nog is. | Everything from before {date} is deleted tonight: now {days} days and {workouts} workouts. After that the date moves on every day. Records and comparisons then only cover what is left. |
| keep.confirm.historyNone | Er is nu niets van vóór {date}. Vanaf nu wordt elke nacht verwijderd wat ouder is. | There is nothing from before {date} now. From now on, whatever is older is deleted every night. |
| keep.confirm.chats | Berichten van vóór {date} worden komende nacht verwijderd: nu {messages}. Daarna schuift die datum elke dag op. | Messages from before {date} are deleted tonight: now {messages}. After that the date moves on every day. |
| keep.confirm.chatsNone | Er zijn nu geen berichten van vóór {date}. Vanaf nu wordt elke nacht verwijderd wat ouder is. | There are no messages from before {date} now. From now on, whatever is older is deleted every night. |
| keep.confirm.final | Verwijderd is weg, ook als je later weer langer bewaart. Tot die tijd kun je je keuze nog veranderen. In back-ups van de server kan het nog staan. | Deleted is gone, also if you keep things longer again later. Until then you can still change your choice. Backups of the server may still hold it. |
| keep.confirm.verb | Ouder verwijderen | Delete older |
| keep.saved | Opgeslagen. Het verwijderen begint komende nacht. | Saved. Deleting starts tonight. |
| keep.savedLonger | Opgeslagen. Wat al verwijderd is, komt niet terug. | Saved. What was already deleted does not come back. |

`{date}` = `keepFrom` with day, month and year in the client's long form. `{messages}` = the number with its word: "210 berichten" / "210 messages". With 1: "1 dag", "1 training", "1 bericht" /
"1 day", "1 workout", "1 message". `…None` when every number is 0. The page reads the choice again when it comes back in view (web: the tab; app: the app comes to the front) and after a `409`.

## 3. A second step at login, and your devices (#47)

### 3.1 The second step
- TOTP (RFC 6238: SHA-1, 6 digits, 30 s), `auth/Totp.kt` with `javax.crypto.Mac`. The secret is 20 random bytes, shown as base32 without padding. Accepted: the step of now, one before, one after. A step
  that is not later than the last used one is refused: `UPDATE … SET last_used_step = :step WHERE … AND (last_used_step IS NULL OR last_used_step < :step)`, one row = accepted. So two requests with one code: one passes.
- Ten recovery codes, each once: 16 characters of `0123456789ABCDEFGHJKMNPQRSTVWXYZ` (80 random bits), shown as `XXXX-XXXX-XXXX-XXXX`, stored as SHA-256 hex (random enough to need no bcrypt). Read back with
  case, spaces and dashes ignored, `O` as `0`, `I` and `L` as `1`. Used in the same way: `UPDATE … SET used_at = :now WHERE … AND used_at IS NULL`.
- One field takes both. Without spaces and dashes six digits = a code, 16 characters = a recovery code, anything else is wrong.
- Optional for everyone, admins too (ADR 0046 §7.3 stays the owner's).

**Migration V63.** Login tables like `auth_session`: no RLS, because the login reads them before there is a user, and the admin's list reads all. Both are in `NON_DATA_TABLES` and not in the export. Grants
as in V46.
- `second_factor`: `user_id` primary key → `app_user` ON DELETE CASCADE; `secret_nonce bytea` (12), `secret_ciphertext bytea` (`SecretCipher`, ref `second-factor`); `created_at`; `confirmed_at` null
  = not on yet; `last_used_step bigint` null.
- `recovery_code`: `user_id` → `app_user` ON DELETE CASCADE, `code_sha256 text`, primary key (`user_id`, `code_sha256`), `used_at timestamptz` null.

**"On" means `confirmed_at` is set.** Nothing else looks at an unconfirmed row.

### 3.2 Contract
| Method, path | Request | Answer |
|---|---|---|
| `GET /api/auth/second-factor` | | `200 {"on":bool,"since":instant\|null,"recoveryCodesLeft":int}` |
| `POST /api/auth/second-factor/setup` | `{"password"}` | `200 {"secret","otpauthUri"}`; `409 SECOND_FACTOR_ON`; `503 SECRETS_KEY_MISSING` |
| `POST /api/auth/second-factor/confirm` | `{"code"}` | `200 {"recoveryCodes":[10]}`; `409 SECOND_FACTOR_ON`; `409 SECOND_FACTOR_NOT_STARTED`; `401 SECOND_FACTOR_INVALID` |
| `POST /api/auth/second-factor/recovery-codes` | `{"password","code"}` | `200 {"recoveryCodes":[10]}`, the old ones are gone; `409 SECOND_FACTOR_OFF` |
| `POST /api/auth/second-factor/off` | `{"password","code"}` | `204`, both tables empty for this person; `409 SECOND_FACTOR_OFF` |
| `GET /api/auth/sessions` | | `200 {"sessions":[{"id","client":"WEB"\|"APP","label":string\|null,"createdAt","lastUsedAt","current":bool}]}` |
| `DELETE /api/auth/sessions/{id}` | | `204`; `404 SESSION_NOT_FOUND` (also another person's, or not a number); `409 SESSION_IS_CURRENT` |
| `POST /api/auth/sessions/end-others` | | `204` |
| `DELETE /api/admin/users/{id}/second-factor` | | `204`, also when it was off; `409 CANNOT_CHANGE_SELF`; the order of `DELETE /api/admin/users/{id}` |

All of them `404 AUTH_DISABLED` with login off. Changed ones:
- `POST /api/auth/login`, `PUT /api/auth/password`, `POST /api/account/export`, `POST /api/account/delete` take an optional `"code"` (string).
- `AdminUserResponse` gains `"secondFactor": bool`. `GET /api/admin/security`: `secondFactor` = `{"state":"OK"\|"ACT","admins","adminsWithout"}`, `ACT` when `adminsWithout` > 0 (active admins only). Clients of before show an unknown state already (ADR 0046 §5).
- `otpauthUri` = `otpauth://totp/OpenCoach:{username}?secret={secret}&issuer=OpenCoach`. A user name needs no escaping (`[a-z0-9._-]`, at most 40), so it is at most 122 bytes.
- `setup` again before `confirm` makes a new secret. An unconfirmed one is valid for 30 minutes from `created_at`, then `409 SECOND_FACTOR_NOT_STARTED`. `confirm` also uses up its step, and a wrong code there counts in the same limit per name.
- The answer of `confirm` got lost: the step is on, the codes were never seen. The page then says "Aan" with `second.codesUnseen`; new codes need the password and a code of the phone, which works. The same line stands there when the answer of `recovery-codes` got lost (the old ones may be gone).
- Turning it on, off or making codes ends no session. The page points at *Apparaten*.
- Sessions: not expired ones only, the current first, then `lastUsedAt` newest first, then `id` high to low. Ending one is immediate: its next request gets `401 UNAUTHENTICATED`.
- An admin's reset clears both tables and ends all that person's sessions: a lost phone is still signed in. The owner's can be reset by another admin, as their password can today. An admin's *new initial password* leaves the second step on.

### 3.3 Login and every "password again"
In this order: limits as today → password → is the second step on? → code.

| Case | Answer | The attempt |
|---|---|---|
| wrong name or password | `401 INVALID_CREDENTIALS`, as today; never a word about the second step | counts |
| password right, step on, no `code` | `401 SECOND_FACTOR_REQUIRED`, no session | is given back |
| password right, code wrong, used or not a code | `401 SECOND_FACTOR_INVALID` | counts, for the address and the name |
| password right, code right | as without a second step | is given back |
| six digits, but the sealed secret does not open or the key is missing | `503 SECRETS_KEY_MISSING`, one WARN; a recovery code still works | is given back |
| step off, `code` sent | the code is ignored | |

- **An older app or web** sends no `code` and can only say that something went wrong. So a person may type the code directly behind the password. When there is no `code` field, the password as a whole is wrong and its last six
  characters are digits, the server tries once more with the part before them as the password and the digits as the code. That second bcrypt also runs for an unknown name and for someone without a second step (against the dummy
  hash), so the time says nothing. The setup page and the README tell people about it. Not for recovery codes. It works in the four places above.
- The person must still choose a password (`mustChangePassword`): `PUT /api/auth/password` asks no code. The login a moment ago did, and the same code would be refused. A code typed behind the current password there is
  a wrong password; the bare password works.
- 10 wrong tries an hour per name with 3 valid codes of a million: somebody who already has the password needs about two and a half years for an even chance. Enough; each wrong try is a WARN.
- Shown to be needed by the review of the build (2026-12-22): confirming turns on only the secret the code was checked against; an admin's reset clears the step and
  the sessions in one transaction; the start log and `server.env.example` say that `OPENCOACH_AUTH_RESET` takes the second step off too.
- The export says `EXPORT_LIMIT` or `EXPORT_BUSY` after the password and before the code, so a refusal never uses up a code.
- **The only admin lost the phone and the codes:** `OPENCOACH_AUTH_RESET=true` (`AuthBootstrap`, `repository.resetUser`) also clears that user's second step. `deploy/README.md`, *Day to day*: the row "Forgotten admin
  password" gains "(this also turns off that account's second step)"; "Lost phone" becomes "log in on the web, then *Instellingen* › *Account* › *Apparaten*; with a second step on: use a recovery code, or let an admin reset it at *Gebruikers*".
- After a restore of a backup a used recovery code works again until new ones are made. Accepted; the README's restore section says it.

### 3.4 The name of a device
The server gives a web session its label at login, from the `User-Agent`; the header itself is not stored. First match wins, on both sides:
- browser: `Edg` Edge · `OPR/` Opera · `SamsungBrowser/` Samsung Internet · `Firefox/`, `FxiOS/` Firefox · `Chrome/`, `CriOS/` Chrome · `Safari/` Safari;
- system: `iPhone` · `iPad` · `Android` · `CrOS` ChromeOS · `Windows` · `Macintosh` Mac · `Linux`.

`Safari · Mac`; only one known: that one; none, or a session of before: null, and the client says `devices.web` or `devices.app`. A label the client sends wins, as today. An iPad's Safari calls itself a Mac; accepted.
Cases: `0049-fixtures/device-labels.json`. The app already sends its own; nothing changes there.

### 3.5 The QR code (web only)
`frontend/lib/qr.ts`, about 90 lines, no dependency. Every link fits one form, so that is all it does: **byte mode, version 6 (41 × 41), level L, mask 0**, at most 134 bytes, else it throws. Two blocks of 68 data and 18 error bytes, one alignment pattern at (34, 34),
format bits `111011111000100`, 7 zero bits at the end. Drawn as one SVG path with 4 modules of white around it, always black on white, also in the dark theme, at least 200 px, `role="img"` with `second.qrAlt`.
`0049-fixtures/qr.json` holds a full matrix and a checksum of the longest link; both were made by a reference encoder and read back by Apple's QR reader. The app draws no QR code: it opens the link on the phone itself.

### 3.6 Screens
**Where.** Instellingen › Account: after "Wachtwoord wijzigen" the rows "Tweede stap" (value `second.on` / `second.off`) and "Apparaten"; then Uitloggen, Overal uitloggen, Account verwijderen. Web `/settings/tweede-stap`, `/settings/apparaten`; app
`settings-second-step`, `settings-devices`. While `mustChangePassword` holds, no client reaches them.

**Tweede stap, off:** `second.intro`, `second.oldApps`, the password, button `second.start`. Then in the same place, not in a sheet:
1. `second.scan` with the QR code (web only, both) or the button `second.openApp` (app, without `second.scan`: there is nothing to scan; the web shows it as a link under the code, for who is on the phone); below it `second.keyLabel`, the key in groups of four and `second.copy` (copies without the spaces; the web draws no copy button where the browser has no clipboard, as over http). No app opens the link: `second.noApp`.
2. The field `second.code`, button `second.turnOn`.
3. The ten codes, `second.codesIntro`, `second.copy` and (web) `second.saveFile`, a text file `opencoach-herstelcodes.txt`; button `second.codesDone`. They are shown once; leaving this step asks `second.codesLeave`.

**On:** `second.onSince`, `second.codesLeft` (at 3 or fewer `second.codesFew`), and two rows that each open the password and a code: `second.newCodes` (then step 3) and `second.turnOff` (confirmation `second.turnOffConfirm`).
Were codes made that this page never got to show (no answer, a 5xx or a 200 without codes on `confirm` or `recovery-codes`; or `SECOND_FACTOR_ON` on `confirm`), then `second.codesUnseen` stands above the two rows, also after closing the form, until new codes are shown, the step is off or the page is left. Not after a refusal (401, 429).

**Login:** after `SECOND_FACTOR_REQUIRED` the same page shows the step `second.loginTitle`: the field `second.code` with the focus (`autocomplete="one-time-code"`, `inputmode="numeric"`; app `ContentType.SmsOtpCode`, number keyboard), the link `second.useRecovery` that
swaps it for `second.recoveryCode` with a text keyboard, "Inloggen", and `second.back`. Everywhere else a form that gets `SECOND_FACTOR_REQUIRED` shows the same field under the password; nobody has to know beforehand.

| State of the login's code step | tap Inloggen | `second.back` | other |
|---|---|---|---|
| waiting for the code | sends name, password and code; busy | back to name and password, password empty | empty code: `second.empty`, nothing sent |
| busy | nothing | nothing | |
| `SECOND_FACTOR_INVALID` | the code field empty and focused, `second.wrong`; name and password stay | as above | |
| `INVALID_CREDENTIALS` (changed meanwhile) | back to the first step with today's words | | |
| `429` | today's words, the step stays | as above | |
| `SECRETS_KEY_MISSING` | `second.serverKey`; the recovery field opens | as above | |
| no network | today's words, everything stays except the code | as above | leaving or reloading: from the start |

The password is in the component's memory only, and goes after success, `second.back`, leaving, and 5 minutes without a tap.

**Apparaten:** a row per device: the name (`devices.this` behind the current one), under it `devices.seen` and `devices.since`; on every other one the action `devices.end` with the confirmation `devices.endConfirm`. At the bottom, when there is another one, `devices.endOthers` set apart. While one
ends its row is busy, the others stay usable; `404 SESSION_NOT_FOUND` counts as done. After each answer the list is read again. A failed read: the usual load error with a retry.
**Gebruikers (admin):** a person with the second step on shows `second.adminOn` (on the app's page of one person: a row `second.title` with the value `second.on`), and the action `second.adminReset`, not on your own row.
**Veiligheid:** `OK` and `ACT` with the words below; `ACT` counts in the overview line. `security.secondFactor.notAvailable` stays for an older server.
**Large text (AX5):** the key and the codes break between groups, never inside one, codes in one column; the QR code keeps its size and never exceeds the page; on a device row the action moves under the text.

### 3.7 Words (#47)
| Key | NL | EN |
|---|---|---|
| second.title | Tweede stap | Second step |
| second.on | Aan | On |
| second.off | Uit | Off |
| second.intro | Met een tweede stap heb je bij het inloggen ook een code van je telefoon nodig. Wie alleen je wachtwoord weet, komt er dan niet in. | With a second step you also need a code from your phone to log in. Someone who only knows your password then cannot get in. |
| second.oldApps | Werk eerst de app bij op je andere apparaten. Vraagt een oudere versie niet om de code? Typ die dan direct achter je wachtwoord. | Update the app on your other devices first. Does an older version not ask for the code? Then type it directly after your password. |
| second.start | Tweede stap instellen | Set up second step |
| second.scan | Scan deze code met je wachtwoord-app, bijvoorbeeld Wachtwoorden op de iPhone. | Scan this code with your password app, for example Passwords on the iPhone. |
| second.qrAlt | QR-code voor je wachtwoord-app. Hieronder staat dezelfde sleutel als tekst. | QR code for your password app. The same key is below as text. |
| second.openApp | Openen in je wachtwoord-app | Open in your password app |
| second.noApp | Er is geen app die dit kan openen. Vul de sleutel zelf in. | No app can open this. Enter the key yourself. |
| second.keyLabel | Of vul deze sleutel in | Or enter this key |
| second.copy | Kopiëren | Copy |
| second.copied | Gekopieerd | Copied |
| second.code | Code van 6 cijfers | 6-digit code |
| second.turnOn | Aanzetten | Turn on |
| second.clock | Klopt de code steeds niet? Dan loopt de klok van je telefoon of van de server niet gelijk. | Is the code wrong every time? Then the clock of your phone or of the server is off. |
| second.codesTitle | Je herstelcodes | Your recovery codes |
| second.codesIntro | Ben je je telefoon kwijt, dan log je in met een van deze codes. Elke code werkt één keer. Bewaar ze ergens anders dan op je telefoon. Je ziet ze alleen nu. | If you lose your phone, you log in with one of these codes. Each code works once. Keep them somewhere other than your phone. You only see them now. |
| second.saveFile | Opslaan als bestand | Save as file |
| second.codesDone | Ik heb ze bewaard | I have saved them |
| second.codesLeave | Heb je de codes bewaard? Je ziet ze niet nog een keer. | Have you saved the codes? You will not see them again. |
| second.codesStay | Terug naar de codes | Back to the codes |
| second.onSince | De tweede stap staat aan sinds {date}. | The second step has been on since {date}. |
| second.codesLeft | Nog {n} herstelcodes over. | {n} recovery codes left. |
| second.codesFew | Nog {n} herstelcodes over. Maak nieuwe. | {n} recovery codes left. Make new ones. |
| second.codesUnseen | Je herstelcodes zijn niet aangekomen. Maak nieuwe voordat je er een nodig hebt. | Your recovery codes did not arrive. Make new ones before you need one. |
| second.newCodes | Nieuwe herstelcodes maken | Make new recovery codes |
| second.newCodesNote | Je oude codes werken dan niet meer. | Your old codes then stop working. |
| second.turnOff | Tweede stap uitzetten | Turn off second step |
| second.turnOffConfirm | Daarna log je in met alleen je wachtwoord. Je herstelcodes vervallen. | After that you log in with only your password. Your recovery codes expire. |
| second.turnOffVerb | Uitzetten | Turn off |
| second.loginTitle | Vul je code in | Enter your code |
| second.useRecovery | Herstelcode gebruiken | Use a recovery code |
| second.usePhone | Code van je telefoon gebruiken | Use the code from your phone |
| second.recoveryCode | Herstelcode | Recovery code |
| second.back | Terug | Back |
| second.empty | Vul de code in. | Enter the code. |
| second.wrong | Deze code klopt niet of is al gebruikt. Wacht op de volgende code en probeer het opnieuw. | This code is wrong or has been used. Wait for the next code and try again. |
| second.wrongRecovery | Deze herstelcode klopt niet of is al gebruikt. | This recovery code is wrong or has been used. |
| second.serverKey | De server kan de code nu niet controleren. Gebruik een herstelcode of vraag de beheerder. | The server cannot check the code right now. Use a recovery code or ask the admin. |
| second.noKey | Deze server kan geen geheimen bewaren. Vraag de beheerder ernaar te kijken. | This server cannot store secrets. Ask the admin to look into it. |
| second.expired | Dat duurde te lang. Begin opnieuw. | That took too long. Start again. |
| second.adminOn | Tweede stap aan | Second step on |
| second.adminReset | Tweede stap uitzetten | Turn off second step |
| second.adminResetConfirm | {name} wordt overal uitgelogd en logt daarna in met alleen het wachtwoord. Doe dit alleen als {name} er zelf om vraagt. | {name} is logged out everywhere and then logs in with only the password. Do this only when {name} asks for it. |
| devices.title | Apparaten | Devices |
| devices.intro | Hier ben je ingelogd. Zie je iets dat je niet kent, log het dan uit en wijzig je wachtwoord. | You are logged in here. If you see something you do not know, log it out and change your password. |
| devices.this | dit apparaat | this device |
| devices.web | Browser | Browser |
| devices.app | App | App |
| devices.seen | Laatst gebruikt: {when} | Last used: {when} |
| devices.since | Ingelogd sinds {date} | Logged in since {date} |
| devices.end | Uitloggen | Log out |
| devices.endConfirm | {device} wordt uitgelogd. | {device} will be logged out. |
| devices.endOthers | Alle andere apparaten uitloggen | Log out all other devices |
| devices.endOthersConfirm | Alleen op dit apparaat blijf je ingelogd. | You stay logged in on this device only. |
| devices.onlyThis | Je bent alleen op dit apparaat ingelogd. | You are logged in on this device only. |
| security.secondFactor.ok | Alle beheerders op deze server ({n}) loggen in met een tweede stap. | All admins on this server ({n}) log in with a second step. |
| security.secondFactor.act | Beheerders zonder tweede stap: {without} van de {n}. Wie hun wachtwoord weet, kan bij alles. Ieder zet hem zelf aan bij Instellingen, Account, Tweede stap. | Admins without a second step: {without} of {n}. Whoever knows their password can reach everything. Each turns it on at Settings, Account, Second step. |

`{when}`: today `vandaag` / `today`, yesterday `gisteren` / `yesterday`, else the date; never a clock time (the server notes it once an hour).
`second.codesLeft` with 1: "Nog 1 herstelcode over. Maak nieuwe." / "1 recovery code left. Make new ones."; with 0: "Je hebt geen herstelcodes meer. Maak nieuwe." / "You have no recovery codes left. Make new ones."

## 4. Tests
| Layer | #45 | #46 | #47 |
|---|---|---|---|
| Backend, unit | `OwnTablesTest` (§1.1); tickets: once, 60 s, other session, limits, with a fixed clock | first day kept (29 February, zone), `SyncPlannerTest` with `keepFrom`: later than, equal to and before the lowest day, unfinished backfill; the open spot | `TotpTest` on `totp.json`; the appended code; labels on `device-labels.json`; recovery code spelling |
| Backend, database | a ZIP of a user with one row in every table (`DataTables.kt` helper): opens, every file there, no value of the omitted columns and nothing of a second user in any byte; through the real reader the next FIT file is read only after the last one is written | every table: a row before, on and after the first day; run twice; another user untouched; no row, nothing removed; the one-hour rule; a table that fails does not stop the next person | V63 on a filled V62; two parallel logins with one code: one passes; cascade on delete |
| Backend, web | `AccountEndToEndTest`: order of checks, codes, owner, last admin, sessions gone, key file gone, wrong password counts in the login limit | `RetentionEndToEndTest`: 409 without confirmation, longer needs none, login off works | `SecondFactorEndToEndTest`, `SessionsEndToEndTest`: every row of §3.3, an old client's login byte for byte as before without a step, admin reset, AUTH_RESET |
| Every new path | a case in `CrossUserIsolationTest`, `AuthDisabledTest`, and `DemoReadOnlyFilter`'s test | same | same |
| Web | words parity; both pages: every row of the table, 401, 409, 429 of both kinds, 404 without a code | words parity; the table's cells, answers out of order | words parity; `qr.test.ts`; login step table; old server without `secondFactor` |
| App | words parity; form tests; `ExportFile` on the JVM; snapshots at normal and AX5 | words parity; store tests; snapshots | words parity; `AuthTest` with the step table; snapshots |

A parity test reads these tables from this file, one section each (§1.5, §2.7, §3.7), as `securityWordsParity.test.tsx` does with ADR 0046.

## 5. Build bundles
Per feature backend first (web and app can start at the same time from the contract and `0049-fixtures/`), then web and app, one heavy job on the machine at a time. The next feature starts from main with the one before it.

| Feature | Backend | Web | App | Documents (lead) |
|---|---|---|---|---|
| #45 | package `account` (`OwnTables`, `ExportService`, `ExportTickets`, `AccountController`), `AuthService.confirmPassword`, `UserAdminService` own delete, demo filter | `lib/account.ts`, two pages, rows in `AccountCard` and `DataGroup`, dict `account.ts` | API, `ExportFile`, `ShareFile`, two forms and pages, dict | `PRIVACY.md` "Jouw rechten" NL and EN, site privacy, `CHANGELOG.md` |
| #46 | V62, `RetentionService` + repository, `OwnRetention`, `SyncPlanner`/`BackfillProgress`, controller, third column in `OwnTables` | page, `lib/retention.ts`, row, dict | store, page, row, dict | `CHANGELOG.md`, README *Day to day* one row |
| #47 | V63, `Totp`, `SecondFactorService` + repository, login, sessions, admin reset, `SecurityStatus`, `AuthBootstrap`, labels | login step, `qr.ts`, two pages, code field in three forms, users, security, dict | the same without the QR code | README rows of §3.3, `SECURITY.md`, `CHANGELOG.md` |

#47 may be split in two: devices (no migration, no login change) and the second step. Both can ship alone.

Fixtures in `docs/adr/0049-fixtures/`: `account.json`, `retention.json`, `second-factor.json`, `sessions.json` (answers per case), `export-omitted.json`, `totp.json`, `device-labels.json`, `qr.json`.

## Not chosen
- **Passkeys**: the app talks to a server of any name, and Apple's associated domains cannot list those.
- **A temporary export file on the server**: a second copy of all health data, in memory or on disk.
- **Removing at once when a period is chosen**: one wrong tap would be final. The night is the way back.
- **"Remember this device" for the second step**: a session already lasts 30 or 180 days.
- **An e-mail or text message for a lost phone**: the server knows no addresses.

## Consequences
- A new table with personal rows needs a line in `OwnTables.kt`: exported or not, and which period. The test says so.
- A longer period or a new account never brings removed data back from Garmin.
- PostgreSQL reuses the space of removed rows but does not shrink its files. The next backup is smaller.
