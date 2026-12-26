#!/usr/bin/env bash
# Pre-export gate for the public tree (ADR 0039 phase 3, rulings P4). Checks exactly what `git archive` would publish:
#   tools/public-check.sh [<ref>]   default HEAD; commit first, uncommitted changes are not in an archive
# Fails (exit 1) on any of:
#   1. gitleaks finds a secret (.gitleaks.toml: default rules + visibly fake test values)
#   2. a line matches tools/public-denylist.txt (private names, handles, paths; the list itself is export-ignored,
#      so in the public repo this step is skipped)
#   3. Garmin's spec or its flattened copy is in the tree (fetched at build, never published: P1)
#   4. an export-ignored path leaked into the archive, or a file is over 5 MB
#   5. a workflow uses an action by tag, or a Dockerfile a base image without its digest (ADR 0046 §1.6): whoever takes
#      over that tag would reach every server through our images
# Needs gitleaks on PATH (brew install gitleaks). Prints file:line of every hit; never prints a secret (--redact).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
REF="${1:-HEAD}"
MAX_BYTES=$((5 * 1024 * 1024))
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
OUT="$TMP/tree"
mkdir -p "$OUT"
failed=0
fail() { echo "FAIL: $*"; failed=1; }

command -v gitleaks >/dev/null || { echo "gitleaks not found (brew install gitleaks)" >&2; exit 2; }
git -C "$ROOT" archive "$REF" | tar -x -C "$OUT"
echo "Checking the archive of $REF ($(git -C "$ROOT" rev-parse --short "$REF"), $(find "$OUT" -type f | wc -l | tr -d ' ') files)"

# 1. secrets
if gitleaks dir "$OUT" --config "$ROOT/.gitleaks.toml" --redact --no-banner -f csv -r "$TMP/leaks.csv" >/dev/null 2>&1; then
  echo "ok   gitleaks: no secrets"
else
  fail "gitleaks found secrets (redacted):"
  # The Fingerprint, last but one: file:rule:line. Counted from the end (a comma in the match), and never the Secret column.
  tail -n +2 "$TMP/leaks.csv" | awk -F, -v p="$OUT/" '{ f=$(NF-1); sub(p, "", f); print "     " f }'
fi

# 2. private names and paths
DENY="$ROOT/tools/public-denylist.txt"
if [[ -f "$DENY" ]]; then
  grep -vE '^[[:space:]]*(#|$|allow:)' "$DENY" > "$TMP/deny.re"
  sed -n 's/^allow://p' "$DENY" > "$TMP/allow.re"
  (cd "$OUT" && grep -rnIiE -f "$TMP/deny.re" .) > "$TMP/deny.hits" || true
  if [[ -s "$TMP/allow.re" && -s "$TMP/deny.hits" ]]; then
    # `allow:` lines are strings the owner chose to publish (e.g. the privacy contact address). A hit stays a hit only
    # when a deny pattern still matches after every allowed string is cut out of the line.
    awk 'NR == FNR { allow[++n] = tolower($0); next } { l = tolower($0); for (i = 1; i <= n; i++) gsub(allow[i], "", l); print l }' \
      "$TMP/allow.re" "$TMP/deny.hits" > "$TMP/deny.stripped"
    (grep -niE -f "$TMP/deny.re" "$TMP/deny.stripped" || true) | cut -d: -f1 > "$TMP/deny.keep"
    awk 'NR == FNR { keep[$1] = 1; next } keep[FNR]' "$TMP/deny.keep" "$TMP/deny.hits" > "$TMP/deny.real"
  else
    cp "$TMP/deny.hits" "$TMP/deny.real"
  fi
  if [[ -s "$TMP/deny.real" ]]; then
    fail "private names or paths ($(wc -l < "$TMP/deny.real" | tr -d ' ') lines):"
    sed 's#^\./#     #' "$TMP/deny.real" | cut -c1-200
  else
    echo "ok   deny-list: no private names or paths"
  fi
else
  echo "skip deny-list: tools/public-denylist.txt is not here (public repo)"
fi

# 3. Garmin's spec
spec="$(cd "$OUT" && find . -name 'garmin-personal-api.json' -o -name '*.upstream.json' -o -name '*.effective.json' \
  -o -name 'personal-api-schemas.txt')"
if [[ -n "$spec" ]]; then fail "Garmin spec in the tree: $spec"; else echo "ok   no Garmin spec"; fi

# 4. export-ignored paths and big files
leaked=""
for p in deploy/runner docs/private tools/public-denylist.txt .tephra .github/dependabot.yml; do
  if [[ -e "$OUT/$p" ]]; then leaked="$leaked $p"; fi
done
if [[ -n "$leaked" ]]; then fail "export-ignored paths in the archive:$leaked"; else echo "ok   no export-ignored path"; fi
big="$(cd "$OUT" && find . -type f -size +"${MAX_BYTES}"c)"
if [[ -n "$big" ]]; then fail "files over 5 MB: $big"; else echo "ok   no file over 5 MB"; fi

# 5. pinned actions (a local one starts with ./) and base images (`scratch`, an earlier stage or a stage chosen by ${...}
#    needs no digest; an image name in an ARG does). The same for COPY --from.
loose_in() { # <folder>: file:line of what is not pinned
  find "$1" -path '*/.github/*' -name '*.yml' -exec grep -nHE '^[[:space:]]*(- )?uses:' {} + | grep -vE 'uses: (\./|[^@ ]+@[0-9a-f]{40}( |$))' || true
  find "$1" -name 'Dockerfile*' -exec awk '
    FNR == 1 { split("", stage); stage["scratch"] = 1 }
    { word = toupper($1); from = "" }
    word == "FROM" { i = 2; while ($i ~ /^--/) i++; from = $i; if (toupper($(i + 1)) == "AS") name = $(i + 2); else name = "" }
    word == "COPY" { for (i = 2; i <= NF; i++) if ($i ~ /^--from=/) { from = $i; sub(/^--from=/, "", from) }; name = "" }
    word == "ARG" && $2 ~ /=.*[:\/]/ && $2 !~ /@sha256:/ { print FILENAME ":" FNR ":" $0 }
    from != "" && !(from in stage) && from !~ /^[$][{][A-Z_]+[}]$/ && from !~ /@sha256:[0-9a-f]+$/ { print FILENAME ":" FNR ":" $0 }
    name != "" { stage[name] = 1 }' {} +
}
mkdir -p "$TMP/bad/.github"
echo '      - uses: actions/checkout@v5' > "$TMP/bad/.github/a.yml"
printf 'ARG BASE=node:24\nFROM node AS build\nFROM nginx:1\nCOPY --from=alpine:3 /a /b\nCOPY --from=build /a /b\nFROM scratch\n' > "$TMP/bad/Dockerfile"
[[ "$(loose_in "$TMP/bad" | wc -l | tr -d ' ')" == 5 ]] || fail "self-test: the pin check misses a bad line or refuses a good one"
loose="$(loose_in "$OUT" | sed "s#^$OUT/#     #")"
if [[ -n "$loose" ]]; then fail "not pinned to a commit or digest:"$'\n'"$loose"; else echo "ok   actions and base images are pinned"; fi

if [[ $failed -ne 0 ]]; then echo "public-check: FAILED"; exit 1; fi
echo "public-check: passed"
