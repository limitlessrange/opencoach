# Meldingen: settings, the feel block, every word (push notifications v1; D79)

- Status: **design ruling, binding for both clients** (designer, 2026-12-02). App first, web the same (ADR 0028); the
  web leads only where the browser must act (subscribing). The words (§6) go into ADR 0031's word table.
- Input: PO `docs/user-tests/2026-12-02-notifications-decisions.md` §2-§4, §6; lead rulings L1-L8. Code read: app
  `SettingsScreen.kt`, `GcLists.kt`, `GcChoices.kt`, `GcButtons.kt`, `WorkoutDetail.kt`; web `SettingsGroups.tsx`,
  `CoachSettings.tsx`, `WorkoutDetailView.tsx`, `lib/api.ts` (`Body.followUps`).
- No new component, colour or token.

## 1. Where it sits

Settings root, both clients: Account · Coach · **Meldingen** · Koppelingen · Gegevens · Taal · Beheer · Over: a group
with one row (the Coach group's grammar), on the iPhone sheet's first screen. Row value: `notify.off` (Alles uit),
`notify.root.paused`, `notify.root.none` (no enabled device), else `notify.on`. App page `notifications`; web
`/settings/meldingen`.

## 2. The page, top to bottom

```
Meldingen                                             (web on a new laptop)
Aan op 1 apparaat.                                    status line (§2.0)
┌ Op dit apparaat ────────────────────────────┐       web only (§2.1); app: one hint line
│ Hooguit 2 per dag en nooit in je stille uren.│
│ [        Meldingen aanzetten        ]        │       the one Primary
└──────────────────────────────────────────────┘
Apparaten
  iPhone · beginscherm      Toegevoegd 1 dec   Aan ›
  Mac · Safari              Toegevoegd 2 dec   Uit ›
  Elk apparaat krijgt elke melding. …
Soorten
  Training binnengekomen                         (●)
  Weegmoment                  Elke week · zondag ›
  Even checken                                   (●)
  Garmin-koppeling                               (●)
  Je week                                        ( )
Stille uren
  Van          − 21:30 +
  Tot          − 07:00 +
  Stil tot morgenochtend · Tot morgen 07:00
  Pauze 7 dagen · Tot woensdag 9 december
Hoeveel per dag      [ 1 | 2 | 3 ]
Details in meldingen
  Trainingscijfers tonen                         ( )
  Nooit in een melding: …
Meldingen gaan versleuteld via …                      privacy line
[               Alles uit               ]              Secondary, full width
```

Every control saves on its own (D21 commits per field; the web too, no Opslaan); steppers 600 ms after the last tap.
A failed save puts the control back with `action.notSaved` in the section footer. Each save writes the UI language.

**2.0 Status line** (body 17, ink, the first read: "will anything arrive?"): `notify.status.on.*` / `.none`, or
`.paused` + Plain `notify.resume`, or `.off` + Plain `notify.allOn`.

**2.1 This device.** Web, one state at a time, re-checked on page focus (no "check again" button):

| state (detection) | content |
|---|---|
| iPhone/iPad, not standalone (`navigator.standalone`, `display-mode`) | `notify.install` + `notify.install.more`; no button |
| no Push API (and not the case above) | `notify.unsupported`; no button |
| `Notification.permission` = denied | `notify.blocked` + one of `notify.blocked.ios` / `.macSafari` / `.browser` |
| not subscribed here (incl. a subscription the browser lost) | `notify.enable.intro` + Primary `notify.enable` (the permission prompt comes only from this tap); busy while subscribing; failure `notify.enable.failed` |
| subscribed, device on | `notify.here.on` + Secondary `notify.test` + result line (§2.2) |
| subscribed, device off | `notify.here.off` + Plain `notify.here.turnOn` |

Label, built once at subscribe: `notify.device.label` = device (iPhone, iPad, Mac, Android, Windows, Linux, ChromeOS,
else `notify.device.unknown`) · where (`notify.device.homeScreen` standalone on a phone or tablet, `notify.device.app`
standalone on a computer, else the browser's name). No rename in v1. The web keeps the id `POST /devices` returns
(localStorage): "this device" = that id while the browser still holds a subscription.

App: no header, button or banner; one ink2 paragraph `notify.app.hint`, no link to the browser (settings parity).

**2.2 Apparaten.** Row per device: headline the label; supporting `notify.device.thisOne` (web), else
`notify.device.added`, or `notify.device.failing` when the last attempt failed after the last success; value
`notify.on` / `notify.off`; ›. Empty `notify.devices.empty`; footer `notify.devices.note`. The row opens the device
(app: a pushed page, depth 3; web: a disclosure in place, `aria-expanded`): toggle `notify.device.receive`; Secondary
`notify.test` while the device is on (in the app too: it can test the web app on the same phone); footnote
`notify.device.added` · `notify.device.lastSent`; after a hairline, Plain `notify.device.remove` with a confirm
(`.removeTitle`, `.removeBody`). Removing this browser also unsubscribes it. Test result: a polite live region under
the button, busy meanwhile (D16): `notify.test.sent`, `.gone` (404/410; the row leaves), `.refused` (other 4xx,
`{status}` and `{reason}` as sent: Apple's localhost refusal reads plainly, L3), `.wait` (429), `.failed` (network).

**2.3 Soorten.** T1, T3, T4, T5: toggle rows, `notify.type.*` + `.sub`. T2: a row with value `notify.weigh.value`
opening a picker: app a page with two ✓ lists, `notify.weigh.often` (WEEKLY, BIWEEKLY, OFF) and `notify.weigh.day`
(`.anyDay`, then Monday-Sunday from Intl; hidden when Uit), footer `notify.weigh.note`; web two selects (D73) under
the row. A HOLD user turning it on gets Elke 2 weken preselected (PO: N = 14). The default shows as the server
computes it.

**2.4 Stille uren.** Steppers `notify.quiet.from` / `.to`, 15-minute steps, wrapping past midnight, spoken "21 uur
30" (web `<input type="time" step="900">`; an off-grid time snaps on the first app step). From = to: footer
`notify.quiet.none`, else `.note`. Then two Plain rows whose supporting line names the exact end
(`notify.pause.until`): `notify.pause.morning` (the next end of quiet hours after now) and `notify.pause.week`.
During a pause they give way to `notify.status.paused` + `notify.resume`.

**2.5 Hoeveel per dag.** Segmented 1 | 2 | 3, footer `notify.cap.note`.
**2.6 Details.** Toggle `notify.details.toggle` + `.sub`; footer `notify.details.never`, always shown.
**2.7 End.** `notify.privacy` (footnote), then full-width Secondary `notify.allOff` (the master switch; devices and
choices kept); while off it reads `notify.allOn`. No confirm: the same button undoes it.
**Errors.** Load failure: `notify.loadError` + Probeer opnieuw.

**Large text (AX5; web 200 % at 360).** Sections draw flat (S1); values and › follow the headline. **New for
`GcToggleRow`:** at an accessibility size the switch drops under the text, as `GcListItem`'s trailing does (beside it
"binnengekomen" breaks inside the word). Steppers keep label above value; buttons wrap and grow. Web: no horizontal
scroll at 320 CSS px; toggles are the checkbox row with `role="switch"`.

## 3. The feel block on the workout detail

**Where:** under the title and date line, above the recap (app); first in the web's left column (max 560 px). One
grouped section, the same place in every state, so `?feel=1` needs no scroll.
**When:** the buttons while today (sync zone) ≤ the workout's local date + 7 and nothing is stored. A stored feel
always shows: editable in that window, read-only after. Nothing stored after day 7: no block.

```
A  Hoe ging het?                         B  Hoe ging het?          Zwaar ›
   ( Ging goed )   ( Zwaar )                Zware benen na de rust.
                                            Notitie toevoegen ›      (only without a note)

C  Hoe ging het?
   [ Ging goed | Zwaar ]                    segmented, the stored one chosen
   Notitie (optioneel)
   [                              ]  37 van 200
   Annuleren                  ( Opslaan )
   ─────
   Verwijderen
```

- **A (ask):** heading 17/600 + two Secondary capsules of equal width and ink: neither is the right answer; no
  colour, no icon. One tap saves (`PUT …/feel`, that button busy); failure `action.notSaved`. AX: stacked, Ging goed
  first.
- **B (saved):** a list row: `feel.title`, value the word, the note in full as supporting. Tap → C within 7 days (no ›
  after). A save announces `feel.saved` (polite); focus moves to this row.
- **C (change):** GcSegmented with the stored choice; D73 field `feel.note` (3 lines, hard limit 200, counter
  `feel.count` always, ink3 tabular); Annuleren / Opslaan (D21); after a hairline Plain `feel.delete`, confirmed
  (`feel.deleteConfirm`) only when a note exists. Delete returns to A.
- **`?feel=1`:** focus starts on the heading; after a save the web drops the parameter. A notification action that
  fails to save opens this page instead, so a tap is never lost.
- **A due spot**: its Vandaag spot row sits under the block in A and B, → `/body/{part}`. In the app the part may be
  named; on the lock screen never. Made exact in §3.1 (D82, 2026-12-03).
- The app shows the same block by the same rule (it gets no push).

### 3.1 The due spot under the feel block (D82; backlog N6, 2026-12-03)

Binding for both clients; amends the bullet above. No REST change, no new word, no new component.

1. **Which spots are due.** From the status the client already reads for Vandaag (`GET /api/status`,
   `recovery.spots`): a spot is due when `answeredToday` is false and `since` is before the status `date` (the sync
   zone's today). That is the backend's `followUpDue` (`BodyEpisodes.kt:76`) and T3's trigger: a spot that started
   today is not due (there is nothing to follow up yet; `PUT …/follow-up` would answer 409 `NO_FOLLOW_UP`).
   `Body.followUps` (`/api/home`) is not read: Vandaag no longer reads it. A spot whose kind a client does not know
   (a newer backend) is left out exactly as that client's Vandaag leaves it out (review, 2026-12-03), so the two
   places never differ within one client.
2. **When.** Under the block in state A (ask) and B (saved, editable or read-only); never in C (the form is the task).
   Only on a workout whose local date is today or yesterday in the sync zone (the T1 window: a push never names an
   older workout), so an old workout page does not carry today's question. No due spot: nothing (no heading, no empty
   line).
3. **What.** Vandaag's own spot rows, unchanged (D7, D81): the same component (app `SpotRows`, lifted out of
   `TodayScreen.kt:741` into a shared composable; web `SpotRows`, `components/status/Answers.tsx:102`), the same words
   and spoken line (app `StatusText.healLine`, web `spokenSpot`: mark, "Knie · dag 5 · beter", ›), the same order
   (S13), at most two rows plus the "en {n} andere" row (`SPOTS_ON_TODAY`), the dashed rule above. **Without** the
   "Er doet iets pijn" row: D81 keeps one new-spot entry, on Vandaag. Both components get a switch for that row,
   default on (Vandaag unchanged).
4. **Where a tap goes.** Web: `/body/{part}`, the spot page with its track (D81 B17: a tap on an answer saves). App:
   the same `SpotPage` Vandaag opens (`TodayScreen.kt:244`), pushed over Verloop › Trainingen by a new door
   `spot:<part>` in `App.openKey` (`App.kt:214`), like `workout-template:<id>`; Back returns to the workout detail at
   its scroll position, with no tab switch.
5. **After an answer** the spot is no longer due, and its row leaves when the workout page shows again (app: the Today
   store's status, which the spot page's save refreshes; web: the workout page reads `/api/status` again on mount and on
   window focus). The rows never change while the person looks at the page.
6. **Reads.** App: the Today store's status (loaded for Vandaag already; loaded when absent, with its usual 30 s
   staleness; no extra endpoint). Web: one `GET /api/status` when the page shows the block in A or B for a workout of
   today or yesterday; a failed read shows no rows and no error (the feel is the page's task).
7. **AX.** The rows are Vandaag's: one merged element per row with the spoken line, a button, ≥ 44 pt hit, wrapping at
   accessibility sizes (web 200 % at 320 CSS px without horizontal scroll). Focus order: the feel block, then the rows.
   `?feel=1` still starts focus on the feel heading; after a feel save focus still moves to the B row (§3 B), never
   to a spot row.
8. **Tests the implementers add** (both clients): `a due spot shows under the feel block in A and in B`; `no spot row
   while the feel is edited (C)`; `no spot row on a workout older than yesterday`; `a spot answered today or started
   today is not due`; `at most two spot rows and the "en N andere" row`; `the feel block never shows "Er doet iets
   pijn"`; `a spot row opens the spot page of that part and Back returns to the workout` (app: door `spot:<part>`; web:
   link `/body/{part}`); `a failed status read shows no spot row and no error` (web); `Vandaag still shows "Er doet
   iets pijn"` (regression); AX5 snapshot of a workout with a due spot (app), 200 % at 320 (web). App shared logic:
   `NotifyText.dueSpots(status, workoutDate)` unit tests for rules 1 and 2.

## 4. Push templates (PO §2) and what changed

Kept verbatim: T1 off and merged, T2, T3, T4, T5 off. Added (†) where a rule broke:
1. **T1 details on without distance** (yoga, basketball): the PO line renders "Yoga binnengekomen: km, 60 min".
2. **T1 details on, yesterday:** no PO line; title plus numbers runs past ~40 visible characters, so the numbers move
   to the body.
3. **Highlights** were only described. Written without the sport ("Je langste hardlopen" is not Dutch; the title names
   it). "Je 10e training" holds a digit that is neither km nor a duration: the never-list test (L6, acceptance 4) must
   allow it with details on.
4. **T5 details on with 0 km** (a yoga week).
5. **Durations** read "45 min" / "1 u 5 min" on a lock screen, never "45:12".
6. **Test push** had no text.

## 5. Tests the implementers add

Word parity (clients and the backend template file); one control per web state (§2.1); the permission prompt only
from the tap; every setting round-trips from both clients; each test result; AX5 snapshot (no word broken inside,
switch under text); feel A → B → C → A, day 7 shows and day 8 does not, read-only after, `?feel=1` focus.

## 6. Words

`{when}`: today "07:00", tomorrow "morgen 07:00" / "tomorrow 07:00", later Intl weekday + day + month. `{date}`: Intl
day + short month. Number and unit take a no-break space. Reused unchanged: `action.notSaved`, Annuleren, Opslaan,
Probeer opnieuw.

### 6.1 Settings (both clients)

| key | NL | EN |
|---|---|---|
| notify.title | Meldingen | Notifications |
| notify.root.none | Nog niet aan | Not set up |
| notify.root.paused | Stil tot {when} | Quiet until {when} |
| notify.status.on.one | Aan op 1 apparaat. | On for 1 device. |
| notify.status.on.other | Aan op {n} apparaten. | On for {n} devices. |
| notify.status.none | Nog op geen apparaat aan. | Not on for any device yet. |
| notify.status.paused | Stil tot {when}. | Quiet until {when}. |
| notify.status.off | Alles staat uit. | Everything is off. |
| notify.resume | Hervatten | Resume |
| notify.allOff | Alles uit | Turn everything off |
| notify.allOn | Alles weer aan | Turn everything back on |
| notify.app.hint | Deze app kan nog geen meldingen ontvangen. Zet ze aan in de web-app op je beginscherm. | This app can't receive notifications yet. Turn them on in the web app on your Home Screen. |
| notify.here.title | Op dit apparaat | On this device |
| notify.enable.intro | Hooguit {n} per dag en nooit in je stille uren. | At most {n} a day, and never during your quiet hours. |
| notify.enable | Meldingen aanzetten | Turn on notifications |
| notify.enable.failed | Aanzetten lukte niet. Probeer het opnieuw. | Couldn't turn them on. Please try again. |
| notify.here.on | Meldingen staan aan op dit apparaat. | Notifications are on for this device. |
| notify.here.off | Meldingen staan uit op dit apparaat. | Notifications are off for this device. |
| notify.here.turnOn | Aanzetten | Turn on |
| notify.install | Zet OpenCoach eerst op je beginscherm (Deel › Zet op beginscherm) en open het daar. | First add OpenCoach to your Home Screen (Share › Add to Home Screen) and open it from there. |
| notify.install.more | Zie je Deel niet, tik dan eerst op ⋯. | If you don't see Share, tap ⋯ first. |
| notify.unsupported | Deze browser kan geen meldingen ontvangen. | This browser can't receive notifications. |
| notify.blocked | Meldingen zijn geblokkeerd voor OpenCoach op dit apparaat. | Notifications are blocked for OpenCoach on this device. |
| notify.blocked.ios | Zet ze aan in Instellingen › Meldingen › OpenCoach en kom dan hier terug. | Turn them on in Settings › Notifications › OpenCoach, then come back here. |
| notify.blocked.macSafari | Zet ze aan in Safari › Instellingen › Websites › Meldingen en kom dan hier terug. | Turn them on in Safari › Settings › Websites › Notifications, then come back here. |
| notify.blocked.browser | Klik op het icoon links van het webadres › Meldingen › Toestaan en kom dan hier terug. | Click the icon left of the web address › Notifications › Allow, then come back here. |
| notify.devices.title | Apparaten | Devices |
| notify.devices.empty | Nog geen apparaten. | No devices yet. |
| notify.devices.note | Elk apparaat krijgt elke melding. Lees je er een op het ene apparaat, dan blijft hij op het andere staan. | Every device gets every notification. One you read on one device stays on the others. |
| notify.device.label | {device} · {where} | {device} · {where} |
| notify.device.homeScreen | beginscherm | Home Screen |
| notify.device.app | app | app |
| notify.device.unknown | Apparaat | Device |
| notify.device.thisOne | Dit apparaat | This device |
| notify.device.added | Toegevoegd {date} | Added {date} |
| notify.device.lastSent | laatste melding {date} | last notification {date} |
| notify.device.failing | De laatste melding kwam niet aan | The last notification didn't arrive |
| notify.on | Aan | On |
| notify.off | Uit | Off |
| notify.device.receive | Meldingen ontvangen | Receive notifications |
| notify.device.remove | Verwijderen | Remove |
| notify.device.removeTitle | {label} verwijderen? | Remove {label}? |
| notify.device.removeBody | Dit apparaat krijgt geen meldingen meer. Je kunt ze daar later weer aanzetten. | This device won't get notifications any more. You can turn them on there again later. |
| notify.test | Testmelding sturen | Send a test notification |
| notify.test.sent | Verstuurd. Niets gezien na een minuut? Kijk of meldingen voor OpenCoach aan staan op het apparaat. | Sent. Nothing after a minute? Check that notifications for OpenCoach are on for the device. |
| notify.test.gone | Dit apparaat is niet meer bereikbaar en is uit de lijst gehaald. | This device can't be reached any more and was removed from the list. |
| notify.test.refused | De meldingendienst weigerde de melding ({status}): {reason} | The push service refused the notification ({status}): {reason} |
| notify.test.wait | De meldingendienst vraagt om te wachten. Probeer het over een paar minuten opnieuw. | The push service asks to wait. Try again in a few minutes. |
| notify.test.failed | Niet verstuurd. Probeer het opnieuw. | Not sent. Please try again. |
| notify.types.title | Soorten | Types |
| notify.type.T1 | Training binnengekomen | Workout synced |
| notify.type.T1.sub | Als er een nieuwe training binnenkomt, met de vraag hoe het ging. | When a new workout arrives, asking how it went. |
| notify.type.T2 | Weegmoment | Weigh-in |
| notify.type.T2.sub | Een herinnering als je een tijd niet gewogen bent. Schommelt je gewicht veel, dan soms een extra keer. | A reminder if you haven't weighed in for a while. If your weight moves around a lot, sometimes an extra one. |
| notify.type.T3 | Even checken | Quick check-in |
| notify.type.T3.sub | Als een plek die je bijhoudt weer aan de beurt is. De melding noemt de plek nooit. | When a spot you're tracking is due again. The notification never names the spot. |
| notify.type.T4 | Garmin-koppeling | Garmin connection |
| notify.type.T4.sub | Als er een dag geen nieuwe data binnenkomt of je sleutel niet meer werkt. | When no new data has arrived for a day or your key stops working. |
| notify.type.T5 | Je week | Your week |
| notify.type.T5.sub | Zondagavond, als je die week getraind hebt. | Sunday evening, if you trained that week. |
| notify.weigh.value | {cadence} | {cadence} |
| notify.weigh.often | Hoe vaak | How often |
| notify.weigh.WEEKLY | Elke week | Every week |
| notify.weigh.BIWEEKLY | Elke 2 weken | Every 2 weeks |
| notify.weigh.OFF | Uit | Off |
| notify.weigh.note | Je gewicht staat nooit in een melding. | Your weight is never in a notification. |
| notify.quiet.title | Stille uren | Quiet hours |
| notify.quiet.from | Van | From |
| notify.quiet.to | Tot | Until |
| notify.quiet.note | Wat in je stille uren valt, komt daarna. Een training die dan al 12 uur klaar is, slaan we over. | Anything during your quiet hours comes after them. A workout that ended over 12 hours earlier is skipped. |
| notify.quiet.none | Van en tot zijn gelijk: geen stille uren. | From and until are the same: no quiet hours. |
| notify.pause.morning | Stil tot morgenochtend | Quiet until morning |
| notify.pause.week | Pauze 7 dagen | Pause for 7 days |
| notify.pause.until | Tot {when} | Until {when} |
| notify.cap.title | Hoeveel per dag | How many a day |
| notify.cap.note | Een melding op twee apparaten telt als één. | A notification on two devices counts as one. |
| notify.details.title | Details in meldingen | Details in notifications |
| notify.details.toggle | Trainingscijfers tonen | Show workout numbers |
| notify.details.sub | Afstand en duur, in Training binnengekomen en Je week. | Distance and duration, in Workout synced and Your week. |
| notify.details.never | Nooit in een melding: je gewicht, kcal, eten, lichaamsdelen, slaap, HRV, gereedheid, je dagboek of problemen met je sleutel. | Never in a notification: your weight, kcal, food, body parts, sleep, HRV, readiness, your journal or problems with your key. |
| notify.privacy | Meldingen gaan versleuteld via de meldingendienst van je apparaat (Apple, Google, Microsoft of Mozilla). Die ziet alleen dat er een melding kwam en wanneer, niet wat erin staat. | Notifications travel encrypted through your device's push service (Apple, Google, Microsoft or Mozilla). It only sees that a notification came and when, not what it says. |
| notify.loadError | Je meldingen konden niet geladen worden. | Your notification settings couldn't be loaded. |

### 6.2 Feel block (both clients)

| key | NL | EN |
|---|---|---|
| feel.title | Hoe ging het? | How did it go? |
| feel.GOOD | Ging goed | Went well |
| feel.HARD | Zwaar | Tough |
| feel.note | Notitie (optioneel) | Note (optional) |
| feel.noteAdd | Notitie toevoegen | Add a note |
| feel.count | {n} van 200 | {n} of 200 |
| feel.saved | Opgeslagen: {feel} | Saved: {feel} |
| feel.delete | Verwijderen | Delete |
| feel.deleteConfirm | Je antwoord en je notitie verwijderen? | Delete your answer and your note? |

### 6.3 Push templates (backend file, L6; PO §2 unless marked †)

| key | NL | EN |
|---|---|---|
| push.T1.title | Training binnengekomen | Workout synced |
| push.T1.titleYesterday | Training van gisteren binnengekomen | Yesterday's workout synced |
| push.T1.titleMerged | {n} trainingen binnengekomen | {n} workouts synced |
| push.T1.body | Hoe ging het? | How did it go? |
| push.T1.titleDetails | {sport} binnengekomen: {km} km, {duur} | {sport} synced: {km} km, {duration} |
| push.T1.titleDetailsNoKm † | {sport} binnengekomen: {duur} | {sport} synced: {duration} |
| push.T1.titleYesterday.sport † | {sport} van gisteren binnengekomen | Yesterday's {sport} synced |
| push.T1.bodyDetails † | {numbers}. {highlight} Hoe ging het? | {numbers}. {highlight} How did it go? |
| push.T1.bodyHighlight | {highlight} Hoe ging het? | {highlight} How did it go? |
| push.highlight.year † | Je langste dit jaar. | Your longest this year. |
| push.highlight.month † | Je langste deze maand. | Your longest this month. |
| push.highlight.count † | Je {n}e training deze maand. | Your {n}th workout this month. |
| push.T2.title | Weegmoment | Weigh-in |
| push.T2.body | Als het uitkomt: op je weegschaal of in Garmin Connect. Eén keer is genoeg. | If it suits you: on your scale or in Garmin Connect. Once is enough. |
| push.T3.title | Even checken | Quick check-in |
| push.T3.body | Eén tik is genoeg. | One tap is enough. |
| push.T4.title | Garmin-koppeling | Garmin connection |
| push.T4.body | Er komt geen nieuwe data binnen. Tik om te kijken. | No new data is coming in. Tap to check. |
| push.T5.title | Je week | Your week |
| push.T5.body | Je weekoverzicht staat klaar. | Your week is ready. |
| push.T5.titleDetails | Je week: {n} trainingen | Your week: {n} workouts |
| push.T5.bodyDetails | {duur} in totaal, {km} km. Vorige week: {nPrev}. | {duration} in total, {km} km. Last week: {nPrev}. |
| push.T5.bodyDetailsNoKm † | {duur} in totaal. Vorige week: {nPrev}. | {duration} in total. Last week: {nPrev}. |
| push.action.GOOD | Ging goed | Went well |
| push.action.HARD | Zwaar | Tough |
| push.duration.min † | {m} min | {m} min |
| push.duration.hm † | {h} u {m} min | {h} h {m} min |
| push.test.title † | Testmelding | Test notification |
| push.test.body † | Zo ziet een melding van OpenCoach eruit. | This is what an OpenCoach notification looks like. |

`{numbers}` = "{km} km, {duur}" or "{duur}" without distance. `{highlight}` is empty when none applies (and the space
with it). `{sport}` is the clients' sport word (Hardlopen, Yoga, Basketbal). `push.action.*` must equal `feel.*`
(parity test). `push.T1.titleMerged` uses `{n}` ≥ 2 only.
