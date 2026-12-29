#!/usr/bin/env bash
# The cases of tools/public-check.sh and of the hooks of tools/install-hooks.sh (ADR 0052 R6, R7, R10) in a throwaway repository.
#   tools/public-check-test.sh     exit 0 = every case as expected, 1 = not
set -uo pipefail

TOOLS="$(cd "$(dirname "$0")" && pwd)"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_SYSTEM=/dev/null
good=1+test@users.noreply.github.com
as() { export GIT_AUTHOR_NAME=test GIT_AUTHOR_EMAIL="$1" GIT_COMMITTER_NAME=test GIT_COMMITTER_EMAIL="$1"; }
export OPENCOACH_DENYLIST="$TMP/deny.txt" HOME="$TMP/home"   # never the real list or settings of who runs this
mkdir -p "$HOME"
printf '# made up\nallow:contact@zebedee\\.example\nzebedee\n\\bmyserver\\b\n' > "$OPENCOACH_DENYLIST"
failed=0

expect() { # <name> <exit code> <text in the output> <command...>
  local name=$1 code=$2 text=$3 got problem=""
  shift 3
  "$@" > "$TMP/out" 2>&1
  got=$?
  [ "$got" = "$code" ] || problem="exit $got, not $code"
  LC_ALL=C grep -qaF -- "$text" "$TMP/out" || problem="$problem; not in the output: $text"
  if [ -z "$problem" ]; then echo "ok    $name"; else echo "WRONG $name: $problem"; sed 's/^/        /' "$TMP/out"; failed=1; fi
}
commit() { git add -A && git commit -qm "$1"; }
fresh() { # a public repo with one commit, and a clone of it on the branch feat/x
  as "$good"
  rm -rf "$TMP/limitlessrange" "$TMP/work"
  mkdir -p "$TMP/limitlessrange"
  git init -q -b main --bare "$TMP/limitlessrange/opencoach.git"
  git clone -q "$TMP/limitlessrange/opencoach.git" "$TMP/work" 2>/dev/null
  cd "$TMP/work" || exit 1
  mkdir -p tools docs
  cp "$TOOLS/public-check.sh" "$TOOLS/install-hooks.sh" tools/
  cp "$TOOLS/../.gitleaks.toml" .
  printf '#!/bin/sh\necho "no receipt"; exit 3\n' > tools/verify.sh; chmod +x tools/verify.sh
  echo start > docs/a.md
  commit start && git push -q origin main && git switch -qc feat/x
}
push() { tools/public-check.sh --push origin HEAD "${1:-refs/heads/feat/x}"; }

fresh; echo more > docs/a.md; commit "docs: more"; expect "a clean commit" 0 "public-check: passed" push
fresh; expect "nothing new" 0 "0 commits" push
fresh; expect "a private name in the branch" 1 "name: refs/heads/fix/zebedee" push refs/heads/fix/zebedee

fresh; as someone@mail.example; echo x > docs/b.md; commit "docs: b"; expect "a real address" 1 "no noreply address, in: $(git rev-parse --short HEAD)" push
grep -q 'someone@' "$TMP/out" && { echo "WRONG the address itself is printed"; failed=1; }
fresh; echo x > docs/b.md; commit $'docs: b\n\nCo-Authored-By: Some One <some.one@mail.example>'; expect "a real address in a message" 1 "no noreply address, in: $(git rev-parse --short HEAD)" push
fresh; echo x > docs/b.md; commit $'docs: b\n\nCo-Authored-By: Claude Code <noreply@anthropic.com>'; expect "a noreply address in a message" 0 "passed" push

fresh; echo x > docs/b.md; commit "docs: for Zebedee"; expect "a private name in a message" 1 "docs: for Zebedee" push
fresh; echo "ask zebedee" > docs/b.md; commit "docs: b"; expect "a private name in a file" 1 "docs/b.md: ask zebedee" push
echo "ask somebody" > docs/b.md; commit "docs: repaired"; expect "repaired by the next commit: still refused" 1 "docs/b.md: ask zebedee" push
fresh; echo "++ ask zebedee" > docs/b.md; commit "docs: b"; expect "a line that looks like a header" 1 "++ ask zebedee" push
fresh; echo "write to contact@zebedee.example" > docs/b.md; commit "docs: b"; expect "a string the owner publishes" 0 "passed" push
fresh; echo x > docs/zebedee.md; commit "docs: b"; expect "a private name as a file name" 1 "path: docs/zebedee.md" push
fresh; echo "on myserver" > docs/b.md; commit "docs: b"; git push -q origin feat/x; git update-ref -d refs/remotes/origin/feat/x; git switch -qc feat/y; echo x > docs/c.md; commit "docs: c"
expect "only what the remote does not have" 0 "1 commits" push refs/heads/feat/y

fresh; echo left > docs/a.md; commit left; git switch -qc feat/z main; echo right > docs/a.md; commit right; git merge -q feat/x > /dev/null 2>&1
echo "zebedee chose" > docs/a.md; commit "merge"; expect "a private name only in a merge" 1 "docs/a.md: zebedee chose" push

fresh; mkdir -p docs/private; echo x > docs/private/server.md; commit "docs: b"; git rm -rq docs/private; commit "docs: gone"
expect "a private path, removed later" 1 "docs/private/server.md" push
fresh; echo x > docs/personal-api-schemas.txt; commit "docs: b"; expect "Garmin's spec" 1 "personal-api-schemas.txt" push
fresh; dd if=/dev/zero of=docs/big.bin bs=1048576 count=6 2>/dev/null; commit "docs: b"; git rm -q docs/big.bin; commit "docs: gone"
expect "a big file, removed later" 1 "docs/big.bin" push

# Put together here, so that this file holds no secret itself.
fresh; echo "token = \"ghp_$(printf 'aB3dE5gH7jK9mN1pQ3sT5vW7yZ9bC1dF3hJ5')\"" > docs/b.txt; commit "docs: b"; git rm -q docs/b.txt; commit "docs: gone"
expect "a secret, removed later" 1 "gitleaks found secrets" push
grep -q 'ghp_aB3d' "$TMP/out" && { echo "WRONG the secret itself is printed"; failed=1; }

fresh; git tag -a v1.0.0 -m "with Zebedee"; expect "a private name in a tag" 1 "tag: with Zebedee" tools/public-check.sh --push origin v1.0.0 refs/tags/v1.0.0
fresh; as someone@mail.example; git tag -a v1.0.0 -m "OpenCoach"; expect "a tag with a real address" 1 "no noreply address, in: tag" tools/public-check.sh --push origin v1.0.0 refs/tags/v1.0.0

fresh; expect "without a deny-list nothing goes" 2 "no deny-list on this machine" env OPENCOACH_DENYLIST= tools/public-check.sh --push origin HEAD refs/heads/feat/x

# Found in the review: each of these passed once.
fresh; echo "ask zebedee" > docs/b.md; commit "docs: b"; git update-ref refs/remotes/origin/other HEAD
expect "a remote branch that only this clone believes in" 1 "docs/b.md: ask zebedee" push
expect "a push by address" 1 "docs/b.md: ask zebedee" tools/public-check.sh --push "$TMP/limitlessrange/opencoach.git" HEAD refs/heads/feat/x
expect "a remote that does not answer" 2 "nothing is pushed" tools/public-check.sh --push "$TMP/gone.git" HEAD refs/heads/feat/x
fresh; mkdir -p docs/private; echo x > 'docs/private/a"b.md'; commit "docs: b"; expect "a private path with a quote" 1 'docs/private/a"b.md' push
fresh; echo x > "$(printf 'docs/a\tpersonal-api-schemas.txt')"; mkdir "$(printf 'docs/a\tb')"; echo x > "$(printf 'docs/a\tb/personal-api-schemas.txt')"; commit "docs: b"
expect "Garmin's spec in a folder with a tab" 1 "b/personal-api-schemas.txt" push
fresh; echo x > .env; commit "docs: b"; expect "a file with settings" 1 "Garmin's spec: .env" push
fresh; echo x > .env.example; commit "docs: b"; expect "its example" 0 "passed" push
secret="token = \"ghp_$(printf 'aB3dE5gH7jK9mN1pQ3sT5vW7yZ9bC1dF3hJ5')\""
fresh; echo '* -diff' > .gitattributes; echo "ask zebedee" > docs/b.md; commit "docs: b"; expect "a name in a file git calls binary" 1 "docs/b.md: ask zebedee" push
fresh; echo '* -diff' > .gitattributes; echo "$secret" > docs/b.md; commit "docs: b"; expect "a secret in a file git calls binary" 1 "gitleaks found secrets" push
fresh; printf 'PK\0\0zebedee\0\n' > docs/b.bin; commit "docs: b"; expect "a name in a real binary file" 1 "docs/b.bin" push
fresh; printf 'caf\351 zebedee\n' > docs/b.md; commit "docs: b"; expect "a name in a file that is not UTF-8" 1 "docs/b.md: caf" push
fresh; echo left > docs/a.md; commit left; git switch -qc feat/z main; echo right > docs/a.md; commit right; git merge -q feat/x > /dev/null 2>&1
echo "$secret" > docs/a.md; commit "merge"; expect "a secret only in a merge" 1 "gitleaks found secrets" push
fresh; echo "$secret # gitleaks:allow" > docs/b.md; commit "docs: b"; expect "a secret that excuses itself" 1 "gitleaks found secrets" push
fresh; echo x > docs/b.md; commit "docs: b, $secret"; expect "a secret in a message" 1 "gitleaks found a secret in a message" push
fresh; git tag -a v1.0.0 -m "$secret"; expect "a secret in a tag" 1 "gitleaks found a secret in a message" tools/public-check.sh --push origin v1.0.0 refs/tags/v1.0.0
fresh; echo x > "docs/$secret.md"; commit "docs: b"; expect "a secret in a file name" 1 "gitleaks found a secret in a message" push
mkdir -p "$TMP/blind"; printf '#!/bin/sh\necho "10:58PM ERR [git] fatal: x"; echo "10:58PM INF 0 commits scanned."; echo "10:58PM INF no leaks found"\n' > "$TMP/blind/gitleaks"; chmod +x "$TMP/blind/gitleaks"
fresh; echo x > docs/b.md; commit "docs: b"; expect "gitleaks that saw nothing is no pass" 1 "or did not run" env PATH="$TMP/blind:$PATH" tools/public-check.sh --push origin HEAD refs/heads/feat/x
fresh; git tag -a inner -m "with Zebedee"; git -c advice.nestedTag=false tag -a outer -m "clean" inner; expect "a tag on a tag" 1 "tag: with Zebedee" tools/public-check.sh --push origin outer refs/tags/outer

printf 'zebedee\n(\n' > "$TMP/broken.txt"; expect "a broken pattern is no pass" 2 "is no valid regex" env OPENCOACH_DENYLIST="$TMP/broken.txt" tools/public-check.sh --push origin HEAD refs/heads/feat/x

# --- the hook itself, with a real push
fresh; tools/install-hooks.sh > /dev/null
echo x > docs/b.md; commit "docs: b"; expect "a clean branch is pushed" 0 "public-check: passed" git push origin feat/x
echo "ask zebedee" > docs/b.md; commit "docs: c"; expect "a branch with a private name is not" 1 "not pushed, this repo is public" git push origin feat/x
[ "$(git ls-remote origin refs/heads/feat/x | cut -f1)" = "$(git rev-parse HEAD~1)" ] || { echo "WRONG the refused commit is on the remote"; failed=1; }
git reset -q --hard HEAD~1; git branch fix/zebedee; expect "one bad name among several stops them all" 1 "name: refs/heads/fix/zebedee" git push origin feat/x:refs/heads/feat/fine fix/zebedee
[ -z "$(git ls-remote origin refs/heads/feat/fine)" ] || { echo "WRONG the other branch went out"; failed=1; }
git tag -a v1.0.0 -m "with Zebedee"; expect "a tag through the hook" 1 "tag: with Zebedee" git push origin --tags
fresh; tools/install-hooks.sh > /dev/null; echo x > docs/b.md; commit "docs: b"
expect "main still needs its receipts" 1 "push to main refused" git push origin HEAD:main
rm -rf "$TMP/private.git"; git init -q -b main --bare "$TMP/private.git"
fresh; tools/install-hooks.sh > /dev/null; echo "ask zebedee" > docs/b.md; commit "docs: b"; git push -q --no-verify "$TMP/private.git" main feat/x
git remote set-url --push origin "$TMP/limitlessrange/opencoach.git"; git remote set-url origin "$TMP/private.git"
expect "fetch from the private repo, push to the public one" 1 "docs/b.md: ask zebedee" git push origin feat/x
fresh; tools/install-hooks.sh > /dev/null; git remote set-url origin "$TMP/private.git"; echo "zebedee" > docs/b.md; commit "docs: c"
expect "a branch to a private repo is left alone" 0 "feat/x -> feat/own" git push origin feat/x:feat/own

mkdir -p "$TMP/limitlessrange"; git init -q -b main --bare "$TMP/limitlessrange/opencoach-ghsa-2x4y-ab12-cd34.git"
expect "the private fork of a security advisory is read too" 1 "docs/b.md: zebedee" git push "$TMP/limitlessrange/opencoach-ghsa-2x4y-ab12-cd34.git" feat/x

# --- settings of the clone that hide a commit
fresh; echo "ask zebedee" > docs/b.md; commit "docs: b"; bad=$(git rev-parse HEAD); echo fine > docs/b.md; git commit -q --amend -am "docs: b"; good_one=$(git rev-parse HEAD)
git replace "$bad" "$good_one"; expect "a replaced commit" 1 "docs/b.md: ask zebedee" tools/public-check.sh --push origin "$bad" refs/heads/feat/x
fresh; git switch -q --orphan feat/root; mkdir -p docs; echo "ask zebedee" > docs/b.md; commit "docs: root"; git config log.showRoot false; git show main:tools/public-check.sh > "$TMP/work/check.sh"; mkdir -p tools; mv check.sh tools/public-check.sh; chmod +x tools/public-check.sh; git show main:.gitleaks.toml > .gitleaks.toml
expect "a first commit that git log leaves out" 1 "docs/b.md: ask zebedee" push refs/heads/feat/root
fresh; echo fine > docs/b.md; commit "docs: b"; there=$(git remote get-url origin)
expect "what the caller set through the environment stays" 0 "public-check: passed" env GIT_CONFIG_COUNT=1 "GIT_CONFIG_KEY_0=url.$there.insteadOf" GIT_CONFIG_VALUE_0=short: \
  tools/public-check.sh --push short: "$(git rev-parse HEAD)" refs/heads/feat/x

# --- the text of an issue
fresh; echo "It fails when I tap twice." > "$TMP/t.md"; expect "a clean text" 0 "public-check: passed" tools/public-check.sh --text "$TMP/t.md"
echo "Zebedee saw it" > "$TMP/t.md"; expect "a private name in a text" 1 "Zebedee saw it" tools/public-check.sh --text "$TMP/t.md"
echo "ask some.one@mail.example" > "$TMP/t.md"; expect "an address in a text" 1 "an e-mail address: some.one@mail.example" tools/public-check.sh --text "$TMP/t.md"
echo "write to contact@zebedee.example" > "$TMP/t.md"; expect "the address the owner publishes" 0 "passed" tools/public-check.sh --text "$TMP/t.md"
echo "$secret" > "$TMP/t.md"; expect "a secret in a text" 1 "gitleaks found a secret" tools/public-check.sh --text "$TMP/t.md"
expect "a text without a deny-list" 2 "post nothing" env OPENCOACH_DENYLIST= tools/public-check.sh --text "$TMP/t.md"
printf ' \n\n' > "$TMP/t.md"; expect "an empty text is no pass" 2 "no text in" tools/public-check.sh --text "$TMP/t.md"

# --- the files of one commit, as CI does it
fresh; expect "a clean tree" 0 "no private path" tools/public-check.sh
expect "a tree without a deny-list, as in CI" 0 "skip deny-list" env OPENCOACH_DENYLIST= tools/public-check.sh
fresh; echo "ask zebedee" > docs/b.md; commit "docs: b"; expect "a private name in the tree" 1 "docs/b.md:1:ask zebedee" tools/public-check.sh
fresh; mkdir -p docs/private; echo x > docs/private/b.md; commit "docs: b"; expect "a private path in the tree" 1 "spec: docs/private/b.md" tools/public-check.sh
echo 'docs/private export-ignore' > .gitattributes; commit "docs: hidden"; expect "a private path that git archive skips" 1 "spec: docs/private/b.md" tools/public-check.sh
fresh; echo "$secret" > docs/b.md; echo 'docs/b.md export-ignore' > .gitattributes; commit "docs: b"; expect "a secret that git archive skips" 1 "not every file of HEAD was read" tools/public-check.sh

# --- the personal settings of tools
is() { if [ "$2" = "$3" ]; then echo "ok    $1"; else echo "WRONG $1: '$2', not '$3'"; failed=1; fi; } # <name> <got> <want>
fresh; expect "without personal settings" 0 "installed" tools/install-hooks.sh; is "no link is made" "$(ls -d .tephra .claude 2>/dev/null)" ""
mkdir -p "$HOME/.config/opencoach/private/.tephra" "$HOME/.config/opencoach/private/.claude/skills/guardrail-retro"; echo mine > "$HOME/.config/opencoach/private/.tephra/strata.yml"
expect "with personal settings, a second time" 0 "installed" tools/install-hooks.sh; is "linked here" "$(cat .tephra/strata.yml)" mine
is "git does not see them" "$(git status --porcelain)" ""; is "each path is excluded once" "$(grep -c '^/.tephra$' .git/info/exclude)" 1
rm -rf "$TMP/tree"; git worktree add -q --detach "$TMP/tree" main; is "linked in a new worktree" "$(readlink "$TMP/tree/.claude/skills/guardrail-retro")" "$HOME/.config/opencoach/private/.claude/skills/guardrail-retro"
rm .tephra; mkdir .tephra; echo other > .tephra/strata.yml; git switch -q main; is "what stands there stays" "$(cat .tephra/strata.yml)" other
printf '#!/bin/sh\n' > .git/hooks/post-checkout; expect "a hook of somebody else" 1 "is not ours: left alone" tools/install-hooks.sh

[ "$failed" = 0 ] && echo "public-check-test: all as expected"
exit "$failed"
