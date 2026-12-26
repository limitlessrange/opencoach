#!/usr/bin/env bash
# The light checks of the repository itself, about half a minute and no build (#289): the scripts and their own tests, the
# workflows, the palette, new migrations and the copies of fixtures. tools/verify.sh runs it as the area `repo`.
#
#   tools/repo-check.sh [<base>]     default origin/main. Exit 0 = all green; the first check that fails stops it
set -euo pipefail

cd "$(dirname "$0")/.."
base=${1:-origin/main}
for tool in shellcheck actionlint; do
  command -v "$tool" >/dev/null || { echo "repo-check: $tool is not installed (brew install $tool)" >&2; exit 1; }
done
step() { echo "--- $*"; "$@"; }

scripts=()
while IFS= read -r f; do scripts+=("$f"); done < <(git ls-files -co --exclude-standard -- '*.sh')
[ "${#scripts[@]}" -gt 0 ] || { echo "repo-check: no scripts found" >&2; exit 1; }
for f in "${scripts[@]}"; do bash -n "$f"; done
step shellcheck -S warning "${scripts[@]}"
SHELLCHECK_OPTS=--severity=warning step actionlint
step tools/migration-check.sh "$base"
step tools/fixture-parity.sh
step python3 -I tools/palette/check.py
step tools/image-tags-test.sh
step tools/repo-check-test.sh
step tools/verify-test.sh
echo "repo-check: all green"
