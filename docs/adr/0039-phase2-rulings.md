# ADR 0039 phase 2: rulings (architect, 2026-12-10)

Scope: ADR 0039 §2 last bullet, §3, §4 steps 5 to 7, §5 "Phase 2". Docs only; every claim cites `git grep` evidence
on branch `t3/rename-project-coach-name` (b24416ec). Paths below are relative to `backend/app/src/main/kotlin/dev/garmincoach/app/`
unless they start with a top-level folder.

## 1. Inventory

| Key / env name | Read at | Current default | Owner-specific? | Phase-2 action |
|---|---|---|---|---|
| `garmincoach.sync.zone` / `GARMINCOACH_SYNC_ZONE` | `config/GarminCoachProperties.kt:38`; placeholders `scheduling/SyncScheduler.kt:245`, `NotificationScheduler.kt:53`, `FeedbackRetention.kt:16` | system zone | backend no; `deploy/compose.yml:29` `Europe/Amsterdam` **yes**; `docker-compose.yml:39,100` `UTC` no; `tools/run-local.sh:20` Amsterdam (owner's Mac tool) | R6 |
| `garmincoach.feedback.github-repo` | `config/FeedbackProperties.kt:15` | null | backend no; `deploy/compose.yml:48` `<owner>/<repo>` **yes** | R5 |
| `garmincoach.feedback.github-token`, `.public-url` | `FeedbackProperties.kt:14,17`; compose `:47,49` | null; `https://${PUBLIC_HOST}` | no | rename env (R1, R2) |
| `garmincoach.coach.*` (provider, base-url, model, api-key, ...) | `config/CoachProperties.kt:13-31` | provider `none` (`:15`), rest null | no; not passed by `deploy/compose.yml` at all (`:26-49`) | R7, R8 |
| `garmincoach.coach.image-hosts` | `CoachProperties.kt:29` | `generativelanguage.googleapis.com` | no (a capability list, no key or model) | keep (R8) |
| `garmincoach.coach.one-voice-check` | `application.yml:93` `${GARMINCOACH_ONE_VOICE_CHECK:false}`; compose `:44` | false | no | covered by R1 |
| `garmincoach.food.off-contact` | `config/FoodProperties.kt:16`; UA `food/AppVersion.kt:31-33` | null = `self-hosted` | no (compose `:37` empty) | rename env |
| `garmincoach.mealie.url` | `config/IntegrationProperties.kt:19`; `coach/ServerSetup.kt:25` | null | no (compose `:38` empty) | rename env |
| `garmincoach.secrets.key`, `.key-file` | `IntegrationProperties.kt:13`; `integrations/Secrets.kt:79,99` | null | no | rename env; web/app copy names it (T2, T3) |
| `garmincoach.auth.*` | `auth/AuthModel.kt:38-44`; `auth/AuthBootstrap.kt:30,52-62` | enabled false, cookie-secure true | no | rename env + texts |
| `garmincoach.db.app.*` | `persistence/AppLoginRole.kt:41,50` (Binder on the Environment); `config/UserScopeConfiguration.kt:69` | null | no | rename env + texts |
| `garmincoach.push.*` | `push/WebPushSender.kt:27-33`; `application.yml:98` `${GARMINCOACH_VAPID_PRIVATE_KEY_FILE:}` | null | no | covered by R1 |
| `garmincoach.security.allowed-hosts/-origins` | `web/ApiSecurityFilter.kt:19-28` | localhost set, `app://garmincoach` | no (origin stays, ADR 0039 §2) | rename env in compose files |
| `garmincoach.garmin.*`, other `sync.*`, `scheduling.*`, `status.*`, `integrations.*`, `feedback.api-url` etc. | `GarminCoachProperties.kt:15-132`, `IntegrationProperties.kt:22-28`, `FeedbackProperties.kt:19-23` | public Garmin/GitHub/OFF URLs, limits | no | none |
| `GARMINCOACH_BUILD_SHA` | `food/AppVersion.kt:17,20` (`System.getenv`); `backend/Dockerfile:44-45` | unset | no | R4 |
| `GARMIN_PERSONAL_API_KEY`, `_FILE` | `garmin-client/.../ApiKeySupplier.kt:43-46,69` (`System.getenv`) | `~/.config/garmin/connect-personal-api-key` | no | NOT renamed (R3) |
| `SPRING_DATASOURCE_*` | `application.yml:4-7` | local `garmincoach` DB | no (dev) | NOT renamed (R3) |
| `POSTGRES_PASSWORD`, `PUBLIC_HOST`, `EXTRA_HOST` | `deploy/compose.yml:10,34-35` (interpolation only) | required / empty | no | NOT renamed |
| images `ghcr.io/<owner>/opencoach-*` | `deploy/compose.yml:19,60` | | **yes** | phase 3 (R9) |
| compose project `garmincoach-server`, volumes, DB name/user | `deploy/compose.yml:1,8-9,70-72` | | no | MUST stay (R7) |
| frontend `BACKEND_URL`, `NEXT_PUBLIC_BUILD_SHA`, `NEXT_OUTPUT` | `frontend/app/api/[...path]/route.ts:11`, `frontend/lib/version.ts:5`, `frontend/next.config.ts:10` | `http://localhost:8080` | no; no old name | NOT renamed |
| app server address | `mobile/shared/.../settings/AppSettings.kt:97` | `http://localhost:8080` | no | none |
| dev-only env: `GARMINCOACH_WRITE_FIXTURES`, `GARMINCOACH_STATUS_DAY`, `GARMINCOACH_SERVER_URL` | test classes (e.g. `StatusScenariosTest`); `mobile/shared/src/jvmMain/.../PlatformStore.jvm.kt:5` | unset | no | stay (R3) |
| model step preset | `frontend/components/settings/ModelGroup.tsx:28-31,73` | Google Gemini URL, no key | no key shipped | keep (OWNER Q2) |

## 2. Rulings

**R1 Env aliasing: one `EnvironmentPostProcessor`, OPENCOACH wins, one WARN line.**
- New `config/OpenCoachEnvironment.kt` implementing `org.springframework.boot.EnvironmentPostProcessor` (Boot 4.1.2,
  `backend/gradle/libs.versions.toml:3`; the jar holds both `org/springframework/boot/EnvironmentPostProcessor` and the
  deprecated `org/springframework/boot/env/EnvironmentPostProcessor`; its own `META-INF/spring.factories` registers
  processors under `org.springframework.boot.EnvironmentPostProcessor=`. The deprecated one would fail
  `allWarningsAsErrors`). Registered in a new `backend/app/src/main/resources/META-INF/spring.factories` (none exists
  today). Constructor parameter `DeferredLogFactory` (logging is not up yet; the deferred log replays).
- Behaviour: read the `systemEnvironment` source. For every name `OPENCOACH_<REST>` with a non-blank value, put
  `GARMINCOACH_<REST>` = that value into a `SystemEnvironmentPropertySource` named `opencoachAliases-systemEnvironment`,
  added with `addBefore("systemEnvironment", ...)`. Nothing else is copied; no `opencoach.*` property keys (ADR 0039 §2:
  the `garmincoach.*` keys stay).
- Why this shape: every reader keeps working untouched. Relaxed binding of `@ConfigurationProperties`, `${garmincoach.*}`
  placeholders, the literal placeholders `application.yml:93,98`, and `Binder.get(environment)` in `AppLoginRole.kt:50`
  all read the Environment; a `SystemEnvironmentPropertySource` gets the env-name mapping (proven by
  `FeedbackPropertiesTest.kt:30-44`, which binds `GARMINCOACH_FEEDBACK_*` from such a source). Whatever spelling works
  for a `GARMINCOACH_` name (e.g. `_APIKEY` and `_API_KEY`) works for its `OPENCOACH_` twin, because the alias is by name.
- Precedence: a non-blank `OPENCOACH_X` beats `GARMINCOACH_X`. A blank `OPENCOACH_X` counts as unset (compose passes
  empty strings, e.g. `deploy/compose.yml:37-38,41-42,47` `:-}`), so a blank new name never hides an old value.
  Command-line args, `SPRING_APPLICATION_JSON` and test properties stay above both.
- WARN: exactly **one** line per start (ADR 0039 §2 says "one WARN line"), only when at least one `GARMINCOACH_*` env var
  has a non-blank value: `Old environment names in use: GARMINCOACH_A, GARMINCOACH_B (rename them to OPENCOACH_*; they
  still work)` and, when any is shadowed, `; ignored because the OPENCOACH_ name is set: GARMINCOACH_C`. Names sorted,
  never values (`agent-os/standards/global/secrets.md`). No line when no old name is set.

**R2 Texts name the new names.** Every log line, exception message and KDoc that names an env var uses `OPENCOACH_*`:
`FeedbackProperties.kt:8,57,58,61`, `feedback/GitHubIssueClient.kt:67`, `integrations/Secrets.kt:67,79,99`,
`auth/AuthBootstrap.kt:30,52,55,58-62` (and the "remove it" line asserted at `AuthBootstrapTest.kt:66`),
`persistence/AppLoginRole.kt:16,55,58,62,70,103,120,122`, `config/UserScopeConfiguration.kt:24,69`, `coach/ServerSetup.kt:25`,
`integrations/IntegrationsService.kt:54`, `config/CoachProperties.kt:10,30`, `IntegrationProperties.kt:8,17`,
`push/WebPushSender.kt:23`, `push/Vapid.kt:85`, comments `application.yml:50,73,81,92`. The full list is
`git grep -n GARMINCOACH_ -- backend/app/src/main`; any hit not listed here follows the same rule. The INFO line text
`Feedback to GitHub: on (<repo>)` keeps its shape (ADR 0032 §4, `docs/adr/0032-feedback-to-github.md:79`).

**R3 Not renamed, and why.**
- `GARMIN_PERSONAL_API_KEY` / `_FILE`: they name Garmin's key (ADR 0002); `garmin-client` reads them with
  `System.getenv` and has no Spring (`ApiKeySupplier.kt:43,69`; CLAUDE.md module rule), so an alias could not reach it;
  CLAUDE.md "Never" names them.
- `SPRING_*` (Spring's own), `POSTGRES_*` (the postgres image), `PUBLIC_HOST`/`EXTRA_HOST` (compose only), `STUB_*`
  (stub), `BACKEND_URL`/`NEXT_PUBLIC_BUILD_SHA`/`NEXT_OUTPUT` (frontend; no old name in them).
- Dev-only switches `GARMINCOACH_WRITE_FIXTURES`, `GARMINCOACH_STATUS_DAY`, `GARMINCOACH_SERVER_URL` (mobile JVM,
  `PlatformStore.jvm.kt:5`): not configuration a self-hoster sets; phase 3 may rename them. Setting one in dev only adds
  it to the WARN line.

**R4 Build SHA.** `backend/Dockerfile:45` sets `ENV OPENCOACH_BUILD_SHA=$BUILD_SHA`; `AppVersion` reads
`OPENCOACH_BUILD_SHA`, else `GARMINCOACH_BUILD_SHA` (an older image), no WARN for it (image-internal). Without this
every start of a new image prints the R1 WARN. The CI build arg `BUILD_SHA` (`.github/workflows/backend.yml:204`) stays.

**R5 Feedback is already off unless configured.** On only with a non-blank token and an `owner/name` repo
(`FeedbackProperties.kt:56-62`, ADR 0032 §4 line 79). Phase 2 removes the owner default `deploy/compose.yml:48`; no
backend logic change.

**R6 Sync zone.** Backend default stays the system zone (`GarminCoachProperties.kt:38`). `deploy/compose.yml` makes it
required: `OPENCOACH_SYNC_ZONE: ${OPENCOACH_SYNC_ZONE:?set OPENCOACH_SYNC_ZONE in backend.env, e.g. Europe/Amsterdam}`.
Reason: no neutral default exists, and a container's system zone (UTC) silently shifts every "today". Root
`docker-compose.yml` keeps `UTC` (dev and stub, neutral), renamed to `OPENCOACH_SYNC_ZONE`.

**R7 `deploy/compose.yml` shape.**
- The backend service gets `env_file: backend.env`, so any `OPENCOACH_*` (coach model, secrets key, food contact,
  Mealie, DB login role, feedback token and repo, one-voice, auth reset) reaches the backend without a compose edit,
  and an old install's `GARMINCOACH_*` lines reach the R1 fallback. Today the README's env coach shortcut
  (`README.md:163-165`) and `GARMINCOACH_SECRETS_KEY` never reach the container: compose passes neither
  (`deploy/compose.yml:26-49`).
- `environment:` keeps only computed or fixed values, under `OPENCOACH_*`: datasource URL and password, `AUTH_ENABLED:
  "true"`, allowed hosts/origins from `PUBLIC_HOST` (`:34-35`), the key-file path, `FEEDBACK_PUBLIC_URL`, `SYNC_ZONE`
  (R6). The `:?` checks on the auth username/password go: they are needed only on the first start, and the backend then
  stops with its own message (`AuthBootstrap.kt:55-62`).
- Stay: project name `garmincoach-server` (`:1`; it prefixes the volume names, a rename makes the data look gone),
  service and volume names, `POSTGRES_DB/USER garmincoach`, the key path `/home/garmincoach/...`, ports 30233/30234.

**R8 Coach: off-and-says-so already holds; no code change.**
- No model by default: provider `none` (`CoachProperties.kt:15`, `configured` `:34`); a user without a connection gets
  `NotConfiguredLanguageModel` (`coach/CoachConnectionService.kt:110-138`); no model, key or Gemini URL is defaulted in
  the backend.
- Every model use checks the status first: `core/food/FoodEstimateService.kt:109`,
  `core/planner/CoachChatService.kt:140,186,214`, `DailyNoteService.kt:82,135`, `AdjustService.kt:126`,
  `WeekPlannerService.kt:76` (FALLBACK `NOT_CONFIGURED`). `coach.available` reaches clients (`config/CoachConfiguration.kt:147`).
- Both clients say so: web `frontend/lib/i18n/en/week.ts:50,148`, `SettingsGroups.tsx:92`, `chat/CoachChat.tsx:516`,
  `i18n/en/food.ts:333`; app `PlanDict.kt:64,162`, `PlanText.kt:601,608`, `state/CoachStore.kt:483`.
- The model is per user in the UI (ADR 0021 R16.1, `0021-week-planner-coach.md:771`), the env only for the owner
  (R16.2, `:776`). The docs say both, name a local model (Ollama) and warn that a hosted model receives health data and
  that Garmin's rules on passing its data on are the self-hoster's call (ADR 0039 §3).

**R9 Left for phase 3.** The image home `ghcr.io/<owner>` (picked with the public repo, ADR 0039 §1), the
owner-only deploy sections (make images public, Dockwatch specifics, Mac-to-server move, CI runner) and
`tools/run-local.sh`'s Amsterdam default. In phase 2 those sections move to the end of `deploy/README.md` under
"This repo's own server"; the top part is generic (any HTTPS reverse proxy, NPM as an example).

**R10 The owner's live server keeps working unchanged.** Dockwatch replaces only the images (`deploy/README.md:45-48`);
the server's `compose.yml` is a manual copy (`deploy/README.md:22`) that passes `GARMINCOACH_*` including the repo
default (`:48`) and the zone (`:29`). The new backend reads those through R1 (one WARN line) and R4 keeps the SHA, so
feedback, zone and auth stay as they are. Nothing is needed on the server when phase 2 lands.
Only when the owner adopts the new `compose.yml`, once (OWNER Q1), in the server folder:
```bash
cp compose.yml compose.yml.bak
grep -oE '^(GARMINCOACH|OPENCOACH)_[A-Z_]+' backend.env   # names only, never values
```
Every name listed that the old compose did NOT pass (it passed AUTH_USERNAME/PASSWORD/RESET, SYNC_ZONE,
FOOD_OFFCONTACT, MEALIE_URL, DB_APP_USERNAME/PASSWORD, ONE_VOICE_CHECK, FEEDBACK_GITHUB_TOKEN/REPO) becomes active with
`env_file`: above all a `*_COACH_*` line would switch the owner's model to "set in the server configuration". Remove
such lines or keep them on purpose. Then add the two values the old compose defaulted:
```bash
printf '\nOPENCOACH_SYNC_ZONE=Europe/Amsterdam\nOPENCOACH_FEEDBACK_GITHUB_REPO=<owner>/<repo>\n' >> backend.env
# copy the new deploy/compose.yml over compose.yml, then:
docker compose --env-file backend.env up -d
docker logs garmincoach-server-backend-1 2>&1 | grep -E 'Feedback to GitHub|Old environment names'
```
Expect `Feedback to GitHub: on (<owner>/<repo>)` and the WARN listing the old names still in `backend.env`
(they keep working; renaming them is optional and needs no restart order). Rollback: `compose.yml.bak` and `up -d`.

## 3. OWNER Qs (recommended default in bold)
1. The R10 server step: **nothing now; the lead does it with your OK the next time the deploy compose changes**, or you
   do it yourself.
2. The model step's first preset stays **Google Gemini (no key shipped; most self-hosters have no local GPU)**, or
   becomes Local (Ollama)?

## 4. Tasks (serial heavy verification: T1 first; T2 and T3 are light and may follow in parallel; T4 last)

**T1 backend (`backend-implementer`)**: R1, R2, R4.
- Files: new `config/OpenCoachEnvironment.kt`, new `backend/app/src/main/resources/META-INF/spring.factories`,
  `food/AppVersion.kt`, `backend/Dockerfile:45`, the R2 file:lines.
- Contract: no REST, schema or `garmincoach.*` key change; the R1 precedence and WARN text exactly; never a value in a log.
- Acceptance, new `OpenCoachEnvironmentTest` (unit, no Spring context, a `StandardEnvironment` whose `systemEnvironment`
  source is replaced, then `postProcessEnvironment`): (a) `OPENCOACH_FEEDBACK_GITHUB_REPO` binds
  `garmincoach.feedback.github-repo`; (b) `GARMINCOACH_` alone still binds; (c) both set: OPENCOACH wins, the line names
  the old one as ignored; (d) blank `OPENCOACH_X` falls back to `GARMINCOACH_X`; (e) `${GARMINCOACH_ONE_VOICE_CHECK:false}`
  resolves from `OPENCOACH_ONE_VOICE_CHECK`; (f) `OPENCOACH_COACH_APIKEY` binds `CoachProperties.apiKey`; (g)
  `AppLoginRole.from(env)` reads `OPENCOACH_DB_APP_USERNAME`; (h) exactly one WARN, names only (a token value is absent
  from the output), none without old names; (i) `SpringFactoriesLoader` lists the processor. `AppVersionTest` (or a new
  case): OPENCOACH SHA wins, old one as fallback (make `buildSha` read through an env map seam).
- Tests whose asserted texts change (`git grep -l` on the R2 strings): `FeedbackPropertiesTest` (`:58,61,68,96`),
  `GitHubIssueClientTest`, `AuthBootstrapTest` (`:47,66,180`), `AppLoginRoleSetupTest`, `AppLoginRoleEndToEndTest`,
  and (found by the builder; lead accepted) `AuthStartupTest`'s asserted texts, its `GARMINCOACH_*` inputs untouched.
  Tests that inject `GARMINCOACH_*` env and must stay untouched as the fallback regression: `FeedbackPropertiesTest:30-44`,
  `AuthEnabledValueTest`, `AuthStartupTest` (inputs), `ActivityPollSchedulerTest`, `OneVoiceEndToEndTest`,
  `IntegrationsMealieDefaultTest`, `IntegrationsInvalidEnvKeyTest`, `CoachEnvironmentEndToEndTest`.
- Heavy job allowed: one targeted `:app:test` run of the changed and new classes (Testcontainers). The lead runs the
  full backend verification on the merged tree.

**T2 web (`frontend-implementer`)**: `GARMINCOACH_SECRETS_KEY` -> `OPENCOACH_SECRETS_KEY` in
`frontend/lib/i18n/{en,nl}/week.ts:61,283,284`; tests `frontend/tests/week/Review3.test.tsx:59-61`,
`frontend/tests/week/Settings.test.tsx:472-475`. Copy only, no design review. Heavy job: `npm run build` once.

**T3 app (`mobile-implementer`)**: the same rename in `mobile/shared/.../i18n/PlanDict.kt:75,297,298,383,605,606`;
test `SettingsFormsTest.kt:687`. Builder runs `SettingsFormsTest` only; the lead runs the full mobile build, then the
phone reinstall (retro 029).

**T4 docs and config (lead files)**: R5, R6, R7, R9 and the self-host docs (ADR 0039 §4.5).
- `deploy/compose.yml` (R6, R7; remove `:48`'s default), `deploy/server.env.example` (only neutral values; required:
  POSTGRES_PASSWORD, PUBLIC_HOST, OPENCOACH_SYNC_ZONE, first-start OPENCOACH_AUTH_USERNAME/PASSWORD; optional blocks:
  coach model `OPENCOACH_COACH_PROVIDER=openai-compatible`, `_BASEURL`, `_MODEL`, `_APIKEY`, `_PROVIDERNAME` with the
  health-data warning, feedback repo + token, DB login role, food contact, Mealie, secrets key).
- `deploy/README.md`: generic setup, backups (`pg_dump` plus the `garmin-key` volume, which holds `secrets.key`: lose it
  and every link must be entered again, `README.md:160-162`), updates (pull + up, or a watcher), rollback, R9 section.
- `README.md`: line 3-5 wording; a quick start that starts with the stub (`docker compose --profile stub up ...`,
  http://localhost:13001, no key, ADR 0006) then the real stack; env names in `:96-104,163-175,178-180`; local model.
- `docker-compose.yml` env names (`:39,98-119`), `tools/run-local.sh:19-20,86-87,111,202` (export `OPENCOACH_*`,
  read the old name as fallback), `agent-os/standards/global/secrets.md:25`, `agent-os/standards/process/verification.md:24`,
  CLAUDE.md one line: "Env names are `OPENCOACH_*`; the backend still reads `GARMINCOACH_*` (one WARN at start);
  config keys stay `garmincoach.*`; `GARMIN_PERSONAL_API_KEY*` stay (ADR 0039 phase 2)".
- Check: `docker compose -f deploy/compose.yml --env-file deploy/server.env.example config` fails only on the required
  values; the level's `docker compose --profile app up` smoke runs once, serially.
