#!/usr/bin/env bash
# Installs the git hooks for this clone and all its worktrees. Run once per clone, and again after a change here.
#   pre-push       a push to main is refused unless tools/verify.sh has a receipt for every check it needs (ADR 0017 D3). To the
#                  public repo every branch and tag is first read for private details, commit by commit (ADR 0052 R7); in
#                  another repo other branches are never held back.
#   post-checkout  links the personal settings of tools from ~/.config/opencoach/private/ into the checkout (ADR 0052 R10). They
#                  are no part of this repo: whoever has no such folder gets nothing.
set -euo pipefail

common="$(cd "$(git rev-parse --git-common-dir)" && pwd)"
hooks="$common/hooks"
mark() { echo "# opencoach $1 (tools/install-hooks.sh)"; }
if [ -n "$(git config --get core.hooksPath || true)" ]; then echo "core.hooksPath is set: these hooks would not run" >&2; exit 1; fi
for name in pre-push post-checkout; do
  if [ -f "$hooks/$name" ] && ! grep -qF "$(mark "$name")" "$hooks/$name"; then echo "$hooks/$name exists and is not ours: left alone" >&2; exit 1; fi
done
mkdir -p "$hooks" "$common/info"

cat > "$hooks/pre-push" <<'HOOK'
#!/usr/bin/env bash
# opencoach pre-push (tools/install-hooks.sh)
# $1 = the remote's name, $2 = the address that is pushed to. stdin: "<local ref> <local sha> <remote ref> <remote sha>" per pushed ref.
root="$(git rev-parse --show-toplevel)"
shopt -s nocasematch
# Also the private fork of a security advisory (opencoach-ghsa-...): what is in it reaches main (ADR 0052 R14).
public=no; [[ "${2%/}" =~ [/:]limitlessrange/opencoach(-ghsa-[a-z0-9-]+)?(\.git)?$ ]] && public=yes
shopt -u nocasematch
while read -r _ sha ref base; do
  if [ "$public" = yes ] && [ -n "${sha//0/}" ]; then
    # $2, not the name: with a pushurl the name would ask the other repo what is public already.
    if ! "$root/tools/public-check.sh" --push "$2" "$sha" "$ref" < /dev/null >&2; then
      echo "pre-push: not pushed, this repo is public. Repair the commits themselves: a new commit on top does not help (ADR 0052)." >&2; exit 1
    fi
  fi
  [ "$ref" = refs/heads/main ] || continue
  if [ -z "${sha//0/}" ]; then echo "pre-push: deleting main is refused" >&2; exit 1; fi
  if [ ! -x "$root/tools/verify.sh" ]; then
    echo "pre-push: this branch has no tools/verify.sh yet: merge origin/main first" >&2; exit 1
  fi
  "$root/tools/verify.sh" --check "$sha" "$base" < /dev/null && continue
  echo "pre-push: push to main refused. Run tools/verify.sh --wait on the merged branch, then push again (ADR 0017 D3)." >&2
  exit 1
done
exit 0
HOOK

cat > "$hooks/post-checkout" <<'HOOK'
#!/usr/bin/env bash
# opencoach post-checkout (tools/install-hooks.sh)
# A new worktree starts with a checkout, so it gets the links by itself. What stands there already is left alone.
root="$(git rev-parse --show-toplevel)" || exit 0
for path in .tephra .claude/skills/guardrail-retro .claude/guardrail-retro.json; do
  from="$HOME/.config/opencoach/private/$path" to="$root/$path"
  if [ -e "$from" ] && [ ! -e "$to" ] && [ ! -L "$to" ]; then mkdir -p "$(dirname "$to")" && ln -s "$from" "$to"; fi
done
exit 0   # a checkout never fails on this
HOOK
chmod +x "$hooks/pre-push" "$hooks/post-checkout"

# Never offered to `git add`. Without a slash at the end: a link is no folder to git.
touch "$common/info/exclude"
for path in /.tephra /.claude/skills/guardrail-retro /.claude/guardrail-retro.json; do
  grep -qxF "$path" "$common/info/exclude" || echo "$path" >> "$common/info/exclude"
done
"$hooks/post-checkout"   # this checkout itself
echo "installed pre-push and post-checkout in $hooks"
