#!/usr/bin/env bash
# "Never edit an applied migration" (CLAUDE.md), as a check (#289): what is on main may already have run on somebody's
# server. Compared with <base>, HEAD may only add V<n>__<description>.sql, every n free and above the highest of <base>.
# afterMigrate.sql is no version and runs after every migration: it may change.
#
# A repeatable migration (R__*.sql) is refused too: there is none, and allowing one is a decision.
#
#   tools/migration-check.sh [<base>]     default origin/main (by hand: git fetch origin main first); looks at commits only.
#                                         Exit 0 = fine, 1 = not, 2 = cannot tell
set -euo pipefail

cd "$(dirname "$0")/.."
dir=backend/app/src/main/resources/db/migration
base=${1:-origin/main}
fork=$(git merge-base "$base" HEAD) || { echo "migration-check: no common commit with '$base'" >&2; exit 2; }

versions() { git ls-tree --name-only "$1" "$dir/" | sed -nE 's#^.*/V([0-9]+)__.+\.sql$#\1#p' | sort -n; }   # <commit>
changes=$(git diff --no-renames --name-status "$fork" HEAD -- "$dir")
all=$(versions HEAD)
highest=$(versions "$base" | tail -1)
if [ -z "$all" ] || [ -z "$highest" ]; then echo "migration-check: no migrations in $dir on HEAD or on $base, did the folder move?" >&2; exit 2; fi
next=$((highest + 1))
failed=0
wrong() { echo "migration-check: $1" >&2; failed=1; }

while IFS=$'\t' read -r status file; do
  name=${file##*/}
  if [ -z "$name" ] || [ "$name" = afterMigrate.sql ]; then continue; fi
  if [ "$status" != A ]; then
    wrong "$name is on main already and may have run on a server: put it back and write V${next}__<description>.sql"
  elif [[ ! $name =~ ^V([1-9][0-9]*)__[a-z0-9_]+\.sql$ ]]; then
    wrong "$name: a migration is called V<n>__<description>.sql (lower case, digits, underscores)"
  elif [ "${BASH_REMATCH[1]}" -le "$highest" ]; then
    wrong "$name: main is at V$highest already, the next free number is V$next"
  fi
done <<<"$changes"
twice=$(uniq -d <<<"$all")
[ -z "$twice" ] || wrong "two migrations have the number V${twice//$'\n'/, V}"

[ $failed = 0 ] && echo "migration-check: fine, main is at V$highest"
exit $failed
