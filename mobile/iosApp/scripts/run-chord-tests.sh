#!/bin/bash
# Runs the ⌘-chord UI tests of the shell (`ShellChordUITests`) one at a time, each on a freshly booted simulator.
#
# Why: a headless simulator stops delivering ⌘ chords (typeKey with .command) to the app on the same boot once a test has used the
# on-screen keyboard, so the chord tests only pass as the first test after a boot (seen on main and on this branch alike). The fixture server
# must be running: `node tools/fixture-server.mjs --port 18399 --scenario accepted`.
#
# Usage: scripts/run-chord-tests.sh <simulator-udid> [derived-data-path]
set -uo pipefail
SIM="${1:?usage: run-chord-tests.sh <simulator-udid> [derived-data-path]}"
DD="${2:-build/dd}"
cd "$(dirname "$0")/.." || exit 1
status=0
for t in testCommandNumbersFollowTheFiveTabs testKeyboardCommands testTheVandaagLineFocusesTheComposerOnTheSecondUseToo; do
  xcrun simctl shutdown "$SIM" 2>/dev/null
  sleep 3
  xcrun simctl boot "$SIM"
  xcrun simctl bootstatus "$SIM" -b >/dev/null 2>&1
  sleep 15
  echo "== $t"
  xcodebuild test -project OpenCoach.xcodeproj -scheme OpenCoach -destination "platform=iOS Simulator,id=$SIM" -derivedDataPath "$DD" \
    -only-testing:"OpenCoachUITests/ShellChordUITests/$t" 2>&1 | grep -E "Test Case .*(passed|failed)|error:|TEST (SUCCEEDED|FAILED)"
  [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
done
exit $status
