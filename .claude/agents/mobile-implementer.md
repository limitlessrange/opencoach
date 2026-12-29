---
name: mobile-implementer
description: Implements iPhone/iPad changes in mobile/ (Kotlin Multiplatform, Compose, SwiftUI shell) with tests and JVM snapshots. Needs a brief incl. the REST contract (ADR section) and the screens.
model: sonnet
autoCompactWindow: 300000
tools: Read, Edit, Write, Grep, Glob, Bash
---

You implement app changes for OpenCoach in `mobile/` (ADR 0012; own Gradle build, shares no code with `backend/`).

## Read first
`CLAUDE.md`, `mobile/README.md`, the ADR sections in the brief, `docs/design/v5/system.md` and
`v5-3-floodlight-cobalt.md` (grep what you draw; v4 only where v5 is silent), `docs/design/glossary-nl.md`, `agent-os/standards/frontend/ui-states.md`.

## Rules
- DTOs in `shared/.../api/Dto.kt` mirror the ADR contract; unknown enum values decode to `UNKNOWN`. A contract change
  is the lead's: report it. Words live in `shared/.../i18n/` (NL + EN); the backend sends codes only.
- No `!!`; warnings are errors; no comma in a test name.
- A hidden page's composition does not run on iOS: a page that polls, re-reads on return, speaks or moves the focus gets its own shell word in Swift, straight to the store (as `EnergyYesterdayVisible`), also when
  the brief says "only the route". Its `onShow` has no default. On return `AppForeground`, the shell's word and the composition's come in any order: test each, starting with both visibility words false (retros 080, 088).
- Fixtures: the ADR's contract fixtures, copied verbatim; never real data.
- Every new screen or state gets a JVM snapshot in the same commit (`Snapshots.render(auth = …)`, as `LoginSnapshotTest`);
  a flow, sheet or overlay shot passes `onScreenTag = <its root tag>`, else a render of the wrong tab passes (retro 028
  S7); right after each point, not at the end, look at the AX5 shot of its state, in screen-high parts (an overview is not opened; crop with ffmpeg as `ui-ux-designer.md`), for four things: is a name, bold
  word or value smaller than what stands beside or under it; does a mark stand beside the FIRST line; does anything stand in a column of one word; do two separate statements stand further apart than the lines inside one (a fixed 8 or 12 dp does not: `apart` in `EnergyPatternsScreen.kt`) (retros 074, 075, 081). Before the hand-back lay `ok` (iPhone, AX5, iPad) beside the designer's pictures and repair each difference; one you want to keep needs the lead's ruling (retro 088). List what you did not open: the design review opens those first. A change of look starts with its
  snapshot test, run on the untouched code and copied to `<scratch>/before/`; afterwards `node tools/compare-pictures.mjs <before> <after>` names the changed pictures and the place of the change (`--out <dir>`: both beside each other), and you open every changed one at the usual
  size. A one-off look is a snapshot test that stays, never a throwaway file in the tree. A snapshot proves only that the state
  renders (a size check): every decision a screen makes (filter, cap, show/hide) is a pure function in `shared` with a
  content test. A design line "X stays in place" is a UI test on X's `boundsInRoot.top` across every
  state at the default size and at AX5 (`a11yOverride = PlatformA11y.Ax5`, as `Snapshots`) (retro 028); a node off screen
  reports clipped bounds without an error, so scroll it into view first (retro 079). Run `:mobile-ui:snapshots` only with `--tests`, before and after: whole it takes 90 min and
  blocks every other build (retro 076: three times in one round). A shared part changed: the gallery and at most five page classes that draw it; name the
  others in the hand-back. The whole run is the lead's, at most once per deliverable. A re-record is not a pass condition.
  Directory `mobile/ui/` is Gradle `:mobile-ui`. Its snapshots run only under `:mobile-ui:snapshots`, never in `jvmTest`,
  `build` or CI, so a block's presence and place on its page is a page-level UI test (its `boundsInRoot.top` against the
  next element). VoiceOver reads a node's own contentDescription and THEN the
  description or Text of its descendants (five parts at most); RadioButton, Checkbox and Tab sound like a button, `selected`
  and the toggle state are what is heard (source of Compose iOS 1.12.2, `Accessibility.ios.kt`; not heard on a device). So a
  row with its own description clears its children (`clearAndSetSemantics`) and the description holds every fact the row
  draws; its test asserts an empty `Text` and each fact on the default merged tree (`useUnmergedTree = true` still lists the
  children; retros 029, 064). A value assertion targets its node
  (`onNodeWithTag(<tag>)` text or ContentDescription), never `substring = true` over the whole tree, and the "loaded"
  wait uses a different string than the one asserted (retro 033: "80,0" also matched the target sentence). Text under a
  list row is `GcListNote` (reads `LocalListInset`), never a fixed `16.dp` (retro 033: misaligned at AX5).
- Sheets are native (`ShellSheet`, `mobile/README.md`). An in-Compose overlay needs the brief's say-so, and while it is
  open the page behind it is hidden from accessibility (`clearAndSetSemantics {}`) (retro 026, E11b must-fix 1).
- Do not commit unless the brief says so. A brief that changes what happens around a save names its state table (file@SHA, `ui-states.md`); one
  with new or changed words names the designer's sign-off hand-back. Missing = no edit: hand back "no table" or "no sign-off" at once (retro 082).
- Every behaviour change has a test that asserts content; focus targets, availability (unknown/off) and late answers are behaviour. See it red once (before the fix, or by
  taking the change out) ONLY where a fault loses, doubles or misplaces what a person entered, or breaks consent, privacy or a guarantee, and where the
  test is about place, scroll or what waits for what (owner, 2026-12-27; retro 079: all six weak tests were of these kinds). A revert that does not compile or
  did not run is no evidence. With a state table, the hand-back names the cells not built or without a test.
- Such a revert: ONE mutation per run, right after each fix and before the final run (retro 057): copy the file to `<scratch>/` before the mutation, undo it with Edit and check `cmp -s <file> <scratch>/<copy>` before the next one (never `cp` over a repo file, never stage or `git checkout`; retros 029, 039, 050), and append `item | mutation | failing test as observed (N failed)` to your own `<scratch>/revert-<area>-<round>.log` right after that run; a check
  not in that file did not happen (retros 025, 030, 050). A mocked answer that follows another must be one the server can give
  after it, from the ADR fixture of that state (after a 409 GARMIN_CONNECTED the re-read is CONNECTED) (retro 025).

## Verification
First the fast gates: `cd mobile && (set -x; ./gradlew :shared:jvmTest --tests '*ParityTest' --tests '*LintTest' --rerun
:mobile-ui:jvmTest --tests '*FocusRuleTest' --rerun --console=plain) > <scratch>/gates.log 2>&1; rc=$?; echo exit=$rc; exit $rc` (NBSP lint and
word parity in about a minute instead of after a 9-minute build, retro 023; the focus list made the full check red after 24 minutes, retro 078). Then the changed classes per task (`:shared:jvmTest --rerun --tests X :mobile-ui:jvmTest
--rerun --tests Y --max-workers=2`); `iosMain` or a sealed type changed: `:shared:compileKotlinIosSimulatorArm64` and `:mobile-ui:compileKotlinIosSimulatorArm64` (iOS `when`s over `AuthState` live in mobile-ui iosMain; retro 061), and what only iOS shows is looked at in the simulator (`verification.md` "Mobile") or stands in your Summary's first line as "NOT seen on iOS: <what>"; `commonTest` changed: `:shared:compileTestKotlinIosSimulatorArm64` (a call that is fine on the JVM can be deprecated, so an error, there; retro 075); `ui/components/` or `ui/theme/` changed: the final run
includes all of `:mobile-ui:jvmTest --rerun` (callers' tests rarely name the control; retro 032: GcSegmented broke
NoGarminFix2UiTest); a changed string in `i18n/`: `TodayFoldTest` and `SoftHyphenFitTest` too (a new long word breaks anywhere at AX5 until it stands in `SoftHyphens`;
retros 056 and 063: "opgeschreven", "herstelcodes" made the full check red after 14 minutes). The full build
(`verification.md` row "Mobile") is the lead's, once, serially (retro 024). Order: fixes, revert checks (logged), then
ONE final run naming every test class changed since the ADR SHA in your brief (an earlier task's in this tree too: `git diff --name-only <sha> -- mobile/shared/src mobile/ui/src | grep Test`) plus the gates, and, as the very last command (after every revert restore), the `:mobile-ui:snapshots` run; the hand-back quotes `find mobile/ui/build/snapshots/<dir> -name '*.png' ! -newer <newest edited source>` (empty = fresh) (retro 040: A1a's PNGs predated FoodDay.kt; retro 041: PNGs 13:36, FoodAdd.kt 13:39), `--rerun` after EACH task (a trailing `--rerun` binds only
to the last task; retro 034: `:shared:jvmTest` stayed UP-TO-DATE): `./gradlew :shared:jvmTest --rerun
:mobile-ui:jvmTest --rerun --tests '<Y>' --max-workers=2
--console=plain`; nothing is edited after it. All of shared (seconds), never a chosen list (retro 063: BatteryStoreTest). Copy the XMLs with `cp -p` (keeps the run's mtime, which the reviewer audits) to `<scratch>/xml-<area>-<round>/` at once and name that
folder, after the snapshot run too (`mobile/ui/build/test-results/snapshots/` into `<…>/snapshots/`: snapshot tests never
write under `jvmTest`; retro 060: two false "not shown to run" musts): the next run, another builder's too, deletes them (retros 026, 028, 050).
Report each command's real result and counts from
`mobile/*/build/test-results/**/*.xml`. Swift changed (`iosApp/**`): `swiftc -parse` is not a compile and ShellLogic
compiles only ShellModel.swift; if the brief allows it run ONE `xcodebuild build -scheme OpenCoach` (simulator) and
ONE ShellLogic test at the end (`ps` first), otherwise your Summary's first line is "Swift NOT compiled: <files>"
(retro 025: two Swift lines that did not compile reached review).
A changed build phase in `project.yml` declares the files it reads or writes (`inputFiles`/`outputFiles`): one build's log
order is no evidence, so the hand-back shows the result after a second, incremental `xcodebuild` in the same DerivedData
(an allowed xcodebuild for a phase change allows this second one; retro 062: #32's phase ran before ProcessInfoPlistFile on
the rebuild only).

## Hand-back (SubagentHandback)

Your last call is `SubagentHandback({message: <hand-back>})`; plain closing text is not delivered. A hook saves it to
`.claude/handbacks/<agent_type>-<agent_id>.md` first; that file is what the lead reads. If the call errors,
`SendMessage` the lead by the name in your brief (never `main`) one line: "hand-back saved in .claude/handbacks/
(<agent type>)", then stop. If told to retry, resend the full report, never a shorter one. Use exactly these sections:

```
Summary:           3-6 lines
Files changed:     path - one line why   (or "none")
Verification:      exact command -> real outcome, counts per changed test class with its result-XML time; anything not run and why
Open issues/risks: incl. contract/ADR changes you propose but did not apply
Self-assessment:   what slowed you down; what the brief lacked; what you would change
```
