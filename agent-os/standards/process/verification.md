# Verification

A test only counts if it ran in this invocation.

Never run `./gradlew --stop`, `pkill`/`killall` (any pattern) or kill a process you did not start: Gradle daemons are
shared per machine (`--stop` killed the user's backend twice, retro 008) and other sessions run in sibling worktrees.
Stop your own process by its port: `kill $(lsof -t -iTCP:<own port> -sTCP:LISTEN)` (retro 017: `pkill -f` by main and
the designer). Never run a test or build through a pipe (`| tail`, `| grep`): it hides the exit code and cuts
failure names (retro 018: an unnamed web failure could not be classified). Write it to a file:
`(set -x; <cmd>) > <scratch>/<name>.log 2>&1; rc=$?; echo exit=$rc; exit $rc` (the log starts with the exact command, filters
included; retro 028) as the call's LAST command; read the exit and the file before any commit or next step (retro 042:
a commit chained after a typecheck that exited 2). Never end on the echo: its 0 becomes the
result of a background task (retros 047, 048: a failed app build reported as "exit code 0"). `<scratch>` is the scratchpad's folder named after your agent type
(`<scratchpad>/backend-implementer/`, the lead `lead/`): parallel builders share one scratchpad (retro 057: two wrote
`revert-security-1.log`). Use a new `<name>` per run so a
failure's log survives the re-run (retro 023: 13 GarminClientDataSourceTest failures, messages lost). Before your
hand-back, stop every server you started, by its port; one you cannot stop goes under Open issues with its port.

| Area | Command |
|---|---|
| Before main (lead) | `tools/verify.sh --wait` on the committed, merged branch (ADR 0017 D3): runs the rows below for the areas that differ from `origin/main`, refuses cached tests, keeps a receipt per area in the shared git dir. `--plan` shows what is needed. Exit 1 = a check failed (the log path is printed), 2 = not runnable (uncommitted files, behind main), 75 = machine busy or on battery. Not covered: Swift (`ShellLogic`, `xcodebuild`), simulator, stack smoke: their rows still apply |
| Backend (all) | `cd backend && ./gradlew build test --rerun --max-workers=2 --console=plain`: `--rerun` forces every `test` task, compilation is reused when up to date (`--rerun-tasks` also redoes codegen and all compiles: slower, no extra evidence) |
| Backend module | `./gradlew :core:test --rerun` / `:garmin-client:test --rerun` / `:app:test --rerun`. Options bind per task: `:core:test --rerun --tests A :app:test --rerun --tests B` (retro 024: `:core:test :app:test --rerun --tests X` left core UP-TO-DATE) |
| Frontend | `cd frontend && npm run lint && npm run typecheck && npm test && npm run build` |
| Mobile | Disk check: CLAUDE.md "Machine resources". Kotlin/Native leaves `included*`, `cstubs*`, `protocols*`,
`native_compiler_runInProcess_report*` in `$TMPDIR` (~158 MB per iOS link; 26 GB in retro 023): the lead deletes those
older than 60 min while no mobile build runs, never with `./gradlew --stop`. `cd mobile && ./gradlew build --rerun-tasks --max-workers=1 --console=plain -Dorg.gradle.jvmargs=-Xmx6g` (6–14 min, retros 027, 028; 2 workers ran out of heap in `linkReleaseFrameworkIosSimulatorArm64`, retros 026, 027; it can pass 600 s: `run_in_background` with `timeout: 3600000` (a background timeout kills the build; 600000 killed it at 10 of 15 min, retro 033), output to a file, wait in the foreground, retro 020; a killed JVM leaves `mobile/hs_err_pid*.log`: delete it; the iOS framework link runs out of the default 2 GiB heap; jvm + `iosSimulatorArm64Test`; `:shared:jvmTest` alone is not a pass: Kotlin/Native rejects test names the JVM accepts, e.g. with `,`, retro 017). Swift shell or route change, or Kotlin that sends the shell a new route or argument (`navigate(…)`, no Swift in the diff; retro 046: a link dead for three days): `xcodegen` + `xcodebuild … build` as in `mobile/README.md`; then the lead (one simulator at a time) taps through the changed flow in the simulator against the stub via T3 device tools (`device_list`/`device_open`, launch args to the stub); a builder lists it under "Not verified" (retros 018, 025) |
| Server backup | `tools/backup-test.sh` (a change in `deploy/backup.sh` or `deploy/compose.yml`): a Docker stack with the published images, a heavy job; ports 30233 and 30234 must be free |
| Stack smoke | First `lsof -nP -iTCP:8080,3000 -sTCP:LISTEN` + `docker compose ps`: if something you did not start is there, don't stop it; report the smoke blocked. Then `docker compose --profile app up -d --build`, `curl localhost:8080/actuator/health`, `/api/sync/status`; tear down only your services, never `down -v`. A build-input change (`buildSrc`, settings, catalog, wrapper) also builds `--profile stub ... --build garmin-stub` (the app profile never builds `garmin-stub/Dockerfile`; retro 037) |
| Integration | architect, after both leads merge: real frontend + real backend on own ports/containers against a COPY of the real DB, never the user's compose DB; contract checker over all days (counts only) + `tools/screenshot.mjs` per route. Auth on over plain HTTP: set `OPENCOACH_AUTH_COOKIESECURE=false`, else curl and browsers drop the Secure cookie (retro 019: a false negative). Restarting the user's backend applies pending migrations to their real DB: main/user decide, naming the `V<n>`. At the end, remove the copy container and delete every dump (`docker rm -f <copy>`, `rm <scratch>/*.dump`) and say so in the done report (retro 020) |
| UI layout | `node tools/screenshot.mjs <url> --widths 360,1440,3440 --schemes light,dark --out <dir>`: own headless Chrome, PNG per combo + JSON line; exit 1 on horizontal overflow. Serve the route with the stub stack, with `next build && next start`, or with `next dev` opened as `http://localhost:<port>`, never 127.0.0.1 (Next 16 blocks dev requests from other hostnames, `allowedDevOrigins`: the old "no data"; `next dev` is not a heavy job; retro 026). Pass `--wait-for <a selector that renders only with data>`; one that never matches exits 1 (retro 034: two rounds; retro 039: `.food-micros` exited 0). `--eval` takes an expression: for `await` pass `(async () => { …; return x })()`. Web sheets are `div[role=dialog]`. Use the exit code; any grep over its JSON must first match a known positive (retro 007: wrong field, always 0). Read the PNGs. Standard widths: phone 360, desktop 1440, ultrawide 3440 (user's monitor, U9). Screenshot only changed routes; 3440 only when the grid/layout changes (else 360,1440). A NEW route, or one that embeds another route (iframe, preview), is shot in its first round at 360, 1440, 1920 and 3440 (retro 025: the step-2 preview collapsed into the sidebar from ~1650 px, found in round 3). Text on text (retro 032 addendum): every run prints `OVERLAP <route> <width> <scheme> n=…` (`--strict-overlap` exits 1 on any); the app's `:mobile-ui:snapshots` writes `<shot>.overlaps.txt` next to a PNG only when it finds an overlap (no file = none, Snapshots.kt:192-195). A UI change's hand-back lists every remaining OVERLAP line and `.overlaps.txt` with a judgement (known non-bugs: a dialog or a pinned bar over page text); a design review opens each one |
| Data for UI/design | Against the garmin-stub by default (`docker compose --profile stub up -d --build garmin-stub postgres-stub backend-stub frontend-stub`, :13001). Real data only for the architect's integration check, with the user's consent, counts only. Never `down -v` in the user's project (deletes real `postgres-data`). Never `down`, `rm`, `stop` or `restart` services of the DEFAULT project (`garmincoach-*`, the user's real `postgres`/backend): only your own `-p gc-<role>` stack, always with `-p` (retro 009: the real postgres container was removed) Concurrent stacks use a compose project and ports per role (`-p gc-<role>`, `STUB_FRONTEND_PORT`/`STUB_BACKEND_PORT`/`STUB_GARMIN_PORT`): architect 13001/18081/18090 (defaults), frontend-lead 13101/18181/18190, backend-lead 13201/18281/18290, designer (`-p gc-design`) 13501/18581/18590; `lsof` them first, a listener you did not start = stop and report (retro 008: a lead's smoke wrote into the other lead's stub DB). A multi-step write flow is walked on the stub stack with a seed in `tools/stub/`: the fixture server is stateless, every PUT answers one file (retro 025). A new or changed `tools/stub/*.sql` seed is run in the same task by a Testcontainers test on the migrated schema (as `WeighDaysSeedTest`); the ADR gives the seed to the backend builder, not to the lead's foundation step (retro 042: `coach-usage-seed.sql` failed first at the smoke test) |
| Garmin real data | After a live sync (first, or after a spec/patch/endpoint change) the lead runs `tools/garmin-shape-check.sh`: every stored `raw` vs the effective spec, paths and counts only, never values; the export is deleted. Fixtures written from the spec prove spec conformance, not reality. A stream that never mapped has no raw rows: use its WARN shape log (ADR 0003 §2a) |

Test counts:
```bash
find backend/*/build/test-results/test mobile/*/build/test-results -name '*.xml' | xargs grep -ho 'tests="[0-9]*"[^>]*failures="[0-9]*" errors="[0-9]*"'
```

- `UP-TO-DATE` or `FROM-CACHE` on a `test` task = not run = no evidence. Level 1 had a "green" review built entirely
  from cache.
- Load (ADR 0007 W5): a frontend run counts only if the `uptime` 1-min load is below `sysctl -n hw.ncpu` at its start
  and the run is green with the default config; record the load with the result. A TIMEOUT failure under higher load
  is re-run on a quiet machine. An assertion failure is never excused by load: it is a flake (below).
- Docker down -> `:app:test` cannot run: report "app tests NOT run", never green.
- Sleep (retro 043: two full backend runs killed by the background limit, ~2 h): on battery with the lid closed the Mac
  sleeps and `caffeinate` cannot stop it. A run of more than 5 min starts only when `pmset -g batt | head -1` says
  `AC Power`, as `caffeinate -dims <cmd> > <scratch>/<name>.log 2>&1` (caffeinate passes the exit code through,
  checked); on battery, ask the owner and do light steps meanwhile. A killed or stalled run, or an agent
  that died on `ENOTFOUND` (retro 045), whose log has `clock leap detected`, or whose window shows
  `pmset -g log | grep -E 'Entering Sleep|Wake from'`, slept: re-run or resume it, never call it a hang, load, a failure or a
  network problem (retro 053: "busy machine", 443 of the 450 min asleep).
- Report the exact command and the real outcome (pass/fail + counts). Paste failures, don't paraphrase.
- Never disable, `@Disabled`, or weaken a test to get green.
- A failure that does not reproduce is reported as FLAKY and fixed (N-run baseline that KEEPS the failing test XML,
  root cause before fix, N-run proof after; e.g. 30 runs of that class), never re-run away. A re-run is diagnosis, not verification (retro 005). An agent never calls a failure "unrelated": it names the test under Open issues. A test already recorded as possibly flaky that fails again is fixed (test-writer, the procedure above) before the next deliverable's first brief (retro 019: TodayView.test.tsx, second time).
