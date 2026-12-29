#!/usr/bin/env bash
# tools/release.sh on made-up repos on this disk, with a stub gh, docker and sleep: no network, no Docker, about ten
# seconds (#275). The paths a real release seldom takes: a prepare that stops halfway, a --push that is run again, an image
# lookup that fails. Not covered: the --jq expressions (the stub gives their answer) and the real workflows.
#   tools/release-test.sh     exit 0 = every case as expected, 1 = not. A Mac only (PlistBuddy, BSD date).
set -uo pipefail

TOOLS="$(cd "$(dirname "$0")" && pwd)"
S=$(mktemp -d)
trap 'rm -rf "$S"' EXIT
export STUB="$S/stub" PATH="$S/bin:$PATH"
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_SYSTEM=/dev/null
export GIT_AUTHOR_NAME=test GIT_AUTHOR_EMAIL=test@example.invalid GIT_COMMITTER_NAME=test GIT_COMMITTER_EMAIL=test@example.invalid
failed=0
problem=""

# --- the stubs: what they answer hangs on files in $STUB, every call of gh is a line in $STUB/calls
mkdir -p "$S/bin"
cat > "$S/bin/gh" <<'EOF'
#!/usr/bin/env bash
echo "$*" >> "$STUB/calls"
case "$1 $2" in
  "workflow run") app=${3%.yml}; echo "$app" > "$STUB/running" ;;
  "run list")
    case "$*" in
      *workflow_dispatch*) [ -e "$STUB/never-starts" ] || echo 11 ;;
      *) if [ -e "$STUB/ci-red" ]; then echo 0; else echo 1; fi ;;
    esac ;;
  "run watch")
    [ ! -e "$STUB/workflow-fails" ] || exit 1
    app=$(cat "$STUB/running"); touch "$STUB/image-$app"
    [ "$app" != backend ] || touch "$STUB/image-stub" ;;
  "run view") if [ -e "$STUB/no-publish" ]; then echo skipped; else echo success; fi ;;
  "release view") [ -e "$STUB/release" ] ;;
  "release create") cat > "$STUB/release" ;;
  *) echo "stub gh: unexpected: $*" >&2; exit 9 ;;
esac
EOF
cat > "$S/bin/docker" <<'EOF'
#!/usr/bin/env bash
[ ! -e "$STUB/docker-down" ] || { echo "ERROR: Cannot connect to the Docker daemon" >&2; exit 1; }
name=${4##*/opencoach-}; name=${name%%:*}
[ -e "$STUB/image-$name" ] || { echo "ERROR: $4: not found" >&2; exit 1; }
EOF
printf '#!/bin/sh\n' > "$S/bin/sleep"
chmod +x "$S/bin/gh" "$S/bin/docker" "$S/bin/sleep"

here() { git -C "$S/private" "$@"; }
there() { git -C "$S/clone" "$@"; }

# A private repo at the tip of its main, version 1.1.0 ready to go out after 1.0.0, and a clone of the public one.
fresh() {
  rm -rf "$STUB" "$S/private.git" "$S/public.git" "$S/private" "$S/clone"
  mkdir -p "$STUB"; touch "$STUB/calls"
  git init -q --bare -b main "$S/private.git"; git init -q --bare -b main "$S/public.git"
  git clone -q "file://$S/private.git" "$S/private" 2>/dev/null
  mkdir -p "$S/private/tools" "$S/private/mobile/iosApp/OpenCoach"
  cp "$TOOLS/release.sh" "$S/private/tools/"
  local check
  for check in public-check verify upgrade-check performance-check; do
    printf '#!/bin/sh\n[ ! -e "$STUB/%s" ] || exit "$(cat "$STUB/%s")"\n' "$check" "$check" > "$S/private/tools/$check.sh"
    chmod +x "$S/private/tools/$check.sh"
  done
  printf '<plist version="1.0"><dict><key>CFBundleShortVersionString</key><string>1.1.0</string></dict></plist>\n' \
    > "$S/private/mobile/iosApp/OpenCoach/Info.plist"
  printf '# Changelog\n\n## 1.1.0\n\nThe new thing.\n\n## 1.0.0\n\nThe old thing.\n' > "$S/private/CHANGELOG.md"
  here add -A; here commit -q -m one; here tag v1.0.0; here commit -q --allow-empty -m two
  here push -q origin main v1.0.0
  git clone -q "file://$S/public.git" "$S/clone" 2>/dev/null
  echo old > "$S/clone/old.txt"; there add -A; there commit -q -m "chore(release): 1.0.0"; there push -q origin main
}
# shellcheck disable=SC2120 # its --push goes through `run`
release() { RELEASE_TEST=1 "$S/private/tools/release.sh" 1.1.0 "$S/clone" "$@"; }

run() { # <exit code> <text in the output> <command...>: the first thing of a case; `is` and `done_` follow
  local code=$1 text=$2 got; shift 2
  problem=""
  "$@" > "$S/out" 2>&1; got=$?
  [ "$got" = "$code" ] || problem="exit $got, not $code"
  grep -qF -- "$text" "$S/out" || problem="$problem; not in the output: $text"
}
is() { [ "$2" = "$3" ] || problem="$problem; $1 is '$2', not '$3'"; } # <what> <got> <want>
done_() { # <case>
  if [ -z "$problem" ]; then echo "ok    $1"; else echo "WRONG $1: ${problem#; }"; sed 's/^/        /' "$S/out"; failed=1; fi
}
count() { grep -cE -- "$1" "$STUB/calls" || true; }
public_main() { git -C "$S/public.git" rev-parse main; }
remote_tags() { echo "$(git -C "$S/private.git" tag -l v1.1.0)$(git -C "$S/public.git" tag -l v1.1.0)"; }
untouched() { # nothing prepared and nothing pushed
  is "the tag here" "$(here tag -l v1.1.0)" ""; is "the tag in the clone" "$(there tag -l v1.1.0)" ""
  is "the clone" "$(there rev-parse HEAD)" "$(there rev-parse origin/main)"; is "the clone's files" "$(there status --porcelain)" ""
  is "the old file" "$(cat "$S/clone/old.txt" 2>/dev/null)" old
  is "the tags on the remotes" "$(remote_tags)" ""
}

# --- which repos it takes
fresh
run 1 "releases come from limitlessrange/opencoach" "$S/private/tools/release.sh" 1.1.0 "$S/clone"; untouched
done_ "another repo is refused without the test switch"
there remote set-url origin https://github.com/limitlessrange/opencoach.git
run 1 "for repos on this disk" release; done_ "the test switch refuses the real public repo"
run 1 "for repos on this disk" release --push; is "calls of gh" "$(count .)" 0; done_ "and also with --push"
fresh; here remote set-url origin git@github.com:someone/private.git
run 1 "for repos on this disk" release; done_ "the test switch refuses a real private repo"

# --- the checks: a stop there changes nothing
fresh; echo 1 > "$STUB/public-check";      run 1 "the public check failed" release; untouched; done_ "the public check fails"
fresh; echo 75 > "$STUB/verify";           run 75 "the machine is busy" release; untouched; done_ "a busy machine"
fresh; echo 1 > "$STUB/upgrade-check";     run 1 "the upgrade check failed" release; untouched; done_ "the upgrade check fails"
fresh; echo 3 > "$STUB/performance-check"; run 1 "a page got slower" release; untouched; done_ "a slower page"
SLOWER_OK=1 run 0 "slower pages taken" release; done_ "a slower page the owner takes"
fresh; touch "$STUB/ci-red";               run 1 "no green backend.yml run" release; untouched; done_ "no green CI"

# --- prepare
fresh
run 0 "nothing pushed" release
is "the tag here" "$(here tag -l v1.1.0)" v1.1.0; is "the tag in the clone" "$(there tag -l v1.1.0)" v1.1.0
is "the tags on the remotes" "$(remote_tags)" ""; is "a file that is gone" "$([ -e "$S/clone/old.txt" ] || echo gone)" gone
is "the notes" "$(grep -c 'The new thing' "$S/out")$(grep -c 'The old thing' "$S/out")" 10
done_ "prepare: commit and tags, nothing pushed"
run 1 "v1.1.0 exists already" release; done_ "prepare a second time"

fresh; printf '#!/bin/sh\nexit 1\n' > "$S/clone/.git/hooks/pre-commit"; chmod +x "$S/clone/.git/hooks/pre-commit"
run 1 "stopped while preparing" release; untouched; done_ "undo: the commit in the clone fails"
fresh; here config tag.gpgSign true; here config gpg.program false
run 1 "stopped while preparing" release; untouched; done_ "undo: the last step, the tag here, fails"
here config --unset tag.gpgSign; run 0 "nothing pushed" release; done_ "after an undo it prepares"

# --- push
run 1 "no tag v1.1.0 here" eval 'fresh; release --push'; done_ "push without a prepare"

fresh; release > /dev/null 2>&1; touch "$STUB/workflow-fails"
run 1 "backend.yml on v1.1.0 failed" release --push
is "the public main" "$(public_main)" "$(there rev-parse 'v1.1.0^{commit}')"; is "the tags on the remotes" "$(remote_tags)" v1.1.0v1.1.0
is "releases made" "$(count '^release create')" 0
done_ "push: the workflow fails, main and the tags are out, no Release"
rm "$STUB/workflow-fails"; before=$(public_main)
run 0 "v1.1.0 is out" release --push
is "the public main" "$(public_main)" "$before"; is "backend runs" "$(count '^workflow run backend')" 2; is "frontend runs" "$(count '^workflow run frontend')" 1
is "the Release's text" "$(tr -d '\n' < "$STUB/release")" "The new thing."
done_ "push again: only what is missing"
run 0 "v1.1.0 is out" release --push
is "backend runs" "$(count '^workflow run backend')" 2; is "releases made" "$(count '^release create')" 1
done_ "push a third time: nothing is left to do"
rm "$STUB/release"; run 0 "v1.1.0 is out" release --push
is "backend runs" "$(count '^workflow run backend')" 2; is "releases made" "$(count '^release create')" 2
done_ "only the Release is missing"

fresh; release > /dev/null 2>&1; touch "$STUB/docker-down"
run 1 "cannot tell whether backend 1.1.0 exists" release --push
is "workflow runs" "$(count '^workflow run')" 0; is "releases made" "$(count '^release create')" 0
done_ "an image lookup that fails starts nothing"

fresh; release > /dev/null 2>&1; touch "$STUB/never-starts"
run 1 "did not start in 5 minutes" release --push; is "releases made" "$(count '^release create')" 0; done_ "a workflow that never starts"
fresh; release > /dev/null 2>&1; touch "$STUB/no-publish"
run 1 "is green but did not publish" release --push; is "releases made" "$(count '^release create')" 0; done_ "a green run without a publish"
fresh; release > /dev/null 2>&1; touch "$STUB/image-backend" "$STUB/image-frontend"
run 1 "opencoach-stub:1.1.0 does not exist" release --push; is "releases made" "$(count '^release create')" 0; done_ "the stub image is missing"

fresh; release > /dev/null 2>&1
git clone -q "file://$S/public.git" "$S/other"; git -C "$S/other" commit -q --allow-empty -m other; git -C "$S/other" push -q origin main
before=$(public_main)
run 1 "the public main moved since" release --push
is "the public main" "$(public_main)" "$before"; is "the tags on the remotes" "$(remote_tags)" ""; is "workflow runs" "$(count '^workflow run')" 0
done_ "the public main moved since the prepare: nothing pushed"

[ $failed = 0 ] && echo "release-test: every case as expected"
exit $failed
