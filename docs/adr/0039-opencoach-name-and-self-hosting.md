# ADR 0039: The product is called OpenCoach, and anyone can run their own stack

Status: accepted (owner, 2026-12-08: name yes, AGPL-3.0, public docs cleaned not omitted, start now). ADR 0052 ends
the two repos of §4.3, from its switch on.

## Context
The owner (2026-12-08) noted that the project was named GarminCoach because it started by showing Garmin data, but
with more people testing it has become a personal trainer and coach, so it may need another name. After a name check
the owner proposed OpenCoach and asked that people can run the stack themselves.

Why the old name no longer fits:
- **The product outgrew it.** The mission's USP is what Garmin does not do (personal cause and effect, the check-in,
  the coach). Energie (ADR 0034), the no-Garmin onboarding (ADR 0033: manual weight and workouts) and the coach hub
  (ADR 0025) all work without a Garmin.
- **Trademark.** Garmin's brand guidelines do not allow third-party products to carry "Garmin" in their name. "Works
  with Garmin Connect" in a description is the accepted form.

Why self-hosting fits what is already there:
- **Garmin's Personal API terms** (`agent-os/product/garmin-api-research.md`): the key may be used only by its owner,
  with tools they build or run for their own use; not sold, not shared, "not intended for commercial applications
  serving multiple end users". The research already concluded: "each person runs their own GarminCoach with their own
  key". A self-hosted open-source project is the shape these terms ask for; a hosted service is not.
- `deploy/` already runs published ghcr images with Docker Compose (ADRs 0017, 0018).
- The coach model sits behind a neutral port with an OpenAI-compatible adapter (`OpenAiCompatibleLanguageModel`), so a
  self-hoster can point it at their own Gemini key, another provider, or a local model (Ollama, LM Studio).
- The app already has a server address setting (`AppSettings.serverUrl`).

Name check (2026-12-08, App Store + GitHub + web; no trademark register searched):
- App Store: no app named OpenCoach. Nearest: OpenAthlete (open-source training planner, AGPLv3, self-hosted).
- GitHub: about ten small repos named OpenCoach (0 to 5 stars), none established. Closest in pitch:
  `scandinavianswimmer/opencoach` ("free, self-hosted software for independent fitness coaches"): a coach-manages-
  clients tool, a different audience. The GitHub user `opencoach` and the domain `opencoach.ai` are taken.
- Rejected names: Morrow (MORROW is a wearable-data health app in the same category), Tuned ("Tuning: HRV Tracker &
  Recovery"), Echo (generic), Ritme and Lijf (existing Dutch apps in or near the category). Vonk was free but
  Dutch-only.

## Decision

### 1. Name
- The product is **OpenCoach**: one word, capital O and C. Dutch and English copy use the same name.
- Descriptions say what it connects to in the allowed form: "Works with Garmin Connect" (never "Garmin" in a name,
  logo or icon).
- The GitHub home is an org or repo that is free at the time (e.g. `opencoach-app/opencoach`); picked by the owner
  when the public repo is created (§4).

### 2. What is renamed, and what stays
Renamed (people see it):
- The app's display name (`CFBundleDisplayName`; `PRODUCT_NAME` and the Xcode project followed on 2026-12-15, see
  the amendment below), the PWA manifest name, web `<title>`s, the login
  page, Over/About, coach and onboarding copy, push and e-mail texts, README, `agent-os/product/mission.md`.
- The ghcr image names become `opencoach-backend` / `opencoach-frontend`. CI publishes **both** the old and new names
  until the owner's server compose (`deploy/compose.yml`) points at the new ones; then the old names stop.

Stays (nobody outside the code sees it, and renaming costs churn in every module, the deploy and the phones):
- `PRODUCT_NAME` and the Xcode target, scheme and folder names (`GarminCoach`, `GarminCoachKit`).
  **Amended (owner, 2026-12-15):** these become `OpenCoach` and `OpenCoachKit` (project, targets, schemes,
  `PRODUCT_NAME`, the folder `iosApp/OpenCoach`, `OpenCoachApp.swift`): the archive and the .app carried the old name.
  The bundle ID, the keychain service and the stored settings do not change, so an installed app updates in place.
- The iOS bundle ID `dev.garmincoach.app`: a new bundle ID is a new app on the owner's and testers' iPhones (reinstall,
  local data and keychain sign-in gone).
  **Amended (owner, 2026-12-14):** the bundle ID becomes `com.limitlessrange.opencoach`. The app goes to TestFlight and
  the App Store (paid Apple Developer account, launch plan), and a bundle ID is fixed forever after the first App Store
  Connect upload, so this was the last cheap moment; "garmincoach" would also have stayed in a public app's identity.
  Cost: the owner's and testers' phones install it as a new app (server address and login once more; the data is on
  the server). The keychain service string `dev.garmincoach.app.session` stays: it is a storage key inside the app.
- The Kotlin packages `dev.garmincoach.*`, the Gradle module names, the database name, the Flyway history, the
  `app://garmincoach` origin.
  **Amended (owner, 2026-12-15; BL-195):** the packages become `dev.opencoach.*`, with the classes (`OpenCoachApi`,
  `OpenCoachApplication`), the Gradle group, comments, the agent files and current docs. What stays is what data or a
  running install hangs on: database name and roles, `garmincoach.user_id`, applied Flyway files, compose project and
  volumes, the key path in the container, the keychain service and browser/app storage keys, the config keys and the
  `GARMINCOACH_*` fallback, `app://garmincoach`, the REST value `GARMINCOACH`; also the Gradle project and jar names
  and the LaunchAgent label of `tools/run-local.sh`. A server that sets a log level by package
  (`LOGGING_LEVEL_DEV_GARMINCOACH`) uses `LOGGING_LEVEL_DEV_OPENCOACH` from now on. Dated records (retros, specs,
  proposals, design and test reports, the phase 2 rulings) keep the old paths: read `dev/garmincoach` there as `dev/opencoach`.
- The `garmincoach.*` config keys and `GARMINCOACH_*` env vars, **until** §4 step 7: before the public release the
  backend accepts `OPENCOACH_*` as the documented names and keeps reading `GARMINCOACH_*` as a fallback (one WARN line
  at start when an old name is used), so the owner's server keeps working unchanged.

### 3. Self-hosting is a supported way to run OpenCoach
- **One instance per person or household.** Every user brings their own Garmin key (ADR 0002) or uses OpenCoach
  without Garmin (ADR 0033). An instance stays invite-only with per-user data (ADRs 0018, 0019); there is no sign-up
  and no shared key, and the project offers no hosted service (Garmin terms, not commercial).
- **The coach model is the self-hoster's choice.** Any OpenAI-compatible endpoint plus key, configured by env; the
  owner's own model key is never shipped, defaulted or documented. With no model configured, the coach features
  are off and say so (the same quiet-off pattern as feedback, ADR 0032 §4). Docs name a local model as an option and
  warn that a hosted model receives the user's health data (and that Garmin is tightening rules on passing its data to
  unapproved services: the self-hoster decides).
- **Everything owner-specific becomes configuration with an empty default:** the feedback repo
  (`GARMINCOACH_FEEDBACK_GITHUB_REPO`, today defaulted to the owner's repo in `deploy/compose.yml`), the public host,
  the sync zone default, Mealie and food contact settings. No instance reports anything to the project.
- **The iPhone app.** It is signed with a free personal team (ADR 0031: 7-day profiles), so there is no App Store build
  for others. Self-hosters use the PWA (Web Push works there, ADR 0031) or build the app themselves from `mobile/`
  with their own team; the README says how. The server address setting is the only thing the app needs.
- **Garmin's API spec is not republished** until its terms are checked (§4 step 2).

### 4. Before the repo goes public (checklist, in order)
1. **Licence: AGPL-3.0** (proposed): anyone may run and change it, and whoever runs a changed version for others must
   share their changes; it keeps forks open, as OpenAthlete does. MIT is the alternative (anyone may do anything).
   Owner decides.
2. **Garmin spec.** Check the Garmin developer/Personal API terms on redistributing
   `backend/garmin-client/src/main/openapi/garmin-personal-api.json` and `docs/garmin/personal-api-schemas.txt`. If not
   allowed: the build downloads the spec from Garmin (pinned by checksum; the deviations patch stays in the repo, it is
   our own work) and the flattened schema file is generated, not committed.
3. **A fresh public history.** The private history (1,590+ commits) holds retros, ADR quotes and memory-derived notes
   naming family members, the owner's server, work context and test users. The public repo starts from **one squashed
   commit** of a cleaned tree; the private repo stays the working repo until the owner decides otherwise. Nothing is
   rewritten in the private repo.
4. **Clean the tree** before that commit: owner names and quotes in ADRs/retros/design docs are neutralised or those
   folders are left out of the public tree (owner chooses per folder); no `.env`, keys, hostnames, IPs, Apple team IDs
   or screenshots with real data; fixtures are synthetic (the stub's data is, ADR 0006; check the WireMock fixtures).
   A secret scan (e.g. gitleaks) runs over the tree and gates the public CI.
5. **Self-host docs:** `README` quick start with `docker compose` (stub profile to try it with no key, ADR 0006),
   `deploy/README.md` generalised, a `server.env.example` with only neutral defaults, how to add the coach model,
   backups, updates.
6. **Owner-specific defaults out** (§3) and the feedback form off unless configured.
7. **`OPENCOACH_*` env names** with the `GARMINCOACH_*` fallback (§2).
8. `CONTRIBUTING`, `SECURITY.md` (how to report a vulnerability), issue templates. The `/api` Host/Origin/JSON filter
   (ADR 0002 §6) and the key-handling rules stay as they are.

### 5. Phases
- **Phase 1 (now, small):** §2 visible rename on web, app and docs; ghcr images published under both names.
- **Phase 2:** §3 configuration work and §4 steps 5 to 7, in the private repo.
- **Phase 3:** §4 steps 1 to 4 and 8, then the public repo. Each phase is a normal batch with brief, review and retro.

## Consequences
- Testers see one name that matches what the app does; Garmin is "a source", not the identity.
- Self-hosting turns the Garmin terms from a limit into the model: no hosted service, no shared keys, no business
  program needed.
- Two names live side by side: since 2026-12-15 only in names tied to data or a running install (§2), no longer in the
  packages. CLAUDE.md lists them so agents do not "fix" them.
- Supporting strangers' installs is new work (issues, upgrades that must never break a stranger's database: Flyway
  already requires that).
- The name is generic: search results and a matching domain or GitHub user are not ours.

## Owner answers (2026-12-08, binding)
1. Name: **OpenCoach**, yes.
2. Licence: **AGPL-3.0**.
3. ADRs, retros and design docs go into the public repo **cleaned** (§4.4), not left out.
4. Timing: **now**. This batch goes ahead of the backlog rule (B8 to B22 first). Making the public repo itself
   (§4 Phase 3, the last step) is outward-facing and is confirmed with the owner right before it happens.
