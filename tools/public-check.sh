#!/usr/bin/env bash
# This repo is public (ADR 0052). Three checks; the first reads the files of one commit (ADR 0039 phase 3, rulings P4):
#   tools/public-check.sh [<ref>]   default HEAD; commit first, uncommitted changes are not read
# Fails (exit 1) on any of:
#   1. gitleaks finds a secret (.gitleaks.toml: default rules + visibly fake test values)
#   2. a line matches the deny-list (private names, handles, paths); without a list, as in CI, this step is skipped
#   3. Garmin's spec or its flattened copy is in the tree (fetched at build, never published: P1)
#   4. a private path is in the tree, or a file is over 5 MB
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
#   tools/public-check.sh --text <file>
# The text of an issue, a comment or a pull request before it is posted (ADR 0052 R14): deny-list, e-mail addresses, secrets. The same exits.
#
# None of this sees a text that says too much about a person without a name in it. That takes reading (ADR 0052 R11).
#
# The deny-list: $OPENCOACH_DENYLIST, else ~/.config/opencoach/public-denylist.txt. It holds the private names itself, so it is never
# in the repo. One extended regex per line, matched case-insensitively; # = comment; `allow:<regex>` = a string that may be public.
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
for f in "${OPENCOACH_DENYLIST:-}" "$HOME/.config/opencoach/public-denylist.txt"; do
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

# <file with paths>: the ones that are never public (ADR 0052 R9, R10), and Garmin's spec.
private_paths() {
  grep -aE '^(deploy/runner|docs/private|\.tephra)(/|$)|(^|/)public-denylist\.txt$|^\.claude/(skills/guardrail-retro(/|$)|guardrail-retro\.json$|handbacks/)|(^|/)(settings\.local\.json|CLAUDE\.local\.md|\.env(\.[^/]*)?)$|(^|/)(garmin-personal-api\.json|personal-api-schemas\.txt|[^/]*\.(upstream|effective)\.json)$' "$1" |
    grep -avE '(^|/)\.env\.example$' || true
}

check_push() { # <remote> <sha> <ref>
  local remote=$1 sha=$2 ref=$3 bad tag
  [[ -n "$DENY" ]] || { echo "public-check: no deny-list on this machine (~/.config/opencoach/public-denylist.txt): nothing is pushed" >&2; exit 2; }
  cd "$ROOT"
  # A pushed .gitattributes (`* -diff`) must not hide a file from git's diffs, here or inside gitleaks: read the attributes
  # from the empty tree.
  GIT_ATTR_SOURCE=$(git hash-object -t tree /dev/null); export GIT_ATTR_SOURCE
  # Nor may the settings of this clone: a replaced commit, or a first commit whose files `git log` leaves out. gitleaks takes these over.
  # Added after what the caller set the same way (a proxy, say), which `git ls-remote` below may need.
  local n=${GIT_CONFIG_COUNT:-0}
  export GIT_NO_REPLACE_OBJECTS=1 GIT_CONFIG_COUNT=$((n + 1)) "GIT_CONFIG_KEY_$n=log.showRoot" "GIT_CONFIG_VALUE_$n=true"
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
  bad=$(private_paths "$TMP/paths")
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

check_text() { # <file>
  local bad
  grep -q '[^[:space:]]' "$1" || { echo "public-check: no text in $1" >&2; exit 2; }
  [[ -n "$DENY" ]] || { echo "public-check: no deny-list on this machine (~/.config/opencoach/public-denylist.txt): post nothing" >&2; exit 2; }
  mkdir -p "$TMP/words"; cat "$1" > "$TMP/words/text.txt"
  denied "$TMP/words/text.txt" > "$TMP/deny.real"
  if [[ -s "$TMP/deny.real" ]]; then fail "private names or paths:"; sed 's/^/     /' "$TMP/deny.real" | cut -c1-200; else echo "ok   deny-list: no private names or paths"; fi
  bad=$({ grep -aoE '[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+' "$1" || true; } | { grep -viE '^noreply@|@users\.noreply\.github\.com$' || true; } | sort -u)
  if [[ -n "$bad" && -s "$TMP/allow.re" ]]; then bad=$(grep -vixE -f "$TMP/allow.re" <<<"$bad" || true); fi
  if [[ -n "$bad" ]]; then fail "an e-mail address: $(tr '\n' ' ' <<<"$bad")"; else echo "ok   no e-mail address"; fi
  if gitleaks dir "$TMP/words" --config "$ROOT/.gitleaks.toml" --ignore-gitleaks-allow --redact --no-banner > "$TMP/words.log" 2>&1; then echo "ok   gitleaks: no secrets"; else fail "gitleaks found a secret, or did not run"; fi
}

if [[ "${1:-}" == --push || "${1:-}" == --text ]]; then
  case "$1 $#" in
    "--push 4") check_push "$2" "$3" "$4" ;;
    "--text 2") check_text "$2" ;;
    *) echo "usage: $0 --push <remote> <sha> <ref> | --text <file>" >&2; exit 2 ;;
  esac
  if [[ $failed -ne 0 ]]; then echo "public-check: FAILED"; exit 1; fi
  echo "public-check: passed"
  exit 0
fi

REF="${1:-HEAD}"
OUT="$TMP/tree"
mkdir -p "$OUT"
git -C "$ROOT" archive "$REF" | tar -x -C "$OUT"
echo "Checking the files of $REF ($(git -C "$ROOT" rev-parse --short "$REF"), $(find "$OUT" -type f | wc -l | tr -d ' ') files)"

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
  echo "skip deny-list: there is none here (CI, a contributor)"
fi

# 3 and 4. Garmin's spec, private paths and big files
git -C "$ROOT" ls-tree -r -z --name-only --full-tree "$REF" | tr '\000' '\n' > "$TMP/tree.paths"
# `git archive` skips what .gitattributes marks export-ignore: then the checks here did not see everything.
[[ "$(wc -l < "$TMP/tree.paths")" -eq "$(find "$OUT" ! -type d | wc -l)" ]] || fail "not every file of $REF was read (export-ignore in .gitattributes?)"
bad="$(private_paths "$TMP/tree.paths")"
if [[ -n "$bad" ]]; then fail "private paths or Garmin's spec: $bad"; else echo "ok   no private path, no Garmin spec"; fi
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
