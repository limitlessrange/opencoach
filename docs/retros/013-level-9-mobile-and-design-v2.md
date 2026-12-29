# Retro 013: Level 9 iPhone/iPad app (KMP + Compose Multiplatform) and design v2

Main led directly (retro 012 rule); one foundation/integrator agent (opus) with milestone messages; two workflows
for fan-out (design team: 3 researchers -> 3 concepts -> critic -> synthesis; screens: 4 builders -> 4 reviewers -> 4 fixes).

## Delivered
- ADR 0012 (native client, origin `app://garmincoach`, key stays web-only), ADR 0013 (`/api/history`).
- Design v2 "Instrument" (`docs/design/v2/`): research on Apple, Garmin/Fitbit, WHOOP/Oura and explainable charts;
  cool grey / near-black, Archivo, ink as the only interactive colour, metric colour + shape, every chart with a
  takeaway, your-normal band and a labelled today marker; not the Claude/AI look.
- `mobile/`: shared (REST, DTOs, NL/EN, text logic) + mobile-ui (theme, components, 5 tabs + Lichaam + settings) +
  iosApp; iPhone tab bar, iPad sidebar/rail with list+detail; Dynamic Type, Reduce Motion, Increase Contrast.
- Tests: backend 1292 (core 544, client 114, stub 203, app 431), mobile shared 128 jvm + 128 iOS sim, ui 2 + 2;
  xcodebuild for the simulator OK; simulator shots of every tab on iPhone 17 and iPad Pro 11".
- -Werror kept everywhere: Compose MP 1.12.2's duplicate klibs fixed at the root (substitution, ADR 0012 §7); the
  user's "Allow" for an exception was not needed.

## What went wrong
- Disk filled (9 GB free -> 0) during the first iOS build: Docker crashed and left zeroed postgres lock files; the
  user's backend was down ~10 min. Fixed by moving the lock aside, recreating the container (volume untouched),
  pruning Docker build cache and old `gc-*` stacks. **Rule:** every heavy build checks `df -h /` first and stops
  below 6 GB; one simulator at a time; JVM snapshots for parallel builders (no K/N link).
- One backend run failed on a Testcontainers connection timeout (ConnectionEndToEndTest context load) right after
  Docker had been restarted; the full re-run was green. Recorded as an infra flake, not fixed in code.
- Parallel screen builders only ran JVM tests: Kotlin/Native rejected their backtick test names; the integrator fixed
  it. **Rule:** builders also run `:shared:compileTestKotlinIosSimulatorArm64`.
- App.kt merge conflicts (each builder's one-line hook): resolved by main; next time give the shell one hook point
  per screen up front.

## Deferred
- The web app still has the Level 6/8 look; adopting v2 there is a separate level (tab set incl. Dagboek).
- No XCUITest smoke test; writes were tested in shared tests + curl, not by tapping. No device run (user's step).
- iPad landscape only via JVM snapshots (simctl cannot rotate); iPad portrait shows Wat werkt pushed, not split.
- Workout list shows type names, not activity names; warming-up/missing-factor layouts only unit-tested.
- Home-screen widget and morning reminder (native Swift) not built.
