#!/usr/bin/env bash
# Installs the pre-push hook for this clone and all its worktrees (ADR 0017 D3): a push to main is refused unless
# tools/verify.sh has a receipt for every check it needs. To the public repo every branch and tag is first read for private
# details, commit by commit (ADR 0052 R7); in another repo other branches are never held back. Run once per clone, and again after a change here.
set -euo pipefail

hooks="$(cd "$(git rev-parse --git-common-dir)" && pwd)/hooks"
hook="$hooks/pre-push"
marker='# opencoach pre-push (tools/install-hooks.sh)'
if [ -n "$(git config --get core.hooksPath || true)" ]; then echo "core.hooksPath is set: this hook would not run" >&2; exit 1; fi
if [ -f "$hook" ] && ! grep -qF "$marker" "$hook"; then echo "$hook exists and is not ours: left alone" >&2; exit 1; fi
mkdir -p "$hooks"
cat > "$hook" <<'HOOK'
#!/usr/bin/env bash
# opencoach pre-push (tools/install-hooks.sh)
# $1 = the remote's name, $2 = the address that is pushed to. stdin: "<local ref> <local sha> <remote ref> <remote sha>" per pushed ref.
root="$(git rev-parse --show-toplevel)"
shopt -s nocasematch
public=no; [[ "${2%/}" =~ [/:]limitlessrange/opencoach(\.git)?$ ]] && public=yes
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
chmod +x "$hook"
echo "installed $hook"
