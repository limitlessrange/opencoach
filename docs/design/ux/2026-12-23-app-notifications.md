# Notifications in the iPhone and iPad app: design brief (issue #37)

For the mobile builder. The contract is ADR 0050 §4 (A1 to A5), the settings are ADR 0031; this says what a person sees. No new component, colour
or token. Not pictured or tested with people: decided from the code and the docs.

**Task.** Turn notifications on here with one tap, know whether they are on here, repair it when they are not. **First read** stays the status line
("Aan op 1 apparaat."); the block right under it answers "and in this app?".
**Principles.** H1 (say what is true now, never "Aan" without proof), H9 (each problem names its repair and the button does it), H4 (one action keeps
one name: "Meldingen aanzetten"). Given up: some H8. The block stays when all is well, as one sentence.

**"In deze app", not "op dit apparaat".** The web says "Op dit apparaat". Here that can be untrue: with OpenCoach on the Home Screen of the same phone,
notifications do come in on this device while they are off in the app. The device list keeps "Dit apparaat" (ADR 0050 A2).

## 1. Place and order

```
‹ Instellingen          Meldingen
Aan op 1 apparaat.                                 status line, as now
In deze app                                        header of the block   <- was the hint line
┌──────────────────────────────────────────────┐
│ Hooguit 2 per dag en nooit in je stille uren.│   the sentence slot
│ Welke je krijgt, kies je hieronder bij       │
│ Soorten.                                     │
│ ( Meldingen aanzetten )                      │   the page's one Primary
└──────────────────────────────────────────────┘
Apparaten                                          the list, its notes
Soorten · Stille uren · pauzes · Hoeveel per dag · Details · privacy line · Alles uit      as now
```

- The block replaces `notify.app.hint` in `NotificationsBody` ("2.1"), between the status line and Apparaten.
- **"Alles staat uit" (`enabled = false`): no block.** The status line says it and "Alles weer aan" comes first; then the block shows. During a pause it shows as usual.
- **Loading:** the page keeps its `SkeletonPanels` until the settings, the device list and `GET /api/notifications/app-push` have each answered or failed,
  so the block never pops in and pushes the list down. A later visit shows what is cached.
- **The device list can't be read:** no block (it could not tell the truth); Apparaten has its error and "Probeer opnieuw" already.
- **`app-push` can't be read** (anything but 200 or 404): draw what the rest says; the tap reads it again.
- **Energie** (`EnergyPages.kt:286`): the `GroupNote` becomes a `GcListItem` inside the same `GcListSection`, under the switch: `energy.push.setup` (exists, unused in the app;
  the web's door has the same words), with ›, `open("notifications", "")`. Back returns to Energie. It shows in every state but "on" and "busy", and only once the state is known.
- The Instellingen root row keeps its value (it speaks for all devices), counted as in section 5.

## 2. The block per state

One `GcListSection(header = notify.app.title)`, inside it a `Column` padded by `LocalListInset` and 12 dp above and below (the grammar of the pause card in the same file):
the sentence slot (`BreakText`, `Gc.type.body`, `ink`), then at most one `GcButton`, 12 dp apart. The first row that fits wins:

| # | State (ADR 0050 A2) | How the app knows | Sentence | Button |
|---|---|---|---|---|
| 1 | busy | from the tap to the test's answer | `notify.app.busy` | `notify.enable`, Primary, `busy = true` |
| 2 | not in this build | A3 | `notify.app.notBuild` | none |
| 3 | demo | the session answer has `demo` (`AuthSession.demo`), or a write came back `DEMO_READ_ONLY` | `err.DEMO_READ_ONLY` (exists) | none |
| 4 | not on this server | 404 or `relay: null` | `notify.app.notServer` | none |
| 5 | refused | iOS says no, also when it was on before | `notify.app.blocked` | `notify.app.toSettings`, Secondary |
| 6 | did not work | token, `POST` or test failed, or 20 s passed | `notify.enable.failed`; server not reached: `account.unreachable` (both exist) | `notify.enable`, Primary |
| 7 | in the list but off | this phone's row has `enabled: false` | `notify.app.off` | `notify.enable`, Primary |
| 8 | off | not in the list, or "on" without proof | never on here: `notify.app.intro`; on here before: `notify.app.ended` | `notify.enable`, Primary |
| 9 | on | registered and the test was accepted | `notify.app.on`; in the visit in which it was turned on, `notify.app.sent` behind it, one text | none |

Exact words: section 8. Rules:
- **Primary** hugs its label, `fill = Gc.a11y.accessibilitySize` (as `SecondStepPage.kt:210`). It is the only Primary on the page. States 1, 6, 7 and 8 use the **same** `GcButton` call,
  so the button keeps its place and its focus.
- **Before the iOS question:** the tap first reads `app-push` (unless just read) and checks for a demo. iOS asks once in the life of an install; never spend it on a server that can't send.
- **State 5's button** opens the app's own notification page in iOS (`UIApplication.openNotificationSettingsURLString`, iOS 16+), not the general one of `DeviceCalendars.swift:63`:
  one tap less, and no choosing between two entries called OpenCoach when the web app is installed too.
- **One way to turn on**, also from state 7: new keys, `POST`, test, busy as in state 1. It leaves one row for this phone, never two. (The switch on the device page stays a plain save.)
- **Did not work:** the list must not say "Aan" for this phone. So a row this attempt made is deleted again, and a late answer after the 20 s changes nothing (open point 1).
- `notify.enable.failed` is plain ink in the slot, without a rule or a colour. No code, no reason nobody can act on.

## 3. Busy, up to about 15 seconds

- At the tap: the spinner in the button (its label keeps the width, as `GcButton` does) and `notify.app.busy` in the slot. No bar, no steps: we don't know how far it is.
- **Nothing moves.** Off, "in the list but off", busy and failed share the slot; it keeps the height of the tallest of `notify.app.intro` / `.ended`, `.busy` and `notify.enable.failed`: lay all out,
  the ones not shown invisible and without semantics (`ToggleLines`, `GcChoices.kt:424`). For the other states the slot takes its own height.
- **The limit is 20 seconds, counted from the person's answer to iOS**, not from the tap: they may read that question as long as they like. After that: state 6.
- The other controls keep working. A second tap does nothing. "Alles uit" does nothing to the attempt.
- **They leave the page or the settings:** it goes on (the work belongs to the store, not the page). When it works, the test notification itself tells them, wherever they are in the app (A8). When it
  does not, nothing pops up; the page says so at the next visit, until a new tap or an app start. Logging out stops it (A4). App to the background: it goes on or ends in state 6.

## 4. One line before the button: yes

`notify.app.intro` stands above the button. iOS asks "‘OpenCoach’ would like to send you notifications" without how many or what for, and a refusal can only be undone in the iOS
settings. The line answers how often (the person's own maximum), when not, and where to choose which. It does not list the kinds: they differ per person (`hidden`) and stand on this page
under Soorten. No page of our own before the iOS question: that is a second yes for one thing. Apple advises asking in context
([Asking permission to use notifications](https://developer.apple.com/documentation/usernotifications/asking-permission-to-use-notifications)); this page is that context.

## 5. The device list

- **Label** sent at `POST`: `notify.device.label` with "iPhone" or "iPad" (the same source as `DeviceCalendars.deviceLabel`, never the name the owner gave the phone) and `notify.device.app`: "iPhone · app".
  The web on the same phone is called "iPhone · beginscherm", so the two can be told apart.
- **This phone's row** comes first and has `notify.device.thisOne` as supporting line, instead of the date. Did its last notification fail: `notify.device.failing` on a second line under it
  (as the web, `Devices.tsx`). "This phone" = the id the app kept from `POST`.
- **iOS refuses (state 5):** this phone's row reads `notify.off`, and `NotifyText.enabledDevices` leaves it out, so the status line and the root row don't promise what iOS blocks.
- **Twice on one phone:** a `GroupNote` with `notify.app.twice` right under the list, above `notify.devices.note`. Only when this phone's row is on **and** another row that is on starts with the same
  device ("iPhone · ") without being an app. The app can't know that the other one is this very phone (it may be a second iPhone), so the sentence asks. It turns nothing off by itself.
- **The page of this phone** (`NotificationDevicePage`) is as every other: the switch, the test, the dates, Verwijderen. Differences: the confirm's body is `notify.app.removeBody` ("daar" would be
  wrong here); in state 5 `notify.app.blocked` stands as `GroupNote` under the switch and there is no test button (it would say "Verstuurd" and nothing would show). The switch is then not live, and `notify.app.toSettings` (Secondary) stands where the test button was.
- **Removing this phone:** the `DELETE`, then the keys go and iOS is told to stop. Back on Meldingen the block is in state 8 with `notify.app.ended`. The failure line is the existing one.

## 6. Coming back

- **From the iOS settings:** the permission is read again each time the app comes to the front. Allowed now, and they went there **with our button in this visit**: go on by itself, busy and then on.
  They asked for it twice already and no question follows; the calendars do the same (`DevicePages.kt`, "D68 step 5"). Allowed in any other way: state 8 with its button. Was this phone's row still in
  the list and on: just "on", nothing is sent. Still refused: the same sentence, not announced again.
- **After logging in again:** yes, the page says why. The app keeps one mark "it was on here once", set at the first "on" and never cleared; it holds no person and no id. With it state 8 shows
  `notify.app.ended`, which names both causes and so is true after a logout, a removal elsewhere, a restored phone, and for a second person on this phone.
- **Before it happens:** on Account, `notify.app.logoutNote` as a second `GroupNote` under `logOutNote`, only while it is on here (`AccountPages.kt`). That is where the choice is made.
- After a login nothing asks and nothing is badged (A1).

## 7. VoiceOver, large text, iPad, dark

- **Order:** back, title, status line, heading "In deze app", the sentence, the button, heading "Apparaten", the rows, the notes. The header is a heading already.
- **Spoken once per change.** The sentence is one node with `LiveRegionMode.Polite` whose text changes. The status line is a live region today: switch that off while the block is busy and for
  the change that follows from it, or both speak ("Aan op 1 apparaat." and "Meldingen staan aan in deze app."). The test notification is read by iOS.
- **Focus:** stays on the button when that stays (busy, failed). When the button goes or becomes another one (on, refused, no button), focus moves to the sentence (`FocusRequester` and `focusable`, as
  `RetentionPage.kt:246`). Check on a phone that focus and live region don't read it twice; if they do, drop the live region for those states.
- **Busy button:** still says "Meldingen aanzetten, knop"; the slot tells that it runs.
- **Rows:** "iPhone · app, Aan, Dit apparaat, knop". The door on Energie is one button.
- **Large text:** at the accessibility sizes the section draws flat, the sentence takes the full column and the button the full width; nothing is cut or shortened. A word that breaks inside goes into
  `SoftHyphens.kt` (`SoftHyphenFitTest` reads the new words).
- **iPad:** `Page(maxWidth = 580.dp)` as now; the button hugs its label. `{device}` says iPad.
- **Dark, light, Increase Contrast:** only existing colours (`ink` on `surface`, the Primary, the Secondary edge). The state is always in words, never in a colour or an icon.

## 8. Words

New, app only. `{device}` = iPhone or iPad, `{n}` = the daily maximum. This table is their source: `NotifyWordsParityTest` reads it next to `v4/notifications.md` §6.1 (don't add them there: the web test wants every row of §6.1 on the web).

| key | NL | EN |
|---|---|---|
| notify.app.title | In deze app | In this app |
| notify.app.intro | Hooguit {n} per dag en nooit in je stille uren. Welke je krijgt, kies je hieronder bij Soorten. | At most {n} a day, and never during your quiet hours. You choose which ones below, under Types. |
| notify.app.ended | Meldingen staan uit in deze app. Dat gebeurt als je uitlogt of als dit apparaat uit de lijst is gehaald. | Notifications are off in this app. That happens when you log out or when this device is removed from the list. |
| notify.app.busy | Meldingen worden aangezet. Dat kan 15 seconden duren. | Turning on notifications. This can take 15 seconds. |
| notify.app.on | Meldingen staan aan in deze app. | Notifications are on in this app. |
| notify.app.sent | Er is een testmelding verstuurd. Zie je na een minuut niets? Kijk dan of Niet storen aanstaat. | A test notification was sent. Nothing after a minute? Check whether Do Not Disturb is on. |
| notify.app.off | Meldingen staan uit in deze app. | Notifications are off in this app. |
| notify.app.blocked | Je {device} houdt meldingen van deze app tegen. Zet ‘Sta meldingen toe’ aan en kom hier terug. | Your {device} is blocking notifications from this app. Turn on ‘Allow Notifications’, then come back here. |
| notify.app.toSettings | Open de {device}-instellingen | Open {device} Settings |
| notify.app.notServer | Op deze server werken meldingen in de app niet. De beheerder kan ze aanzetten of de server bijwerken. | Notifications in the app don't work on this server. The admin can turn them on or update the server. |
| notify.app.notBuild | Deze versie van de app is gemaakt zonder meldingen. | This version of the app was built without notifications. |
| notify.app.twice | Staat OpenCoach ook op het beginscherm van deze {device}? Dan komt elke melding twee keer. Zet er in deze lijst een uit. | Is OpenCoach also on this {device}'s Home Screen? Then every notification comes twice. Turn one of them off in this list. |
| notify.app.removeBody | Deze app krijgt geen meldingen meer. Je kunt ze hier later weer aanzetten. | This app won't get notifications any more. You can turn them on here again later. |
| notify.app.logoutNote | Meldingen in deze app gaan uit als je uitlogt. | Notifications in this app turn off when you log out. |
| notify.privacy.app | Naar deze app gaan ze eerst langs OpenCoach en Cloudflare, en dan langs Apple. Alle drie zien ze ook voor welk apparaat een melding is. OpenCoach en Cloudflare zien van welke server. Geen van de drie kan lezen wat erin staat. | To this app they first pass OpenCoach and Cloudflare, and then Apple. All three also see which device a notification is for. OpenCoach and Cloudflare see from which server. None of the three can read what it says. |

- **Now also in the app** (out of `NOTIFY_WEB_ONLY`): `notify.enable`, `notify.enable.failed`, `notify.device.label`, `notify.device.app`, `notify.device.thisOne`.
- **Reused:** `energy.push.setup`, `err.DEMO_READ_ONLY`, `account.unreachable` (`lang.forms`).
- **Goes:** `notify.app.hint`: from `NotifyDict.kt`, the row in `v4/notifications.md` §6.1 (and its sentence in §2.1), and the web's `lib/i18n/{nl,en}/notify.ts`, where nothing shows it. One commit: both parity tests read that table.
- Not in these words, by choice: relay, token, server names, Apple, "opnieuw registreren", an apology.

## 9. Snapshots and tests

`NotifySnapshotTest`, a `debug` state per state as `notifications!notsaved` does today. 393 pt, NL, light, unless it says otherwise; "long" = the whole page.

| State | Shots | Proves |
|---|---|---|
| off, never on | 852 light and dark; long light; long AX5 | button on the first screen, order, no word broken |
| busy · failed | one each, 852 | with "off": same card height, button at the same y (assert it, don't only look) |
| on, just turned on, web app on the same phone | long light and dark; long light EN; long AX5 | sentence without button, own row first, the "twee keer" note |
| in the list but off | 852 | button, row "Uit" |
| refused | 852; AX5; iPad 820 × 1180 dark, EN | Secondary, "iPad", list and status line don't count it |
| ended | AX5 | the longest sentence |
| not on this server · not in this build · demo | one each, 852 | words, no button |
| everything off | the existing `page-off` | no block |
| page of this phone, with the confirm open · refused | one each, 852 | the "hier" words; no test button |
| Energie, off here · on here | 852 light and dark · one light | the door under the switch, gone when on |
| Account, on here | one light | the note under Uitloggen |

Tests (`NotificationsUiTest`, the store): each state by its words and its button; the order of section 2; no iOS question before the tap, nor on a demo or a server without it; a second tap while busy; the 20 s
count from the answer; leaving and coming back while busy; back from the iOS settings with and without our button; the note for "twice" with a second iPhone app (none) and a Mac (none); one announcement per change;
no "Aan" for this phone after a failed test. The JVM can't draw the iOS question, the iOS settings or the notification: those, VoiceOver, and whether iOS still says ‘Sta meldingen toe’ and ‘Niet storen’ in exactly these words, are for the phone (ADR 0050 §6 step 5).

## 10. Open points, decided by the lead (2026-12-23)

1 yes (ADR 0050 A2) · 2 yes, as section 6 says · 3 the second paragraph goes into the app now as `notify.privacy.app`, in the words of section 8; the owner reads it with `PRIVACY.md` before the first test build ·
4 yes, the app's builder does all of it in one commit · 5 yes, keep `demo` after login. The questions as they were:

1. **A failed test leaves a device on the server.** `POST` worked, the test did not: the server then sends to a phone whose page says it is off. This brief lets the app delete that row at once; when that fails too, it stays until
   the next tap or its session ends. ADR 0050 A2 doesn't say. Wanted?
2. **Going on by itself after the iOS settings** (section 6) is my reading of A1 and A2. If you read it stricter: state 8 with its button, one more tap, nothing else changes.
3. **`notify.privacy` is no longer complete in the app.** It names only the service of the device; ADR 0050 §5 adds the project's relay and Cloudflare, and what they see. The words go with the
   text the owner reads. A first version, as a second paragraph in the app only: "Naar deze app gaan ze eerst langs OpenCoach en Cloudflare, en dan langs Apple. Alle drie zien ze dat er een melding kwam,
   wanneer en voor welk apparaat. OpenCoach en Cloudflare zien ook van welke server." / "To this app they first pass OpenCoach and Cloudflare, and then Apple. All three see that a notification came, when, and for
   which device. OpenCoach and Cloudflare also see from which server." The app should not reach testers without it.
4. **Removing `notify.app.hint` touches the web's two word files and a table ADR 0031 §10 froze.** ADR 0050 A1 replaces the line, so I took it as decided; it is outside a mobile builder's usual paths.
5. The session's `demo` is not kept after login today (`AuthStore`); state 3 needs it, or the demo costs someone the one iOS question.
