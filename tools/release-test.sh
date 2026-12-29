#!/usr/bin/env bash
# tools/release.sh on a made-up repo on this disk, with a stub gh, docker and sleep: no network, no Docker, about ten
# seconds (#275). The paths a real release seldom takes: a check that fails, a --push that is run again, an image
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
  "workflow run") app=${3%.yml}; echo "$app" > "$STUB/running"; echo "in_progress " > "$STUB/state" ;;
  "run list")
    case "$*" in
      *databaseId,status*) [ ! -e "$STUB/list-fails" ] || exit 1; [ ! -e "$STUB/still-running" ] || echo 7 ;;   # a run of an earlier --push
      *workflow_dispatch*) [ -e "$STUB/never-starts" ] || echo 11 ;;
      *) if [ -e "$STUB/ci-red" ]; then echo 0; else echo 1; fi ;;
    esac ;;
  "run watch")
    [ ! -e "$STUB/watch-breaks" ] || { rm "$STUB/watch-breaks"; exit 1; }
    rm -f "$STUB/still-running"; app=$(cat "$STUB/running")
    if [ -e "$STUB/workflow-fails" ]; then echo "completed failure" > "$STUB/state"; exit 0; fi
    touch "$STUB/image-$app"; echo "completed success" > "$STUB/state"
    [ "$app" != backend ] || [ -e "$STUB/no-stub" ] || touch "$STUB/image-stub" ;;
  "run view")
    case "$*" in
      *status,conclusion*) cat "$STUB/state" ;;
      *) if [ -e "$STUB/no-publish" ]; then echo skipped; else echo success; fi ;;
    esac ;;
  "release list") cat "$STUB/releases" ;;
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

here() { git -C "$S/work" "$@"; }

# A repo at the tip of its main, version 1.1.0 ready to go out after 1.0.0.
fresh() {
  rm -rf "$STUB" "$S/origin.git" "$S/work" "$S/other"
  mkdir -p "$STUB"; touch "$STUB/calls"; echo v1.0.0 > "$STUB/releases"
  git init -q --bare -b main "$S/origin.git"
  git clone -q "file://$S/origin.git" "$S/work" 2>/dev/null
  mkdir -p "$S/work/tools" "$S/work/mobile/iosApp/OpenCoach"
  cp "$TOOLS/release.sh" "$S/work/tools/"
  local check
  for check in public-check verify upgrade-check performance-check; do
    printf '#!/bin/sh\necho "%s $*" >> "$STUB/checks"\n[ ! -e "$STUB/%s" ] || exit "$(cat "$STUB/%s")"\n' "$check" "$check" "$check" > "$S/work/tools/$check.sh"
    chmod +x "$S/work/tools/$check.sh"
  done
  printf '<plist version="1.0"><dict><key>CFBundleShortVersionString</key><string>1.1.0</string></dict></plist>\n' \
    > "$S/work/mobile/iosApp/OpenCoach/Info.plist"
  printf '# Changelog\n\n## 1.1.0\n\nThe new thing.\n\n## 1.0.0\n\nThe old thing.\n' > "$S/work/CHANGELOG.md"
  here add -A; here commit -q -m one; here tag v1.0.0; here commit -q --allow-empty -m two
  here push -q origin main v1.0.0
}
# shellcheck disable=SC2120 # its --push goes through `run`
release() { RELEASE_TEST=1 "$S/work/tools/release.sh" 1.1.0 "$@"; }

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
remote_main() { git -C "$S/origin.git" rev-parse main; }
remote_tag() { git -C "$S/origin.git" tag -l v1.1.0; }
untouched() { is "the tag here" "$(here tag -l v1.1.0)" ""; is "the tag on the remote" "$(remote_tag)" ""; }
elsewhere() { # somebody else's commit on main
  git clone -q "file://$S/origin.git" "$S/other"; git -C "$S/other" commit -q --allow-empty -m other; git -C "$S/other" push -q origin main
}

# --- which repo it takes, and which arguments
fresh
run 1 "releases come from limitlessrange/opencoach" "$S/work/tools/release.sh" 1.1.0; untouched
done_ "another repo is refused without the test switch"
here remote set-url origin https://github.com/limitlessrange/opencoach.git
run 1 "for a repo on this disk" release; done_ "the test switch refuses the real repo"
run 1 "for a repo on this disk" release --push; is "calls of gh" "$(count .)" 0; done_ "and also with --push"
fresh; here remote set-url --push origin git@github.com:limitlessrange/opencoach.git
run 1 "for a repo on this disk" release --push; done_ "the test switch refuses the real repo as the address to push to"
fresh; run 2 "usage:" release /some/clone; untouched; done_ "the clone of before is no argument any more"

# --- the checks: a stop there makes no tag
fresh; echo x > "$S/work/new.txt";         run 1 "uncommitted changes" release; untouched; done_ "a tree that is not clean"
fresh; elsewhere;                          run 1 "HEAD is not origin/main" release; untouched; done_ "main moved on"
fresh; echo 1 > "$STUB/public-check";      run 1 "the public check failed" release; untouched; done_ "the public check fails"
fresh; echo 75 > "$STUB/verify";           run 75 "the machine is busy" release; untouched; done_ "a busy machine"
fresh; echo 1 > "$STUB/upgrade-check";     run 1 "the upgrade check failed" release; untouched; done_ "the upgrade check fails"
fresh; echo 3 > "$STUB/performance-check"; run 1 "a page got slower" release; untouched; done_ "a slower page"
SLOWER_OK=1 run 0 "slower pages taken" release; done_ "a slower page the owner takes"
fresh; touch "$STUB/ci-red";               run 1 "no green backend.yml run" release; untouched; done_ "no green CI"

# --- prepare
fresh
run 0 "nothing pushed" release; sha=$(here rev-parse HEAD)
is "the tag here" "$(here rev-parse 'v1.1.0^{commit}')" "$sha"; is "the tag on the remote" "$(remote_tag)" ""
is "the notes" "$(grep -c 'The new thing' "$S/out")$(grep -c 'The old thing' "$S/out")" 10
is "the upgrade check" "$(grep ^upgrade "$STUB/checks")" "upgrade-check ghcr.io/test- 1.0.0 ghcr.io/test- $sha"
is "the speed check" "$(grep ^performance "$STUB/checks")" "performance-check ghcr.io/test- 1.0.0 ghcr.io/test-/opencoach-backend:$sha"
done_ "prepare: the tag, nothing pushed"
run 1 "v1.1.0 exists already" release; done_ "prepare a second time"

fresh; here config tag.gpgSign true; here config gpg.program false
run 1 "the tag was not made" release; untouched; done_ "the tag fails"
here config --unset tag.gpgSign; run 0 "nothing pushed" release; done_ "and after that it prepares"

# --- push
run 1 "no tag v1.1.0 here" eval 'fresh; release --push'; done_ "push without a prepare"

fresh; release > /dev/null 2>&1; before=$(remote_main); touch "$STUB/workflow-fails"
run 1 "backend.yml on v1.1.0: failure" release --push
is "main" "$(remote_main)" "$before"; is "the tag on the remote" "$(remote_tag)" v1.1.0; is "releases made" "$(count '^release create')" 0
done_ "push: the workflow fails, the tag is out, no Release"
rm "$STUB/workflow-fails"
run 0 "v1.1.0 is out" release --push
is "backend runs" "$(count '^workflow run backend')" 2; is "frontend runs" "$(count '^workflow run frontend')" 1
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
fresh; release > /dev/null 2>&1; touch "$STUB/no-stub"
run 1 "opencoach-stub:1.1.0 does not exist" release --push; is "releases made" "$(count '^release create')" 0; done_ "backend without its stub is no release"
rm "$STUB/no-stub"; run 0 "v1.1.0 is out" release --push
is "backend runs" "$(count '^workflow run backend')" 2; is "releases made" "$(count '^release create')" 1; done_ "and pushed again it makes both and comes out"
run 0 "v1.1.0 is out" release --push; is "backend runs" "$(count '^workflow run backend')" 2; done_ "and after that there is nothing left to do"

fresh; release > /dev/null 2>&1; touch "$STUB/list-fails"
run 1 "cannot list the runs of backend.yml" release --push; is "workflow runs" "$(count '^workflow run')" 0; done_ "without the list of runs nothing is started"
fresh; release > /dev/null 2>&1; touch "$STUB/watch-breaks"
run 0 "v1.1.0 is out" release --push; is "backend runs" "$(count '^workflow run backend')" 1; done_ "a watch that breaks off is no failed run"
fresh; release > /dev/null 2>&1; touch "$STUB/still-running"; echo backend > "$STUB/running"; echo "in_progress " > "$STUB/state"
run 0 "v1.1.0 is out" release --push; is "backend runs" "$(count '^workflow run backend')" 0; done_ "a run of an earlier --push is waited for, not started again"

fresh; here tag -a v1.1.0 -m "by hand"
run 1 "was not made by this script" release --push; is "the tag on the remote" "$(remote_tag)" ""; done_ "a tag made by hand is not released"
fresh; here tag -a v1.0.5 -m "never came out"; here push -q origin v1.0.5
run 0 "nothing pushed" release; is "the upgrade check" "$(grep -c '^upgrade-check ghcr.io/test- 1.0.0 ' "$STUB/checks")" 1; done_ "a version that never came out is not the one to upgrade from"
fresh; echo v1.2.0 >> "$STUB/releases"; run 1 "1.1.0 is not higher than 1.2.0" release; untouched; done_ "a lower version"

fresh; release > /dev/null 2>&1; sha=$(here rev-parse HEAD); elsewhere; before=$(remote_main)
run 0 "v1.1.0 is out" release --push
is "main" "$(remote_main)" "$before"; is "the released commit" "$(git -C "$S/origin.git" rev-parse 'v1.1.0^{commit}')" "$sha"
done_ "main moved since the prepare: the commit that was checked goes out"
fresh; release > /dev/null 2>&1; here commit -q --allow-empty -m local; here tag -f -a v1.1.0 -m x > /dev/null; here rev-parse v1.1.0 > "$S/work/.git/opencoach-release/v1.1.0"
run 1 "is not on origin's main" release --push; is "the tag on the remote" "$(remote_tag)" ""; is "workflow runs" "$(count '^workflow run')" 0
done_ "a tag beside main is not pushed"
fresh; release > /dev/null 2>&1; elsewhere; git -C "$S/other" tag v1.1.0; git -C "$S/other" push -q origin v1.1.0
run 1 "is another tag than the one here" release --push; is "workflow runs" "$(count '^workflow run')" 0
done_ "another v1.1.0 on the remote"

[ $failed = 0 ] && echo "release-test: every case as expected"
exit $failed
