#!/bin/bash
# SubagentStop: block a project subagent from finishing until its hand-back was saved by save-handback.sh.
in=$(cat)
[ "$(jq -r '.stop_hook_active // false' <<<"$in")" = "true" ] && exit 0
id=$(jq -r '.agent_id // empty' <<<"$in")
[ -z "$id" ] && exit 0
ls "$CLAUDE_PROJECT_DIR"/.claude/handbacks/*-"$id".md >/dev/null 2>&1 && exit 0
echo "No hand-back saved. Call SubagentHandback({message: <full hand-back in the format from your agent file>}) before stopping." >&2
exit 2
