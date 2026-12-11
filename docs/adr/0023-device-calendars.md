# ADR 0023: Calendars from the phone (EventKit busy times)

- Status: accepted (2026-11-29; the user asked for a smart way to import an Apple calendar through the calendar app
  on the phone, and agreed to this design)
- Builds on ADR 0021 §6.2 (calendar busy intervals, planner guardrail G7, trigger T2), ADR 0012 (native client),
  ADR 0021 R32 (every setting editable in the app), ADR 0019 (per-user data, RLS).
- Small slice between slice 2 (ADR 0022) and the coach redesign.

## Context
ICS links (ADR 0021 §6.2) work for Google and Outlook, but Apple Calendar only offers a *public* iCloud link per
calendar (anyone with the link sees titles). The iPhone already holds every calendar the user has (iCloud, Google,
Exchange, subscribed and shared ones) behind one permission. The server only ever needs busy intervals without titles,
which is exactly what a device can compute and send.

## Decision

### 1. A device is a calendar source
The iPhone/iPad app reads the calendars the user ticks (EventKit, full read access requested once) and pushes busy
intervals for a window to the server. Each app install is one **device source**: a `calendar_feed` row of kind
`DEVICE` (no secret, no URL). ICS feeds stay as they are (kind `ICS`). The planner, G7, T2 and the week view read
`calendar_busy` from every source unchanged.

### 2. What leaves the phone (amends ADR 0021 §0 only by adding a source; the data category is unchanged)
Per interval only `start`, `end` (instants with offset) or an all-day `date`; nothing else. Never titles, locations,
notes, attendees, URLs, calendar names or identifiers, or the device name. The calendar selection (EventKit
calendar identifiers) stays on the device (app preferences; not a secret, never sent).

### 3. Which events count (same intent as the ICS rules, ADR 0021 §6.2)
- Timed event: busy unless `availability == .free`, or the user's own participant status is `declined`, or the event
  is cancelled (`status == .canceled`).
- All-day event: busy only when `availability` is `.busy` or `.unavailable` (holidays, birthdays and most all-day
  items are `.free` or `.notSupported`, which do not count).
- Recurring events arrive expanded from EventKit (`events(matching:)`); no RRULE handling on the server.
- The Birthdays calendar is never offered.

### 4. When the app pushes
On launch, on return to the foreground, on `EKEventStoreChanged` while running, and after the selection changes; at
most once per 60 s (debounced). Window: today 00:00 to today + 21 days (sync zone dates, same as ICS). No background
fetch (iOS gives no reliable schedule); the server marks the source stale instead (§6).

### 5. REST contract
- `PUT /api/integrations/calendar/devices/{installId}` `{ "label": "iPhone", "from": "2026-11-29", "to":
  "2026-12-20", "intervals": [ { "start": "2026-12-01T09:00:00+01:00", "end": "2026-12-01T17:30:00+01:00" },
  { "date": "2026-12-05" } ] }` → 200 feed status (§5 shape below) | 400 `INVALID_INTERVALS` (+`field`) | 409
  `TOO_MANY_DEVICES`.
  - `installId`: a random UUID the app generates once per install (stored in app preferences); `[0-9a-f-]{36}`
    else 400 `INVALID_PARAMETER`. Unknown id → the source is created; known → updated. Scoped by user (RLS), so the
    same id under another user is another source.
  - Replaces that source's intervals overlapping `[from, to]` atomically (one transaction). `from` ≤ `to`, at most 31
    days; at most 2000 intervals; each `end` > `start`, duration ≤ 7 days, inside `[from − 1 day, to + 1 day]`;
    `date` inside `[from, to]`. Violations → 400 `INVALID_INTERVALS` with `field` = `window` | `count` | `interval`.
  - Instants are stored as UTC (`starts_at/ends_at`); an all-day date becomes `all_day = true` over that sync-zone day.
    Identical intervals (same start and end, the `calendar_busy` key) are stored once; overlapping ones are kept as
    sent (readers already handle overlaps, as with ICS).
  - `label` 1..40 chars after trim (the app sends the localized device model, "iPhone"/"iPad"); else
    `INVALID_INTERVALS` field `label`.
  - At most 3 device sources per user (separate from the 5 ICS feeds) → 409 `TOO_MANY_DEVICES`.
  - The PUT updates `last_fetched_at` (= last push), sets status OK, clears `error_code`.
- `DELETE /api/integrations/calendar/feeds/{id}` (existing) also removes a device source and its intervals, and
  remembers its `installId` as removed (R1). The app's "Niet meer gebruiken" calls it, forgets its selection and its
  `installId`; turning it on again generates a new `installId`. A PUT with a removed `installId` → 410
  `DEVICE_REMOVED` (nothing stored); the app then turns itself off locally (section OFF, selection and `installId`
  forgotten), so a removal from the web or another device sticks.
- `GET /api/integrations` `calendar.feeds[]` gains `"kind": "ICS" | "DEVICE"` and `"stale": true|false` (DEVICE:
  `last_fetched_at` older than 72 h; ICS: always false). The app recognises its own source by `installId`, so feeds of
  kind DEVICE also carry `"installId"` (not a secret; the user's own data). ICS feeds: `installId: null`.
- The planner context (ADR 0021 §3 `calendar`) is unchanged. The draft (and T2) use what was last pushed; a draft made
  with a stale device source still runs (the week view already shows busy times).

### 6. Schema (one new Flyway file)
`V24__device_calendars.sql`: `calendar_feed` gains `kind text NOT NULL DEFAULT 'ICS' CHECK (kind IN ('ICS',
'DEVICE'))` and `install_id uuid NULL`, `secret_ref` becomes nullable with `CHECK ((kind = 'ICS') = (secret_ref IS NOT
NULL))`, unique `(user_id, install_id)` where not null. The 30-minute ICS fetcher skips DEVICE rows. RLS as existing.
`CrossUserIsolationTest` covers the PUT. Removed devices (R1): `calendar_device_removed (user_id, install_id,
removed_at, PRIMARY KEY (user_id, install_id))`, RLS like the other tables, in `ALL_DATA_TABLES`.

### 7. Clients
- App (Instellingen › Week en coach › Koppelingen, R32; spec `week-coach.md` §11.3): a section "Agenda's op deze
  iPhone" above "Andere agenda's": off → a short line and "Agenda's gebruiken"; on first use the iOS permission
  (`NSCalendarsFullAccessUsageDescription`, iOS 17 `requestFullAccessToEvents`); then a checklist of the device's
  calendars grouped by account (Birthdays left out), default all except subscriptions (`EKCalendarType.subscription`);
  the app stores the UNticked set, so a calendar added later counts unless it is a subscription (R1); nothing is pushed
  before the checklist's Opslaan (which waits for the PUT, D52); the source's `feed.OK` "bijgewerkt {time}" line;
  "Niet meer gebruiken".
  Permission denied → a line and "Toegang geven" opening iOS Settings. The push itself is silent (no spinner);
  a failed push retries on the next trigger and shows nothing unless the source turns stale, or the server refused it
  (then the source reads `feed.FAILED`, R5). A source made under another server address of the same server is found
  again by its install id (R4).
- Web and app calendar lists show device sources with their label, `feed.OK` "bijgewerkt {time}" (absolute, D69) and, when stale,
  `calendar.device.stale`; removable like a feed. The web cannot add one (it says so in one line: use the app).
- Words: §8, signed off by the designer before the clients (process P3); the design spec goes in
  `docs/design/v4/week-coach.md` (calendar settings section).

### 8. Words (designer sign-off 2026-11-29, decisions D67–D70 in `docs/design/v4/decisions.md`; frozen; clients copy verbatim + parity test)
| Key | NL | EN |
|---|---|---|
| calendar.device.title | Agenda's op deze iPhone | Calendars on this iPhone |
| calendar.device.titleIpad | Agenda's op deze iPad | Calendars on this iPad |
| calendar.device.intro | Alleen je bezette tijden gaan naar de server, en de sport als een afspraak er een noemt (zoals yoga). Nooit titels of details. De app werkt ze bij als je hem opent. | Only your busy times go to the server, plus the sport when an appointment names one (like yoga). Never titles or details. The app updates them whenever you open it. |
| calendar.device.turnOn | Agenda's gebruiken | Use calendars |
| calendar.device.pick | Welke agenda's tellen mee? | Which calendars count? |
| calendar.device.allDayNote | Een afspraak van een hele dag telt alleen mee als hij op ‘Bezet’ staat. | An all-day event only counts when it's shown as ‘Busy’. |
| calendar.device.stale | open de app op je {label} | open the app on your {label} |
| calendar.device.staleHere | bijwerken lukt nu niet | can't update right now |
| calendar.device.turnOff | Niet meer gebruiken | Stop using |
| calendar.device.denied | OpenCoach mag je agenda's niet lezen. Kies bij Agenda's voor ‘Volledige toegang’. | OpenCoach isn't allowed to read your calendars. Under Calendars, choose ‘Full Access’. |
| calendar.device.allow | Toegang geven | Allow access |
| calendar.device.webNote | Gebruik je Apple Agenda of andere agenda's op je iPhone of iPad? Zet ze aan in de app. | Using Apple Calendar or other calendars on your iPhone or iPad? Turn them on in the app. |
| calendar.device.none | Kies minstens één agenda. | Pick at least one calendar. |
| calendar.device.others | Andere agenda's | Other calendars |
| calendar.device.rowLabel | Agenda's op je {label} | Calendars on your {label} |
| calendar.device.removeTitle | Agenda's op je {label} niet meer gebruiken? | Stop using the calendars on your {label}? |
| calendar.device.removeNote | Er verdwijnt niets uit je agenda. | Nothing is removed from your calendar. |
| calendar.device.removeNoteOther | Er verdwijnt niets uit je agenda. Je zet ze weer aan in de app op je {label}. | Nothing is removed from your calendar. Turn them back on in the app on your {label}. |
| calendar.device.usage | OpenCoach leest wanneer je bezet bent om je trainingen eromheen te plannen. Titels en details blijven op dit apparaat. | OpenCoach reads when you're busy so it can plan your workouts around those times. Titles and details stay on this device. |
| err.TOO_MANY_DEVICES | Je gebruikt al agenda's van drie apparaten. Verwijder er eerst een. | You already use calendars from three devices. Remove one first. |

`calendar.device.usage` is the Info.plist `NSCalendarsFullAccessUsageDescription` (nl/en `InfoPlist.strings`).
Device sources reuse the feed words: line 2 of every device row is `feed.OK` ("bijgewerkt {time}"; `{time}` formatted
exactly as for ICS feeds: today "10:30", earlier "28 nov, 10:30"; no relative time, so §7's "Bijgewerkt {relative
time}" means this), followed by " · " + `calendar.device.stale` (another device, `stale`) or `calendar.device.staleHere`
(this device, `stale`). The row verb is `feed.remove`; the status row label is the existing `model.status` ("Status").
`{label}` is the feed's `label` as sent ("iPhone", "iPad"). Removed from the draft: `calendar.device.updated` (it
duplicated `feed.OK` with a capital, and one list must not say the same thing two ways).

### 9. Sport in the calendar (user 2026-11-30: a sport appointment in the calendar should be seen by the coach; chose "recognize sport on the phone, send only the type")
Amends §2: per timed interval the app MAY also send `sport`, the kind of training the event's title names. The title
itself still never leaves the phone and is never stored by the app; it is read in memory, classified, and dropped.
- **Classification (on the device, shared Kotlin `SportWords.classify(title): String?`, called by the Swift bridge
  while it builds each `DeviceEvent`, which gains `sport: String?` and still no title):** lowercase, diacritics folded
  (é → e), split into words on anything that is not a letter or digit. The first row below with a matching word wins
  (rows in this order). `prefix` keywords match a word that STARTS with them (Dutch compounds: "yogales", "zwemles",
  "krachttraining"); `word` keywords match a whole word only. No match → no `sport`. All-day events never carry one.

| sport (`PlannedKind`) | prefix | word |
|---|---|---|
| YOGA | yoga | yin, vinyasa, hatha, ashtanga |
| MOBILITY | pilates, stretch, mobili | |
| RUN | hardloop, hardlopen | run, running, parkrun |
| STRENGTH | kracht, fitness, crossfit, bootcamp, sportschool | gym, strength |
| CYCLING | wielren, spinning, fietstocht | cycling, mtb, zwift, fietsen |
| SWIM | zwem | swim, swimming |
| WALK | wandel | walk, hike, hiking |
| BASKETBALL | basketbal | basket |
| OTHER | padel, tennis, squash, voetbal, hockey, volleybal, badminton, boks, kickboks, boulder, klimhal, roei | sport, klimmen, dansen |

- **REST (§5):** a timed interval gains optional `"sport": "YOGA"`, one of the nine `PlannedKind` names above; any
  other value → 400 `INVALID_INTERVALS` field `interval`; `sport` on an all-day `date` interval → same error. Absent =
  plain busy. Identical intervals (same start and end) sent twice: the one with a sport is kept.
- **Schema:** `V30__calendar_sport.sql`: `calendar_busy.sport text NULL CHECK (sport IN (...the nine names...))`.
  ICS feeds never set it (their titles are not read; out of scope).
- **Core / coach:** `BusyInterval` and the day's busy spans carry `sport`. The coach context's busy spans gain
  `"sport": "YOGA"` when set (the kind only; data minimisation as ADR 0021 §0). The chat prompt and the week planner
  prompt say: a busy span with a sport is a session the person does elsewhere (a class, a match, a run with friends):
  count it as that day's training, do not plan the same kind again that day nor a hard session in the 3 hours before
  it, and you may mention it ("je hebt vanavond yoga"). No new guardrail (busy spans already block overlap, G7).
- **Week API + view (web + app):** each busy span in the week response gains `sport` (null when plain). A busy span
  with a sport shows the sport word in front of its time ("Yoga 19:00–20:00") instead of the plain busy look; the
  word is the existing `kind.*` word, except OTHER, which reads `busy.sport.OTHER`. New words (lead, 2026-11-30;
  clients copy verbatim + parity test against this table):

| Key | NL | EN |
|---|---|---|
| busy.sport.OTHER | Sport | Sport |
| busy.sportSpoken | {sport} {from} tot {to} | {sport} {from} to {to} |

  `calendar.device.intro` in §8 is updated for this section; `calendar.device.usage` (Info.plist) stays true as
  written ("Titels en details blijven op dit apparaat").

## Consequences
- Apple Calendar works without public links; Google/Exchange calendars on the phone work too.
- Freshness depends on opening the app (accepted: the coach is opened daily; stale is visible, never silent).
- No new secret; nothing to rotate. One more write endpoint, covered by RLS and the isolation test.

## Rulings
- **R1 (design sign-off, 2026-11-29):** a removal from the web or another device must stick (the designer's words
  `removeNoteOther` promise it): DELETE remembers the `installId` (`calendar_device_removed`), a later PUT with it →
  410 `DEVICE_REMOVED`, and the app turns itself off locally; turning on again uses a new `installId`. The 3-device
  limit counts live sources only. Default selection: every subscription calendar starts unticked; the app stores the
  unticked set. §7 placement and time format follow `week-coach.md` §11.3 / D69 (absolute `feed.OK` times).
- **R2 (backend hand-back, 2026-11-29):** accepted readings: the window is `to − from ≤ 31` calendar days; interval
  edges are whole sync-zone days (start ≥ start of `from − 1`, end ≤ start of `to + 2`); a missing `intervals` array is
  field `count`, an unparsable `from`/`to` is `window`, an unparsable interval is `interval`; `label` rejects control
  characters; unknown JSON fields are ignored and never stored (Spring default, asserted by a test). A successful PUT
  runs the same after-calendar-refresh hook as an ICS refresh (ADR 0021 §7 T2 on the coach executor, never in the
  request thread), so a phone calendar change can flag today's or tomorrow's workout like an ICS change does.
- **R3 (backend review, 2026-11-29):** retention: each push also deletes that source's intervals that ended 14 or more
  days before the pushed window's start (ICS keeps only its horizon; device sources must not grow forever). `installId`
  is a canonical lowercase UUID (8-4-4-4-12); the app sends `UUID().uuidString.lowercased()`. Window dates outside the
  years 2000–2100 are `window`. Device pushes take their own advisory-lock namespace (24e9; 23e9 is the coach
  connection's).
- **R4 (architect, 2026-12-06; backlog batch 9 U-4, usage analysis §3 "Telefoonagenda" and §5.10): a source survives a
  change of the server address.** Observed (production, counts only): the owner's one DEVICE source has
  `last_fetched_at` 2026-11-30 21:21 UTC, status OK, 0 rows in `calendar_device_removed`, while the app was opened daily
  since. Read in the code: the install id, the selection and the on/off state are kept under the key
  `"{server address}|{identity}"` (`AppHost.kt:74`, `deviceScope`; `DeviceCalendarStore.kt:57-58`, `:79-90`), and
  `push()` returns without a call and without a trace when the current key holds no install id
  (`DeviceCalendarStore.kt:174`). The phone's server address changed after the last push: 2026-12-01 to the Mac's
  `<name>.local` (`tools/run-local.sh`, 35d47475, 09:49, "so the phone keeps one server address on every network"),
  and 2026-12-02 to the home server (ADR 0017 D1, the data moved with its `calendar_feed` row). Under the new key the
  phone holds no id, so it never pushes again; its section reads OFF ("Agenda's gebruiken") and its own old source
  shows under "Andere agenda's" as stale ("open de app op je iPhone"). The cause ranking and how each is confirmed:
  `docs/design/v4/batch9.md` §U-4.
  The key keeps the address on purpose: busy times must never go to a server on which this install's source was not
  turned on (a stub or another server with the same username). So the fix is not a key without the address but
  recognising this install's own source on the server:
  1. **Candidates.** `KeyValueStore` gains `keys(): Set<String>` (`AppSettings.kt:10-13`; the iOS store lists
     `NSUserDefaults` keys, `PlatformStore.ios.kt`; `InMemoryStore` its map). The candidates are the non-empty values of
     every `deviceCal.<key>.installId` preference on this phone, whatever server or identity the key names.
  2. **When.** Only while the current key holds no install id AND there is at least one candidate. On a push trigger
     (launch, foreground, store change; §4) the store reads `GET /api/integrations` (`GarminCoachApi.kt:275`) at most
     once **successfully** per process and key: the key counts as looked up only after a successful read, so a failed
     read (offline, a server error) is tried again at the next trigger (A-cal review, 2026-12-06; the store marked the key
     before the GET, `DeviceCalendarStore.kt:220-231` at 303f0d0e). The Koppelingen page's own read of that list is used
     too (no second GET). Without a candidate nothing extra happens (no read for people who never turned it on).
  3. **Adoption.** When a DEVICE feed in that list (the logged-in user's own, RLS) has an `installId` equal to a
     candidate, the store writes that id under the current key, copies the unticked set (empty when there is none),
     shows the section ON, and pushes at once (`push(force = true)`). A 410 then turns it off as R1 says. The old key's
     preferences stay (another server may still use them). **Which key's selection:** after one adoption two keys hold
     the same id, so the store keeps a per-key "saved at" (`deviceCal.<key>.savedAt`, `nowEpoch()`), written in `save()`
     and in the adoption; when several keys hold the matched id, the unticked set is copied from the one saved most
     recently (a key without `savedAt`, from before this ruling, counts as oldest; ties: any). Not the first key in
     sorted order (`DeviceCalendarStore.kt:206-212`, `:246` at 303f0d0e): "http://…" sorts before "https://…" and would
     drop a selection edited under the newer key.
  4. **Never** adopt an id the server does not list for this user, never push before adoption, never send a candidate
     id to the server in any other way (the GET carries none). A list without a match changes nothing; the next try is
     after the next launch. A list that arrives after the user changed (logout and another login while the read was in
     flight) is dropped: the store adopts only when the key it read for is still the current key
     (`DeviceCalendarStore.kt:226` at 303f0d0e, `if (scopeKey() == k) adoptFrom(list)`).
  5. **Tests (behaviour names; `DeviceCalendarTest`, commonTest; the first fails on today's code).** `a source turned
     on under one server address is pushed again after the address changes when the server lists its install id`;
     `adoption copies the unticked set of the key it came from`; `an install id the server does not list is never
     adopted and nothing is pushed`; `without any stored install id a push trigger makes no integrations read`; `the
     integrations read for adoption happens at most once per launch and key` (counting successful reads); `a failed
     adoption read is tried again at the next trigger`; `the unticked set is copied from the key saved most recently`
     (two keys hold the id, the older one sorts first); `a 410 after adoption turns the section off` (it first asserts
     that the adoption's PUT happened with the adopted id, then the 410, then the section off and the key empty); `another
     user on the same phone never adopts the first user's id`: the GET fake answers per user (user A's list holds the id,
     user B's is empty), and the test switches from A to B while A's read is in flight (`onForeground()` as A, then the
     user set to B before the read completes): no PUT, no id under B's key, the section off; with the `:226` guard
     removed this test fails (revert evidence in the hand-back). UI (`DeviceCalendarUiTest`): `after adoption the section shows the source
     with its time and the old row leaves Andere agenda's`. Fixture: the owner's state in a commonTest double: an
     install id under `"http://old.local:8080|user:a"`, the current key `"https://new.example|user:a"`, the server list
     with that id, `stale: true`, `lastFetchedAt` six days ago.
- **R5 (architect, 2026-12-06; backlog batch 9 U-4 (c)): a refused push leaves a trace, counts and codes only.** Today a
  400 `INVALID_INTERVALS` (or any 4xx but 410) is swallowed by the app (`DeviceCalendarStore.kt:191-194`) and leaves
  nothing on the server (`IntegrationsService.pushDevice`, `IntegrationsService.kt:113-125`, validates before the
  repository, so nothing is written).
  1. When `DevicePush.validate` refuses a push whose install id is a live source of this user (not removed), the
     service sets that source `status = 'FAILED'`, `error_code = 'PUSH_REJECTED'` in its own small transaction (the
     ICS `markFeedFailed` shape, `JdbcIntegrationRepository.kt:206`): `last_fetched_at` and the intervals stay as they
     were. Then it answers the 400 as today. An unknown install id stores nothing (no row is created by a refused push).
  2. The next successful push sets status OK and clears the code (already so, `JdbcIntegrationRepository.kt:101`).
  3. One WARN line per refused push: `Device calendar push of user {} refused: {field}` (`window`, `count`, `interval`,
     `label`); never the body, an interval, a date, the label or the install id.
  4. Both clients show it through the existing feed line: `feed.FAILED` = `{error} · we gebruiken de laatst opgehaalde
     tijden` with the new `feed.error.PUSH_REJECTED` (ADR 0021 §10) "bijwerken mislukt" / "update failed" (web
     `LinksSettings.tsx:175-178` through `feedErrorWord`, which needs R7; app `PlanText.feedError`
     `PlanText.kt:634-639`, which finds any `feed.error.<code>` row, and `deviceStatusLine` `DevicePages.kt:48-53`, which
     needs R8). No other client change.
  5. A push the app never sends (no install id under the key, no access, no window) leaves no server trace; R4 removes
     the first, and the section already shows the second (the denied card). Nothing is counted on the phone.
  6. **Tests (behaviour names; the first fails on today's code).** app (`@PersistenceTest` + controller):
     `a refused push of a known source marks it FAILED with PUSH_REJECTED and keeps its intervals and last push time`;
     `a refused push of an unknown install id stores nothing`; `the next good push sets the source OK again`; `the
     refusal log line holds the field and no value` (output capture); `a removed install id still answers 410 before
     any check` (R1 order unchanged).
- **R6 (architect, 2026-12-06; backlog batch 9 U-4 (b)): "laatst bijgewerkt" exists; no new UI.** `GET
  /api/integrations` already carries each source's `lastFetchedAt` and `stale` (`IntegrationsController.kt:57-66`), and
  both clients already show a device source as "bijgewerkt {time}" (`feed.OK`, absolute time) plus the stale words after
  72 h, on Instellingen › Koppelingen › Agenda's (web `LinksSettings.tsx:177`; app own source `StatusRow`,
  `DevicePages.kt:132-135`, others `LinksPages.kt:141`). The owner's phone showed its own source as an "other" device
  because of R4's cause; after R4 it is the section's status row again. Whether the Koppelingen overview row should also
  say it is an owner question (`batch9.md` Q5), not ruled here.
- **R7 (architect, 2026-12-06; designer sign-off M3; web): `feedErrorWord` maps `PUSH_REJECTED`.** The web turns a feed
  code into words in `feedErrorWord` (`frontend/lib/planWeek.ts:319-327`), which knows only UNREACHABLE, NOT_ICS,
  TOO_LARGE, HTTP_404/401/403, RELINK and `HTTP_<n>`, and answers `feed.error.UNREACHABLE` ("niet bereikbaar") for any
  other code, so R5's FAILED source would read "niet bereikbaar". It gains `if (code === "PUSH_REJECTED") return
  w("feed.error.PUSH_REJECTED")` before the HTTP fallback. Test (`planWeek` or `LinksSettings` test; fails today):
  `a device source FAILED with PUSH_REJECTED reads "bijwerken mislukt · we gebruiken de laatst opgehaalde tijden"`.
  The app is not affected: `PlanText.feedError` (`PlanText.kt:634-639`) looks up `feed.error.<code>` for any code that
  has a row.
- **R8 (architect, 2026-12-06; designer sign-off M4; app): the stale tail only for an OK source, as on the web.** The app's
  `deviceStatusLine` (`mobile/ui/.../settings/DevicePages.kt:48-53`) appends " · " + the stale words whenever `f.stale`,
  whatever the status, so a FAILED source that is also stale reads "bijwerken mislukt · we gebruiken de laatst opgehaalde
  tijden · bijwerken lukt nu niet" (the same fact twice) or "… · open de app op je iPhone" (advice that does not fix a
  refused push). The web adds the tail only inside the OK branch (`frontend/components/settings/LinksSettings.tsx:175-178`).
  The app follows the web: the tail only when `f.status == FeedStatus.OK && f.stale`; FAILED and PENDING lines are the
  plain `PlanText.feedLine`. Test (`DeviceCalendarUiTest` or a `DevicePages` unit test; fails today): `a FAILED and
  stale device source shows only the feed error line, an OK and stale one shows the stale tail` (own source `staleHere`,
  another `stale(label)`). The web is not affected (cited above). `DevicePages.kt` is not an O4 file
  (`git diff --stat main onboarding/o4-app`, 2026-12-06).
