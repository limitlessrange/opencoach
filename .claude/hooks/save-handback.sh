#!/bin/bash
# PreToolUse on SubagentHandback: persist the report BEFORE delivery is attempted.
# Delivery fails when the spawner is no longer running; this file is the source of truth.
in=$(cat)
dir="$CLAUDE_PROJECT_DIR/.claude/handbacks"
mkdir -p "$dir"
name=$(jq -r '(.agent_type // "agent" | if . == "" then "agent" else . end) + "-" + (.agent_id // "unknown")' <<<"$in")
f="$dir/$name.md"
msg=$(jq -r '.tool_input.message // empty' <<<"$in")
# A project agent's hand-back always ends with its Self-assessment; without it this is a progress note, and it would end
# the run (retro 030: "Placeholder: not final."). Exit 2 blocks the call and hands stderr to the agent; nothing is saved.
case "$name" in
  backend-implementer-*|frontend-implementer-*|mobile-implementer-*|test-writer-*|reviewer-*|ui-ux-designer-*|ux-lead-*|ux-evaluator-*|agentic-specialist-*)
    if ! grep -q 'Self-assessment' <<<"$msg"; then
      echo "Not sent: SubagentHandback ends your run and takes only the FULL hand-back from your agent file (incl. Self-assessment). Finish first (waits are foreground until-loops, delegation.md), then send the full report." >&2
      exit 2
    fi ;;
esac
# A failed delivery is re-prompted ~3x within ~40 s and agents shorten each retry (retro 005: 20/23 final files
# shorter). Within 2 min a SHORTER message is a retry: keep the longest as <name>.md. Older file = resume: history.
if [ -f "$f" ] && [ -n "$(find "$f" -mmin -2)" ] && [ "$(printf '%s' "$msg" | wc -c)" -lt "$(wc -c <"$f")" ]; then
  printf '%s\n' "$msg" > "$dir/$name.$(date +%s).retry.md"; exit 0
fi
[ -f "$f" ] && mv "$f" "$dir/$name.$(date +%s).prev.md"   # keep history across resumes
printf '%s\n' "$msg" > "$f"
exit 0
