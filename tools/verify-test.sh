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
stand_in "$BIN/sleep" <<<'/bin/sleep 0.1; eval "${WAITING:-}"; rm -rf .git/verify.lock'

commit() { git -C "$1" add -A && git -C "$1" commit -qm "$2"; }   # <clone> <message>

fresh() { # a new origin, the clone under test in $TMP/work with one change in backend/app, and $TMP/other for another session
  rm -rf "$TMP/origin" "$TMP/work" "$TMP/other"
  git init -q -b main --bare "$TMP/origin"
  git clone -q "$TMP/origin" "$TMP/work" 2>/dev/null
  cd "$TMP/work" || exit 1
  git checkout -qb main 2>/dev/null
  mkdir -p tools backend/app docs/adr
  cp "$SCRIPT" tools/verify.sh
  stand_in tools/public-check.sh <<<'true'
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
fresh; DURING='exit 1' expect "a failed check gives no receipt" 1 "backend: FAILED" no yes
fresh; TASK=UP-TO-DATE expect "a test task that did not run is no pass" 1 "did not run" no yes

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
fresh; echo x > docs/new.md; expect "an uncommitted file" 2 "uncommitted or untracked" no no
fresh; LOAD=999 expect "the load is too high" 75 "load 999" no no
fresh; FREE_GIB=14 expect "too little disk space" 75 "only 14 GiB free" no no
fresh; held; LOCK_STAYS=1 expect "another run, without --wait" 75 "another verify.sh is running" no no
fresh; mkdir .git/verify.lock; echo 999999 > .git/verify.lock/pid; expect "a killed run's lock is taken over" 0 "all green" yes yes

# --- only asking whether the machine is free ---
fresh; expect "--machine on a free machine runs nothing" 0 "the machine is free" no no --machine
fresh; FREE_GIB=14 expect "--machine with too little disk space" 75 "only 14 GiB free" no no --machine
fresh; held; LOCK_STAYS=1 expect "--machine during another run" 75 "another verify.sh is running" no no --machine
# A shell that waits names the job it waits for; the job itself is a line of its own (retro 054).
fresh
PS='   12:41 /bin/zsh -c until ! pgrep -f gradle-wrapper.jar; do sleep 30; done' expect "a shell that waits for a build is no heavy job" 0 "the machine is free" no no --machine
PS='   00:10 timeout 590 bash -c until ! pgrep xcodebuild ; do sleep 30; done' expect "nor is one under timeout" 0 "the machine is free" no no --machine
PS='   06:43 /opt/java/bin/java -Xmx64m -jar /x/gradle/wrapper/gradle-wrapper.jar build' expect "a Gradle build is a heavy job" 75 "another heavy job" no no --machine
PS=$'   12:41 -zsh -c wait for xcodebuild \n   06:43 java -jar /x/gradle-wrapper.jar build' expect "a build next to a shell that waits for it counts" 75 "06:43 java" no no --machine
PS='   01:10 /Applications/Xcode.app/Contents/Developer/usr/bin/xcodebuild -scheme App build' expect "an Xcode build is a heavy job" 75 "another heavy job" no no --machine
PS='   00:20 next-build (v16.4.6)' expect "a web build is a heavy job" 75 "another heavy job" no no --machine

if [ "$(uname)" = Darwin ]; then
  fresh; POWER='Battery Power' expect "on battery" 75 "on battery" no no
  POWER='Battery Power' expect "--machine on battery refuses" 75 "a closed lid stops every run" no no --machine
fi

[ $failed = 0 ] && echo "verify-test: every case as expected"
exit $failed
