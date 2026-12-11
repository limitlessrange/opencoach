# Onboarding for new users: design brief (2026-12-05)

Owner's request (paraphrased): an onboarding for new users, nicely interactive, where functions can be switched on or
off. A team of UI/UX specialists looks at examples from other apps or sites and comes with a proposal.

This is a PROPOSAL round. No production code, no ADR edits, no REST/schema changes. Output is design documents and
static mockups under `docs/design/onboarding/` only.

## What we need to know at the end

1. What a new GarminCoach user goes through, step by step, from the invite link to a useful first Vandaag/Coach,
   on the iPhone/iPad app and on the web (same steps, same words; see "App settings parity" below).
2. Which features can be switched on or off during onboarding, what the default is, and what "off" means for the
   rest of the product (tab hidden? coach stays silent about it? data still synced?). Base the list on the features
   that really exist (verify in the code, cite `file:line`).
3. How it feels "mooi interactief": the interactions, motion, preview of what a feature gives you, skip/back,
   progress, how it handles a user without data yet (new Garmin key, first sync still running).
4. How a user changes those choices later (Instellingen, in the app, never "go to the web").
5. What it asks of the backend at a high level (per-user feature flags? reuse of existing settings?), so the
   architect can write an ADR afterwards. Name it, don't design the schema.
6. Draft Dutch words for every screen (plain words, no internal codes; follow `docs/design/glossary-nl.md`).
7. Open questions the owner must decide, each with a recommended answer.

## Facts to start from (verify, don't trust blindly)

- Product: `agent-os/product/mission.md`, `roadmap.md`. Users are invite-only, each with their own Garmin key
  (ADRs 0002, 0018, 0019). The key is entered through `PUT /api/garmin/key` (ADR 0002); the first sync takes time.
- Information architecture: ADR 0024 (app redesign: tabs Coach, Vandaag, Eten, Week, Verloop), ADR 0025 (coach as
  hub), ADR 0027 (daily coach note), ADR 0021 (week planner, calendar, fixed sessions), ADR 0022 (food log and
  adaptive calorie target), ADR 0015 (strength progression), ADR 0016 (pain-aware coach), ADR 0023 (device
  calendars), ADR 0032 (feedback to GitHub), notifications (`docs/design/v4/notifications.md`).
- Existing settings: web `frontend/src` (Instellingen pages), app `mobile/shared/.../state/SettingsForms.kt`,
  `mobile/shared/.../api/SettingsDto.kt`, backend settings endpoints. Some "features" may already have a setting
  (e.g. Mealie, calendar, notifications, food goal); find them.
- Design system and decisions: `docs/design/v4/decisions.md`, `docs/design/v4/system.md`, `docs/design/system.md`,
  `docs/design/glossary-nl.md`, `agent-os/standards/frontend/design-anti-patterns.md`. Earlier inspiration notes:
  `docs/design/inspiration.md`.
- App settings parity (owner rule): every setting must be editable in the app; never send the user to the browser.

## Rules

- Synthetic data only in mockups. Never open `~/.config/garmin/connect-personal-api-key`, never call the real Garmin
  API, never use the owner's real data.
- Research other apps/sites with web search and fetches; cite each example with a URL and what exactly it shows.
  Prefer primary sources (the app's own pages, App Store screenshots, well-known pattern libraries such as
  Mobbin/Page Flows/UX write-ups) and say when you only saw a description, not the screen.
- Write in English for the documents; UI words in Dutch.
- Do not run Gradle or npm builds (other sessions may build in parallel). `node tools/screenshot.mjs` on a static
  HTML file is fine; stop anything you start.
- Only write inside `docs/design/onboarding/`. Do not commit; the lead commits.
