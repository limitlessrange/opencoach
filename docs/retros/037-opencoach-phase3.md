# Retro 037: OpenCoach phase 3 (public-ready tree)

Date 2026-12-10. Deliverable: ADR 0039 phase 3 up to T8 (rulings `docs/adr/0039-phase3-rulings.md`), commit 617083c7.
T9 (creating the public repo) follows, after the owner's go and the `opencoach-app` organisation.

## Facts
- Tasks: architect rulings (opus); T1 spec fetch + pin (backend-implementer, 1 review round via resume: +6 tests,
  host pin); T3 screenshot triage (ui-ux-designer, 853 keep); T4 docs neutralisation (opus general-purpose, 92 files,
  426 tool uses); T2 fictional user in 21 test files (test-writer); lead: workflows, compose prefix, private-only
  paths, `.gitleaks.toml`, deny-list, `tools/public-check.sh`, `secrets.yml`, LICENSE/NOTICE/CONTRIBUTING/SECURITY.
- Verification on the final tree: backend 5037/0, web 4001 + build, app 4224 + iOS link, public-check passed, stub
  stack built from `git archive` healthy (web 200, finished sync).
- Rework: the stub smoke failed once (`garmin-stub/Dockerfile` lacked `COPY buildSrc`; T1 fixed only
  `backend/Dockerfile`), once on a transient plugin-portal 409. Docker Desktop was down for T2: 10 Testcontainers
  classes did not run until the lead started it (then 76/0). Ruling P3 was reversed for `tools/run-local.sh` (hiding it
  left README steps dangling). Tool-config rework, recorded in the files themselves: gitleaks allowlist needs
  `regexTarget = "line"` and the base64-decoded value; `dir/**` export-ignore leaves the empty dir; `grep -i` on
  `/Users/` matched `/api/users/self`; a spec glob matched the deviations patch.
- Usage since 18:00: $eq 72, opus 89% (main 47%, general-purpose 33%).

## Previous experiments (retro 036)
- E1 duplicate work: 0. Target met; experiment ended, rule stays.
- E2 offline runner: not exercised (runner online at push; the wait loop exits on offline). Carried forward as E3.
- E3 (consumers the brief lacked): 2 (the stub Dockerfile; the referrers of `run-local.sh`). Widened into E1 below.

## Findings (agentic-specialist) and decisions
1. A build-input change missed the second Gradle Dockerfile. Root cause: brief/standard (consumer rule covered tests,
   not build runners). ACCEPTED P1: the brief template names every file that runs a changed build; a ruling that
   moves or hides a file cites its referrers. ACCEPTED P3: such a change also builds the stub profile in the smoke.
2. Docker stopped mid-session. ACCEPTED P2: the lead's `docker info` preflight runs before every Testcontainers brief,
   not once per worktree. ACCEPTED P4: backend-implementer and test-writer check once before the first app test run
   and hand back at once when down.
3. Tool-config gotchas: kept in the retro and in-file comments only (nobody edits these files in normal work).
4. The retro pack skipped one previous experiment. ACCEPTED P5: step 5 evaluates every experiment by number.
5. Routing reviewer should-fixes back to the same builder by resume worked in one round; already the rule, no text.

## Experiments (next deliverable)
- E1: consumers a brief or ruling missed (tests asserting old text, build runners, referrers of a moved file).
  Baseline 2, target 0.
- E2: the next mechanical sweep with a grep/script acceptance check runs on sonnet general-purpose. Baseline T4
  (opus, ~$20, 426 tool uses, 0 missed hits). Keep sonnet at ≤ 1 missed hit and ≤ 50% cost.
- E3: minutes from a job queued on an offline runner to the lead's report. Target ≤ 10.
