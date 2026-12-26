#!/usr/bin/env bash
# The fixtures in docs/adr/*-fixtures/ are made by the backend's shape tests; the web, the app and the scenarios of
# tools/fixtures/ hold copies. This check keeps every copy equal, byte for byte (#289). tools/fixture-copies.tsv lists them:
# <copy> TAB <original>. Red when:
#   - a listed copy differs from its original, or one of the two is gone;
#   - a file equals an original and is not listed;
#   - a file is named after an original (frontend/tests/fixtures/adr0014/x.json, adr33-x.json in the app) and is not listed.
# A fixture that is meant to differ from the original gets another name (or, in a scenario, no line in the list).
#
#   tools/fixture-parity.sh          exit 0 = all equal, 1 = not
#   tools/fixture-parity.sh --fix    copies the originals over their copies, adds the equal files to the list, checks again
set -euo pipefail

cd "$(dirname "$0")/.."
export LC_ALL=C
list=tools/fixture-copies.tsv
TAB=$'\t'

# "<path> TAB <hash>" of the JSON files below the given folders
hashes() { find "$@" -type f -name '*.json' | sort > "$tmp/paths"; git hash-object --no-filters --stdin-paths < "$tmp/paths" | paste "$tmp/paths" -; }

check() { # prints "<what> TAB <copy> TAB <original>" for everything that is wrong
  hashes docs/adr/*-fixtures > "$tmp/originals"
  hashes frontend/tests/fixtures mobile/shared/src/commonTest/fixtures tools/fixtures > "$tmp/copies"
  # An empty input would shift awk's file numbers; it also means that a folder moved.
  for f in originals copies; do [ -s "$tmp/$f" ] || { echo "fixture-parity: no $f found, did a folder move?" >&2; exit 2; }; done
  awk -F'\t' -v OFS='\t' '
    FNR == 1 { file++ }
    file == 1 { original[$1] = $2; if (!($2 in same)) same[$2] = $1; next }
    file == 2 { copy[$1] = $2; order[++n] = $1; next }
    /^#/ || NF == 0 { next }
    {
      if (NF != 2) print "bad line", $0, "-"
      else if (!($2 in original)) print "no original", $1, $2
      else if (!($1 in copy)) print "no copy", $1, $2
      else if (copy[$1] != original[$2]) print "differs", $1, $2
      listed[$1] = 1
    }
    END {
      for (i = 1; i <= n; i++) {
        path = order[i]
        if (path in listed) continue
        if (copy[path] in same) { print "not listed", path, same[copy[path]]; continue }
        name = path; sub(/^.*\//, "", name)
        if (path ~ /^frontend\/tests\/fixtures\/adr[0-9]+\//) { dir = path; sub(/^frontend\/tests\/fixtures\/adr/, "", dir); sub(/\/.*$/, "", dir) }
        else if (name ~ /^adr[0-9]+-/) { dir = name; sub(/^adr/, "", dir); sub(/-.*$/, "", dir); dir = sprintf("%04d", dir); sub(/^adr[0-9]+-/, "", name) }
        else continue
        by_name = "docs/adr/" dir "-fixtures/" name
        if (by_name in original) print "named after", path, by_name
      }
    }' "$tmp/originals" "$tmp/copies" "$list"
}

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
[ -s "$list" ] || { echo "fixture-parity: $list is missing or empty" >&2; exit 2; }

case "${1:-}" in
  '') ;;
  --fix)
    check > "$tmp/wrong"
    while IFS=$TAB read -r what copy original; do
      case "$what" in
        differs) cp "$original" "$copy"; echo "copied  $copy" ;;
        'not listed') printf '%s\t%s\n' "$copy" "$original" >> "$list"; echo "listed  $copy" ;;
      esac
    done < "$tmp/wrong"
    { grep '^#' "$list"; grep -v '^#' "$list" | sort -u; } > "$tmp/list" && cp "$tmp/list" "$list"
    ;;
  *) echo "usage: tools/fixture-parity.sh [--fix]" >&2; exit 2 ;;
esac

check > "$tmp/wrong"
if [ -s "$tmp/wrong" ]; then
  echo "fixture-parity: copies that are not equal to their original (tools/fixture-parity.sh --fix copies and lists):" >&2
  while IFS=$TAB read -r what copy original; do echo "  $what: $copy ($original)" >&2; done < "$tmp/wrong"
  exit 1
fi
echo "fixture-parity: $(grep -vc '^#' "$list") copies equal to their original"
