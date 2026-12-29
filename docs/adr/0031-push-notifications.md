# ADR 0031: Push notifications (Web Push first)

Status: accepted (lead/architect, 2026-12-02)

## Context
The owner (2026-12-02) asked for push notifications in the PWA, on the phone and on the web: when a workout is done
(how did it go, something to reflect on, maybe stats) and when it is time for a weigh-in, since people now weigh too
often or not enough. Seven
personas gave their needs (round 2); the product owner chose a v1 set of five types with global rules, a settings
screen and acceptance criteria: `docs/user-tests/2026-12-02-notifications-decisions.md` (the **PO doc**). The lead
rulings L1-L8 are in `docs/proposals/notifications-lead-rulings.md` (the **rulings**). Both are part of this ADR;
where they differ, this ADR wins.

The native iPhone app is signed by a free Apple personal team (7-day profiles), so Apple Push (APNs) is not possible.
Owner decision 2026-12-02: **Web Push first** (VAPID, RFC 8030/8291/8292), for desktop browsers, the installed PWA
and the iPhone/iPad home-screen web app (iOS 16.4+).

## Decision

### 1. Scope v1
The five types of the PO doc §2: **T1** Training binnengekomen (with the per-workout feel), **T2** Weegmoment, **T3**
Even checken (body spot), **T4** Garmin-koppeling, **T5** Je week. Global rules as PO doc §3. Settings as PO doc §4
and design D79 (`docs/design/v4/notifications.md`). Later/rejected as PO doc §5. Native APNs is later, only with a
paid Apple Developer account; the app then registers as one more device kind behind the same `PushSender` port.

### 2. How a push is decided (rulings L1)
No queue. A pure core `NotificationPlanner` (Clock injected) evaluates one user at a time from (settings, ledger,
data snapshot, now) and returns at most one push. It runs at the end of every sync run for that user and on the
existing 5-minute tick, under a per-user advisory lock (held for the decision only, not for the sending: A13). Held = found again later; dropped = a predicate. The
invariants (never in quiet hours or a pause, never over the cap, never twice per subject, never < 60 min apart,
priority T4 > T1 > T3 > T2 > T5, T1 only within 12 h of the activity's end and only for activities that ended after
the user's first subscription) are covered by a property test with an independent oracle.

### 3. Data (rulings L2; migration V36)
`notification_settings`, `push_subscription`, `notification_sent` (ledger, UNIQUE (user, type, subject)),
`activity_feel`. All per user with RLS (ADR 0019). A missing settings row means the defaults. The push endpoint is a
capability URL: logged only as its host.

### 4. Keys and sending (rulings L3, L4)
The backend makes its VAPID key pair on first use and keeps the private key encrypted with the existing `Secrets`
store; `GARMINCOACH_VAPID_PRIVATE_KEY_FILE` may override it. The private key is never logged or returned. Encryption
and signing use JDK crypto only, in `dev.opencoach.app.push`, tested with the RFC 8291 Appendix A vector and a
WireMock push service. 404/410 deletes the subscription; 429/5xx keeps it and a later evaluation retries (the ledger
row stays only when at least one device accepted the push: A13).

### 5. Lock-screen rule
Web Push has no private variant, so the payload must be safe on a lock screen. A payload never holds weight, kcal,
food, macros, a body part, sleep, HRV, readiness, verdict words, journal text, key or sync errors. With "details" on
it may add training numbers (km, durations, counts) only, in T1 and T5. A test renders every template in both
languages and checks this never-list. No push calls the language model. The list also holds the words of Energie: a
category, a check level, an over-limit answer and medication (ADR 0034 §2.4), and the answer words and part names of the
three batteries (ADR 0035 §4.3; `PushWordsTest.energyNeverWords`).

### 6. REST (rulings L5, L8)
| Method | Path | Body / response |
|---|---|---|
| GET | `/api/notifications/vapid-key` | `{publicKey}` (base64url, uncompressed P-256) |
| GET, PUT | `/api/notifications/settings` | `{enabled, types:{workout, weighIn, bodyCheck, garmin, week}, weighCadence: WEEKLY/BIWEEKLY/OFF, weighDays (read-only, A7.6), quietFrom, quietTo ("HH:mm"), dailyCap 1-3, details, pausedUntil, language}`; GET returns the effective values (defaults filled in) |
| POST | `/api/notifications/pause` | `{until: "morning" / "7d" / null}` → settings |
| GET | `/api/notifications/devices` | `[{id, label, enabled, createdAt, lastSuccessAt, lastFailureAt}]` (never the endpoint or keys) |
| POST | `/api/notifications/devices` | `{endpoint, keys:{p256dh, auth}, label, language}` → device (same endpoint again = update, idempotent) |
| PATCH, DELETE | `/api/notifications/devices/{id}` | `{enabled?, label?}` / 204 |
| POST | `/api/notifications/devices/{id}/test` | sends now, ignores quiet hours and the cap, no ledger row → `{ok, status, reason}` |
| PUT, DELETE | `/api/workouts/{activityId}/feel` | `{feel: GOOD/HARD, note?: ≤ 200 chars}` → `{feel, note, updatedAt}` / 204 |
| GET | `/api/workouts/{activityId}` | gains `feel: {feel, note, updatedAt}` or null |

All through the unchanged `/api` Host/Origin/JSON filter and the login session (ADR 0002 §6, ADR 0018). The service
worker's action PUTs same-origin JSON. No CORS.

Contract details (A1, 2026-12-02, from the web hand-back):
- `PUT /settings` and `POST /pause` return the effective settings, the same shape as `GET`. Clients render the
  response, not their optimistic state.
- `pausedUntil` is an ISO-8601 instant in UTC (`"2026-12-03T06:00:00Z"`) or null. `quietFrom`/`quietTo` are local
  times in the sync zone.
- `weighCadence` is the single source for T2: `OFF` means T2 off. `types.weighIn` is derived
  (`weighCadence != OFF`) in every response and ignored on `PUT`.
- `GET` also returns `suggestedWeighCadence` (`WEEKLY` for LOSE/GAIN, `BIWEEKLY` for HOLD or no direction), which the
  clients preselect when the user turns T2 on from `OFF`.
- The feel window's "today" is the sync zone's date; the clients' local check is a hint, the backend's 409 decides.

Backend readings (A2, 2026-12-02, from the backend hand-back, accepted):
1. `push_subscription` is UNIQUE (user_id, endpoint), user-first as ADR 0019 requires. A browser shared by two logins
   can hold a subscription for each; the payloads are lock-screen safe (§5), so this is accepted.
2. The T3 tap url is `/body` (a url with the part would put the body part in the payload, §5).
3. T3 is sent once per body-spot episode (subject `<part>:<episode start>`), not every 3 days within one episode.
4. T2 fires on the weigh day or the day after (a T3 that morning or a full cap moves it one day), never later.
5. T4: the key is rejected, or the last SUCCEEDED/PARTIAL run is ≥ 24 h old while later runs started; once per
   incident (subject `since:<last success>`).
6. T1: at most 2 T1 pushes a day even with a cap of 3; a merged T1 opens `/workouts` with no actions; the action ids
   are `GOOD`/`HARD`.
7. `POST /devices` returns 200 (also for the idempotent update). Error codes: `INVALID_NOTIFICATION_SETTINGS`,
   `INVALID_SUBSCRIPTION`, `DEVICE_NOT_FOUND`, `INVALID_FEEL`, `FEEL_CLOSED` (409), `PUSH_UNAVAILABLE` (503),
   `WORKOUT_NOT_FOUND`. Equal `quietFrom`/`quietTo` means no quiet hours.
8. Test push: tag `test`, url `/settings` (TTL: see A3.1, 12 h like every push).
9. The VAPID key file holds the private scalar as base64url; `sub` is config, else the subscription's Origin, else
   `https://garmincoach.invalid`. Push endpoints must be https and not link-local (the feed URL rule).
10. ~~The per-user advisory lock is held while the push services answer (≤ 10 s per device); fine for invite-only
    use.~~ Replaced by A13.

Review rulings (A3, 2026-12-02, opus review of 4ac0fafd):
1. **Nothing about the type leaves in clear text.** No `Topic` header at all, and one TTL (12 h) for every type, so
   the push service sees only that a push came and when (as the settings' privacy line says). Replacement of an
   older push of the same type is done by the `tag` inside the encrypted payload. This replaces the `Topic`/TTL
   sentence of the payload paragraph above.
2. **Push endpoints are an allow-list of push-service hosts** (https only, no redirects): `fcm.googleapis.com`,
   `web.push.apple.com` and `*.push.apple.com`, `*.push.services.mozilla.com`, `*.notify.windows.com`, plus
   `garmincoach.push.extra-hosts` from config. Any other host is refused with `INVALID_SUBSCRIPTION`, at subscribe and
   at send. This replaces A2.9's link-local rule (an invited user could probe internal https services).
3. **Permanent failures stop retries.** 400/401/403/413 from a push service turn the device off (`enabled=false`,
   `lastFailureAt` set); the device list shows it, and turning it on again or a test push retries. 429/5xx/unreachable
   skip that device for 30 minutes after its last failure. 404/410 delete it (as before).
4. **A missing `note` keeps the stored note.** `PUT /feel` without a `note` key changes only the feel; `"note": null`
   or `""` clears it. The service worker's actions send only `{feel}`; the clients' forms always send `note`.
5. **`PUT /settings` ignores `pausedUntil`**; a pause changes only through `POST /pause` (a stale screen cannot lift
   a pause).
6. **409 `FEEL_CLOSED`** makes both clients show the read-only state (or no block when nothing is stored), not a
   retryable error.
7. The service worker only opens same-origin paths: any other url in a payload opens `/`.
8. Smaller: the JWT `aud` is the RFC 6454 origin (no default port); "quiet end + 2 h / + 30 min" are computed as
   instants (no wrap past midnight); `firstSubscriptionAt` counts only enabled devices; `p256dh`/`auth` are stored
   trimmed; a Spring-context test proves the scheduler gets the notification hook. `suggestedWeighCadence` is listed
   first in the cadence choice (no separate on switch exists, D79), not preselected.

Re-review rulings (A4, 2026-12-02, opus re-review of b1629264):
1. **Every push has the same size on the wire.** The plaintext is padded (RFC 8188: plaintext, 0x02, zero bytes) to
   one fixed length, 2048 bytes (3072 until ADR 0050 P2), so the encrypted body is 2150 bytes for every type and the test
   push (inside the 4 KB limit of the push services, and of Apple's once it is base64). The RFC 8291 vector test stays unpadded through a parameter; a test proves a T5 and
   a T1 (with actions) give equal request body lengths.
2. Re-subscribing a device that the server turned off (`POST /devices` with the same endpoint) clears
   `lastFailureAt`, like turning it on in the list.
3. The settings upsert never writes `paused_until` (atomic with `POST /pause`).
4. A trailing dot in a push host is refused at subscribe (no `aud` with a dot).
5. The app clears its "Niet opgeslagen." line on `FEEL_CLOSED`, as the web does.

Payload (JSON, < 2 KB before padding): `{type, title, body, url, tag, actions?: [{action, title}], activityId?}`.
One TTL of 12 h for every push incl. the test push (A3.1, which also replaces A2.8's 1 h); no `Topic` header; the
notification `tag` (inside the encrypted payload) is the type, so a newer push of a type replaces the older one.

### 7. Clients (rulings L8)
The web subscribes (only the web can). `public/sw.js` shows the push, opens or focuses its `url` on a tap, and for
the T1 actions ("Ging goed" / "Zwaar") PUTs the feel without opening a window. The permission is asked only from a
tap on Instellingen › Meldingen. The app gets the same settings screen (settings parity) without subscribing, with
one hint line, and the feel block on its workout detail.

### 8. R3, weekly weigh-ins and the adaptive target (ruled 2026-12-02: ADR 0022 F24 and A5 below)
The owner asked that weekly weigh-ins, and more a week when the weight gives no grip, really count. Weekly
weigh-ins now feed `E_a` through a trend line (ADR 0022 F24); when the trend has no grip, T2 asks for extra weigh-ins.

**A5. Extra weigh-ins (T2).** When ALL of: T2 is on (`weighCadence` ≠ `OFF`), the target is learning (the food log has
≥ 7 complete days in the 28-day window, ADR 0022 §3), and the weight grip is `NOISY` (ADR 0022 F24.2), T2 switches to
extra mode: it is due on any day (not only the weigh day) when the last weigh-in is ≥ 2 days old, at most 3 T2 pushes
per ISO week (the regular one included), with the body `push.weighIn.bodyExtra`. It ends as soon as the grip is `OK`
or `SPARSE` again (`SPARSE` is solved by the normal weekly cadence). Everything else of T2 holds: once per gap (ledger
subject = the last weigh-in's date), quiet hours, the cap, priority, never in reaction to a weigh-in, never daily.
The payload stays lock-screen safe (no weight, no kcal). **Amended by ADR 0022 F24.8.4/F24.9:** extras are additive
with their own ledger subject `extra:<last weigh-in date>` (the regular reminder of the gap still comes), no T2 on two
consecutive local days in extra mode, and NOISY needs seen scatter (a two-weekly weigher is SPARSE, never NOISY).

**A6. T2 follows the weigh plan (ADR 0022 F25, design D80).** With `weighDays` non-empty, T2 is in plan mode: on a
planned day it is due from quiet end + 30 min until 12:00 local (at least a 2-hour window; if quiet hours end after
10:00 the window is quiet end + 30 min plus 2 h), only when no weigh-in of that date exists; right before sending, the
backend refreshes that user's Garmin weigh-ins for today (one weight call, within the rate budget) and re-checks. Never
moved to the next day; ledger subject `plan:<date>`. The cadence rule (A2.4 "or the day after") applies only without a
plan. A5 extras go only on unplanned days and the 3-per-ISO-week limit counts the planned pushes, so a 3-day plan gets
no extras. `weighCadence` keeps `OFF` as "T2 off"; with a plan, WEEKLY/BIWEEKLY are not shown (D80: the T2 page is
"Op je weegdagen" / "Uit"). `weighDay` is retired (F25.3); the notification settings echo `weighDays` read-only.
The D80 word rows that change `notify.*` (§6.1) are frozen here by reference to `docs/design/v4/weigh-days.md`.

**A7. Weigh-days build readings (accepted, 2026-12-02).**
1. New core port `WeighInRefresher` (`REFRESHED` / `HELD` / `FAILED`), one Garmin weight call under the sync lock. A
   Garmin failure is `FAILED`: the stored weigh-ins decide and the push still goes (no Garmin call every tick during an
   outage); the lock taken by a sync is `HELD`: the push waits for a later tick inside the window. The refresh writes
   no `sync_run`/`sync_state`; a 401 marks the key rejected as a sync would. The key is never logged.
2. The plan window is `[quiet end + 30 min, max(12:00, start + 2 h))`, cut at the end of the planned day.
3. A T3 does not move a planned T2 (it would break "never moved"); priority, the cap and the 60-minute gap order
   them inside the window; with a cap of 1 the T2 is dropped for that day.
4. A planned push always uses `push.weighIn.body`; extras use `bodyExtra`; the week limit and the no-consecutive-days
   rule hold back extras only, never the planned push.
5. Without a plan, T2 goes on any day once the gap has passed (`weighDay` retired, D80 R-1); V37 moves a stored WEEKLY
   + day into `weighDays` and may create a default profile row for it.
6. REST: profile `weighDays` = sorted ISO weekdays 1-7 (`[]` none; PUT: absent/null keeps, `[]` clears; anything else
   400 `INVALID_PROFILE` field `weighDays`); notification settings drop `weighDay` and echo `weighDays` read-only (a
   PUT ignores both); each `GET /api/week` day has `weighIn: PLANNED | DONE | null`.

**A8. Weigh-days review rulings (2026-12-02, opus review of 9e70eeb9).**
1. **The plan window is always in the morning.** When `quietFrom == quietTo` (no quiet hours) or the quiet end is
   not between 04:00 and 11:00, the window starts at 07:30 (the default quiet end + 30 min); the 12:00 / 2 h rule
   stays. A window that would open at 07:30 overlaps the daily sync at 07:30: the refresh is then `HELD` and the push
   goes on the next tick with fresh weigh-ins, which is accepted. Tests: 00:00/00:00, 21:30/21:30, 23:00-01:00,
   13:00-15:00, and the DST spring gap and autumn fold (and the oracle no longer accepts a night push).
2. **One rate limit stops all refreshes for a while.** After a refresh hits a Garmin rate limit, every refresh in the
   process answers `FAILED` without calling Garmin until now + the max back-off (ADR 0001/0019 U6); the stored
   weigh-ins decide. Core test: two planned users in one tick, the first is rate-limited, the second makes no call.
3. **`HELD` cannot lose the day:** in the last tick before the window ends, `HELD` is treated as `FAILED` (the stored
   weigh-ins decide).
4. Tests the review asked for: an end-to-end 401 on the weight call sets `garmin_connection.rejected_at`, leaves
   `sync_run`/`sync_state` untouched and still sends the planned push; a two-user check that `weighIn`/`weighDays`
   never cross users; the "never moved" test asserts on a planned next day; a non-list `weighDays` in the profile PUT
   is `INVALID_PROFILE` field `weighDays`; a user without a key is logged as such, not as "Garmin did not answer".

### 9. Push words
The backend's templates copy these rows verbatim; a test parses this table (fails, never skips, when it is missing).
`{n}` a count, `{sport}` the sport word, `{km}` km with one decimal, `{duration}` from the `push.duration.*` rows,
`{highlight}` one of the `push.highlight.*` rows.

| Key | NL | EN |
|---|---|---|
| push.workout.title | Training binnengekomen | Workout synced |
| push.workout.titleYesterday | Training van gisteren binnengekomen | Yesterday's workout synced |
| push.workout.titleMany | {n} trainingen binnengekomen | {n} workouts synced |
| push.workout.body | Hoe ging het? | How did it go? |
| push.workout.titleDetails | {sport} binnengekomen: {km} km, {duration} | {sport} synced: {km} km, {duration} |
| push.workout.titleDetailsNoKm | {sport} binnengekomen: {duration} | {sport} synced: {duration} |
| push.workout.titleYesterdaySport | {sport} van gisteren binnengekomen | Yesterday's {sport} synced |
| push.workout.bodyHighlight | {highlight} Hoe ging het? | {highlight} How did it go? |
| push.workout.bodyDetails | {numbers}. {highlight} Hoe ging het? | {numbers}. {highlight} How did it go? |
| push.workout.actionGood | Ging goed | Went well |
| push.workout.actionHard | Zwaar | Tough |
| push.highlight.longestYear | Je langste dit jaar. | Your longest this year. |
| push.highlight.longestMonth | Je langste deze maand. | Your longest this month. |
| push.highlight.countMonth | Je {n}e training deze maand. | Your {n}th workout this month. |
| push.duration.min | {m} min | {m} min |
| push.duration.hm | {h} u {m} min | {h} h {m} min |
| push.weighIn.title | Weegmoment | Weigh-in |
| push.weighIn.body | Als het uitkomt: op je weegschaal of in Garmin Connect. Eén keer is genoeg. | If it suits you: on your scale or in Garmin Connect. Once is enough. |
| push.weighIn.bodyExtra | Een extra keer wegen helpt deze week. | One extra weigh-in helps this week. |
| push.bodyCheck.title | Even checken | Quick check-in |
| push.bodyCheck.body | Eén tik is genoeg. | One tap is enough. |
| push.garmin.title | Garmin-koppeling | Garmin connection |
| push.garmin.body | Er komt geen nieuwe data binnen. Tik om te kijken. | No new data is coming in. Tap to check. |
| push.week.title | Je week | Your week |
| push.week.body | Je weekoverzicht staat klaar. | Your week is ready. |
| push.week.titleDetails | Je week: {n} trainingen | Your week: {n} workouts |
| push.week.bodyDetails | {duration} in totaal, {km} km. Vorige week: {nPrev}. | {duration} in total, {km} km. Last week: {nPrev}. |
| push.week.bodyDetailsNoKm | {duration} in totaal. Vorige week: {nPrev}. | {duration} in total. Last week: {nPrev}. |
| push.test.title | Testmelding | Test notification |
| push.test.body | Zo ziet een melding van OpenCoach eruit. | This is what an OpenCoach notification looks like. |

Rendering rules (D79 §4): details off uses `title`/`titleYesterday`/`titleMany` + `body`, and no highlight. Details
on, today: `titleDetails` (or `titleDetailsNoKm` without distance) + `bodyHighlight`, or `body` when no highlight
applies. Details on, yesterday: `titleYesterdaySport` + `bodyDetails`, where `{numbers}` is "{km} km, {duration}" or
"{duration}". An empty `{highlight}` drops its space. `{duration}` uses `push.duration.*` ("45 min", "1 u 5 min"),
never "45:12". `titleMany` only for n ≥ 2. `push.highlight.countMonth` occurs only for n = 5, 10, 15, 20, 25, 30 (EN
"th" is always right). The never-list test allows, with details on, km, durations, `{n}`/`{nPrev}` counts and the
highlight count. The action words must equal the feel block's `feel.GOOD`/`feel.HARD` (parity test).

### 10. Screen words and design rulings (D79)
The settings screen, the install hint and the feel block: the word tables §6.1 and §6.2 of
`docs/design/v4/notifications.md` are frozen by this ADR; the clients' parity tests parse that file (fail, never skip,
when the table is missing). D79 §6.3 is superseded by §9 above (same words, these keys). Rulings on the designer's
points:
1. Cadence sets N: Elke week = 7 days, Elke 2 weken = 14, whatever the direction; a HOLD user who turns T2 on gets
   Elke 2 weken preselected; "any day" is worded "Geen vaste dag".
2. Feel window: editable while today (sync zone) ≤ the workout's local date + 7; a stored feel stays visible after
   that, read-only. The backend refuses a PUT/DELETE outside the window (409).
3. "Testmelding sturen" in the app too (per device, same REST).
4. `GET /devices` includes `enabled`; `POST /devices` returns the device with its `id` (the web keeps it in
   localStorage to mark "Dit apparaat"); `pause "morning"` = the next end of quiet hours after now.
5. `GcToggleRow` puts the switch under the text at accessibility sizes (affects every toggle row; snapshots updated).
6. EN "Tough" for the HARD feel (not "Hard", which clashes with the verdict's "train hard").
7. The iOS 26 "Zet op beginscherm" path and its NL words are checked on the simulator before release (open item).
8. Glossary rows (melding/notification, stille uren/quiet hours, beginscherm/Home Screen, meldingendienst/push
   service) are in `docs/design/glossary-nl.md`.

### 11. Backlog batch 3 (architect, 2026-12-03; push PO §5 follow-through)

**A9. Faster T1: the activity poll (backlog N7).** ADR 0001 A1 adds a daytime poll of the activity list only (every
20 min, 06:00-23:00 in the sync zone, per user, inside the sync lock, the client back-off and the shared rate-limit
pause of A8.2). Its effect on this ADR:
1. §2 gains a third moment: the push evaluation also runs right after a poll that inserted a new activity for that
   user (same runner, same advisory lock 29e9, same transaction rule: now A13). The end of a run and the 5-minute tick stay.
2. T1 reads what it always read: the `activity` rows (`NotificationReads.activitiesSince`,
   `JdbcNotificationRepositories.kt:238`: type, start, local date, duration, distance), which the poll's summaries
   fill. Every T1 rule is unchanged: within 12 h of the end, only after the first subscription, never twice per
   activity (ledger), quiet hours, the cap, at most 2 T1 a day (A2.6), the 60-minute gap. Two workouts that one 2-hourly
   run used to merge can now give two T1 pushes at least 60 minutes apart; accepted (A2.6 still caps them at two).
3. With the poll off (`garmincoach.sync.activity-poll.enabled=false`) everything is as before.
4. The Consequences line "T1 comes 0-2 h after Garmin has the workout; a faster poll is later" is replaced below.

**A10. The coach reads the feel (backlog N5).** The coach context and `get_activities` carry the feel label
(`GOOD`/`HARD`) of each activity that has one, never the note (ADR 0021 R42, ADR 0025 A22); `optin.sends` names it.
This replaces the rulings' L5 sentence "The coach does not read the feel yet". The feel REST of §6 is unchanged, and
no push ever carries a feel (§5).

**A11. The due spot under the feel block (backlog N6).** The rule of `docs/design/v4/notifications.md` §3 ("A due
spot") is made exact in its §3.1 (D82): which spot, the rows, the app route, AX. Client-only: no REST change, no new
word (Vandaag's spot-row words are reused).

**A12. The coach asks for the feel too (backlog batch 9 U-5, 2026-12-06).** Besides the workout detail and the T1
actions, the feel can now be stored from a coach card: the daily note asks once about the newest workout of today or
yesterday without a feel (ADR 0027 N6), and a reply in the chat becomes a `FEEL` card (ADR 0025 A24) that calls the same
`NotificationService.saveFeel` with the label only (`noteSent = false`: a stored note stays, none is written). The feel
REST of §6, the window of §10.2 and every T1 rule are unchanged; a T1 push and the note may both ask about the same
workout (different channels: the push goes at most once per workout by its ledger; the note stops asking once a feel
is stored, N6.5).

### 12. Functions and users without a Garmin (architect, 2026-12-05; ADR 0033 §3.3, §5.3)
- `NotificationPlanner.active` also requires: T2 only with Gewicht on, T5 only with Weekplan on, T1 and T4 only with a
  Garmin key. Stored settings are kept and apply again when the function comes back.
- `GET /api/notifications/settings` gains `hidden` (the `types` keys the Meldingen page does not show); `PUT` unchanged.
- T2's default counts manual weigh-ins as weigh-ins.
- The §2 property test gains these predicates (ADR 0033 I5). Notifications stay out of the onboarding flow; the
  in-context offer is later (after native push).

### 13. Claim first, send after the commit (owner, 2026-12-16)
**A13.** The evaluation used to keep its transaction, its database connection and the user's lock while Garmin (A6) and
every push service answered: up to 10 seconds per device, longer for Garmin. It now has three steps:
1. **Claim**, in one short transaction under the user's advisory lock: read, plan, write the ledger rows, commit.
2. **Send** to every ready device, outside any transaction. Each device's result (§4, A3.3) is stored on its own.
3. **Give back**: when no device accepted the push, its ledger rows are deleted and a later evaluation retries (A3.3's
   30 minutes rest stands; a failure that is not the device's, such as no VAPID key, is tried again every tick, as
   before). One accepted device keeps them.

- A planned weigh-in (A6) first leaves the transaction without a claim, asks Garmin, and then does step 1 again in full:
  lock, read, plan. So a push sent or a setting changed meanwhile counts. `HELD`, `FAILED` and the last tick (A7.1, A8.3)
  are unchanged.
- Two evaluations of one user at the same moment: the second finds the claim and sends nothing. It no longer waits for
  the first one's sending.
- Accepted: a backend that stops between step 1 and 3 loses that one push (the ledger says sent). Never twice goes
  before never lost; a daily reminder or a workout question is not worth a queue.
- `A transaction is opened in persistence or in a class named Transactions` (`AppArchitectureTest`) has no exception any
  more. The core opens its own short transactions through the port `TransactionRunner`.

### 14. A seventh type: T7 the evening reminder of the check (owner, 2026-12-27; ADR 0035 §11, issue #245)
`DAY_CHECK`, wire `dayCheck`, last in the priority of §2. It is the one type that is off until the person says yes. When it is due, its words, its url, its
column and its REST stand in ADR 0035 §11 points 5-7 and §7.10. The global rules of §2 and the never-list of §5 hold for it unchanged.

## Consequences
- One new migration, one new adapter package, a new core planner; the sync scheduler calls the planner after a run.
- The web ships a `public/` folder (service worker) in its image.
- No server setup is needed for push; the owner's iPhone gets pushes after "Zet op beginscherm" and a tap on
  "Meldingen aanzetten".
- Workouts arrive with the full sync (07:30 and every even hour) and, between 06:00 and 23:00, with the activity poll
  (A9, ADR 0001 A1), so in daytime T1 comes about 0-20 minutes after Garmin has the workout (plus the time the watch
  takes to upload it); at night it waits for the next full run and then for the end of quiet hours.
