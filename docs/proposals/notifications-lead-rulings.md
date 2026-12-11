# Lead rulings for push notifications v1 (input for ADR 0031 and design D79)

Source: `docs/user-tests/2026-12-02-notifications-decisions.md` (PO, five types T1-T5, global rules, settings,
acceptance). The PO document is accepted as the product scope, with the rulings below. Owner decision 2026-12-02:
**Web Push first**; the native app is signed by a free Apple team, so no APNs (later, only with a paid account).

## L1. Evaluation, not a queue
A notification is never queued. A `NotificationPlanner` (core, pure, `Clock` injected) evaluates per user:
candidates (T1-T5 from the current data) → filter (type on, ledger says not yet sent, quiet hours, pause, daily cap
with priority T4 > T1 > T3 > T2 > T5, 60-min gap, T1 12-h window, T3 before T2 on the same morning) → at most ONE
push per user per evaluation (several T1 activities merge into the one T1 push). Because nothing is queued, "held
during quiet hours" means "found again by the next evaluation after quiet hours", and the drop rules (T1 12 h, T5
after Monday) are plain predicates. The planner is a pure function of (settings, ledger, data snapshot, now) with an
independent-oracle property test for the invariants (never in quiet hours, never over the cap, never twice for one
subject, never < 60 min apart, never a forbidden word, see L6).

Triggers: after each sync run for that user (the end of a run, so T1 goes out as soon as an activity lands) and a
5-minute tick (it exists already for today's summary; reuse the scheduling there, do not add a new thread pool) so
held pushes go out shortly after quiet hours end and T2/T3/T5 fire on time. Evaluation for a user takes a per-user
advisory lock (new namespace, as the food copy lock) so the run-end and the tick never send twice.

## L2. Ledger and settings (one new migration, next free number V36)
- `notification_settings` (user_id PK, enabled master switch, per-type booleans or a jsonb of them (builder's call,
  but typed in Kotlin), weigh cadence WEEKLY|BIWEEKLY|OFF with weigh day (1-7 or null = any day), quiet from/to
  (local time), daily cap 1-3, details boolean, paused_until timestamptz, language nl|en, updated_at). A missing row
  means the PO defaults (T2 default depends on the weight direction and a weigh-in in the last 90 days, computed, not
  stored, until the user saves).
- `push_subscription` (id, user_id, endpoint UNIQUE, p256dh, auth, label, enabled, created_at, last_success_at,
  last_failure_at). 404/410 from the push service deletes the row. The endpoint is a capability URL: never logged in
  full (log only its host).
- `notification_sent` (user_id, type, subject text, sent_at, local_date; UNIQUE (user_id, type, subject)). subject:
  T1 activity id (one row per activity even when merged), T2 the date of the last weigh-in it reminded about, T3
  `<part>:<episode start>` plus a 3-day rule on sent_at, T4 the incident start, T5 the ISO week. The cap and the gap
  read this table. A push to N devices is one ledger row.
- `activity_feel` (user_id, activity_id, feel GOOD|HARD, note ≤ 200 chars nullable, updated_at; PK (user_id,
  activity_id)), idempotent upsert.
All tables user-scoped with RLS like the other per-user tables (ADR 0019).

## L3. VAPID without server setup
The backend generates the VAPID P-256 key pair on first use and stores the private key encrypted with the existing
`Secrets` mechanism (`backend/app/.../integrations/Secrets.kt`, the same as the model key); the public key is served
by `GET /api/notifications/vapid-key`. No env var or file is required on the server (owner: minimal server setup),
but an optional `GARMINCOACH_VAPID_PRIVATE_KEY_FILE` may override it (never logged, never returned). The JWT `sub` is
`mailto:` from config `garmincoach.push.subject` if set, else the origin the subscription was made from (stored on
the subscription; Apple requires an https or mailto subject and rejects localhost: the "Testmelding sturen" result
shows that error plainly).

## L4. Sending: JDK only, tested against the RFC
Web Push encryption (RFC 8291, aes128gcm, RFC 8188) and VAPID (RFC 8292, ES256 JWT) are implemented in a new small package `dev.garmincoach.app.push` (app module, adapter side) with JDK crypto only
(ECDH P-256, HKDF via javax.crypto.KDF or a 20-line HMAC-SHA256 HKDF, AES-128-GCM, ES256 with DER→JOSE conversion).
Tests: the RFC 8291 Appendix A test vector byte for byte, and a WireMock push service for the HTTP part (TTL, Urgency,
Topic = type tag, 201/404/410/413/429 handling). A core port `PushSender` with a fake in core tests. No third-party
web-push library (BouncyCastle-based ones are unmaintained; the JDK has everything).
Payload JSON: `{type, title, body, url, tag, actions?:[{action,title}], activityId?}`; size ≤ 3 KB; TTL 12 h (T1)
or 24 h; Topic/`tag` = the type so a newer push replaces an older one.

## L5. Feel route (R2)
`PUT /api/workouts/{activityId}/feel` body `{feel: "GOOD"|"HARD", note?: string ≤ 200}` → 200 with the stored feel;
`DELETE` clears it; `GET /api/workouts/{activityId}` (existing detail) gains `feel: {feel, note, updatedAt} | null`.
The service worker's action POSTs this route same-origin with `Content-Type: application/json` and the session
cookie, through the UNCHANGED `/api` Host/Origin/JSON filter (ADR 0002 §6, ADR 0018 login). No CORS. The coach does
not read the feel yet (later, PO §5).

## L6. Payload words are one table, checked by a test
NL and EN templates live in ONE backend file with placeholders; a parity test (both languages, every key) and a
"never-list" test (no weight/kcal/food/body-part/sleep/HRV/readiness/verdict words, no digits except {n}, km and
durations when details are on) run over every template rendering. The ADR word table is the source; the test parses
the ADR table like the clients' parity tests do.

## L7. R3 (weekly weigh-ins and the adaptive target): not in v1
Weekly weigh-ins do not feed `E_a` today. v1 does not change `ExpenditureEstimator`; the T2 text promises nothing
about learning (as the PO wrote). R3 is recorded as an open question in the ADR with the two options.

## L8. Clients
- **Web** (ADR 0028 web follows app, but here the web leads because only the web can subscribe): `public/sw.js`
  (push → showNotification with tag/actions, notificationclick → focus/open url, action → POST feel then close),
  registration only from the Meldingen page, permission asked only from a tap; Instellingen › Meldingen as the PO §4;
  `/workouts/{id}?feel=1` feel block (also shown without `?feel` when no feel is stored and the workout is ≤ 7 days
  old); the iPhone-Safari-not-standalone install hint (`navigator.standalone`/display-mode). Next.js standalone image
  must ship `public/` (the frontend Dockerfile copies no public dir today) and `sw.js` must be served with
  `Service-Worker-Allowed: /` not needed if at root; `Cache-Control: no-cache` for sw.js.
- **App** (settings parity, owner memory "every setting editable in the app"): Instellingen › Meldingen with every
  setting except subscribing; the device list with on/off and remove; the one line "Deze app kan nog geen meldingen
  ontvangen…". The feel block on the app's workout detail too (the same route), so a feel can be given in the app.
- REST for settings: `GET/PUT /api/notifications/settings`, `GET /api/notifications/devices`,
  `POST /api/notifications/devices` (subscribe: endpoint, keys, label, language), `PATCH /api/notifications/devices/{id}`
  (enabled, label), `DELETE /api/notifications/devices/{id}`, `POST /api/notifications/devices/{id}/test`
  (sends a test push now, ignores quiet hours and the cap, not in the ledger; returns `{ok, status, reason}`),
  `POST /api/notifications/pause` (`{until: "morning"|"7d"|null}`).
