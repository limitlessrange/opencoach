# ADR 0044: Beta, then launch (the app on TestFlight and the App Store, the server as releases)

Status: proposed (lead, 2026-12-14; owner answers 2026-12-14 inline, §10 all answered)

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
- CI publishes `:latest` and `:<sha>` on every push to main (`.github/workflows/{backend,frontend}.yml`); servers follow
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
  `CLAUDE.md`), CI green, the stub stack smoke test, and an **upgrade check**: the previous release's stub database,
  upgraded by the new image, starts healthy (Flyway forward only; never edit an applied migration, as today). The tag
  goes to the public repo with the matching `git archive` commit, plus a GitHub Release with plain-words notes
  (what changed, whether the server must be updated first).
- **Image tags:** main keeps publishing `:<sha>` and gets `:edge`; a release tag publishes `:X.Y.Z`, `:X.Y` and
  `:latest`. So `:latest` means "newest release" from the first release on, which is what a self-hoster expects.
  `deploy/compose.yml` keeps defaulting to `:latest`. The owner's own server follows `:edge` during the beta (§10 Q3):
  `BACKEND_TAG=edge` and `FRONTEND_TAG=edge` in its `backend.env`, set **before** the first release tag, or it would
  silently drop back from main to the newest release.
- **TestFlight:** every release gets an upload with the same version. Builds between releases may go to the internal
  group only.
- **Changelog:** `CHANGELOG.md` in the repo, written per release from the merged work (no names, as the public check
  requires).

### 4. App and server versions must fit together
- An App Store app updates itself; a self-hosted server does not. `GET /api/auth/session` (already the app's first
  call, unauthenticated) gains `server: {version: "0.4.1", api: 3}`. `api` is an integer the backend raises when the
  app needs something new from it. Absent `server` = an old server = `api` 0.
- The app carries `MIN_SERVER_API`. Below it, the app shows one screen: "Je server draait OpenCoach <version>. Deze app
  heeft <minimum> of nieuwer nodig. Werk je server bij." with a link to the update docs, and makes no other calls.
- The REST contract stays additive: a field the newest app release uses is never removed or changed in meaning without
  an `api` raise, and the app keeps reading the old form for one MINOR release. Same rule for the web, which always
  ships with its own server and so never sees a mismatch.

### 5. The demo server
- The stub stack (ADR 0006: synthetic Garmin server, own database, no key) runs on a public HTTPS host (§10 Q2), with
  login on and one demo account. The coach uses the built-in fake model (`FAKE`, no cost, no data leaves); feedback and
  push are off; the database is re-seeded every night so visitors' changes disappear.
- It serves three people: App Review (its address and account go into the review notes), curious users before they
  install a server, and the app's first screen.
- The app's server field starts **empty** with a placeholder (`https://opencoach.example.nl`) and a "Probeer de demo"
  button that fills the demo address and account. `DEFAULT_SERVER_URL` stops being `http://localhost:8080`; simulator
  launch arguments still override it.

### 6. Push through Apple (APNs) with a relay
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
The self-host docs get one section with three tested routes: a reverse proxy with Let's Encrypt (Caddy or Nginx Proxy
Manager), Tailscale (no open port), or local network only. The Host/Origin filter (ADR 0002 §6) and
`OPENCOACH_SECURITY_ALLOWEDHOSTS` are explained there.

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

## Consequences
- Main is no longer production for anyone but (maybe) the owner; a fix reaches testers only through a release.
- Two small public services (demo, relay) to keep running; their outage never touches anyone's data.
- The REST contract becomes a public promise to app versions in the wild; `api` raises are deliberate.
- Uploading a build is a manual, heavy step on the owner's Mac per release.
