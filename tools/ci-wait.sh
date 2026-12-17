#!/usr/bin/env bash
# Waits for the workflow runs of one commit on one branch and stops early on a dead runner (retros 036, 038:
# 40 and 36 min queued on an offline runner, both found only when the owner asked).
#
#   tools/ci-wait.sh <branch> <sha> <workflow>...   e.g. backend frontend: the runs you started by hand
#   timeout 590 tools/ci-wait.sh …                  repeat while exit=124 (a foreground call ends at 10 min)
#   tools/ci-wait.sh --runners                      preflight: print the runners, exit 3 if none is online
#
# Name the workflows: a push starts only the light checks (ADR 0017 D3), and those alone would look green. The heavy ones
# run nightly on main or by hand: `gh workflow run backend.yml --ref <branch>`.
# Exit: 0 every run green (success or skipped), 1 a run failed, 2 gh failed, 3 no runner is online,
#       4 after 2 min a named workflow still has no run for the SHA.
# --branch matters: after a fast-forward, main and the branch share the SHA, and the branch's finished runs would
# otherwise end the wait on main too early.
set -u

runners() { gh api 'repos/{owner}/{repo}/actions/runners' --jq '.runners[]|"\(.name) \(.status) busy=\(.busy)"'; }

if [ "${1:-}" = --runners ]; then
  r=$(runners) || exit 2
  echo "$r"
  if ! grep -q ' online ' <<<"$r"; then echo "RUNNER OFFLINE: tell the owner now (docs/private/own-server.md \"CI runner\")"; exit 3; fi
  exit 0
fi

if [ $# -lt 3 ]; then echo "usage: tools/ci-wait.sh <branch> <sha> <workflow>... | --runners" >&2; exit 2; fi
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
  if grep -qE ' (queued|waiting|pending) ' <<<"$runs"; then
    if r=$(runners) && ! grep -q ' online ' <<<"$r"; then   # one offline next to a working one is fine (2026-12-16)
      echo "$runs"
      echo "$r"
      echo "RUNNER OFFLINE: tell the owner now (docs/private/own-server.md \"CI runner\")"
      exit 3
    fi
  fi
  if ! grep -qv ' completed ' <<<"$runs"; then
    echo "$runs"
    if grep -qvE ' completed (success|skipped) ' <<<"$runs"; then exit 1; fi
    exit 0
  fi
  sleep 30
done
