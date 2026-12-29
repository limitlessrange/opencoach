#!/usr/bin/env bash
# The gate before main (ADR 0017 D3): runs, on this machine, the checks that belong to what HEAD changes compared with
# origin/main, and keeps a receipt per check. tools/install-hooks.sh installs a pre-push hook that refuses a push to
# main without them. Branches get no heavy CI; CI tests main once a night and publishes only when green.
#
#   tools/verify.sh [--wait]            run what HEAD still needs (--wait: wait up to 100 min for a free machine)
#   tools/verify.sh --plan              only say what is needed
#   tools/verify.sh --machine           no runs: is the machine free for a heavy job? (CLAUDE.md "Machine resources")
#   tools/verify.sh --machine --wait    the same, waiting at most 9 minutes (one call): 0 = free, 75 = still busy, call it again
#   tools/verify.sh --run <command>     a gradlew, xcodebuild or `npm run` job, in the caller's folder and only on a free machine: else 75
#                                       and nothing started; otherwise the job's own exit code
#   tools/verify.sh --check <sha> <base>   no runs: exit 3 when a receipt is missing (what the hook calls)
#
# OPENCOACH_ON_BATTERY=owner-said-yes: a Mac on its battery counts as free. Only after the owner's yes to this very run (verification.md "Sleep").
#
# Commit and merge origin/main first: only committed files count, and the merged tree is what goes to main.
# A check is needed when a file it depends on differs from origin/main. Its receipt is keyed by the content of those
# files, not by the commit, and is shared by every worktree: the same code is never tested twice on this machine.
# Changed this script? tools/verify-test.sh runs its cases in half a minute; the area `repo` runs them too, so a change here
# never reaches main without them.
#
# Exit: 0 all receipts present, 1 a check failed, 2 cannot run here (dirty tree, behind main, also after the wait, missing tool),
#       3 receipts missing (--check), 75 the machine is busy (another heavy job or verify.sh, load, disk).
set -uo pipefail

CALLER="$PWD"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT" || exit 2
COMMON="$(cd "$(git rev-parse --git-common-dir)" && pwd)"
RECEIPTS="$COMMON/verify-receipts"
LOGS="$COMMON/verify-logs"
LOCK="$COMMON/verify.lock"
AREAS="public repo words swift backup frontend backend mobile"
LIGHT=" public repo "   # seconds, no build: these need no free machine
MIN_DISK_GIB=15
WAIT_MAX_S=6000
MACHINE_WAIT_S=${MACHINE_WAIT_S:-540}   # `--machine --wait`; the test sets it shorter

die() { echo "verify: $1" >&2; exit "${2:-2}"; }

# --- which files a check depends on (regexes over the repo paths) -----------------------------------------------------
# A difference with main in these files makes the check necessary, and their content is the key of its receipt. A new
# folder that tests read must be added here AND in the paths and the `changed` job of .github/workflows/{backend,frontend}.yml.
files_of() {
  case "$1" in
    public)   echo '.' ;;
    # The scripts and workflows themselves, the migrations and the fixtures with their copies (tools/repo-check.sh).
    repo)     echo '^(tools/|\.claude/hooks/|\.github/|docs/adr/[^/]+-fixtures/|docs/design/v5/v5-3-tokens\.json$|frontend/tests/fixtures/|mobile/shared/src/commonTest/fixtures/|backend/app/src/main/resources/db/migration/)|\.sh$' ;;
    backend) echo '^(backend/|docs/adr/([^/]+-fixtures/|[^/]+\.json$)|tools/stub/|deploy/(demo/)?compose\.yml$)' ;;
    frontend) echo '^(frontend/|docs/adr/|docs/design/v4/[^/]+\.md$|docs/design/brand/|mobile/shared/src/commonMain/.*/i18n/|tools/fixtures/)' ;;
    mobile)   echo '^mobile/' ;;
    # PushUrlsTests.swift compares the app's list of pages with what the server's words can produce.
    swift)    echo '^(mobile/iosApp/|backend/core/src/main/kotlin/dev/opencoach/core/notify/PushWords\.kt$)' ;;
    backup)   echo '^(deploy/(backup\.sh|compose\.yml)$|tools/backup-test\.sh$)' ;;
    # The tests in core and the app that compare code with files outside their module (word tables, fixtures, the web's
    # texts) or with Swift. Both sides count: a merge can change only the other one, after the full build's receipt.
    words)    echo '^(docs/adr/[^/]+\.(md|json)$|docs/design/v4/[^/]+\.md$|frontend/lib/i18n/|tools/fixtures/|backend/core/|mobile/)' ;;
  esac
}
# Never part of a check: documentation inside a module, and for the app's build Swift (its own area).
ignored() {
  case "$1" in
    public|repo) echo '^$' ;;
    mobile) echo '^mobile/(([^/]+/)*[^/]+\.md|iosApp/.*)$' ;;
    swift)  echo '^mobile/iosApp/(scripts|Entitlements|UITests)/' ;;
    *)      echo '^(backend|frontend|mobile)/([^/]+/)*[^/]+\.md$' ;;
  esac
}
# What a check reads while it runs: its files, and for the Gradle builds also the word tables, cases and fixtures outside
# their module. A change in those alone needs only `words`, but made during the run it spoils the run.
reads_of() {
  case "$1" in
    words|backend|mobile) echo "$(files_of "$1")|^(docs/adr/|docs/design/v4/[^/]+\.md\$|tools/fixtures/|frontend/lib/i18n/)" ;;
    *) files_of "$1" ;;
  esac
}

hash_of() { # <sha> <area>
  # The regexes go through the environment: awk -v would eat their backslashes. quotePath: é must not become "\303\251".
  git -c core.quotePath=false ls-tree -r "$1" | INC="$(files_of "$2")" EXC="$(ignored "$2")" awk -F'\t' '$2 ~ ENVIRON["INC"] && $2 !~ ENVIRON["EXC"]' | git hash-object --stdin
}
needed() { [ "$(hash_of "$1" "$3")" != "$(hash_of "$2" "$3")" ]; }          # <sha> <base> <area>
receipt() { echo "$RECEIPTS/$2-$(hash_of "$1" "$2")"; }                     # <sha> <area>
changed_in() { # <sha> <area>: what the check reads and is no longer as in <sha>, committed since or not; fails on a git error
  { git -c core.quotePath=false diff --no-renames --name-only "$1" && git -c core.quotePath=false ls-files --others --exclude-standard; } |
    INC="$(reads_of "$2")" EXC="$(ignored "$2")" awk '$0 ~ ENVIRON["INC"] && $0 !~ ENVIRON["EXC"]'
}

# --- the checks -------------------------------------------------------------------------------------------------------
# Each runs in a subshell with -e; stdout and stderr go to the log.
run_public() { tools/public-check.sh HEAD; }
run_repo() { tools/repo-check.sh "$base"; }
run_words() {
  (cd backend && ./gradlew :core:test --rerun --max-workers=2 --console=plain)
  (cd mobile && ./gradlew :shared:jvmTest --rerun :mobile-ui:jvmTest --rerun --tests '*ParityTest*' --max-workers=1 --console=plain -Dorg.gradle.jvmargs=-Xmx6g)
}
run_swift() { # the logic tests of the iPhone shell, seconds, no Kotlin; they do not compile OpenCoachApp.swift
  dd=$(mktemp -d); trap 'rm -rf "$dd"' EXIT
  cd mobile/iosApp && xcodegen -q && xcodebuild test -project OpenCoach.xcodeproj -scheme ShellLogic -destination 'platform=iOS Simulator,name=iPhone 17' -derivedDataPath "$dd" -jobs 2
}
run_backup() { tools/backup-test.sh; }   # a server with the published images, backed up and restored
run_frontend() { cd frontend && npm ci && npm run lint && npm run typecheck && npm test && npm run build; }
run_backend() {
  docker info >/dev/null 2>&1 || { echo "Docker is down: the app tests cannot run"; return 1; }
  cd backend && ./gradlew build test --rerun --max-workers=2 --console=plain
}
run_mobile() {
  # Kotlin/Native refuses these characters in a test name, after 14 minutes of building (retro 047); jvmTest may use them.
  local found=0
  grep -rnE 'fun `[^`]*[],();[]' mobile/shared/src/commonTest mobile/shared/src/iosTest mobile/ui/src/commonTest || found=$?
  if [ "$found" -ne 1 ]; then echo "a test name Kotlin/Native rejects, or a test folder that moved"; return 1; fi
  # Without the two release frameworks: 10.5 of 17 minutes, no test uses them, and the TestFlight build links its own (retro 079).
  cd mobile && ./gradlew build -x :mobile-ui:linkReleaseFrameworkIosArm64 -x :mobile-ui:linkReleaseFrameworkIosSimulatorArm64 --rerun-tasks --max-workers=1 --console=plain -Dorg.gradle.jvmargs=-Xmx6g
}

# Gradle exits 0 when a test task did not run: a test task taken from a cache or skipped is no evidence.
not_run() { grep -E '^> Task .*:(test|scenarioTest|jvmTest|iosSimulatorArm64Test) (UP-TO-DATE|FROM-CACHE|SKIPPED|NO-SOURCE)' "$1"; }

# --- the machine ------------------------------------------------------------------------------------------------------
busy() { # prints the reason; CLAUDE.md "Machine resources"
  local job load cpus free
  # A shell or wrapper only names a job; the job itself is its own line (retro 054). Next calls its process "next-build (v…)".
  # Taking pictures (screenshot.mjs, headless Chrome) is no heavy job (owner, 2026-12-27).
  job=$(ps -eo etime,command | awk '$2 !~ /(^|\/)-?(zsh|bash|sh|timeout|caffeinate)$/' | grep -E '[g]radle-wrapper\.jar|[G]radleWorkerMain|[x]codebuild |[n]ext[- ]build' | head -1 | cut -c1-150)
  # The device tools' runner lives until its session is closed: waiting never ends it (retro 080: 41 minutes).
  case "$job" in
    *AgentDeviceRunner*) echo "a simulator session, no build: whoever opened it closes it (device_close, shutdown true); a builder finishes its edits and hands back this line: $job"; return 0 ;;
    ?*) echo "another heavy job: $job"; return 0 ;;
  esac
  free=$(df -Pk "$ROOT" | awk 'NR == 2 { print int($4 / 1048576) }')
  [ "$free" -lt "$MIN_DISK_GIB" ] && { echo "only $free GiB free ($MIN_DISK_GIB needed), do not wait for it: the lead clears space now (verification.md \"Mobile\"), a builder hands back this line"; return 0; }
  cpus=$(getconf _NPROCESSORS_ONLN)
  load=$(uptime | sed -E 's/.*load averages?: *([0-9]+).*/\1/')
  [ "$load" -ge "$cpus" ] && { echo "load $load on $cpus cores"; return 0; }
  return 1
}
on_battery() { # the Mac runs on its battery and the owner did not say yes to that
  [ "$(uname)" = Darwin ] || return 1
  if grep -q "'AC Power'" <<<"$(pmset -g batt)"; then return 1; fi
  if [ "${OPENCOACH_ON_BATTERY:-}" = owner-said-yes ]; then echo "verify: on battery, with the owner's yes: the lid stays open" >&2; return 1; fi
  return 0
}
drop_lock() { trap - EXIT; rm -rf "$LOCK"; }   # only its owner calls this
take_lock() {
  if mkdir "$LOCK" 2>/dev/null; then echo $$ > "$LOCK/pid"; trap drop_lock EXIT; trap 'exit 130' INT TERM HUP; return 0; fi
  local pid; pid=$(cat "$LOCK/pid" 2>/dev/null)
  # A killed run leaves its lock behind.
  if [ -n "$pid" ] && ! kill -0 "$pid" 2>/dev/null; then rm -rf "$LOCK"; take_lock; return; fi
  return 1
}
wait_for_machine() { # <wait: yes|no>
  local start reason key last=""
  start=$(date +%s)
  while :; do
    if take_lock; then
      reason=$(busy) || return 0
      drop_lock
    else
      reason="another verify.sh is running (pid $(cat "$LOCK/pid" 2>/dev/null), $LOCK)"
    fi
    case "$reason" in *"GiB free ("*) die "$reason" 75 ;; esac   # waiting frees nothing (retro 081)
    [ "$1" = yes ] || die "the machine is busy: $reason. Use --wait." 75
    [ $(($(date +%s) - start)) -ge "$WAIT_MAX_S" ] && die "still busy after $((WAIT_MAX_S / 60)) min: $reason" 75
    key=$(sed -E 's/: +[0-9:-]+ /: /' <<<"$reason")   # without the job's age, which changes every time
    [ "$key" = "$last" ] || echo "$(date +%H:%M) waiting: $reason"
    last=$key
    sleep 15
  done
}

# --- modes ------------------------------------------------------------------------------------------------------------
missing_for() { # <sha> <base>: the needed checks without a receipt
  local a
  for a in $AREAS; do needed "$1" "$2" "$a" && [ ! -f "$(receipt "$1" "$a")" ] && echo "$a"; done
  return 0
}

wait=no mode=run
case "${1:-}" in
  '') ;;
  --wait) wait=yes ;;
  --plan) mode=plan ;;
  --check) mode=check ;;
  --machine) mode=machine; [ "${2:-}" != --wait ] || wait=yes ;;
  --run) mode=job; shift ;;
  *) die "usage: tools/verify.sh [--wait | --plan | --machine [--wait] | --run <command> | --check <sha> <base>]" ;;
esac

# The check and the job in one command: as two calls they landed in one batch, and the job started on a "busy" (retros 067, 069).
if [ "$mode" = job ]; then
  case "$(basename "${1:-none}") ${2:-}" in
    gradlew\ ?* | xcodebuild\ ?* | npm\ run) ;;
    *) die "--run is only for gradlew, xcodebuild and npm run" ;;
  esac
  case " $* " in *" --stop "* | *" -exportArchive "*) die "--run does not take --stop or -exportArchive" ;; esac
  "$ROOT/tools/verify.sh" --machine || exit $?
  take_lock || die "the machine is busy: another verify.sh just started" 75
  cd "$CALLER" || exit 2
  "$@"
  exit $?
fi

if [ "$mode" = machine ] && [ "$wait" = yes ]; then   # one line per new reason; ends within one 10-minute call (#287)
  start=$(date +%s) last=""
  while :; do
    out=$("$ROOT/tools/verify.sh" --machine 2>&1); rc=$?
    [ $rc -eq 75 ] || { tail -2 <<<"$out"; exit $rc; }
    reason=$(tail -1 <<<"$out")
    key=$(sed -E 's/: +[0-9:-]+ /: /' <<<"$reason")   # without the job's age, as in wait_for_machine
    [ "$key" = "$last" ] || echo "$(date +%H:%M) $reason"
    case "$reason" in *"a simulator session"* | *"GiB free ("*) exit 75 ;; esac   # somebody has to act (retros 080, 081)
    last=$key
    [ $(($(date +%s) - start)) -lt "$MACHINE_WAIT_S" ] || die "still busy: call it again, or hand back (CLAUDE.md \"Machine resources\")" 75
    sleep 15
  done
fi

if [ "$mode" = machine ]; then
  df -h "$ROOT" | tail -1; uptime
  # By the last fetch, no network: rules that main has and this branch lacks (#168).
  git diff --quiet HEAD...origin/main -- CLAUDE.md .claude agent-os 2>/dev/null
  [ $? -ne 1 ] || echo "  note: main has newer rules (CLAUDE.md, .claude, agent-os): the lead merges origin/main before the next brief"
  # Between two checks a running gate has no heavy job for a moment: its lock counts too.
  pid=$(cat "$LOCK/pid" 2>/dev/null)
  [ -n "$pid" ] && kill -0 "$pid" 2>/dev/null && die "the machine is busy: another verify.sh is running (pid $pid)" 75
  reason=$(busy) && die "the machine is busy: $reason" 75
  on_battery && die "on battery: a closed lid stops every run; ask the owner for power, do light steps meanwhile (verification.md \"Sleep\"; retro 061)" 75
  echo "verify: the machine is free"
  exit 0
fi

if [ "$mode" = check ]; then
  [ $# -eq 3 ] || die "usage: tools/verify.sh --check <sha> <base>"
  git cat-file -e "$2^{commit}" 2>/dev/null && git cat-file -e "$3^{commit}" 2>/dev/null || die "unknown commit: git fetch origin first"
  missing=$(missing_for "$2" "$3" | tr '\n' ' ')
  [ -z "$missing" ] && exit 0
  echo "verify: no receipt for: $missing" >&2
  exit 3
fi

git fetch -q origin main || die "git fetch origin main failed"
base=$(git rev-parse origin/main)
head=$(git rev-parse HEAD)
todo=$(missing_for "$head" "$base")
for a in $AREAS; do
  if ! needed "$head" "$base" "$a"; then echo "  $a: not needed, same as main"
  elif [ -f "$(receipt "$head" "$a")" ]; then echo "  $a: done ($(head -1 "$(receipt "$head" "$a")"))"
  else echo "  $a: to run"; fi
done
git diff --quiet "$base" "$head" -- mobile/iosApp || echo "  note: Swift changed (mobile/iosApp): build the app once yourself (xcodebuild -scheme OpenCoach, mobile/README.md); the area swift only runs the logic tests"
# Fixes went to main unread (retros 048, 055, 066, 067, 069). Only a note: only this worktree's hand-backs are read. A hand-back names a
# commit itself or a range it falls in ("Reviewed: <base>..<sha>", retro 070).
read_ranges=$(cat .claude/handbacks/reviewer-*.md 2>/dev/null | grep '^ *Reviewed' | grep -oE '[0-9a-f]{7,40}\.\.[0-9a-f]{7,40}' | sort -u |
  while read -r r; do git rev-list --abbrev-commit --abbrev=7 "$r" 2>/dev/null; done)
for c in $(git rev-list --no-merges --abbrev-commit --abbrev=7 "$base..$head" -- backend frontend mobile deploy tools .github .claude .gitleaks.toml); do
  grep -qs "$c" .claude/handbacks/reviewer-*.md || grep -q "^$c" <<<"$read_ranges" || echo "  note: no review names $(git log -1 --format='%h %s' "$c")"
done
[ "$mode" = plan ] && exit 0

git merge-base --is-ancestor "$base" "$head" || die "HEAD is behind origin/main: merge it first, the merged tree is what goes to main"
[ -z "$todo" ] && { echo "verify: nothing to run"; exit 0; }
[ -z "$(git status --porcelain)" ] || die "uncommitted or untracked files: commit them first (git status)"
case "$todo" in *frontend*) [ "$(git rev-parse --absolute-git-dir)" != "$COMMON" ] || die "not in the main checkout: its next dev and node_modules are the owner's. Use a worktree" ;; esac
case "$todo" in *swift*) for tool in xcodegen xcodebuild; do command -v "$tool" >/dev/null || die "$tool is not installed"; done ;; esac
case "$todo" in *repo*) for tool in shellcheck actionlint; do command -v "$tool" >/dev/null || die "$tool is not installed: brew install $tool"; done ;; esac
on_battery && die "on battery: the Mac can sleep during the run (verification.md)" 75

heavy=no
for a in $todo; do case "$LIGHT" in *" $a "*) ;; *) heavy=yes ;; esac; done
if [ "$heavy" = yes ]; then
  wait_for_machine "$wait"
  # Main can move during the wait (retros 046, 052). Then the merge changes what is tested here, and this run would be for
  # nothing; a change in other files leaves these receipts valid. The same change on both sides stops it too: one merge more.
  git fetch -q origin main || echo "  note: git fetch failed after the wait, main may have moved"
  main_now=$(git rev-parse origin/main)
  for a in $todo; do
    if [ "$a" != public ] && needed "$main_now" "$base" "$a"; then die "main moved while waiting and changed files of $a: merge it and run again"; fi
  done
fi
mkdir -p "$RECEIPTS" "$LOGS"
if [ "$(uname)" = Darwin ]; then caffeinate -dims -w $$ & fi   # no sleep until this script ends
for a in $todo; do
  log="$LOGS/$a-$(date +%m%d-%H%M%S).log"
  echo "$(date +%H:%M) $a: running, log $log"
  start=$(date +%s)
  # Not `if ( … )`: bash ignores -e inside a condition.
  ( set -ex; uptime; "run_$a" ) > "$log" 2>&1 < /dev/null
  code=$?
  if [ $code -ne 0 ]; then echo "$a: FAILED (exit $code)"; tail -25 "$log"; exit 1; fi
  if not_run "$log"; then echo "$a: FAILED, the test tasks above did not run"; exit 1; fi
  if [ "$a" = swift ] && ! grep -qE 'Executed [1-9][0-9]* tests?, with 0 failures' "$log"; then echo "swift: FAILED, no test ran"; exit 1; fi
  # Only what this check reads: another document written meanwhile costs no run (retros 049-051). A git error counts as
  # changed.
  if ! changed=$(changed_in "$head" "$a") || [ -n "$changed" ]; then
    echo "$a: FAILED, files it reads changed during the run:"; head <<<"${changed:-(git could not tell)}"; exit 1
  fi
  took=$(($(date +%s) - start))
  { echo "$(date '+%Y-%m-%d %H:%M'), $((took / 60)) min $((took % 60)) s, at $(git rev-parse --short "$head")"; echo "$log"; } > "$(receipt "$head" "$a")"
  echo "$(date +%H:%M) $a: ok, $((took / 60)) min $((took % 60)) s"
done
find "$LOGS" -name '*.log' -mtime +14 -delete
find "$RECEIPTS" -type f -mtime +60 -delete
echo "verify: all green for $(git rev-parse --short "$head")"
