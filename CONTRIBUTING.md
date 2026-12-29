# Contributing to OpenCoach

Thanks for helping. Issues and pull requests are welcome.

## Start without a Garmin key

The synthetic stack runs the whole app on obviously fake data (ADR 0006); no key, no account:
```bash
docker compose --profile stub up -d --build garmin-stub postgres-stub backend-stub frontend-stub
open http://127.0.0.1:13001
```
For development outside Docker, the README lists the commands per part (backend, web, app).

## Ground rules

- **Never commit** a Garmin key, a model key, a token, a `.env` file, real Garmin data, or a screenshot of real data.
  Use the stub or the fixtures. CI runs a secret scan on every push and pull request.
- **Garmin's API is read-only and one key per person.** No write calls to Garmin, no shared keys, no sign-up, no
  commercial use (Garmin's Personal API terms).
- **Garmin data types are generated** from Garmin's spec (ADR 0003); never hand-write or edit one. The spec is not in
  this repo: the first build fetches it from Garmin's public developer docs and checks it against the pin
  `backend/garmin-client/src/main/openapi/garmin-personal-api.sha256` (so that build needs internet access; later
  builds reuse it). A field-name list is then in `backend/garmin-client/build/garmin/personal-api-schemas.txt`
  (`./gradlew :garmin-client:flattenGarminSpec`). When Garmin's real
  responses differ from the spec, add an entry to `garmin/spec-deviations.md` and the patch only for a case you
  actually observed.
- **Module boundaries** (hexagonal, CLAUDE.md "Layout"): `core` and `garmin-client` never depend on Spring, JDBC or
  each other; the web layer exposes its own response types.
- **Schema changes** are a new Flyway file `V<n>__<description>.sql`; never edit an applied migration.
- **Time** goes through an injected `java.time.Clock`.
- Architecture decisions live in `docs/adr/`. A change that needs a new decision starts with an issue.

## Tests

Every change comes with tests, named by behaviour, and the full suite must pass:
```bash
cd backend && ./gradlew build             # needs Docker (Testcontainers)
cd frontend && npm ci && npm run lint && npm run typecheck && npm test && npm run build
cd mobile && ./gradlew build              # the iPhone/iPad app; iOS targets need a Mac with Xcode
```
Never disable a test or lower `allWarningsAsErrors` to get green.

## Pull requests

- Keep a pull request to one change; describe what and why, and how you tested it.
- By contributing you agree that your contribution is licensed under the AGPL-3.0, the licence of this project
  (inbound = outbound; no CLA).
- An accepted pull request is merged into `main` with your commits as they are, after the full checks on the maintainer's machine.
  `main` is the version that is worked on; releases are the tags `vX.Y.Z` (see [CHANGELOG.md](CHANGELOG.md)).
- Everything here is public and stays so, also in a commit that a later one repairs. So look at what you add before you push.

## Security

Report vulnerabilities privately, see [SECURITY.md](SECURITY.md).
