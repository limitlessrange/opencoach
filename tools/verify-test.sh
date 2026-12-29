#!/usr/bin/env bash
# The cases of tools/verify.sh (BL-235, retros 049 and 052), in a few seconds and without a build: a throwaway repository with
# its own origin, and stand-ins for the checks and for the machine (ps, df, uptime, pmset). Run it after a change of verify.sh.
#
#   tools/verify-test.sh        exit 0 = every case as expected, 1 = not
set -uo pipefail

SCRIPT="$(cd "$(dirname "$0")" && pwd)/verify.sh"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_SYSTEM=/dev/null
export GIT_AUTHOR_NAME=test GIT_AUTHOR_EMAIL=test@example.invalid GIT_COMMITTER_NAME=test GIT_COMMITTER_EMAIL=test@example.invalid
unset OPENCOACH_ON_BATTERY   # this test also runs inside a full check that has it
failed=0

# --- stand-ins; a case sets DURING (runs inside the backend check), WAITING (runs while verify.sh waits), and what the rest prints
BIN="$TMP/bin"
mkdir "$BIN"
stand_in() { { echo '#!/usr/bin/env bash'; cat; } > "$1"; chmod +x "$1"; }
stand_in "$BIN/ps" <<<'echo "${PS:-}"'
stand_in "$BIN/df" <<<'printf "head\nx 1 1 %s 1 /\n" $((${FREE_GIB:-100} * 1048576))'
stand_in "$BIN/uptime" <<<'echo "load averages: ${LOAD:-0}.50 1.00 1.00"'
stand_in "$BIN/pmset" <<<'echo "Now drawing from '"'"'${POWER:-AC Power}'"'"'"'
stand_in "$BIN/caffeinate" <<<'true'
stand_in "$BIN/docker" <<<'true'
stand_in "$BIN/shellcheck" <<<'true'
stand_in "$BIN/actionlint" <<<'true'
stand_in "$BIN/xcodegen" <<<'true'
stand_in "$BIN/xcodebuild" <<<'echo "Executed ${TESTS:-5} tests, with 0 failures (0 unexpected)"; exit ${XCODE:-0}'
stand_in "$BIN/sleep" <<<'/bin/sleep 0.1; eval "${WAITING:-}"; rm -rf .git/verify.lock'

commit() { git -C "$1" add -A && git -C "$1" commit -qm "$2"; }   # <clone> <message>

fresh() { # a new origin, the clone under test in $TMP/work with one change in backend/app, and $TMP/other for another session
  rm -rf "$TMP/origin" "$TMP/work" "$TMP/other"
  git init -q -b main --bare "$TMP/origin"
  git clone -q "$TMP/origin" "$TMP/work" 2>/dev/null
  cd "$TMP/work" || exit 1
  git checkout -qb main 2>/dev/null
  mkdir -p tools backend/app docs/adr mobile
  stand_in mobile/gradlew <<<'true'
  cp "$SCRIPT" tools/verify.sh
  stand_in tools/public-check.sh <<<'true'
  stand_in tools/repo-check.sh <<<'echo "repo-check against $1"; exit ${REPO:-0}'
  stand_in backend/gradlew <<<'echo run >> "$RAN"; echo "> Task :app:test ${TASK:-}"; cd ..; eval "${DURING:-}"'
  echo 1 > backend/app/A.kt; echo 1 > docs/note.md; echo 1 > docs/adr/cases.json
  commit . start
  git push -q origin main
  git clone -q "$TMP/origin" "$TMP/other"
  echo 2 > backend/app/A.kt
  commit . work
}

# <name> <exit code> <text in the output, or ''> <backend receipt: yes|no> <backend check ran: yes|no> [arguments of verify.sh]
expect() {
  local name=$1 code=$2 text=$3 receipt=$4 ran=$5 got problem=""
  shift 5
  export RAN="$TMP/ran"
  rm -f "$RAN"
  PATH="$BIN:$PATH" tools/verify.sh "$@" > "$TMP/out" 2>&1
  got=$?
  [ "$got" = "$code" ] || problem="exit $got, not $code"
  [ -z "$text" ] || grep -qF -- "$text" "$TMP/out" || problem="$problem; not in the output: $text"
  [ "$(compgen -G '.git/verify-receipts/backend-*' >/dev/null && echo yes || echo no)" = "$receipt" ] || problem="$problem; receipt, expected $receipt"
  [ "$([ -f "$RAN" ] && echo yes || echo no)" = "$ran" ] || problem="$problem; the check ran, expected $ran"
  [ ! -e .git/verify.lock ] || [ -n "${LOCK_STAYS:-}" ] || problem="$problem; the lock was left behind"
  if [ -z "$problem" ]; then echo "ok    $name"; else echo "WRONG $name: $problem"; sed 's/^/        /' "$TMP/out"; failed=1; fi
}
held() { mkdir .git/verify.lock && echo $$ > .git/verify.lock/pid; }   # as if another verify.sh runs; the sleep stand-in frees it

# --- one run ---
fresh; expect "nothing changed outside: green, with a receipt" 0 "all green" yes yes
expect "the same code is not tested twice" 0 "nothing to run" yes no
expect "--check finds the receipts" 0 "" yes no --check HEAD origin/main
fresh; expect "--check without a receipt refuses" 3 "no receipt for: public backend" no no --check HEAD origin/main
fresh; expect "--plan runs nothing" 0 "backend: to run" no no --plan
expect "a commit no review names is listed" 0 "no review names" no no --plan
mkdir -p .claude/handbacks; git rev-parse --short=9 HEAD > .claude/handbacks/reviewer-x.md
if grep -q "no review names" <<<"$(PATH="$BIN:$PATH" tools/verify.sh --plan)"; then echo "WRONG a reviewed commit is listed"; failed=1; fi
first=$(git rev-parse --short=9 HEAD~1); echo y >> tools/verify.sh; commit . y; mid=$(git log -1 --format=%h); echo z >> tools/verify.sh; commit . z
echo "Reviewed: $first..$(git rev-parse --short=9 HEAD)" > .claude/handbacks/reviewer-x.md
if grep -q "no review names" <<<"$(PATH="$BIN:$PATH" tools/verify.sh --plan)"; then echo "WRONG a commit inside a reviewed range is listed: $mid"; failed=1; fi
unread=$(git log -1 --format='%h %s'); echo w >> tools/verify.sh; commit . w
printf 'Reviewed: %s..%s\nNot read: %s..%s\n' "$first" "$mid" "$mid" "$(git rev-parse --short=9 HEAD)" > .claude/handbacks/reviewer-x.md
expect "a commit after the reviewed range is listed, also when a range the reviewer did not read holds it" 0 "no review names $unread" no no --plan
fresh; mkdir -p mobile/iosApp/OpenCoach; echo x > mobile/iosApp/OpenCoach/A.swift; commit . x
expect "a Swift change needs its own tests" 0 "swift: to run" no no --plan
fresh; mkdir -p mobile/iosApp/scripts; echo x > mobile/iosApp/scripts/a.txt; commit . x
expect "a script next to it does not" 0 "swift: not needed" no no --plan
fresh; mkdir -p backend/core/src/main/kotlin/dev/opencoach/core/notify; echo x > backend/core/src/main/kotlin/dev/opencoach/core/notify/PushWords.kt; commit . x
expect "the server's words a Swift test reads do" 0 "swift: to run" no no --plan
swift() { fresh; git reset -q --hard origin/main; mkdir -p mobile/iosApp/OpenCoach; echo x > mobile/iosApp/OpenCoach/A.swift; commit . x; }   # `words` runs too
swift; expect "the Swift tests ran: green" 0 "swift: ok" no yes
swift; TESTS=0 expect "not one Swift test ran: no pass" 1 "no test ran" no yes
swift; XCODE=65 expect "a red Swift test is no pass" 1 "swift: FAILED (exit 65)" no yes
fresh; DURING='exit 1' expect "a failed check gives no receipt" 1 "backend: FAILED" no yes
fresh; TASK=UP-TO-DATE expect "a test task that did not run is no pass" 1 "did not run" no yes

# --- the light checks of the repository itself (#289) ---
fresh; expect "a change in the backend does not need them" 0 "repo: not needed" no no --plan
fresh; echo '# x' >> tools/verify.sh; commit . x; expect "a change in verify.sh needs its own cases" 3 "no receipt for: public repo backend" no no --check HEAD origin/main
fresh; mkdir -p backend/app/src/main/resources/db/migration; echo x > backend/app/src/main/resources/db/migration/V1__x.sql; commit . x
expect "a migration needs them" 0 "repo: to run" no no --plan
fresh; echo x > new.sh; commit . x; REPO=1 expect "one of them fails: the push stays refused, no build is started" 1 "repo: FAILED" no no
light() { fresh; git reset -q --hard origin/main; echo x > new.sh; commit . x; }   # nothing that needs a build
light; LOAD=999 expect "alone they need no free machine" 0 "repo: ok" no no
light; rm "$BIN/actionlint"; PATH=/usr/bin:/bin expect "a missing linter: it cannot run here, that is no failure" 2 "actionlint is not installed" no no; stand_in "$BIN/actionlint" <<<'true'
light; tools_out=$(PATH="$BIN:$PATH" tools/verify.sh 2>&1); expect "and leave a receipt" 0 "" no no --check HEAD origin/main
grep -qF "repo-check against $(git rev-parse origin/main)" .git/verify-logs/repo-*.log || { echo "WRONG the check gets the commit of main: $tools_out"; failed=1; }

# --- files that change during the run (retro 049) ---
fresh; DURING='echo 2 > docs/note.md' expect "a change in what the check does not read passes" 0 "all green" yes yes
fresh; DURING='echo x > docs/new.md' expect "a new file it does not read passes" 0 "all green" yes yes
fresh; DURING='echo 3 > backend/app/A.kt' expect "a change in its own files is refused" 1 "backend/app/A.kt" no yes
fresh; DURING='echo x > backend/app/B.kt' expect "a new file among its own is refused" 1 "backend/app/B.kt" no yes
fresh; DURING='echo 2 > docs/adr/cases.json' expect "a change in what it only reads is refused" 1 "docs/adr/cases.json" no yes
fresh; DURING='echo 3 > backend/app/A.kt; git commit -qam x' expect "a commit during the run is refused too" 1 "backend/app/A.kt" no yes
fresh; DURING='echo broken > .git/index' expect "a git error counts as changed" 1 "FAILED, files it reads changed" no yes

# --- main moves during the wait (retro 052) ---
push_other() { echo "(cd '$TMP/other' && echo 9 > $1 && git add -A && git commit -qm other && git push -q origin main)"; }
fresh; held; expect "it waits for another run, then goes on" 0 "waiting: another verify.sh" yes yes --wait
fresh; held; WAITING=$(push_other backend/app/C.kt) expect "main changed files of the check: stop before the run" 2 "changed files of backend" no no --wait
fresh; held; WAITING=$(push_other docs/note.md) expect "main changed something else: go on" 0 "all green" yes yes --wait
fresh; held; WAITING="rm -rf '$TMP/origin'" expect "no network after the wait: say so and go on" 0 "git fetch failed after the wait" yes yes --wait

# --- it cannot run here ---
fresh; (cd "$TMP/other" && echo 9 > docs/note.md && commit . other && git push -q origin main)
expect "behind main" 2 "HEAD is behind origin/main" no no
fresh; PATH="$BIN:$PATH" RAN=/dev/null tools/verify.sh > /dev/null 2>&1; (cd "$TMP/other" && echo 9 > docs/note.md && commit . other && git push -q origin main)
expect "behind main with every receipt: not reported as done" 2 "HEAD is behind origin/main" yes no
fresh; echo x > docs/new.md; expect "an uncommitted file" 2 "uncommitted or untracked" no no
fresh; LOAD=999 expect "the load is too high" 75 "load 999" no no
fresh; FREE_GIB=14 expect "too little disk space" 75 "only 14 GiB free" no no
fresh; held; LOCK_STAYS=1 expect "another run, without --wait" 75 "another verify.sh is running" no no
fresh; mkdir .git/verify.lock; echo 999999 > .git/verify.lock/pid; expect "a killed run's lock is taken over" 0 "all green" yes yes

# --- only asking whether the machine is free ---
fresh; expect "--machine on a free machine runs nothing" 0 "the machine is free" no no --machine
fresh; FREE_GIB=14 expect "--machine with too little disk space" 75 "only 14 GiB free" no no --machine
fresh; held; LOCK_STAYS=1 expect "--machine during another run" 75 "another verify.sh is running" no no --machine
fresh; expect "--machine --wait on a free machine answers at once" 0 "the machine is free" no no --machine --wait
fresh; LOAD=999 MACHINE_WAIT_S=1 expect "--machine --wait stops by itself on a machine that stays busy" 75 "still busy" no no --machine --wait
[ "$(grep -c 'load 999' "$TMP/out")" = 1 ] || { echo "WRONG --machine --wait says the same reason more than once"; failed=1; }
fresh; held; expect "--machine --wait goes on once the other run is done" 0 "the machine is free" no no --machine --wait
fresh; (cd "$TMP/other" && echo x > CLAUDE.md && commit . rules && git push -q origin main); git fetch -q origin
expect "--machine says that main has newer rules" 0 "main has newer rules" no no --machine
git merge -q --no-edit origin/main
if grep -q "newer rules" <<<"$(PATH="$BIN:$PATH" tools/verify.sh --machine)"; then echo "WRONG merged rules are still called newer"; failed=1; fi
fresh; (cd "$TMP/other" && echo x > docs/note.md && commit . other && git push -q origin main); git fetch -q origin
if grep -q "newer rules" <<<"$(PATH="$BIN:$PATH" tools/verify.sh --machine)"; then echo "WRONG another change of main is called newer rules"; failed=1; fi
# --- the check and the job in one command ---
fresh; expect "--run starts the job on a free machine" 0 "Task :app:test" no yes --run backend/gradlew test
DURING='exit 7' expect "--run gives the job's own exit code" 7 "" no yes --run backend/gradlew test
LOAD=999 expect "--run on a busy machine starts nothing" 75 "load 999" no no --run backend/gradlew test
PS='   01:10 /usr/bin/xcodebuild -scheme App build' expect "--run next to another job starts nothing" 75 "another heavy job" no no --run backend/gradlew test
held; LOCK_STAYS=1 expect "--run during another run starts nothing" 75 "another verify.sh is running" no no --run backend/gradlew test; rm -rf .git/verify.lock
expect "--run takes only build tools" 2 "only for gradlew" no no --run git push
expect "--run without a command" 2 "only for gradlew" no no --run
expect "--run does not stop the daemons" 2 "does not take --stop" no no --run backend/gradlew --stop
expect "--run does not upload" 2 "does not take --stop or -exportArchive" no no --run xcodebuild -exportArchive -archivePath x
[ "$(cd backend/app && PATH="$BIN:$PATH" RAN=/dev/null ../../tools/verify.sh --run ../gradlew test | tail -1)" = "> Task :app:test " ] || { echo "WRONG --run runs in the caller's folder"; failed=1; }

# A shell that waits names the job it waits for; the job itself is a line of its own (retro 054).
fresh
PS='   12:41 /bin/zsh -c until ! pgrep -f gradle-wrapper.jar; do sleep 30; done' expect "a shell that waits for a build is no heavy job" 0 "the machine is free" no no --machine
PS='   00:10 timeout 590 bash -c until ! pgrep xcodebuild ; do sleep 30; done' expect "nor is one under timeout" 0 "the machine is free" no no --machine
PS='   06:43 /opt/java/bin/java -Xmx64m -jar /x/gradle/wrapper/gradle-wrapper.jar build' expect "a Gradle build is a heavy job" 75 "another heavy job" no no --machine
PS=$'   12:41 -zsh -c wait for xcodebuild \n   06:43 java -jar /x/gradle-wrapper.jar build' expect "a build next to a shell that waits for it counts" 75 "06:43 java" no no --machine
PS='   01:10 /Applications/Xcode.app/Contents/Developer/usr/bin/xcodebuild -scheme App build' expect "an Xcode build is a heavy job" 75 "another heavy job" no no --machine
PS='   00:12 node tools/screenshot.mjs http://localhost:3111/energie' expect "taking pictures is no heavy job" 0 "the machine is free" no no --machine
PS='   00:20 next-build (v16.4.6)' expect "a web build is a heavy job" 75 "another heavy job" no no --machine
PS='   05:46 /Applications/Xcode.app/Contents/Developer/usr/bin/xcodebuild test-without-building -only-testing AgentDeviceRunnerUITests/RunnerTests/x' MACHINE_WAIT_S=1 expect "a simulator session is named, and waiting for it stops at once" 75 "a simulator session, no build" no no --machine --wait
if grep -q "still busy" "$TMP/out"; then echo "WRONG --machine --wait goes on waiting for a simulator session"; failed=1; fi
fresh; FREE_GIB=14 MACHINE_WAIT_S=1 expect "too little disk space: waiting for it stops at once" 75 "do not wait for it" no no --machine --wait
if grep -q "still busy" "$TMP/out"; then echo "WRONG --machine --wait goes on waiting for disk space"; failed=1; fi
fresh; FREE_GIB=14 expect "nor does the full check wait for disk space" 75 "do not wait for it" no no --wait

if [ "$(uname)" = Darwin ]; then
  fresh; POWER='Battery Power' expect "on battery" 75 "on battery" no no
  POWER='Battery Power' expect "--machine on battery refuses" 75 "a closed lid stops every run" no no --machine
  POWER='Battery Power' OPENCOACH_ON_BATTERY=1 expect "a yes that is not spelled out counts as none" 75 "a closed lid stops every run" no no --machine
  POWER='Battery Power' OPENCOACH_ON_BATTERY=owner-said-yes expect "on battery with the owner's yes" 0 "with the owner's yes" no no --machine
  LOAD=999 POWER='Battery Power' OPENCOACH_ON_BATTERY=owner-said-yes expect "that yes does not lift the load" 75 "load 999" no no --machine
  FREE_GIB=9 POWER='Battery Power' OPENCOACH_ON_BATTERY=owner-said-yes expect "nor the disk space" 75 "only 9 GiB free" no no --machine
  POWER='Battery Power' OPENCOACH_ON_BATTERY=owner-said-yes expect "a full run on battery with that yes" 0 "all green" yes yes
fi

[ $failed = 0 ] && echo "verify-test: every case as expected"
exit $failed
