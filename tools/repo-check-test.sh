#!/usr/bin/env bash
# The cases of tools/migration-check.sh and tools/fixture-parity.sh in a throwaway repository, in a few seconds (#289).
#   tools/repo-check-test.sh     exit 0 = every case as expected, 1 = not
set -uo pipefail

TOOLS="$(cd "$(dirname "$0")" && pwd)"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_SYSTEM=/dev/null
export GIT_AUTHOR_NAME=test GIT_AUTHOR_EMAIL=test@example.invalid GIT_COMMITTER_NAME=test GIT_COMMITTER_EMAIL=test@example.invalid
failed=0

expect() { # <name> <exit code> <text in the output> <command...>
  local name=$1 code=$2 text=$3 got problem=""
  shift 3
  "$@" > "$TMP/out" 2>&1
  got=$?
  [ "$got" = "$code" ] || problem="exit $got, not $code"
  grep -qF -- "$text" "$TMP/out" || problem="$problem; not in the output: $text"
  if [ -z "$problem" ]; then echo "ok    $name"; else echo "WRONG $name: $problem"; sed 's/^/        /' "$TMP/out"; failed=1; fi
}
commit() { git add -A && git commit -qm "$1"; }

# --- migrations: main is at V3, the branch `work` starts there
SQL=backend/app/src/main/resources/db/migration
fresh() {
  rm -rf "$TMP/repo" && git init -q -b main "$TMP/repo" && cd "$TMP/repo" || exit 1
  mkdir -p tools "$SQL"
  cp "$TOOLS/migration-check.sh" tools/
  local n; for n in 1 2 3; do echo "select $n;" > "$SQL/V${n}__step_$n.sql"; done
  echo "select 0;" > "$SQL/afterMigrate.sql"
  commit start
  git checkout -qb work
}
migrations() { tools/migration-check.sh main; }
fresh; expect "no change" 0 "main is at V3" migrations
fresh; echo x > "$SQL/V4__new.sql"; commit x; expect "a new migration" 0 "fine" migrations
fresh; echo x > "$SQL/V4__new.sql"; echo x > "$SQL/V5__more.sql"; commit x; expect "two new migrations" 0 "fine" migrations
fresh; echo x > "$SQL/afterMigrate.sql"; commit x; expect "afterMigrate.sql may change" 0 "fine" migrations
fresh; echo x > "$SQL/V2__step_2.sql"; commit x; expect "a changed migration" 1 "V2__step_2.sql is on main already" migrations
fresh; git rm -q "$SQL/V3__step_3.sql"; commit x; expect "a removed migration" 1 "V3__step_3.sql is on main already" migrations
fresh; git mv "$SQL/V3__step_3.sql" "$SQL/V3__other_name.sql"; commit x; expect "a renamed migration" 1 "V3__step_3.sql is on main already" migrations
fresh; echo x > "$SQL/V3__mine.sql"; commit x; expect "a number that is taken" 1 "the next free number is V4" migrations
fresh; echo x > "$SQL/V4__mine.sql"; echo x > "$SQL/V4__yours.sql"; commit x; expect "one number twice" 1 "two migrations have the number V4" migrations
fresh; echo x > "$SQL/v4_mine.sql"; commit x; expect "a name Flyway skips" 1 "v4_mine.sql: a migration is called" migrations
fresh; echo x > "$SQL/V4__mine.sql"; commit x
git checkout -q main; echo x > "$SQL/V4__theirs.sql"; commit theirs; git checkout -q work
expect "main took the number meanwhile" 1 "main is at V4 already, the next free number is V5" migrations
fresh; git checkout -q main; echo x > "$SQL/V4__theirs.sql"; commit theirs; git checkout -q work
expect "a branch behind main changed nothing" 0 "fine" migrations

fresh; git checkout -q main; git rm -qr "$SQL"; commit moved; git checkout -q work; echo x > "$SQL/V4__mine.sql"; commit x
expect "main without the folder: no verdict" 2 "did the folder move?" migrations

# --- repo-check.sh itself: the first check that fails stops it with its own exit code
fresh; cp "$TOOLS/repo-check.sh" tools/; echo 'cd $1' > tools/bad.sh
expect "a script the linter refuses" 1 "SC2164" tools/repo-check.sh main
echo 'if' > tools/bad.sh; expect "a script that is no bash" 2 "syntax error" tools/repo-check.sh main

# --- copies of fixtures
APP=mobile/shared/src/commonTest/fixtures
copies() {
  rm -rf "$TMP/repo" && git init -q -b main "$TMP/repo" && cd "$TMP/repo" || exit 1
  mkdir -p tools/fixtures/calm docs/adr/0033-fixtures docs/adr/0014-fixtures frontend/tests/fixtures/adr0014 "$APP"
  cp "$TOOLS/fixture-parity.sh" tools/
  echo '{"a":1}' > docs/adr/0033-fixtures/food.json; echo '{"b":1}' > docs/adr/0014-fixtures/day.json
  cp docs/adr/0033-fixtures/food.json "$APP/adr33-food.json"
  cp docs/adr/0033-fixtures/food.json tools/fixtures/calm/GET_food.json
  cp docs/adr/0014-fixtures/day.json frontend/tests/fixtures/adr0014/day.json
  echo '{"own":1}' > "$APP/own.json"
  printf '# list\n%s\t%s\n%s\t%s\n%s\t%s\n' "$APP/adr33-food.json" docs/adr/0033-fixtures/food.json \
    tools/fixtures/calm/GET_food.json docs/adr/0033-fixtures/food.json \
    frontend/tests/fixtures/adr0014/day.json docs/adr/0014-fixtures/day.json > tools/fixture-copies.tsv
}
copies; expect "all copies equal" 0 "3 copies equal" tools/fixture-parity.sh
copies; echo '{"a":2}' > docs/adr/0033-fixtures/food.json; expect "the original changed" 1 "differs: tools/fixtures/calm/GET_food.json" tools/fixture-parity.sh
expect "--fix copies it" 0 "3 copies equal" tools/fixture-parity.sh --fix
expect "and the copy is the new original" 0 '{"a":2}' cat "$APP/adr33-food.json"
copies; cp docs/adr/0014-fixtures/day.json "$APP/adr-day.json"; expect "an equal file that is not listed" 1 "not listed: $APP/adr-day.json" tools/fixture-parity.sh
expect "--fix lists it" 0 "4 copies equal" tools/fixture-parity.sh --fix
copies; echo '{"b":2}' > docs/adr/0033-fixtures/day.json; echo '{"b":3}' > "$APP/adr33-day.json"
expect "a file named after an original, app" 1 "named after: $APP/adr33-day.json" tools/fixture-parity.sh
expect "--fix leaves that one to a person" 1 "named after" tools/fixture-parity.sh --fix
copies; echo '{"b":2}' > docs/adr/0014-fixtures/night.json; echo '{"b":3}' > frontend/tests/fixtures/adr0014/night.json
expect "a file named after an original, web" 1 "named after: frontend/tests/fixtures/adr0014/night.json" tools/fixture-parity.sh
copies; rm "$APP/adr33-food.json"; expect "a copy that is gone" 1 "no copy: $APP/adr33-food.json" tools/fixture-parity.sh
copies; rm docs/adr/0014-fixtures/day.json; expect "an original that is gone" 1 "no original: frontend/tests/fixtures/adr0014/day.json" tools/fixture-parity.sh
copies; rm -r frontend/tests/fixtures; expect "a folder that moved" 1 "frontend/tests/fixtures" tools/fixture-parity.sh

[ $failed = 0 ] && echo "repo-check-test: every case as expected"
exit $failed
