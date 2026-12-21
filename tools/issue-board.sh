#!/usr/bin/env bash
# Put issues on the "OpenCoach backlog" board (the owner's GitHub project) with Priority from the issue's tier label
# (P0 to P6) and Status Todo. A new item goes behind the last item of its tier, so the board's own order is the work order.
# Safe to repeat: an issue already on the board keeps its place, only the fields are set again.
# Usage: tools/issue-board.sh <issue number>...   (delegation.md "Open work")
set -euo pipefail

[ $# -ge 1 ] || { echo "usage: tools/issue-board.sh <issue number>..." >&2; exit 2; }
board="OpenCoach backlog"

number=$(gh project list --owner @me --format json --jq ".projects[] | select(.title == \"$board\" and (.closed | not)) | .number")
[ -n "$number" ] || { echo "issue-board: no open project named '$board'" >&2; exit 1; }
project_id=$(gh project view "$number" --owner @me --format json --jq .id)
fields=$(gh project field-list "$number" --owner @me --format json)
field() { jq -r --arg f "$1" '.fields[] | select(.name == $f) | .id' <<<"$fields"; }
option() { jq -r --arg f "$1" --arg o "$2" '.fields[] | select(.name == $f) | .options[] | select(.name == $o) | .id' <<<"$fields"; }
prio_field=$(field Priority)
status_field=$(field Status)
todo=$(option Status Todo)

for n in "$@"; do
  json=$(gh issue view "$n" --json url,labels,state)
  [ "$(jq -r .state <<<"$json")" = OPEN ] || { echo "#$n is closed: not put on the board"; continue; }
  url=$(jq -r .url <<<"$json")
  tier=$(jq -r '[.labels[].name | select(test("^P[0-6]$"))] | first // empty' <<<"$json")
  [ -n "$tier" ] || { echo "issue-board: #$n has no tier label (P0 to P6): add one first" >&2; exit 1; }
  items=$(gh project item-list "$number" --owner @me --limit 2000 --format json)
  was_there=$(jq --arg u "$url" '[.items[] | select(.content.url == $u)] | length' <<<"$items")
  item=$(gh project item-add "$number" --owner @me --url "$url" --format json --jq .id)
  if [ "$was_there" = 0 ]; then
    # A new item lands at the bottom: move it behind the last item of its tier or a higher one, so the board stays in order.
    after=$(jq -r --arg t "$tier" '[.items[] | select(.priority != null and .priority <= $t) | .id] | last // empty' <<<"$items")
    if [ -n "$after" ]; then
      # shellcheck disable=SC2016  # $p, $i and $a are GraphQL variables, not shell ones
      gh api graphql -f query='mutation($p:ID!,$i:ID!,$a:ID!){updateProjectV2ItemPosition(input:{projectId:$p,itemId:$i,afterId:$a}){clientMutationId}}' \
        -f p="$project_id" -f i="$item" -f a="$after" >/dev/null
    fi
  fi
  gh project item-edit --project-id "$project_id" --id "$item" --field-id "$prio_field" \
    --single-select-option-id "$(option Priority "$tier")" >/dev/null
  gh project item-edit --project-id "$project_id" --id "$item" --field-id "$status_field" \
    --single-select-option-id "$todo" >/dev/null
  echo "#$n on the board, Priority $tier"
done
