#!/usr/bin/env bash
# Waits for the workflow runs of one commit on one branch.
#
#   tools/ci-wait.sh <branch> <sha> <workflow>...   e.g. backend frontend: the runs you started by hand
#   timeout 590 tools/ci-wait.sh …                  repeat while exit=124 (a foreground call ends at 10 min)
#
# Name the workflows: a push starts only the light checks (ADR 0017 D3), and those alone would look green. The heavy ones
# run nightly on main or by hand: `gh workflow run backend.yml --ref <branch>`.
# Exit: 0 every run green (success or skipped), 1 a run failed, 2 wrong arguments,
#       4 after 2 min a named workflow still has no run for the SHA.
# --branch matters: after a fast-forward, main and the branch share the SHA, and the branch's finished runs would
# otherwise end the wait on main too early.
set -u

if [ $# -lt 3 ]; then echo "usage: tools/ci-wait.sh <branch> <sha> <workflow>..." >&2; exit 2; fi
branch=$1
sha=$(git rev-parse --verify --quiet "$2^{commit}") || { echo "unknown commit $2" >&2; exit 2; }   # gh --commit needs the full SHA (retro 041)
shift 2
start=$(date +%s)
while :; do
  if ! runs=$(gh run list --branch "$branch" --commit "$sha" --json databaseId,name,status,conclusion,url \
      --jq '.[]|"\(.databaseId) \(.name) \(.status) \(.conclusion) \(.url)"'); then
    sleep 30
    continue
  fi
  missing=""
  for w in "$@"; do grep -qE "^[0-9]+ $w " <<<"$runs" || missing="$missing $w"; done
  if [ -n "$missing" ]; then
    if [ $(( $(date +%s) - start )) -ge 120 ]; then echo "no run of$missing for $sha on $branch after 2 min"; exit 4; fi
    sleep 15
    continue
  fi
  if ! grep -qv ' completed ' <<<"$runs"; then
    echo "$runs"
    if grep -qvE ' completed (success|skipped) ' <<<"$runs"; then exit 1; fi
    exit 0
  fi
  sleep 30
done
