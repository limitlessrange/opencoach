# ADR 0039 phase 3: rulings (architect, 2026-12-10)

Scope: ADR 0039 §4 steps 1 to 4 and 8, §5 "Phase 3", phase-2 rulings R9. Docs only. Evidence is `git grep` /
`git ls-files` on branch `t3/rename-project-coach-name` (cb4d009f, 4,872 tracked files) plus the cited web pages
(fetched 2026-12-10). Personal data is named here by **category and count only**, never by value.

## 1. Garmin spec redistribution (§4 step 2)

**What we ship today.** `backend/garmin-client/src/main/openapi/garmin-personal-api.json` (336,558 bytes, "Garmin
Connect Personal API" 1.0.0, upstream unchanged, ADR 0003 §1) and `docs/garmin/personal-api-schemas.txt` (a flattened
copy, including Garmin's endpoint descriptions; its header says "generated from" the JSON, but no tracked tool
produces it). Consumers: `garmin-client/build.gradle.kts:22-35,66`, `garmin-stub/build.gradle.kts:28-32`,
`testFixtures/.../contract/ContractSpec.kt:124`. 20 tracked docs reference the flattened file (`git grep -l
personal-api-schemas`), CLAUDE.md:20 among them.

**What Garmin says (sources).**
- Personal API FAQ, <https://developer.garmin.com/gc-developer-program/personal/personal-faq/>: "available for
  personal use"; "not intended for commercial applications serving multiple end users". Key creation includes the
  step "Read and Accept the Terms and Conditions". That T&C text is only shown in Garmin Connect at key creation
  (behind login); no public copy exists, and the FAQ, the overview
  (<https://developer.garmin.com/gc-developer-program/personal/personal-api>) and the Swagger page
  (<https://developer.garmin.com/gc-developer-program/personal/swagger-docs/>) contain **no licence, open-source or
  redistribution clause** for the documentation. The only notice is the site footer "©2026 Garmin LTD or Its
  Subsidiaries" plus a link to the general <https://www.garmin.com/en-US/legal/terms-of-use/>.
- The official client <https://github.com/garmin/connect-personal-api-python> is Apache-2.0 but contains **no spec
  file**; it points to the Swagger page for the reference.
- The business Connect Developer Program Agreement
  (<https://www8.garmin.com/en-US/GARMINCONNECTDEVELOPERPROGRAMAGREEMENT/GARMINCONNECTDEVELOPERPROGRAMAGREEMENT_EN.pdf>)
  treats "Deliverables" (API code, supporting documentation, licence key) as licensed Garmin material; it does not
  govern the Personal API, but it shows how Garmin regards its API documentation. (The PDF's text is compressed; this
  is from the search summary, not a verbatim quote: a lawyer-grade reading is not available here.)

**Verdict: not shown to be allowed. Do not publish the spec or the flattened copy.** All-rights-reserved by default;
no grant found; the key-creation T&C are not public. ADR 0039 §3 last bullet already says "not republished until
checked": the check found nothing that allows it, so the §4.2 fallback applies.

**P1 Fallback, as built.** There is **no stable spec URL**: the spec is embedded as a `JSON.parse('…')` string literal
in a content-hashed Gatsby bundle (`component---src-pages-gc-developer-program-personal-swagger-docs-js-<hash>.js`,
2.5 MB) loaded by the Swagger page (343 KB). The hash changes with every Garmin site deploy, so:
1. `:garmin-client:fetchGarminSpec` (Gradle task, plain JDK `HttpClient`) loads the Swagger page, finds the
   `component---…swagger-docs-js-*.js` script, takes the single-quoted literal after `JSON.parse(` whose JSON has
   `info.title == "Garmin Connect Personal API"`, unescapes it as a JS string **without executing anything** (no
   `eval`, no Node), parses it, writes `build/openapi/garmin-personal-api.upstream.json` and verifies a SHA-256 of
   the **canonical form** (Jackson tree, sorted keys, compact) against `src/main/openapi/garmin-personal-api.sha256`
   (committed: our own metadata). A mismatch fails the build with "Garmin published a new spec: diff it, then update
   the pin" (that is ADR 0003's "trust upstream", made deliberate).
2. `upstreamSpec` (`build.gradle.kts:22`) and the stub's `upstream` (`garmin-stub/build.gradle.kts:28`) point at the
   fetched file; `applyGarminSpecDeviations` depends on the fetch. The **deviations patch stays committed**: it is our
   own work (RFC 6902 ops describing observed behaviour; it quotes small schema fragments only where needed for
   interoperability).
3. `:garmin-client:flattenGarminSpec` writes `build/garmin/personal-api-schemas.txt` (same format as today). The
   committed file is deleted; `docs/garmin/README.md` says how to produce it; CLAUDE.md:20 and the `Explore`/`reviewer`
   agent files point at the build path (lead files).
4. The private repo keeps its committed copy **until** step 1 is green there; then it is removed from the private tree
   too (one tree, §3 below). Before the pin is set, the task checks that the live spec equals the committed one
   (canonical compare). If not, that is a spec update batch first (contract tests run against the new spec).
5. **CI**: `actions/cache` keyed on the `.sha256` file caches `build/openapi/garmin-personal-api.upstream.json`, so
   CI hits Garmin's docs site only when the pin changes. Offline local builds work once fetched (Gradle up-to-date).
6. **Rule change.** CLAUDE.md "Never: call the real Garmin API from tests or scripts" stays true: the fetch reads the
   public **developer docs site**, never `personal.connectapi.garmin.com`, with no key. The lead adds one line saying
   so. The contract test (`FixtureContractTest`, `ContractSpec`) is unchanged; it reads the fetched file.

**Fixtures are our own work: keep.** `garmin-client/src/test/resources/fixtures` (20), `app/src/test/resources/garmin`
(19) and the stub's generator use Garmin's field names (needed to interoperate) with synthetic values (made-up IDs,
"Morning Run"); no commit touching them mentions captured or recorded responses (`git log` grep: 0). The Gatsby
extraction must not be committed as data, only the code that does it.

**Other third-party content.** `backend/app/src/main/resources/library/photos` (310 images) is free-exercise-db,
Unlicense (`library/exercise-set.json:4-7`): AGPL-compatible, keep, credit it in `NOTICE`. `.claude/skills/{impeccable,
ios-design-guidelines,ipados-design-guidelines}` carry their own `LICENSE`: keep with those files.

## 2. Personal-data inventory (tracked files)

Counts are files. "Neutralise" = replace with a role: "the owner", "a family member", "a tester", "the owner's
server", "an example address"; quotes become paraphrase in the role's voice.

| # | Category | Files | Where | Ruling |
|---|---|---|---|---|
| D1 | Owner's first name as test data | 21 (126 lines) | `backend/app` tests 16, `mobile/shared` 3, `frontend/tests` 2 | Neutralise to a synthetic username (`alice`, `owner`); test-writer task |
| D2 | Owner's first name in docs | 1 | `docs/adr` | Neutralise |
| D3 | Owner's surname / GitHub handle / private repo name | 1 / 21 / 9 | ADRs 5, design 4, user-tests 2, workflows 2, deploy 3, next-levels, redesign, agent-os, one test (`FeedbackPropertiesTest.kt:62`) | Handle in image/repo refs: the public owner (P4); in history docs: "the owner's repo"; test: `example/opencoach` |
| D4 | Family member first name (tester role) | 3 | `docs/retros` 2, `docs/next-levels.md` | Neutralise to "a family member" |
| D5 | Father's health context (brain injury, Energie origin) | 13 mention the father; 6 name the diagnosis | ADR 0034, 0035; `agent-os/specs/2026-12-06-2242-energy-balance` (3), `…-three-batteries` (2); `docs/design/energy` (3); retros 026, 028; next-levels | OWNER Q2. Default: keep the **feature rationale** in generic words ("people with an energy-limiting condition, e.g. after a brain injury"), remove every family link and every personal detail |
| D6 | Owner's real body numbers / use | 11 docs quote owner values (weight, goal, kcal…); `tools/fixtures/README.md:25,30,303,319` describe fixtures as "owner-like"/"the owner's real use in shapes" | ADRs 3, design 4, retros, user-tests, proposals, a skill note | Replace numbers with "the owner's value" or a synthetic one; fixture README: "a realistic case" (fixture values are already synthetic) |
| D7 | Persona names (Lars, Emma, Pieter, Ahmed, Marieke, Sanne…) | ~25 | `docs/user-tests`, design, proposals, `backend/core` tests | **Keep**: synthetic personas (`docs/user-tests/2026-12-02-persona-test-decisions.md`, C17) |
| D8 | Home-server hostname/label, `/apps/…` paths, Dockwatch/NPM specifics | 20 / 6 / 22 | ADRs 5-7, retros, workflows 2, `deploy/runner` 3, `deploy/README.md`, next-levels, user-tests, design 3 | Generic in `deploy/README.md` (phase 2 R9 "This repo's own server" section: **delete** from the public tree); history docs: "the owner's server"; `deploy/runner/**`: delete from public tree (§3 P5) |
| D9 | Absolute home paths `/Users/<owner>`, `.t3/worktrees` | 6 / 3 | design 2, user-tests, redesign, ADR, agent-os spec | Replace with `<repo>` |
| D10 | Company (employer) mentions, company Gemini key | 2 "company key/Mac" in ADRs (0017:51, 0039:69); no employer name found (0 hits) | `docs/adr` | Neutralise to "a work key" / drop; Gemini as a **provider** (95 files) keeps |
| D11 | IPs | 0 public; RFC 1918/5737/link-local only. One LAN address recurs in 12 files (backend tests, `deploy/`, docs, `mobile` i18n hint) | see `git grep 192.168.1.` | Keep in tests (SSRF/URL-policy cases); in docs, deploy and the app's hint text use an RFC 5737 example or a neutral `192.168.1.10` (may be the owner's LAN, unverifiable) |
| D12 | Apple team ID, device UDIDs | 0 values: `project.yml:14` is empty, `mobile/README.md:61-62` uses placeholders, retro 032:75 records the removal | | Keep |
| D13 | E-mail addresses | 25 files, all `example.org/.com`, `*.example`, `*.lan` or the stub's own domain | backend 15, mobile 7, deploy, stub | Keep |
| D14 | Public hostnames | 0 owner domains (`coach.jouwdomein.nl` is a placeholder) | | Keep |
| D15 | Screenshots / PNGs | 1,163 images: exercise photos 310 (keep, D-other); design shots 839 (`docs/design/v2..v5`, `energy`), `docs/redesign/shots-after-c2` 9, `photo-web-shots` 4 | `docs/design` md files mentioning real/live data: v3 2, v4 12, v5 13, energy 4 | Keep shots of the stub/fixture stack; **delete** any shot from the live stack. Default rule when unknown: a shot is public only if its folder's notes say stub/fixture (`:13001`, `tools/fixtures`), else delete. Task T3 checks per folder with the notes + a look |
| D16 | Owner quotes / "owner answers" in ADRs, retros, design | owner mentioned: ADRs 34/42, retros 15/36, design 38/76, specs 8/53, user-tests 4/4 | | "The owner" stays (already a role). Direct quotes (often Dutch, e.g. ADR 0039:124) become paraphrase; decisions stay |
| D17 | Owner's devices ("owner's iPhone", Mac mini…) | 38 | retros, delegation/process docs, memory-like notes | "the owner's iPhone" is a role: keep; second device owner (D4) neutralised |

**Secret-scan grep** (values never printed; files only):
- `github_pat_…` 5 hits, all test values (`FeedbackPropertiesTest`, `OpenCoachEnvironmentTest`, `FeedbackEndToEndTest`,
  `GitHubIssueClientTest`, `CrossUserIsolationTest`): obviously fake strings. Keep; allowlist by path in
  `.gitleaks.toml`.
- `sk-…` 1 hit, `docs/design/onboarding/proposal-fitness.md:41`: a URL slug, false positive. Allowlist the line.
- 44-char base64 (32-byte key) 1 hit outside lockfiles: `docker-compose.yml:111` `OPENCOACH_SECRETS_KEY`, the stub's
  throw-away key. Keep, with a comment saying so; allowlist by path+key.
- `ghp_/gho_`, `AIza`, `AKIA`, `xox?-`, `BEGIN … PRIVATE KEY`, JWTs: **0**. `.env` files: none tracked (not opened).

## 3. How the cleaned tree is produced

**P2 Option (a): clean in the private repo, publish `git archive` as one squashed commit.** Reasons:
- One tree, one truth: the private repo stays the working repo (§4.3), and what is public is exactly what is tested.
  An export script (b) would make the public tree a build artefact nobody runs tests on, and every new doc would need
  a new rewrite rule (and would leak until someone adds it).
- Future syncs are simple: each release, `git archive <tag>` → one commit on the public `main` with message
  "Sync from <short SHA>" (the public history is a series of snapshots). Public PRs are applied to the private repo
  as patches (`git am`) by the owner, then come back with the next sync.
- History keeps the old text but is never published (nothing is rewritten, §4.3).

**P3 Private-only paths** live in the private tree but are excluded from the archive with `.gitattributes`
`export-ignore` (the only "export rule", and visible in the tree): `deploy/runner/**`, `docs/private/**` (the
phase-2 "This repo's own server" section moves here), `tools/run-local.sh` (owner's Mac tool, R9). Nothing else.

**P4 Pre-export and CI gates.**
- `tools/public-check.sh` (lead): `git archive` to a temp dir, then (1) gitleaks `detect --no-git` with
  `.gitleaks.toml`, (2) a deny-list grep of the private categories (`tools/public-denylist.txt`, **export-ignored**
  itself, holding the real names/handles/paths as patterns so they never enter the public tree), (3) no
  `garmin-personal-api.json` / `personal-api-schemas.txt` present, (4) no file over 5 MB except the allowlist. Exit
  non-zero blocks the export.
- Public CI: a `secrets` job runs gitleaks (the CLI binary pinned by version + SHA-256, not `gitleaks-action`, which
  needs a paid licence for org-owned repos) on every push and PR. The private CI runs the same job, so a leak is
  caught before export.

**P5 CI runner and image home (R9).**
- GitHub: "We recommend that you only use self-hosted runners with private repositories" (fork PRs can run code on
  the runner): <https://docs.github.com/en/actions/hosting-your-own-runners/managing-self-hosted-runners/about-self-hosted-runners#self-hosted-runner-security>.
- Today all 7 jobs run `runs-on: [self-hosted, homeserver]` (`.github/workflows/backend.yml:59,89,131,164`,
  `frontend.yml:42,67,93`), push-triggered only. Ruling: `runs-on: ${{ fromJSON(vars.CI_RUNNER || '"ubuntu-latest"') }}`.
  The private repo sets the variable to the self-hosted labels; the public repo never does, and the runner stays
  registered **only** to the private repo, so a public job can never reach it. The label `homeserver` becomes
  `self-hosted, opencoach` (no hostname-like label). Public repo: GitHub-hosted runners (free for public repos, which
  also removes ADR 0017's spending-limit reason), `pull_request` runs `verify` only with `permissions: contents:
  read`, "require approval for first-time contributors" on, `publish` only `on: push` to `main` with
  `if: github.repository == '<public owner>/<repo>'`.
- Images: `IMAGE: ghcr.io/${{ github.repository_owner }}/opencoach-backend` (lowercased in a step) instead of the
  owner's namespace (`backend.yml:44`, `frontend.yml:35`, `deploy/compose.yml:19,60`). `deploy/compose.yml` reads
  `${OPENCOACH_IMAGE_PREFIX:-ghcr.io/<public owner>}`. The public repo becomes the image publisher; the private repo
  keeps publishing its namespace until the owner's server points at the public images (same two-name pattern as
  phase 1), then stops.

## 4. §4 step 8 files

- `LICENSE`: the verbatim AGPL-3.0 text from <https://www.gnu.org/licenses/agpl-3.0.txt> (downloaded by the lead,
  not retyped; compare SHA-256 with the FSF copy). Plus `NOTICE`: copyright line ("Copyright (C) 2026 the OpenCoach
  authors"), third-party credits (free-exercise-db, the three skill licences), "Garmin and Garmin Connect are
  trademarks of Garmin Ltd.; OpenCoach is not affiliated with Garmin", and that the Garmin spec is fetched, not shipped.
- `CONTRIBUTING.md`: how to build (stub profile first, no key needed, ADR 0006); the module rules (hexagonal); tests
  required and how to run them; never commit keys, real Garmin data or screenshots of real data; Garmin DTOs are
  generated, deviations only for observed cases; AGPL inbound=outbound (no CLA); the sync model (§3 P2: PRs are
  applied upstream and come back in the next sync).
- `SECURITY.md`: report privately via GitHub's "Report a vulnerability" (private vulnerability reporting enabled on
  the repo), never in a public issue; what is in scope (the `/api` Host/Origin/JSON filter ADR 0002 §6, auth, key
  handling, SSRF on integrations); supported = latest `main` image only; best-effort response, no bounty.
- `.github/ISSUE_TEMPLATE/`: `bug.yml` (version/SHA from About, install method, steps, logs **with keys and personal
  data removed**), `feature.yml`, `config.yml` (blank issues off; link security reports to SECURITY.md). A
  `pull_request_template.md` with the test checklist.

## 5. OWNER Qs (each with a default)

1. **Public GitHub home and repo name** (§1). Default: a new org `opencoach-app` (if free) with repo `opencoach`;
   images then `ghcr.io/opencoach-app/opencoach-*`.
2. **Father / Energie health context.** Keep any of it? Default: the feature's purpose stays in generic words, every
   family link and diagnosis detail about a real person goes (D5).
3. **Screenshots whose source is unclear** (D15): delete or keep after your look? Default: delete unless the notes
   say stub/fixture.
4. **Garmin key-creation T&C**: the text is only shown to you at key creation. If it explicitly allows sharing the
   documentation, P1 can be dropped. Default: P1 regardless (safe, and costs one task).
5. **Contributions**: accept PRs (with the patch-back sync) or issues only for now? Default: issues and PRs, no CLA.
6. **Creating the public repo** (§4, owner answer 4): confirm right before, after T8's check passes.

**Owner answers (2026-12-10):** Q1 `opencoach-app/opencoach`; Q2 generic words only (energy pacing for people with
limited energy, e.g. after an illness or injury; no family member, no diagnosis of a real person); Q3 delete unclear
screenshots; Q4 (implied by choosing auto-fetch) P1 regardless. Q5 not asked: the default (issues and PRs, no CLA)
applies. Q6 stays open until T9.

**Owner update (2026-12-11):** Q1 changed: the GitHub home is the org `limitlessrange` (the owner's home for all side
projects, a three-point shooter's nod), repo `opencoach`; images `ghcr.io/limitlessrange/opencoach-*`. Q6: the
exercise photos go in.

**Lead rulings on P5:** `runs-on: ${{ github.event.repository.private && fromJSON('["self-hosted","homeserver"]') ||
'ubuntu-latest' }}` instead of a repo variable: no GitHub setting to change, and a public repo can never pick the
self-hosted runner (it is registered to the private repo only). The runner label stays `homeserver` (renaming it means
re-registering the runner on the owner's server for no security gain).

**Lead rulings on P3 and T3:**
- `tools/run-local.sh` stays **public** (not export-ignored): it holds nothing personal, the README documents it for
  anyone on a Mac, and hiding it would leave dangling instructions. Its zone default is now the Mac's own zone
  (`/etc/localtime`, else UTC) instead of Amsterdam. `.gitattributes` export-ignores `deploy/runner/**`,
  `docs/private/**` and `tools/public-denylist.txt`. The phase-2 "This repo's own server" section of
  `deploy/README.md` moved to `docs/private/own-server.md`; the public README gets a generic "Updating automatically".
- T3 (`docs/adr/0039-phase3-screenshots.md`): keep all 853 images, delete none. The 286 shots whose folder notes did
  not say stub/fixture were each shown, by their content, to be synthetic (stub or fixture names, numbers and dates),
  which meets the owner's Q3 rule ("delete unclear ones"): none is unclear.

## 6. Task split and order (one module group per task; briefs per `process/delegation.md`)

| # | Task | Who | Heavy job allowed | Needs |
|---|---|---|---|---|
| T1 | P1 spec fetch + pin + flatten task; stub build; CI cache; remove committed spec and flattened file; README:247 and ADR 0001:58 stale paths | backend-implementer | `:garmin-client:test`, `:garmin-stub:test` | first: live-vs-committed compare |
| T2 | D1, D3 test values: synthetic usernames/repo in backend, mobile, frontend tests | test-writer (one per client group: backend; mobile+frontend) | changed test classes only | after T1 merged (serial builds) |
| T3 | D15 screenshot triage per folder: list keep/delete with reasons | ui-ux-designer (read-only look, no rebuild) | none | OWNER Q3 |
| T4 | D2, D4-D6, D8-D11, D16-D17 neutralisation of docs (ADRs, retros, design md, specs, next-levels, fixtures README, `.claude`, `agent-os`); `docs/private/` move; `.gitattributes` export-ignore | lead (docs) | none | OWNER Q2 |
| T5 | P5 workflows: runner variable, PR trigger, permissions, image owner expression, gitleaks job; `deploy/compose.yml` image prefix | lead (cross-cutting files) | none (CI proves it) | OWNER Q1 for the default |
| T6 | P4 `tools/public-check.sh`, `.gitleaks.toml`, deny-list | lead | none | T4, T5 |
| T7 | §4 step 8 files: LICENSE, NOTICE, CONTRIBUTING, SECURITY, issue/PR templates | lead | none | OWNER Q5 |
| T8 | Full verification on the merged tree (backend, frontend, mobile per CLAUDE.md), private CI green, `public-check.sh` green, `docker compose --profile stub` smoke from the **archive** dir | lead | the full builds, one at a time | T1-T7 |
| T9 | Create the public repo, push the squashed archive commit, enable private vulnerability reporting, set branch protection | owner + lead | none | **BLOCKED on the owner's explicit confirmation right before (OWNER Q6)** |

Order: T1 → T2 (serial, both build); T3, T4, T5, T7 in parallel with them (docs only, max two agents); T6 after T4+T5;
T8; retro; then T9 only on the owner's "go".
