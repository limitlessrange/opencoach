#!/usr/bin/env bash
# Waits for the workflow runs of one commit on one branch and stops early on a dead runner (retros 036, 038:
# 40 and 36 min queued on an offline runner, both found only when the owner asked).
#
#   timeout 590 tools/ci-wait.sh <branch> <sha>   repeat while exit=124 (a foreground call ends at 10 min)
#   tools/ci-wait.sh --runners                     preflight: print the runners, exit 3 if one is offline
#
# Exit: 0 every run green (success or skipped), 1 a run failed, 2 gh failed, 3 a runner is offline,
#       4 no run for the SHA after 2 min (paths filter: `gh workflow run <wf> --ref <branch>`).
# --branch matters: after a fast-forward, main and the branch share the SHA, and the branch's finished runs would
# otherwise end the wait on main too early.
set -u

runners() { gh api 'repos/{owner}/{repo}/actions/runners' --jq '.runners[]|"\(.name) \(.status) busy=\(.busy)"'; }

if [ "${1:-}" = --runners ]; then
  r=$(runners) || exit 2
  echo "$r"
  if grep -q ' offline ' <<<"$r"; then echo "RUNNER OFFLINE: tell the owner now (docs/private/own-server.md \"CI runner\")"; exit 3; fi
  exit 0
fi

if [ $# -ne 2 ]; then echo "usage: tools/ci-wait.sh <branch> <sha> | --runners" >&2; exit 2; fi
branch=$1
sha=$(git rev-parse --verify --quiet "$2^{commit}") || { echo "unknown commit $2" >&2; exit 2; }   # gh --commit needs the full SHA (retro 041)
start=$(date +%s)
while :; do
  if ! runs=$(gh run list --branch "$branch" --commit "$sha" --json databaseId,name,status,conclusion,url \
      --jq '.[]|"\(.databaseId) \(.name) \(.status) \(.conclusion) \(.url)"'); then
    sleep 30
    continue
  fi
  if [ -z "$runs" ]; then
    if [ $(( $(date +%s) - start )) -ge 120 ]; then echo "no run for $sha on $branch after 2 min"; exit 4; fi
    sleep 15
    continue
  fi
  if grep -qE ' (queued|waiting|pending) ' <<<"$runs"; then
    if r=$(runners) && grep -q ' offline ' <<<"$r"; then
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
