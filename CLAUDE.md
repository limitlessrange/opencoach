# OpenCoach (formerly GarminCoach)

Personal training coach on top of the Garmin Connect **Personal API** (read-only, pull-only, one key per
person), self-hostable (ADR 0039). The product is **OpenCoach**, in text and in code (packages `dev.opencoach.*`
since 2026-12-15). `garmincoach` stays only where data or a running install hangs on it: config keys, the DB, its roles
and `garmincoach.user_id`, applied migrations, compose project and volumes, the key path, the jar and Gradle project
names, `app://garmincoach`, storage keys (the keychain service `dev.garmincoach.app.session`: renaming it signs everyone
out), REST value `GARMINCOACH` (ADR 0039 §2): do not "fix" those. The iOS bundle ID is `com.limitlessrange.opencoach` (owner, 2026-12-14; fixed forever once uploaded to App Store Connect). Env names are `OPENCOACH_*`; the backend still reads `GARMINCOACH_*` (one WARN line at start; `OPENCOACH_`
wins); config keys stay `garmincoach.*`; `GARMIN_PERSONAL_API_KEY*` stay (ADR 0039 phase 2). Product context: `agent-os/product/`. Architecture decisions: `docs/adr/`. Next work: `docs/backlog.md` (the one ordered list, IDs `BL-n`; new open items go there); what was built and why: `docs/next-levels.md`.

## Layout and module boundaries

```
backend/                      Gradle (Kotlin DSL) multi-module, versions in backend/gradle/libs.versions.toml
  garmin-client/  dev.opencoach.garmin     Typed Garmin Personal API client, token handling, FIT decoding. NO Spring.
  core/           dev.opencoach.core       Domain model, ports (port/), sync use case (sync/). NO Spring/HTTP/SQL.
  app/            dev.opencoach.app        Spring Boot: adapters only (garmin/, persistence/, web/, scheduling/, config/)
  garmin-stub/    dev.opencoach.stub       Synthetic Garmin server for dev/design/CI (ADR 0006). NO Spring. -> garmin-client
    src/main/resources/db/migration/       Flyway migrations (the schema is defined ONLY here)
frontend/                     Next.js 16 App Router + TypeScript (single status page in level 1)
mobile/                       iPhone/iPad app: KMP + Compose in a SwiftUI shell (ADR 0012); own Gradle build, see mobile/README.md
site/                         Public site opencoach.nl: static HTML/CSS, no JS, NL + /en/, privacy from PRIVACY.md; nginx image (ADR 0044 amendment), see site/README.md
backend/garmin-client/build/garmin/personal-api-schemas.txt   Flattened spec (`:garmin-client:flattenGarminSpec`): field NAMES only; types: build/openapi/*.json
backend/garmin-client/src/main/openapi/    Spec PIN (.sha256, the spec itself is fetched at build, never committed: ADR 0039 P1) + RFC 6902 deviations patch
docker-compose.yml            Postgres (default) + backend + frontend (profile `app`)
deploy/                       Server compose (ADRs 0017, 0018): runs the images .github/workflows/{backend,frontend}.yml publish
```

Dependency rule (hexagonal): `app -> core`, `app -> garmin-client`. `core` and `garmin-client` must never import
each other, Spring, JDBC or Jackson-in-domain. Garmin DTOs never cross into `core`; the adapter
`app/garmin/GarminClientDataSource` maps them to domain records. The web layer exposes its own response DTOs, never
core types. Reads for the API go through `OverviewQueries`, writes through the repository ports.

## Commands

```bash
# backend (JDK 25 required; Docker must be running for app tests: Testcontainers)
cd backend && ./gradlew build                     # compile (warnings = errors) + all tests
cd backend && ./gradlew :core:test                # fast, no Docker
cd backend && ./gradlew :garmin-client:test       # WireMock + OpenAPI fixture contract test, no Docker
cd backend && ./gradlew :app:test                 # Testcontainers Postgres + WireMock end-to-end
cd backend && ./gradlew :app:bootRun              # needs Postgres: `docker compose up -d` from repo root

# frontend (Node 24)
cd frontend && npm ci && npm run lint && npm run typecheck && npm test && npm run build
cd frontend && npm run dev                        # http://localhost:3000, proxies /api/* to BACKEND_URL (default :8080)

# full stack
docker compose --profile app up -d --build
# synthetic stack, no key or personal data (ADR 0006); UI/design work uses this by default
docker compose --profile stub up -d --build garmin-stub postgres-stub backend-stub frontend-stub   # -> :13001
# file edits: Edit/Write only, after a Read-tool read of that file (cat/sed/grep output does not count); renames: Edit replace_all; U+00A0/U+00AD never as raw characters and never as a typed backslash-u escape (Edit turns it into the raw character; retro 026): Kotlin `Char(0xA0)`, TS `String.fromCharCode(0xa0)`, ADR word cells rephrase (ADR 0034 D17); check with `grep -c $'\xc2\xa0' <file>`. No sed/perl/python/node/heredoc edit scripts: the auto-mode classifier denies them (retro 020, 022, 023). Git in another dir: `git -C <dir>`, never `cd <dir> && git`, git in loops, or heredocs (the worktree check refuses them; retro 025); `worktree add` names the start branch or SHA, never `HEAD` (that is `<dir>`'s HEAD; retro 005, 027)
```

## Conventions (details in `agent-os/standards/`, index in `agent-os/standards/index.yml`)

- Kotlin: constructor injection, immutable data classes, nullable = "Garmin did not report it". No `!!`.
  `allWarningsAsErrors` is on.
- Every Garmin record is stored as parsed columns + the untouched JSON in `raw jsonb`. Writes are idempotent
  `INSERT ... ON CONFLICT DO UPDATE` on the natural key. Plain SQL via `JdbcClient`/`NamedParameterJdbcTemplate`, no JPA.
- Schema changes = a NEW Flyway file `V<n>__<description>.sql`. Never edit an applied migration.
- Time: inject `java.time.Clock`; never call `Instant.now()`/`LocalDate.now()` without it. Garmin calendar dates are
  local to `garmincoach.sync.zone`.
- Tests: core = unit tests with in-memory fakes (no mocking framework); garmin-client = WireMock + fixtures that pass
  the OpenAPI contract test; app = Testcontainers (`@PersistenceTest`, `PostgresTestContainer`) and WireMock
  (`GarminStubs`). Name tests by behaviour.

## Agent rules

**Do**
- Read the relevant standard(s) in `agent-os/standards/` before changing an area (`/inject-standards`).
- Check Garmin field names against `backend/garmin-client/build/garmin/personal-api-schemas.txt` (missing: run
  `./gradlew :garmin-client:flattenGarminSpec`; fetching Garmin's public docs page is not calling the Garmin API); add/adjust fixtures so the contract
  test still passes. Garmin DTOs are GENERATED from the official spec (ADR 0003): never hand-write or edit one.
  New endpoint = spec -> generate -> client method -> adapter mapping -> port method -> fixture + tests. Reality differs
  from the spec? Only for an OBSERVED case: add one entry to `garmin/spec-deviations.md` + the patch (no speculative
  workarounds).
- Keep the module boundaries above. If a change seems to need a boundary violation, stop and say so.
- Verify with `tools/verify.sh` (the lead) or your agent file's commands (a builder) and report the real result.

**Never**
- Read, print, log, store or commit a Garmin API key or bearer token yourself. Keys come only from
  `GARMIN_PERSONAL_API_KEY` or the key file (`GARMIN_PERSONAL_API_KEY_FILE`, default
  `~/.config/garmin/connect-personal-api-key`). Don't open that file. The APP writes it through exactly one code path
  (`PUT /api/garmin/key`, ADR 0002); never add another writer, a reader that returns the key, or a log of it.
- Weaken the `/api` Host/Origin/JSON filter (ADR 0002 §6) or add CORS headers.
- Call the real Garmin API from tests or scripts. Everything is verified with WireMock.
- Add write calls to Garmin (the API is read-only). Share one Garmin key between users, add sign-up, or make it
  commercial (Garmin ToS). Users are invite-only, each with their own key and data (ADRs 0018, 0019).
- Do a denied tool call another way: not with another tool, a script, a subagent or in smaller steps. Tell the owner in
  the same turn what was blocked and the reason given, do the work that does not need it, and wait for their word on the
  rest (owner, 2026-12-15; retro 047).
- Edit an applied Flyway migration, disable a test to get green, or lower `allWarningsAsErrors`.
- Push, create remotes or change git history; commit only when asked, as `git commit -m <msg> -- <paths>` (only those
  paths, whatever another agent staged; a new file `git add <path>` first; never `-A`, `.` or `-a`; retros 005, 028, 039). Exception, the lead only and with the owner's
  standing permission: push `main` after `tools/verify.sh`, and branches (`delegation.md` "To main"), never force, never `--no-verify`.

## Subagents (`.claude/agents/`)

| Agent | Model | Use for |
|---|---|---|
| `Explore` | haiku | Find code, Garmin field names, where something is used. Read-only. Overrides the built-in Explore. |
| `backend-implementer` | sonnet | Kotlin/Spring changes in `backend/` with tests |
| `mobile-implementer` | sonnet | KMP/Compose/SwiftUI changes in `mobile/` with tests and snapshots |
| `frontend-implementer` | sonnet | Next.js changes in `frontend/` with tests |
| `test-writer` | sonnet | Add or strengthen tests without changing production behaviour |
| `ui-ux-designer` | opus | Design direction, tokens, component markup/CSS in `frontend/`; required design review for UI changes. Always screenshots its work. |
| `agentic-specialist` | opus | Retrospective after each deliverable: harness and way-of-working proposals. Read-only. |
| `reviewer` | sonnet; opus for a migration, REST contract or > 400 changed lines of main code (`delegation.md`) | Independent review of a diff against ADRs and standards. Read-only. |

## Delegation protocol

Details: `agent-os/standards/process/{delegation,verification,retrospective}.md`. Summary:

**Roles.** The main session is the lead: it owns ADRs, the REST contract, module boundaries and the cross-cutting files
(`CLAUDE.md`, `agent-os/`, `.claude/`, `docker-compose.yml`, `deploy/`, `.github/`, `tools/`), writes or commissions the
rulings (an opus `general-purpose` architect per batch, docs only), briefs and merges, rules on review findings and runs
the retro. The three-lead teammate setup (architect + backend-lead + frontend-lead) is in `process/delegation.md`
"Three-lead setup", for when teammates run.
- In every setup: implementers (`backend-/frontend-/mobile-implementer`, `test-writer`) implement a brief and never change an
  ADR or a contract on their own; they stop and report. `reviewer` and `agentic-specialist` are read-only.

**Leads** follow `process/delegation.md` (brief template, hand-back files, parallel spawns, worktrees, review loop,
three-lead roles). Implementers follow their agent file (incl. Hand-back).

**Machine resources (owner, 2026-12-06: "you're burning my mac"; every session and every agent).** One Mac, limited RAM
and CPU; overload rebooted it.
- At most ONE heavy job on the machine at a time: a full Gradle build (backend or mobile), `xcodebuild`, a
  Testcontainers run, a Docker stack, `npm run build`. Check first in a SEPARATE call,
  `ps -eo etime,command | grep -E '[g]radle-wrapper\.jar|[G]radleWorkerMain|[x]codebuild |[n]ext build|[s]creenshot\.mjs|[c]hrome.*--headless'` (the wrapper runs as
  `java -jar …/gradle-wrapper.jar`; the old `GradleWrapperMain` never matched, so the check was blind during builds;
  retro 029), plus `df -h /` and `uptime`, read all three, and start the job only when the `ps` prints nothing, the
  1-min load is below `sysctl -n hw.ncpu` (retro 044: another session's screenshot loop, load 130-170, matched
  nothing) and ≥ 15 GiB is free (else
  prune your own build output, then ask; the K/N `$TMPDIR` leftovers are the lead's (verification.md "Mobile"); a
  builder checks in its first call and, short, hands back "disk <n> GiB" before writing code; retros 032, 038) (any session counts; if busy, wait or work on something light, and the hand-back names the waits: minutes and the
  matched command; retro 034: 80 min on another worktree's snapshot job). Never `ps …; <cmd>`
  in one call, and never a `&& echo BUSY ||` gate around a command that names gradlew: it matches its own shell line. Don't edit a tree while its full build runs; an edit
  during the run means a re-run (retro 026).
- At most two agents at once, and only one of them runs heavy verification. Reviewers and designers read code, logs,
  test XMLs and existing PNGs; they do not rebuild. Build work that needs verification runs one after another, not in
  parallel. Builders run only the test classes they changed (at least a test compile when even that is blocked), never
  the full build; the lead runs the full verification once, serially, on the merged tree (retro 024).
- Gradle with `--max-workers=2` (the full mobile build: 1); daemons idle out on their own (never `./gradlew --stop`).
- Stop what you start as soon as you're done: next/fixture servers, `docker compose` stacks, booted simulators.
  Screenshot runs one at a time, only the widths the brief needs. At a deliverable's end the lead deletes its worktree's build output (`backend/*/build`,
  `mobile/*/build`, `frontend/.next`, `frontend/node_modules`) and DerivedData copies; a T3 worktree itself is T3's
  (retro 041: 19 merged worktrees held 12.9 GB).
- Briefs name the heavy job, if any, the agent may run; every agent reads this section itself.

**Verification** (tests count only if they actually ran):
- Before main, the lead only: `tools/verify.sh --wait` on the merged commit (ADR 0017 D3). It runs the full checks of the
  areas that changed, checks the machine itself and leaves the receipts the pre-push hook asks for. CI runs the gates at night.
- The full command per area stands in `process/verification.md` only; a builder's targeted runs in its agent file. For the
  app, `:shared:jvmTest` alone is not a pass (the iOS targets count too).
- The backend's `build` also runs `scenarioTest` (the heavy scenario/seed/determinism gates, JUnit tag `scenario`, excluded
  from `test`): a new slow fidelity gate gets `@Tag("scenario")`, never a skip. Counts from
  `*/build/test-results/{test,scenarioTest}/*.xml`.
- `UP-TO-DATE` / `FROM-CACHE` test tasks are NOT a pass (backend test tasks are never cached; `--rerun` forces them). Docker down = "app tests did not run", never green.

**Retrospective.** After each deliverable (a level, a shaped spec, or plan batches: `retrospective.md`) the lead builds the retro pack, runs
`agentic-specialist`, accepts/rejects its proposals, applies them, checks consistency, and records
`docs/retros/NNN-<deliverable>.md` in the same commit as the harness changes.

**Definition of done**
- Task: brief acceptance met; verification commands run for real and green; hand-back complete; code-review and (UI
  change) design-review must-fixes resolved, both hand-back paths in the done status; no ADR/contract change without
  the lead.
- Level or plan batch: all tasks done; `tools/verify.sh` green on the merged tree and main pushed (`delegation.md` "To
  main"; publishing follows at night, the next deliverable checks that run); `docker compose --profile app
  up` smoke test; README/ADR/`docs/next-levels.md` updated; deferred should-fixes and OUT items are `BL-n` rows in `docs/backlog.md`; retro applied and
  committed. An app change: after main, install and launch the build on the owner's paired iPhones (retro 029). The
  "done" report lists every user instruction given during the level with its status; any open item
  means not done. Internal codes (B12, one-voice, U9) are explained in plain words.

