# ADR 0044: Beta, then launch (the app on TestFlight and the App Store, the server as releases)

Status: proposed (lead, 2026-12-14; owner answers 2026-12-14 inline, §10 all answered). Amended by ADR 0049, "Rules for all three" 6: what the
demo refuses under `/api/account` and `/api/auth`.

## Context
The owner (2026-12-14): "Ik zit er aan te denken om de app te gaan lanceren. Eerst lang in Beta en daarna live." On the
model: "De app is een mooie schil op de backend. De backend moet je dus zelf draaien. Dit is ook hoe Mealie apps dit
doen." Owner answers the same day:
1. Real releases: "we moeten dan echt releases gaan uitbrengen ipv strak mergen naar main en hopen dat het werkt".
2. A public demo site is fine; it also replaces the odd default server address.
3. HTTPS for remote access goes in the self-host docs.
4. Push notifications via Apple (APNs).
5. A paid Apple Developer account (individual) was bought on 2026-12-14.
6. The bundle ID is `com.limitlessrange.opencoach` (ADR 0039 §2 amendment, commit `68f00437`).
7. "Live is pas live als we testen. Ik verwacht dat we een tijdje in beta gaan draaien." What live means is decided
   after the beta, from what testing shows; nothing in the beta waits for it.

What exists (read 2026-12-14):
- ADR 0039 §3: self-hosting is the model; "the iPhone app is signed with a free personal team, so there is no App Store
  build for others". Garmin's Personal API terms: own key, own use, "not intended for commercial applications serving
  multiple end users" (`agent-os/product/garmin-api-research.md`).
- The app's login screen already asks for the server address (`mobile/ui/.../screens/login/LoginScreen.kt`), with
  "Ander adres" when the server does not answer. The default is `http://localhost:8080`
  (`AppSettings.DEFAULT_SERVER_URL`). App Transport Security allows plain HTTP on the local network only
  (`NSAllowsLocalNetworking`, ADR 0012 §4).
- Versions: backend `0.1.0` (`backend/app/build.gradle.kts`, `-PappVersion`), web `0.1.0` (`frontend/package.json`),
  app `CFBundleShortVersionString` in `Info.plist`. The server knows its version and build SHA (`AppVersion`), but only
  the feedback issue shows it (ADR 0032); the app cannot ask for it. There are no git tags.
- CI publishes `:latest` and `:<sha>` from main once a night when green, or by hand
  (`.github/workflows/{backend,frontend}.yml`, ADR 0017 D3; until 2026-12-15 on every push); servers follow
  `:latest` (`deploy/compose.yml`, `BACKEND_TAG`/`FRONTEND_TAG` pin a SHA). The private repo is the working repo; the
  public repo `limitlessrange/opencoach` gets a new commit from `git archive` of private main after
  `tools/public-check.sh`, and its CI publishes `ghcr.io/limitlessrange/opencoach-*`.
- Push: Web Push only (ADR 0031); native APNs was "later, only with a paid Apple Developer account; the app then
  registers as one more device kind behind the same `PushSender` port" (`core/port/Notifications.kt`). The
  lock-screen rule (ADR 0031 §5) already keeps health data out of every payload.

## Decision

### 1. The model: a client app for a server you run yourself
- The App Store app is a client of the user's own OpenCoach server, like the Mealie apps. The project never runs
  OpenCoach for other people's data: no sign-up, no shared Garmin key, no hosted coach (ADR 0039 §3 stays).
- The project hosts exactly two things, and neither holds anyone's health or Garmin data: the **demo server** (§5,
  synthetic data only) and the **push relay** (§6, device tokens and ciphertext only).
- This amends ADR 0039 §3 "no App Store build for others": there is one now, signed by the owner's paid team.
  Self-hosters can still build the app themselves with their own team and bundle ID (`mobile/README.md`).

### 2. Apple
- Individual membership; the seller name on the App Store is the owner's legal name. EU trader status: non-trader
  (free, non-commercial). Changing to an organisation later needs a legal entity and a D-U-N-S number.
- App ID `com.limitlessrange.opencoach` with the Push Notifications capability; the App Store Connect app is named
  OpenCoach. The Team ID is never committed (`project.yml` keeps `DEVELOPMENT_TEAM: ""`).
- Builds are archived and uploaded from the owner's Mac (Xcode Organizer or `xcodebuild -exportArchive` with an
  upload destination). No macOS CI runner (paid minutes; the machine rules in `CLAUDE.md` apply: an archive is a heavy
  job).

### 3. Releases instead of "main is production"
- **Version:** SemVer, one number for the whole product: server image, web and app share `MAJOR.MINOR.PATCH`. Beta is
  `0.x`; a MINOR raise may need a server update, a PATCH never does. The app's `CFBundleVersion` is a build number that
  only goes up (one per upload).
- **A release** is a tag `vX.Y.Z` on a private-main SHA that passed the full verification (backend, web, mobile as in
  `CLAUDE.md`), CI green on that SHA (started by hand for both workflows, which also publishes its `:<sha>` images; ADR
  0017 D3), the stub stack smoke test, and an **upgrade check**: the previous release's stub database,
  upgraded by the new image, starts healthy (Flyway forward only; never edit an applied migration, as today). The tag
  goes to the public repo with the matching `git archive` commit, plus a GitHub Release with plain-words notes
  (what changed, whether the server must be updated first).
- **Image tags:** each publishing run on main gives `:<sha>` and gets `:edge`; a release tag publishes `:X.Y.Z`, `:X.Y` and
  `:latest`. So `:latest` means "newest release" from the first release on, which is what a self-hoster expects.
  `deploy/compose.yml` keeps defaulting to `:latest`. The owner's own server follows `:edge` during the beta (§10 Q3):
  `BACKEND_TAG=edge` and `FRONTEND_TAG=edge` in its `backend.env`, set **before** the first release tag, or it would
  silently drop back from main to the newest release.
- **TestFlight:** every release gets an upload with the same version. Builds between releases may go to the internal
  group only.
- **Changelog:** `CHANGELOG.md` in the repo, written per release from the merged work (no names, as the public check
  requires).
- **Built 2026-12-21 (#31):** `tools/release.sh X.Y.Z <public clone>` checks (clean tip of main, a new and higher
  version, the app's `CFBundleShortVersionString`, a `## X.Y.Z` in `CHANGELOG.md`, both workflows green on the commit,
  the public check, `tools/upgrade-check.sh`) and then prepares the sync commit and the tags locally; `--push`, after
  the owner's yes, pushes them, runs both workflows on the tag in the public repo and makes the GitHub Release from the
  changelog. The release's images come from the public repo's CI (`ghcr.io/limitlessrange`, attested); the private repo
  gets the tag but no tag run. `tools/image-tags.sh` gives each publishing run its tags: main `:edge`, and `:latest`
  only while the repo has no release tag; a release tag (only a commit on main) `:X.Y.Z`, `:X.Y` and `:latest` when it
  is the newest release. The backend reports `X.Y.Z`, between releases `<newest>+edge.<sha>` (`server.version`; the app
  compares `api`, not this). The upgrade check runs `deploy/compose.yml` with the stub on the previous release's
  images, syncs, adds a row, then starts the new backend image on the same database: healthy, no failed migration, no
  table with fewer rows, the row, the login and row-level security still there. Run 2026-12-21 from the public
  `:latest` (2026-12-18) to the private image of 1df907b1: green, 7 tables and every row kept, but both at migration 61,
  so no migration ran in between; the first release with a new migration tries that part. The private `:latest` stops moving at the first
  release: the owner's server and anything else on it move to `:edge` first.
- **A speed check before every release (2026-12-23, #302, the owner's idea):** `tools/performance-check.sh`, run by `tools/release.sh`
  after the upgrade check, only on the Mac: not at night and not in `tools/verify.sh`. The newest release and the new version
  open the same 17 pages in turns, each on its own copy of five years of synthetic data, measured with Gatling (the owner's
  choice of tool). In turns, so that a slow Mac weighs on both. Red: a page that is 5 ms and 25% slower than in the release before,
  or takes more than 150 ms; the owner may take it (`SLOWER_OK=1`). Those limits come from a run of 0.1.0 against itself:
  1 ms difference at most, the slowest page 44 ms. The jars come out of the images and run on the Mac's own kind of processor, as an emulated
  server says nothing about speed. It stops when there was not enough to measure: a table that did not grow to five years, or a page without content.
  First result: main of 2026-12-23 is as fast as 0.1.0 on every page (1 ms at most). It
  does not say how fast the owner's server is, and it does not test many people at once.

### 4. App and server versions must fit together
- An App Store app updates itself; a self-hosted server does not. `GET /api/auth/session` (already the app's first
  call, unauthenticated) gains `server: {version: "0.4.1", api: 3}`. `api` is an integer the backend raises when the
  app needs something new from it. Absent `server` = an old server = `api` 0.
- The app carries `MIN_SERVER_API`. Below it, the app shows one screen: "Je server draait OpenCoach <version>. Deze app
  heeft <minimum> of nieuwer nodig. Werk je server bij." with a link to the update docs, and makes no other calls.
- The REST contract stays additive: a field the newest app release uses is never removed or changed in meaning without
  an `api` raise, and the app keeps reading the old form for one MINOR release. Same rule for the web, which always
  ships with its own server and so never sees a mismatch.
- **Ruling and build (lead, 2026-12-18, BL-005):**
  - The backend always sends `server`, with logins on, off and in demo mode: `version` is `AppVersion.current` (the
    Gradle version, `0.1.0` until the first release; never the build sha, which stays in the feedback issue and on the
    Veiligheid page), `api` is one constant in `web`, `1` now. It is sent before login on purpose: the app must know
    before it asks anything else, and the images are public anyway. The web does not read it.
  - The app carries one pair, `MIN_SERVER = (api, version)`: the lowest `api` it needs and the first server version
    that has it, raised together. It is `(0, "0.1.0")` now, so no server is turned away yet; the screen is built and
    tested with a higher pair. Only a real session answer can turn a server away (the R9 stand-in for a 404 cannot).
  - Below the minimum the app shows the screen of the "cannot reach" frame, in a third form: the words below, a link
    "Hoe je je server bijwerkt" to `deploy/README.md#day-to-day` in the public repo, "Opnieuw proberen", and the same
    "another address" field. It starts no store (they may exist, but load only when ready) and makes no other call.
    Every session check (start, retry, after login, another address, the demo button before its login) goes
    through the same test. An address typed there that is not an address keeps this form and only flags the field.
    A token from a login the server then turned away stays stored for that server: after the update, "Opnieuw
    proberen" lands the person logged in. The app remembers "too old" per address from the last real session answer: a
    later start that cannot reach that server shows this screen again, never the app with its stored token (2026-12-25,
    issue 170).
  - The link is a text link under the body with the external mark. It opens in the system browser for now: the iOS
    shell's checking route drops `safari` routes and `github.com` is not one of its hosts (BL-316 brings the in-app
    Safari, as the app's other outside links). A line under the body tells a person who does not run the server what to do.
  - Words (app only, NL / EN):

    | Key | NL | EN |
    |---|---|---|
    | `serverOld.title` | Werk je server bij | Update your server |
    | `serverOld.body` | Je server draait OpenCoach {version}. Deze app heeft {minimum} of nieuwer nodig. | Your server runs OpenCoach {version}. This app needs {minimum} or newer. |
    | `serverOld.bodyUnknown` | Je server draait een oudere versie van OpenCoach. Deze app heeft {minimum} of nieuwer nodig. | Your server runs an older version of OpenCoach. This app needs {minimum} or newer. |
    | `serverOld.how` | Hoe je je server bijwerkt | How to update your server |
    | `serverOld.notYours` | Beheert iemand anders de server? Vraag het dan aan die persoon. | Does someone else run the server? Then ask them. |

### 5. The demo server
- The stub stack (ADR 0006: synthetic Garmin server, own database, no key) runs on a public HTTPS host (§10 Q2), with
  login on and one demo account. The coach uses the built-in fake model (`FAKE`, no cost, no data leaves); feedback and
  push are off; the database is re-seeded every night so visitors' changes disappear.
- It serves three people: App Review (its address and account go into the review notes), curious users before they
  install a server, and the app's first screen.
- The app's server field starts **empty** with a placeholder (`https://opencoach.example.nl`) and a "Probeer de demo"
  button that fills the demo address and account. `DEFAULT_SERVER_URL` stops being `http://localhost:8080`; simulator
  launch arguments still override it.

#### 5.1 Demo mode: rulings D1-D15 (lead, 2026-12-14; owner answers the same day)
Owner answers: the demo runs on the owner's home server (Nginx Proxy Manager, the homelab nightly updater at 04:00);
the owner adds the DNS record for `demo` at mijn.host; the server announces its account to the app (no password in
the repo or the app); a refused action says "Niet beschikbaar in de demo"; the nightly reset is the backend's own
(D5), not a host script.

Why a demo mode at all (read 2026-12-14): the demo account is the bootstrap ADMIN (`AuthBootstrap.kt:41`), so any
visitor could change its password or end every session; and the outbound guard refuses only link-local addresses
(`OutboundHttp.kt:88,101`), so a calendar feed, a Mealie address or a model link typed by a visitor would make a
server inside the home network call the home network.

- **D1. Switch.** `garmincoach.demo.enabled` (env `OPENCOACH_DEMO_ENABLED`), default `false`. Off = every behaviour
  below is absent; no existing test changes.
- **D2. Start guard.** With demo on, start fails with one fixed message naming the first unmet condition when:
  `garmincoach.auth.enabled` is not `true`; `OPENCOACH_AUTH_USERNAME`/`PASSWORD` are not valid bootstrap values;
  `garmincoach.coach.provider` is not `fake`; a feedback token is set; or the host of `garmincoach.garmin.base-url`
  is `garmin.com` or ends in `.garmin.com`. The demo can therefore never run against real Garmin data, a paid model
  or GitHub.
- **D3. Session block.** `GET /api/auth/session` (unauthenticated) gains `demo: {username, password}` when demo is
  on: the bootstrap values from the environment. Absent (not `null`-valued keys inside) when demo is off; clients
  treat absent and `null` the same. The password is public by design: whoever taps "Probeer de demo" gets it. It
  lives only in the server's `demo.env`, never in the repo, the app or a log line. `AuthProperties.toString` keeps
  hiding it.
- **D4. Refused requests.** With demo on, these answer `403` with the existing problem shape, `code`
  `DEMO_READ_ONLY`, title `Not available in the demo`, before the controller runs (one filter after authentication;
  auth off is impossible by D2):

  | Method | Path | Why |
  |---|---|---|
  | PUT | `/api/auth/password` | locks the next visitor out |
  | POST | `/api/auth/logout-all` | ends every visitor's session, App Review's too |
  | POST, PUT, DELETE | `/api/admin/users`, `/api/admin/users/**` | new accounts, disabled or deleted users |
  | PUT, DELETE | `/api/garmin/key` | the key file |
  | PUT, DELETE | `/api/coach/connection`; POST `/api/coach/connection/models` | an outbound URL and key |
  | PUT | `/api/admin/mealie`; PUT, DELETE `/api/integrations/mealie` | an outbound URL |
  | POST | `/api/integrations/calendar/feeds` | an outbound URL |
  | PUT | `/api/integrations/calendar/devices/**` | a visitor's own calendar into a shared account |
  | POST | `/api/notifications/devices`, `/api/notifications/devices/*/test` | push is off in the demo |
  | POST | `/api/feedback` | feedback is off (D2); also refused if the entry were shown |
  | PUT | `/api/functions/**` (`OnboardingController.kt:60,77`) | turns parts of the app off for every visitor (D15) |
  | DELETE | `/api/energy` (exactly; `EnergyController.kt:111`) | erases the energy data until the reset (D15) |

  Everything else stays writable (food, journal, check-ins, weight, workouts, plans, coach chat with the fake model,
  logout of one's own session): that is what visitors try. `POST /api/coach/connection/estimate` stays (pure
  computation, `CoachController.kt:155`). Visitors' entries are visible to the next visitor until the reset: the
  login notice (D11) says so.
- **D5. Nightly reset = wipe at start + a planned restart.** With demo on: (a) at every start, before the first
  migrate, Flyway cleans the schema (clean is enabled ONLY in demo mode, on the owner Flyway DataSource of
  `UserScopeConfiguration`) and then migrates; one WARN line `Demo mode: the database was wiped and is built again
  (ADR 0044 §5.1)`. The `garmincoach_app` role survives clean and V13/afterMigrate re-create it idempotently
  (`V13__multi_user.sql:169-176`). Bootstrap then creates the demo account with onboarding done (ADR 0033 §2.1), and
  the startup sync fills it from the stub. (b) `garmincoach.demo.restart-cron` (default `0 30 4 * * *`, zone
  `garmincoach.sync.zone` as the other crons, e.g. `SyncScheduler.kt:232`) closes the Spring context and exits the
  JVM with status 0; compose `restart: always` starts it again, which is (a). 04:30 is after the homelab updater's
  04:00 run. The exit goes through a small port (an injected exit function) so tests never exit the JVM.
- **D6. Throttle.** With demo on, the per-username login limit (`LoginThrottle.kt:21`) is not applied: the password
  is public, so the limit only lets anyone lock the demo for an hour with 10 wrong tries. The per-IP limit stays.
- **D7. Limits for a shared account.** The demo compose raises the per-user daily caps (coach chat
  `OPENCOACH_COACH_DAILYCHATLIMIT`, food estimates `OPENCOACH_FOOD_DAILYESTIMATELIMIT`) within their validated
  ranges; the backend builder lists every other per-user cap a shared account could exhaust in its hand-back.
- **D8. Images.** CI publishes the stub as `ghcr.io/<owner>/opencoach-stub` (`:latest`, `:<sha>`; `:edge` too since 2026-12-21, §3) next to the backend
  (from the stub distribution the `verify` job built, as the backend jar; no second Gradle run in publish). The name
  avoids "Garmin" (ADR 0039 §1).
- **D9. Deploy.** `deploy/demo/compose.yml` (project `opencoach-demo`): stub, Postgres (own volume), backend, frontend;
  only the frontend is published (host port `30235`; the app reaches `/api/*` through the frontend, as on a
  self-hosted server); memory limits per service so the home server is never in danger; `restart: always` on the
  backend (D5). `deploy/demo/demo.env.example` holds the only owner inputs: `DEMO_PASSWORD` (12+ characters) and the
  host. Username `demo`. Zone `Europe/Amsterdam`. The homelab repo pins the images by digest like the owner's own
  stack; the owner adds the NPM proxy host `demo.opencoach.nl` → `30235` with Let's Encrypt and the DNS record at
  mijn.host.
- **D10. App server field.** `DEFAULT_SERVER_URL` becomes `""` (not configured). With no server stored, the app opens
  on the login screen without a network call; the server field is empty with the placeholder
  `https://opencoach.example.nl`. A stored address (existing installs) and the `-serverUrl` launch argument win as
  today. Logging in with an empty server field shows `server.empty` (§5.2), not the existing EMPTY text, which names
  only the username and password (D16, app review 2026-12-14).
- **D11. "Probeer de demo".** The app's login screen has a secondary button "Probeer de demo" below the Primary, with
  one subline. A tap sets the server to `DEMO_SERVER_URL = "https://demo.opencoach.nl"` (a constant; not a secret),
  reads `GET /api/auth/session` there and logs in with its `demo` block; the fields show the demo address and
  username. No `demo` block or no answer: `demo.unreachable` replaces the subline UNDER the demo button (same result-line
  form, no retry verb: the button is the retry), so nothing above the finger moves; the fields keep what the person
  typed. Busy and its spoken state belong to the button that was tapped; the other only ignores taps (design review
  2026-12-14, both clients; on the web the demo button uses `aria-disabled`, never `disabled`).
  D17 (code review 2026-12-14): (a) every failed demo attempt (no block, no answer, or the login itself failing)
  restores the previous server and shows `demo.unreachable`; (b) the app's store owns the busy guard of BOTH buttons
  (set synchronously before any launch) and the address the field shows after a failure, so credentials typed for one
  server can never be sent to the other, whatever the tap order or timing; (c) a server field holding a new address is
  checked (its session) before the empty-credentials check: a server without logins opens with empty fields, and
  only a server that wants a login gives EMPTY (`server.empty` when the field itself is empty). (d) (re-review
  2026-12-15) Every action that starts a server call (Inloggen, "Opnieuw proberen", the demo) goes through that one
  synchronous guard, and a demo attempt that another action supersedes still leaves the field and the settings on the
  same server. A failed demo also puts back the username the person typed (the password is never touched) and leaves
  the line above the Primary exactly as it was before the tap, error and retry verb included (the verb ignores taps
  while the demo runs), so nothing above the finger moves during or after the attempt; both clients. The web login page shows, only when its own session answer has a `demo` block, `demo.note` and the
  same button, which logs in with that block. On the web, too, every failed demo attempt (no block, no answer, 401,
  429, a network error) shows `demo.unreachable` under the demo button, never a login error; the web auth words carry
  it from §5.2. (e) (2026-12-25, issue 133) When the session check of a typed login cannot reach the server, the field
  keeps the address the person typed, stored, and "Opnieuw proberen" tries that one: the old address would quietly undo
  what was typed. `useServer` and `serverChanged` have no busy guard of their own: their screens never show while a
  login is busy.
- **D12. Refusal words.** Both clients map `DEMO_READ_ONLY` to `demo.readOnly` in the error slot each refused flow
  already has (a toast or inline line; no new layout). A request the app sends without a tap (device calendars)
  that gets `DEMO_READ_ONLY` stays silent.
- **D13. Not in this batch.** Rich seeds (journal, body log, coach history from `tools/stub/*.sql`), the version
  block of §4, a demo banner after login, and hiding refused entries: later, if testing asks for them. Accepted
  until the reset (review 2026-12-14): a visitor can fill the fixed caps (200 own products, 5 energy categories,
  5 strength pins) and turn the coach off in its profile; the next visitor can switch it back on.
- **D15. One switch, more refusals** (review 2026-12-14). Every demo behaviour reads the typed
  `DemoProperties.enabled`, never a string-matching `@ConditionalOnProperty` (`agent-os/standards/global/secrets.md`):
  `OPENCOACH_DEMO_ENABLED=1`, `yes` or `on` must give the whole demo mode (guard, refusals, wipe, restart) or none of
  it. D4 gains the two rows marked D15. The reset also needs scheduling and Flyway on: the demo compose passes only
  an allowlist of backend environment keys (`DemoComposeTest`), so a key such as `GARMINCOACH_SCHEDULING_ENABLED` or
  `SPRING_FLYWAY_ENABLED` cannot reach the demo backend unnoticed. *Since 2026-12-17 (ADR 0046 §1.4) the guard (D2) and
  the wipe (D5a) run in the image's database step, before the server at every start; the image then sets
  `SPRING_FLYWAY_ENABLED=false` for the server alone.*
- **D14. App Review note** (App Store Connect › App Review Information, not the repo): "OpenCoach is a client for a
  server the user runs. To review without a server, tap *Probeer de demo* on the first screen, or enter server
  https://demo.opencoach.nl, username demo and the password in the Sign-in fields above. The demo uses made-up
  data and is reset every night." The password goes only into App Store Connect's sign-in fields and the owner's
  password manager.

#### 5.2 Words (demo)
| key | NL | EN |
|---|---|---|
| demo.try | Probeer de demo | Try the demo |
| demo.sub | Gedeeld account, verzonnen gegevens, elke nacht gewist. | Shared account, made-up data, wiped every night. |
| demo.note | Dit is de demo. Iedereen deelt dit account en alles wordt elke nacht gewist. Vul niets persoonlijks in. | This is the demo. Everyone shares this account and everything is wiped every night. Don't enter anything personal. |
| demo.readOnly | Niet beschikbaar in de demo. | Not available in the demo. |
| demo.unreachable | De demo is nu niet bereikbaar. Probeer het later opnieuw. | The demo can't be reached right now. Try again later. |
| server.placeholder | https://opencoach.example.nl | https://opencoach.example.nl |
| server.empty | Vul het adres van je server in. | Enter your server's address. |

The auth dictionaries of both clients are hand-written (no generated block), so `tools/words.mjs` does not apply;
each client adds these rows to its auth words and a test pins every string exactly as in this table.

### 6. Push through Apple (APNs) with a relay
**Replaced by ADR 0050 (2026-12-23)** where the two differ: the relay speaks Web Push, so there is no device kind, no `ApnsPushSender` and no
registration of servers. The first plan stays below as it was.

- Sending through APNs needs the app maker's key, which cannot live in every self-hosted server. The project runs a
  small **push relay** that holds the APNs key (token auth, `.p8`) and forwards to APNs with topic
  `com.limitlessrange.opencoach`.
- **End-to-end encrypted payload.** At registration the app makes a key pair (private key in the Keychain, shared
  with a Notification Service Extension) and sends its server `{kind: APNS, token, publicKey}` (ADR 0031's devices
  endpoint, one more kind). The server encrypts the notification text; the relay sends APNs a generic alert
  ("OpenCoach") with `mutable-content: 1` and the ciphertext; the extension decrypts and shows the real text. The relay
  sees a device token and ciphertext, never content. ADR 0031 §5 still limits what any payload may say.
- The server side is an `ApnsPushSender` behind the existing `PushSender` port; settings, caps, quiet hours and the
  ledger are unchanged. Config: the relay URL (default: the project's relay), or a self-hoster's own APNs key for an
  app they built themselves.
- **Abuse:** a server registers with the relay on first use and gets an instance secret; the relay rate-limits per
  instance and per device token and only sends to its own topic. A token is useless without the app on that phone.
- The relay is its own small service in this repo (module and image of its own), deployed next to the demo server.
  When it is down, pushes are held and retried as ADR 0031 already does.
- The extension is a new target with bundle ID `com.limitlessrange.opencoach.notifications`.

### 7. Reaching your server from outside
The app keeps ATS as it is: plain HTTP only on the local network. Outside the home network the server needs HTTPS.
The self-host docs get one section with three routes: a reverse proxy with Let's Encrypt (Caddy or Nginx Proxy
Manager), Tailscale (no open port), or local network only. The Host/Origin filter (ADR 0002 §6) and
`OPENCOACH_SECURITY_ALLOWEDHOSTS` are explained there.
- **Built 2026-12-21 (#35):** `deploy/README.md` "Three ways to reach your server". No setting changed: "local network
  only" is the app over plain HTTP to the backend port (`OPENCOACH_BACKEND_BIND` + `EXTRA_HOST`); the web app needs
  HTTPS (its cookie is `Secure`, the allowed origin is `https://<PUBLIC_HOST>`) and is not offered over plain HTTP.
  Tested on the published `:latest` images (`deploy/compose.yml`, own project name, amd64 emulation): the app's login
  over the LAN backend port 200, from a host not in the list 403; the web's login over plain HTTP 403 (origin), its
  cookie `Secure`; Caddy (`tls internal`, in Docker on the compose network) login 204, session read, page 200, a 3 MB
  body past the proxy; the frontend port as Tailscale Serve calls it, with `Host` the `ts.net` name or `127.0.0.1`,
  204 both, another name 403. Not run: Tailscale itself and a Let's Encrypt certificate (both need a real name).

### 8. What Apple and the law ask
- A privacy policy page (public URL): the app sends data only to the server the user chose; the project receives a
  push token and ciphertext (relay) and nothing else; the coach's model is the self-hoster's choice (ADR 0039 §3).
- App Store privacy labels to match; review notes with the demo address and account; age rating; screenshots from the
  demo data only.
- In the app and the listing: OpenCoach gives no medical advice (pain, ADR 0016; energy balance, ADR 0034). "Works
  with Garmin Connect" is the only Garmin wording (ADR 0039 §1).
- `ITSAppUsesNonExemptEncryption` stays `false` (HTTPS and the payload encryption use Apple's standard crypto); checked
  again when the extension ships.

### 9. Phases
- **B0, closed beta:** people the owner invites (§10 Q4), by e-mail through a TestFlight tester group. Internal
  testers must be App Store Connect users of the owner's team (up to 100, no review); invited people outside the team
  are an external group (up to 10,000; the first build of a version gets a short Beta App Review). Needs: the App ID and App Store
  Connect app, signing with the paid team, version and build numbers, archive and upload, the move from the
  old-bundle-ID app (server address and login once more).
- **B1, public beta:** a TestFlight public link and server releases `0.x`. Needs: §3 releases (tags, image tags,
  changelog, upgrade check), §4 version check, §5 demo server and the empty server field, §7 docs, §8 privacy page and
  the one-time beta review.
- **B2, Apple push:** §6 relay, `ApnsPushSender`, the extension, the device kind. Web Push keeps working throughout.
- **Live:** only after testing; the beta is expected to run for a while (owner answer 7). What live means (the App
  Store listing, server 1.0, or both) is decided then, in an amendment to this ADR. Whatever it is, it needs: B0 to B2
  done, a quiet period without data loss or a broken upgrade, and the App Store review.
Each phase is a normal batch: brief, review, retro (`agent-os/standards/process/`).

### 10. Open questions for the owner
- **Q1.** Answered (owner answer 7): decided after the beta.
- **Q2.** Answered (owner, 2026-12-14): `opencoach.nl` is registered. `opencoach.nl` holds the site and privacy page
  (also the App Store support and privacy URLs), `demo.opencoach.nl` the demo server, `push.opencoach.nl` the relay.
- **Q3.** Answered (owner, 2026-12-14): "eigen server blijft in de beta snel en veel releasen": the owner's server
  follows `:edge` (main) during the beta (§3).
- **Q4.** Answered (owner, 2026-12-14): "ik nodig mensen uit": the owner invites testers by e-mail (§9 B0); the
  public link comes with B1.

## Amendment 2026-12-15: the public site (§8, §10 Q2)
Owner answers 2026-12-14 (lead's questions): Dutch and English; hosted on the home server; a top-level `site/`;
support through GitHub issues only. Owner pick 2026-12-15: direction C "Dag en nacht" of three
(`docs/design/site/directions/`).
- **What:** `site/`, plain static HTML and one CSS file, no framework, no build step, no JavaScript and no external
  request (the font is self-hosted). NL at `/`, EN at `/en/`; privacy at `/privacy/` and `/en/privacy/`, each the
  matching half of `PRIVACY.md` word for word (`PRIVACY.md` stays the source; both change in one commit).
- **Images:** only from the stub fixtures (ADR 0006), rendered by `SiteShotsSnapshotTest` (mobile JVM snapshots).
- **Hosting:** image `opencoach-site` (nginx without root, `site/nginx.conf`: a CSP that allows only the
  site's own CSS, font and images), published by `.github/workflows/site.yml` on main under the repo owner's registry.
  The owner's home server runs the private repo's image behind a Cloudflare tunnel, which holds TLS; the router has no
  open ports and the home address stays out of public DNS. The nightly updater follows `:latest`. When the home server is down, so is the site: accepted (the same holds for the demo
  server; nothing of anyone's data depends on it).
- **Amends §1:** the project now hosts three things. The site holds no one's data: no forms, cookies or analytics, and
  no visitor log of our own (`access_log off`). Cloudflare, in front of the site and the demo, does see visitors' IP
  addresses; `PRIVACY.md` says so (owner, 2026-12-15).
- **Wording:** the site never claims more than `PRIVACY.md`. The app talks only to the chosen server; the page says that
  an online coach model receives questions and data (ADR 0039 §3).
- **Beta:** the site links the public TestFlight link the owner opened on 2026-12-15 (amends §9 and §10 Q4: the link
  exists before the rest of B1; releases, the version check and the self-host docs stay open in B1). The page says that
  a tester needs a server or the demo.
- **Order:** the demo server goes live before the site, which links to it.
- **URLs for App Store Connect:** support `https://opencoach.nl/` (its footer links GitHub issues), privacy
  `https://opencoach.nl/privacy/`.
- **Not decided here:** the DNS records (at Cloudflare since 2026-12-15) and going live are the owner's step
  (`site/README.md` "Deploy").

## Consequences
- Main is no longer production for anyone but (maybe) the owner; a fix reaches testers only through a release.
- Two small public services (demo, relay) to keep running; their outage never touches anyone's data.
- The REST contract becomes a public promise to app versions in the wild; `api` raises are deliberate.
- Uploading a build is a manual, heavy step on the owner's Mac per release.
