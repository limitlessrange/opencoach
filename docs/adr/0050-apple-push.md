# ADR 0050: Notifications in the iPhone app (Apple push through a relay)

Status: accepted (lead, 2026-12-23, after an independent read that changed P4, P5, R3, R5 and A3 to A5). Issues #36 and #37. Replaces the
design in ADR 0044 §6; what a push says, when it goes and its settings stay as ADR 0031 has them.

## Context
- Only the maker of an app can send to it through Apple (APNs): the signing key belongs to the owner's Apple team. A self-hosted
  server can't have that key, so the project runs a relay (ADR 0044 §6).
- ADR 0044 §6 planned a device kind of its own, a second sender in the backend and a registration of every server with the relay.
- The backend already sends Web Push: an encrypted body to an address the device gave (`WebPushSender`, RFC 8291), with a
  table, a list of allowed hosts, retries, a test button and a device list. The text is encrypted for the device's own key.

## Decision
**The relay is a push service like the browsers' ones.** The app makes the same kind of subscription as a browser: an address
at the relay and two keys. The server sends it the same encrypted body. The relay wraps that body in an Apple message, and an
extension in the app decrypts it on the phone.

So there is no second sender, no device kind and no registration. This replaces "`{kind: APNS, token, publicKey}`",
"`ApnsPushSender`" and "instance secret" of ADR 0044 §6.

### 1. What could go wrong (each row names its rule)
| # | Risk | Rule |
|---|---|---|
| 1 | The relay, Cloudflare or Apple reads what a notification says | P1, P2 |
| 2 | The body is too large for Apple (4096 bytes) once it is base64 in JSON | P2 |
| 3 | The relay learns whose server sends: `sub` in the Web Push header can be the admin's e-mail address | P3 |
| 4 | Someone makes a server call any address through a made-up subscription | P4 |
| 5 | Someone uses the relay to flood a phone, to block other people's servers, or to get the project's Apple key blocked | R3, R4 |
| 6 | A fault of the relay (expired key, wrong topic or environment) turns off everybody's device for good | R5 |
| 7 | A device logged out from another one, or a lost phone, keeps getting notifications | P5 |
| 8 | After signing out, the next person on this phone sees the previous one's notifications | P5, A4 |
| 9 | The shared keychain group moves the login token to where the extension can read it, or signs everyone out | A3 |
| 10 | A tap opens something a payload made up | A6 |
| 11 | Apple gives a new device token, or the phone is restored from a backup | A5 |
| 12 | A new app on an older server | P6, A2 |
| 13 | The key ends up in git, a log, an image or a chat | R2 |
| 14 | A test build (Apple's sandbox) registers with the production relay | R6, A2 |
| 15 | The relay is down or slow, and a push comes twice | R5 |

### 2. Server (P)
- **P1. Same encryption.** The body is what `WebPushCrypto` makes today: `aes128gcm`, one record, for the device's P-256 key and
  16-byte secret. ADR 0031 §5 (nothing private on a lock screen) keeps holding for every payload.
- **P2. One size, smaller.** `PADDED_PLAINTEXT` goes from 3072 to 2048 for every push, browsers included, so all pushes keep one size
  (amends ADR 0031 A4.1). The body is then 86 + 2048 + 16 = 2150 bytes, 2868 in base64, which leaves over 1 KB for the rest of
  Apple's 4096. A payload that does not fit stays `PAYLOAD_TOO_LARGE`; a test renders every template, both languages, details on, and checks it fits.
- **P3. No sender in the open.** A push to the relay carries no `Authorization` header (so no VAPID `sub`, no `aud`) and needs no VAPID key. To
  the browsers' services nothing changes.
- **P4. One address.** `garmincoach.push.relay` (`OPENCOACH_PUSH_RELAY`), default `https://push.opencoach.nl`; `off` = no app notifications. (An empty `OPENCOACH_*` name counts as not set, ADR 0039, so
  empty can't be the way to turn it off.)
  - Checked at start: https (http only with `allow-insecure-endpoints`), a host, no path, query or user info; a trailing slash is taken off. Wrong = the server does not start.
  - A relay subscription is accepted only when the raw text is `<relay>/v1/push/` followed by 64 to 200 characters `[0-9a-f]` and nothing else. It is a comparison of text, not of
    parsed parts. The same check runs at send.
  - An address whose host is the relay's never takes the path of the browsers' hosts, whatever `extra-hosts` says.
  - After another relay is configured, a device of the old one fails as `INVALID_SUBSCRIPTION`, as a host that is no longer allowed does today. The same after `off`: a phone that had a push due then
    is off in the list, and after turning the relay on again its owner turns it on by hand. That is meant: it is the admin's choice and rare.
- **P5. The device ends with its login.**
  - `push_subscription` gains a nullable `session_id`. `FOREIGN KEY (user_id, session_id) REFERENCES auth_session (user_id, id) ON DELETE CASCADE`, so a row can't point at another
    person's session; `auth_session` gets `UNIQUE (user_id, id)`, and there is an index on `(user_id, session_id)`. The migration only adds.
  - `POST /devices` for a relay address needs an app session and stores it; the same address again moves it to the caller's session. A web session gets 400
    `INVALID_SUBSCRIPTION`. A server without logins stores null. A session that ends during the call: 401.
  - Reading devices (to send and to list) leaves out a device whose session has expired: expired sessions are only deleted at somebody's next login. On a server with logins it also
    leaves out a relay device without a session (registered before the logins were turned on): that phone finds itself gone and shows the button (A5).
  - Right before each send the device is read again: a login that ended after the choice was made gets nothing. Only a call already running can still arrive.
  - So signing out, "Apparaten › uitloggen", "overal uitloggen", an admin's reset and an expired session end the notifications of that phone. After a new password the other phones
    stop; the one that changed it goes on. Browser devices do not change (their rows keep null).
  - Two accounts on one phone after each other: each has its own row. The first one's keys are gone (A4), so at most the general line shows until that row ends.
- **P6. REST.** `GET /api/notifications/app-push` → `{relay: "https://push.opencoach.nl"}` or `{relay: null}`. 404 = an older server. The app
  registers with the existing `POST /api/notifications/devices`: `{endpoint, keys: {p256dh, auth}, label, language}`. `api` stays 1: the
  app works without this. The demo refuses the POST as every write.

### 3. Relay (R)
- **R1. What it is.** A Gradle module `push-relay` (`dev.opencoach.relay`) and an image `opencoach-push-relay`. JDK only, like `garmin-stub`:
  `HttpServer` on virtual threads, `HttpClient` with HTTP/2 to Apple. No Spring, no database, no dependency on `core`, `app` or `garmin-client`. It writes nothing to disk.
  - `POST /v1/push/{token}`, token as in P4: `Content-Encoding: aes128gcm`, a body of 104 to 2200 bytes (a range, so that a later padding does not turn phones off on
    servers that did not update), `TTL` in seconds (missing, negative, not a number or over 12 h = 12 h; 0 = Apple tries once). Success: `201`, no body.
  - `GET /health`: `200` when it runs and its key can sign.
  - Everything else: 404. No answer names a reason beyond the status (the JDK's own short text for a request it can't read is let be: it repeats nothing).
- **R2. The key.** `RELAY_APNS_KEY_FILE` (the `.p8`, mounted read-only), `RELAY_APNS_KEY_ID`, `RELAY_APNS_TEAM_ID`,
  `RELAY_APNS_TOPIC`. Missing or unreadable: it does not start, with a line that names the setting and not its value. The key, the signed token, a device
  token, a body and a sender's address are in no log line, exception message or `toString()`. Logs count per outcome, and name Apple's reason word.
  The files and values live on the server only.
- **R3. Limits, in memory.** Over a limit: 429.
  - Per device token: 10 an hour.
  - Per sender's address (IPv6 per /64): 120 an hour, of which 20 that Apple refused (every Apple answer 400 or 410).
  - Known tokens (Apple accepted one since the relay started): 5 000 an hour together. Unknown tokens from a sender that had an accepted push since the start: 500 an hour together.
    Unknown tokens from any other sender: 500 an hour together. So made-up tokens can't use up the room of phones the relay knows.
    What remains, and is accepted: somebody with many addresses can hold up phones that are new to the relay for as long as they go on (after a restart that is every phone), and one real phone can make
    addresses "known" at 10 an hour. The same person can fill the 200 requests that are handled at once with slow bodies. Phones then rest and are tried again. Cloudflare stands in front, and a WARN says a room is full.
  - The sender's room for refused ones is checked again when the call to Apple starts, so a burst goes over it by at most the calls that are running.
  - The sender is counted before the body is read: slow bodies can't hold the places of everybody.
  - At most 20 calls to Apple at once; the next one waits up to 3 seconds (servers tick at the same moments), first come first served, then 429.
  - The sender's address comes from the header named in `RELAY_CLIENT_ADDRESS_HEADER` (behind the tunnel `CF-Connecting-IP`); empty = the connection.
  - Addresses and tokens are kept only as a hash with a salt made at start; every table has a maximum size and drops the oldest; all is gone at a restart.
- **R4. What an outsider can do.** Without a phone's token: nothing. With one: make that phone show "OpenCoach, you have a new notification", at most
  10 times an hour. Never a text of their own: the relay writes the general line, and the app shows another text only when it decrypts.
  (Whoever has the relay or its key can send a text of their own: that is what R2 protects.)
- **R5. Answers.** Only Apple's own 410 ("this token is gone") may end a device. Everything that can also mean a wrong setting of the relay is "try later".
  | Apple says | Relay answers | The server then (ADR 0031 A3.3) |
  |---|---|---|
  | 200 | 201 | accepted |
  | 410 | 410 | deletes the device |
  | 429 | 429 | rests it 30 minutes |
  | 400 (`BadDeviceToken`, `DeviceTokenNotForTopic` and every other), 403, 5xx, no answer, any other | 503 | rests it 30 minutes |

  - The sender's own faults: no `aes128gcm` 400, too small 400, too large 413.
  - At the server only 201 from the relay is accepted and only 410 ends a device. Every other answer, 400, 413 and another 2xx included, rests it 30 minutes and never turns it off:
    every push has the same size and headers, so such an answer is about the relay or something in front of it, not about one phone. The browsers' services keep the rules of ADR 0031 A3.3.
  - The whole answer comes within 7 seconds, counted from when the headers are in; reading the body and waiting are included: the server gives up after 10, and a push that Apple took while the server thought it failed would come twice. What
    remains: an answer lost on the way back. The extension then replaces the first copy (A7).
  - One thing is tried again by the relay itself, within the same 7 seconds: a push that was never sent because the connection had no free stream (Apple gives a new
    connection one stream until the first push is answered). Never a timeout or a broken connection: that push may have arrived. After 3 timeouts in a row the relay opens a new connection.
  - The signed token is made again every 40 minutes (Apple asks for 20 to 60), and at once, one time per 20 minutes at most, after a 403 `ExpiredProviderToken`. The
    push that met that 403 is not sent again by the relay: it is a 503 like the rest.
  - A 403, `DeviceTokenNotForTopic`, or `BadDeviceToken` for a known token logs at WARN: it is the relay's own setting. One WARN a minute per kind; the counts go out once a minute.
- **R6. One environment.** A relay talks to one Apple address, `RELAY_APNS_HOST`, default production: TestFlight and the App Store. A build from Xcode has a
  sandbox token; the relay answers 503 and the app says it did not work (A2). Testing with such a build means running this image with a sandbox key and pointing the server at it. The same
  goes for people who build the app themselves.
- **R7. The Apple message.** `aps`: `alert` with `title` "OpenCoach" and `loc-key` `push.generic`, `sound` default, `mutable-content` 1. Next to it `e`: the body in base64.
  Headers: `apns-topic`, `apns-push-type: alert`, `apns-priority: 10`, `apns-expiration` from the TTL. No collapse id (it would tell the type).
- **R8. Where it runs.** `deploy/relay/`, on `:edge`: its own compose project and network, no published port except the one the tunnel uses (a hard condition: reached directly, one address can take all 500 connections and make up its own sender's address), no root, read-only
  file system, all capabilities dropped, 256 MB. No proxy or tunnel log of ours records the path (it holds the token). Self-hosters don't need it.

### 4. App (A)
- **A1. When it asks.** Never by itself. On Instellingen › Meldingen the hint line `notify.app.hint` becomes a block with a button; the tap asks iOS for permission. The same line on the Energie
  page (`EnergyPages.kt`) becomes a row to Meldingen while notifications are off here, and goes away when they are on. The onboarding stays without (ADR 0031 §12).
- **A2. States of the block.** "On" shows only after a test notification was accepted: right after registering the app calls `POST /devices/{id}/test`.
  | State | When | Shows |
  |---|---|---|
  | off | never turned on, or removed | button |
  | busy | from the tap until the test's answer | button busy |
  | on | registered and accepted | "Dit apparaat" in the device list, no button |
  | in the list but off | the device's own switch is off | words, "turn on" |
  | refused | iOS says no | words, a button to the iOS settings; read again on coming back |
  | did not work | no token from iOS, `POST` or test failed | words, button stays |
  | not on this server | 404 (too old) or `relay: null` | words, no button |
  | not in this build | built without the push right (A3) | words, no button |
  | demo | refused by the demo | the demo's words |

  - Words and drawing: `docs/design/ux/2026-12-23-app-notifications.md`. The first row that fits, in the order of its section 2.
  - An attempt that failed after the `POST` deletes the row it made, so the server does not send to a phone whose page says "off". An attempt has 20 seconds from the person's answer to iOS; what comes later changes nothing.
    When that delete does not get through (offline), the keys go all the same and the app keeps the row's id, never as "on": the next start, the next attempt or leaving deletes it.
  - Back from the iOS settings, allowed now, and gone there with our button in the same visit: the app goes on by itself. In any other way: the button.
  - The tap reads `app-push` and checks for a demo before iOS asks: iOS asks once per install.
  - The app keeps one mark "it was on here once", without a person or an id. It survives leaving and only picks the words of "off".
- **A3. The keys and the rights.** Made by the app with CryptoKit at every turning on: a P-256 pair and 16 random bytes, in the keychain, readable after the first unlock, this
  device only, under a service name of their own.
  - They sit in their own access group, `$(AppIdentifierPrefix)com.limitlessrange.opencoach.push`, shared with the extension. Both `Info.plist` files carry that text, because the team is not known in code. Every push item names its group.
  - The app's own group, `$(AppIdentifierPrefix)com.limitlessrange.opencoach`, stays FIRST in the app's entitlement, so it stays the default: the login token does not move. The extension's
    entitlement has only the push group.
  - Checked on the exported app, the one that is uploaded (the export signs again and turns `aps-environment` to production), with `codesign -d --entitlements`, by a script that fails: the order in the app, one group in the extension. That the login survives the update is seen on the owner's phone (step 5).
  - `aps-environment` comes with this. A free Apple team probably can't sign that, and `mobile/README.md` promises such builds: the entitlements file is a build setting, and a build without it says "not in this build".
  - The build number script runs for the extension too: both carry the same `CFBundleVersion`.
- **A4. Leaving** is one function, run by every way out: `logout`, `logoutAll`, the account deleted, a login the server no longer accepts, a new login that replaces a stored one, another server. It first deletes the
  keys, forgets "on", calls `unregisterForRemoteNotifications` and removes what is on the lock screen: if the app is closed halfway, nothing can be read any more. Then it calls `DELETE /devices/{id}` at the old server with
  the old login (a few seconds at most, a failure does not hold up the way out). From its start until the next login nothing can be turned on. It also ends an attempt and a start check that are running; a row they still
  make is deleted at the server and with the login they began with. Offline the server's row
  stays until its session ends; what arrives can't be decrypted and shows the general line. "On" does not survive leaving: after a login the block shows the button.
- **A5. Checking again.** At every start with "on": first read the device list, then ask iOS for the token.
  | Token | This phone in the list | The app |
  |---|---|---|
  | same | on | nothing |
  | changed | on | `POST` the new one, then delete the old one |
  | any | off | nothing; the block says so. Never a `POST`: that would turn it on |
  | any | not there | becomes "off" and shows the button. Somebody removed it, or Apple said it was gone |
  | none, or the list can't be read | | nothing; next start again |

  An attempt that was cut off halfway (the app was closed between the `POST` and the test) is cleaned up at the next start: its row is deleted, the block says "off".
  "On" with no keys (a phone restored from a backup) is "off"; the server's row is deleted only when iOS gives the same token as before, else it may be the old phone's, which still works. A person who said yes can end up at the button this way, after a rare 410; a person who said no is never put back.
- **A6. Taps.** The extension puts the payload's `url` in the notification only when it is on the list, else none. The app maps the list to its pages and opens Vandaag for anything else:
  `/gewicht`, `/body`, `/settings`, `/energie`, `/workouts`, `/workouts/<digits>` (`?feel=1` scrolls to "Hoe ging het?"), `/verloop`. It works from a closed app, waits for the login check, and does not throw away a form that is open: that asks first, with the words and the clean-up of that form's own way out. While a form is saving the tap waits.
  A page that is already open stays as it is. A newer tap wins from one that still waits. A function that is off opens Vandaag.
- **A7. The extension** `com.limitlessrange.opencoach.notifications`: Swift and CryptoKit only, no Kotlin framework, no network. It decrypts, checks that title and body are text within 200 and 500 characters, and shows them. Anything that
  fails, also a phone that was not unlocked since it started, shows Apple's own copy: "OpenCoach" with `push.generic`. A newer notification of a type replaces the older one, as far as iOS allows: the extension keeps the tag in `userInfo`, removes delivered ones with the same tag, and then answers.
- **A8.** With the app open the notification shows as a banner too.
- **A9. Words fixed here** (`Localizable.strings` of the app, which is new; iOS picks the phone's language): `push.generic` = "Je hebt een nieuwe melding." / "You have a new notification."
- **A10. Not now:** the buttons "Ging goed" and "Zwaar" on a notification (the tap opens the question instead), a number on the icon, notifications grouped by type.

### 5. Privacy text
`PRIVACY.md` and the site's pages say, before the first build with this goes to testers: notifications in the app go through a relay of the project, which is behind Cloudflare, and through Apple. The text is encrypted
on your own server and only your phone can read it. These three see that a notification came, when, the address of your phone at Apple, and the first two the address of your server. The relay
stores nothing on disk. The App Store privacy answers follow. The owner reads this text before it is published.

### 6. Order
1. The relay (R1 to R7) with tests against a fake Apple. A new Gradle module also touches both Dockerfiles in `backend/` (they copy every project's build file), `backend.yml` (artifact, image, scan, tags), Dependabot's Docker folders, `SqlUserIdHygieneTest`'s list
   and the layout in `CLAUDE.md`.
2. The server (P1 to P6). 3. The app (A1 to A9), after the designer's brief. 4. `deploy/relay/`, going live on `push.opencoach.nl`, the
privacy text. 5. A TestFlight build and one real notification on the owner's phone.

Steps 1 to 3 need no key. Going live, DNS, the homelab stack and the TestFlight upload each wait for the owner's yes.

### 7. The owner's part
The key: made once by the owner at Apple, for Production, only for `com.limitlessrange.opencoach`. It can be downloaded once. It goes to the server directly or through a secret card; never in chat, git or a cloud folder.

## Consequences
- One more small public service. When it is down, a push that reached no other device waits for the next evaluation; one that a browser of the same person took is not sent again to the phone (ADR 0031 A13).
- People who run a server of their own don't have to set anything up. They can turn it off with `OPENCOACH_PUSH_RELAY=off`.
- A phone with both the web app and the app gets both notifications, until one is removed in the device list.
- A phone whose token died without a 410 costs one try per 30 minutes while a push is due.
- Not proven until step 5: Apple accepting the message, the extension on a locked phone, and Cloudflare letting servers through.
