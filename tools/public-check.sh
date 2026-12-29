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
#
#   tools/public-check.sh --push <remote> <sha> <ref>
# Before a push to the public repo (ADR 0052 R6), called by the pre-push hook: every commit that <remote> does not have yet,
# because a later commit does not make an earlier one private again. Fails on: an address that is no noreply address; the
# deny-list in a message, a name of a branch, tag or file, or an added line; a secret; a private path, Garmin's spec or a file
# over 5 MB in any of those commits. Without a deny-list on this machine it refuses (exit 2). <remote> is a name or an address; the
# hook gives the address, because a remote can fetch from one repo and push to another. Patterns in the list: plain ASCII.
#
# The deny-list: $OPENCOACH_DENYLIST, else ~/.config/opencoach/public-denylist.txt, else tools/public-denylist.txt (the private repo).
# Needs gitleaks on PATH (brew install gitleaks). Prints file:line of every hit; never prints a secret (--redact).
set -euo pipefail
export LC_ALL=C   # bytes, not letters: macOS's awk and sed stop at a file that is not UTF-8

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MAX_BYTES=$((5 * 1024 * 1024))
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
failed=0
fail() { echo "FAIL: $*"; failed=1; }

command -v gitleaks >/dev/null || { echo "gitleaks not found (brew install gitleaks)" >&2; exit 2; }

DENY=""
for f in "${OPENCOACH_DENYLIST:-}" "$HOME/.config/opencoach/public-denylist.txt" "$ROOT/tools/public-denylist.txt"; do
  if [[ -n "$f" && -f "$f" ]]; then DENY="$f"; break; fi
done
if [[ -n "$DENY" ]]; then
  grep -vE '^[[:space:]]*(#|$|allow:)' "$DENY" > "$TMP/deny.re" || { echo "public-check: $DENY has no patterns" >&2; exit 2; }
  sed -n 's/^allow://p' "$DENY" > "$TMP/allow.re"
  # A broken pattern makes grep fail (2), which looks like "nothing found" further on.
  rc=0; grep -qiE -f "$TMP/deny.re" /dev/null 2>/dev/null || rc=$?
  [[ $rc -eq 1 ]] || { echo "public-check: a pattern in $DENY is no valid regex" >&2; exit 2; }
fi
# <file with lines>: the lines that are really denied. `allow:` lines are strings the owner chose to publish (e.g. the privacy
# contact address). A hit stays a hit only when a deny pattern still matches after every allowed string is cut out of the line.
denied() {
  grep -aiE -f "$TMP/deny.re" "$1" > "$TMP/deny.hits" || true
  if [[ -s "$TMP/allow.re" && -s "$TMP/deny.hits" ]]; then
    awk 'NR == FNR { allow[++n] = tolower($0); next } { l = tolower($0); for (i = 1; i <= n; i++) gsub(allow[i], "", l); print l }' \
      "$TMP/allow.re" "$TMP/deny.hits" > "$TMP/deny.stripped"
    (grep -aniE -f "$TMP/deny.re" "$TMP/deny.stripped" || true) | cut -d: -f1 > "$TMP/deny.keep"
    awk 'NR == FNR { keep[$1] = 1; next } keep[FNR]' "$TMP/deny.keep" "$TMP/deny.hits"
  else
    cat "$TMP/deny.hits"
  fi
}

check_push() { # <remote> <sha> <ref>
  local remote=$1 sha=$2 ref=$3 bad tag
  [[ -n "$DENY" ]] || { echo "public-check: no deny-list on this machine (~/.config/opencoach/public-denylist.txt): nothing is pushed" >&2; exit 2; }
  cd "$ROOT"
  # A pushed .gitattributes (`* -diff`) must not hide a file from git's diffs, here or inside gitleaks: read the attributes
  # from the empty tree.
  GIT_ATTR_SOURCE=$(git hash-object -t tree /dev/null); export GIT_ATTR_SOURCE
  # What is public already, asked of the remote itself: refs/remotes/ can be stale or come from another repo.
  git ls-remote "$remote" > "$TMP/there" || { echo "public-check: cannot ask $remote what it has: nothing is pushed" >&2; exit 2; }
  cut -f1 "$TMP/there" | sort -u | git cat-file --batch-check='%(objecttype) %(objectname)' | sed -n 's/^commit /^/p' > "$TMP/have"
  { git rev-parse --verify "$sha^{commit}"; cat "$TMP/have"; } > "$TMP/range"
  git rev-list --stdin < "$TMP/range" > "$TMP/commits"
  echo "Checking what a push to $remote adds: $ref, $(wc -l < "$TMP/commits" | tr -d ' ') commits"

  # Who and what: the addresses and messages of the commits, and of an annotated tag (also of a tag that a tag points at).
  : > "$TMP/addresses"; : > "$TMP/texts"
  echo "name: $ref" >> "$TMP/texts"
  tag=$(git rev-parse --verify "$sha")
  while [[ "$(git cat-file -t "$tag")" == tag ]]; do
    git cat-file tag "$tag" > "$TMP/tag"
    sed -nE 's/^tagger .*<(.*)> .*/tag \1/p' "$TMP/tag" >> "$TMP/addresses"
    sed -nE '1,/^$/ s/^tag /tag: /p; 1,/^$/d; s/^/tag: /p' "$TMP/tag" >> "$TMP/texts"
    tag=$(sed -n '1s/^object //p' "$TMP/tag")
  done
  if [[ -s "$TMP/commits" ]]; then
    git log --no-walk --stdin --format='%h %ae%n%h %ce' < "$TMP/commits" | sort -u >> "$TMP/addresses"
    git log --no-walk --stdin --format='commit %h%n%B' < "$TMP/commits" | awk '/^commit [0-9a-f]+$/ { c = $2; next } NF { print c ": " $0 }' >> "$TMP/texts"
  fi
  grep -aoE '^[^ ]+|[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+' "$TMP/texts" | awk '/@/ { print w, $0; next } { w = $0 }' >> "$TMP/addresses"
  bad=$(grep -vE ' (noreply@[A-Za-z0-9.-]+|[^ ]+@users\.noreply\.github\.com)$' "$TMP/addresses" | cut -d' ' -f1 | sort -u || true)
  if [[ -n "$bad" ]]; then fail "an address that is no noreply address, in: $(tr '\n' ' ' <<<"$bad")"; else echo "ok   only noreply addresses"; fi

  mkdir -p "$TMP/words"; cp "$TMP/texts" "$TMP/words/messages.txt"   # gitleaks reads only the files of a commit by itself

  # The added lines (a merge: only what it changed itself) and the paths of every commit.
  : > "$TMP/paths"; : > "$TMP/big"
  if [[ -s "$TMP/commits" ]]; then
    # --text: also what is in a binary file, such as the author in a picture.
    git -c core.quotePath=false log --no-walk --stdin --text --no-ext-diff --no-textconv --no-renames --remerge-diff --no-color -U0 --format='commit %h' \
      < "$TMP/commits" | tr '\000' ' ' | awk '
        /^commit [0-9a-f]+$/ { c = $2; head = 1; next }
        /^diff --git / { head = 1; next }
        head && /^\+\+\+ / { f = $0; sub(/^\+\+\+ (b\/)?/, "", f); next }
        /^@@ / { head = 0; next }
        !head && /^\+/ { print c " " f ": " substr($0, 2) }' >> "$TMP/texts"
    # -z: git puts a name with a quote or a tab in quotes, and then no pattern below fits it.
    git log --no-walk --stdin -z --no-renames -m --name-only --diff-filter=d --format= < "$TMP/commits" | tr '\000' '\n' | sed '/^$/d' | sort -u > "$TMP/paths"
    sed 's/^/path: /' "$TMP/paths" >> "$TMP/texts"; cp "$TMP/paths" "$TMP/words/names.txt"
    git rev-list --objects --stdin < "$TMP/range" | git cat-file --batch-check='%(objecttype) %(objectsize) %(rest)' |
      awk -v max="$MAX_BYTES" '$1 == "blob" && $2 > max { $1 = $2 = ""; print }' > "$TMP/big"
  fi
  denied "$TMP/texts" > "$TMP/deny.real"
  if [[ -s "$TMP/deny.real" ]]; then
    fail "private names or paths ($(wc -l < "$TMP/deny.real" | tr -d ' ') lines):"; sed 's/^/     /' "$TMP/deny.real" | cut -c1-200
  else
    echo "ok   deny-list: no private names or paths"
  fi
  bad=$(grep -E '^(deploy/runner|docs/private|\.tephra)(/|$)|(^|/)public-denylist\.txt$|^\.claude/(skills/guardrail-retro(/|$)|guardrail-retro\.json$|handbacks/)|(^|/)(settings\.local\.json|CLAUDE\.local\.md|\.env(\.[^/]*)?)$|(^|/)(garmin-personal-api\.json|personal-api-schemas\.txt|[^/]*\.(upstream|effective)\.json)$' "$TMP/paths" |
    grep -vE '(^|/)\.env\.example$' || true)
  if [[ -n "$bad" ]]; then fail "private paths or Garmin's spec: $bad"; else echo "ok   no private path, no Garmin spec"; fi
  if [[ -s "$TMP/big" ]]; then fail "files over 5 MB:$(cat "$TMP/big")"; else echo "ok   no file over 5 MB"; fi

  # --remerge-diff: without it gitleaks does not see what a merge changed itself.
  # When git fails inside gitleaks, it says "no leaks found" and exits 0 (8.30.1): so its log counts too.
  # A remark in the line itself (gitleaks:allow) excuses nothing; an exception stands in .gitleaks.toml.
  if gitleaks dir "$TMP/words" --config "$ROOT/.gitleaks.toml" --ignore-gitleaks-allow --redact --no-banner > "$TMP/words.log" 2>&1; then
    echo "ok   gitleaks: no secrets in a message or a name"
  else
    fail "gitleaks found a secret in a message, or in the name of a branch, tag or file"
  fi
  if gitleaks git "$ROOT" --log-opts="--remerge-diff --text $(paste -sd' ' "$TMP/range")" --config "$ROOT/.gitleaks.toml" --ignore-gitleaks-allow --redact --no-banner --no-color \
    -f csv -r "$TMP/leaks.csv" > "$TMP/gitleaks.log" 2>&1 && ! grep -qE ' (ERR|FTL) ' "$TMP/gitleaks.log" &&
    { [[ ! -s "$TMP/paths" ]] || grep -qE ' [1-9][0-9]* commits scanned' "$TMP/gitleaks.log"; }; then
    echo "ok   gitleaks: no secrets"
  else
    fail "gitleaks found secrets (redacted), or did not run:"
    if [[ -s "$TMP/leaks.csv" ]]; then tail -n +2 "$TMP/leaks.csv" | awk -F, '{ print "     " $(NF-1) }'; else tail -3 "$TMP/gitleaks.log"; fi
  fi
}

if [[ "${1:-}" == --push ]]; then
  [[ $# -eq 4 ]] || { echo "usage: $0 --push <remote> <sha> <ref>" >&2; exit 2; }
  check_push "$2" "$3" "$4"
  if [[ $failed -ne 0 ]]; then echo "public-check: FAILED"; exit 1; fi
  echo "public-check: passed"
  exit 0
fi

REF="${1:-HEAD}"
OUT="$TMP/tree"
mkdir -p "$OUT"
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
if [[ -n "$DENY" ]]; then
  (cd "$OUT" && grep -rnIiE -f "$TMP/deny.re" .) > "$TMP/tree.hits" || true
  denied "$TMP/tree.hits" > "$TMP/deny.real"
  if [[ -s "$TMP/deny.real" ]]; then
    fail "private names or paths ($(wc -l < "$TMP/deny.real" | tr -d ' ') lines):"
    sed 's#^\./#     #' "$TMP/deny.real" | cut -c1-200
  else
    echo "ok   deny-list: no private names or paths"
  fi
else
  echo "skip deny-list: there is none here (CI of the public repo, a contributor)"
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
