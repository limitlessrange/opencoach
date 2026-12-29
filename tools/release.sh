#!/usr/bin/env bash
# A release (ADR 0044 §3, ADR 0052), in two steps, run on a Mac at the tip of main:
#
#   tools/release.sh X.Y.Z          checks, then makes the tag vX.Y.Z here. Pushes nothing.
#   tools/release.sh X.Y.Z --push   after the owner's yes: pushes the tag (never with force), runs both workflows on it,
#                                   checks that the images exist, then makes the GitHub Release from the tag's
#                                   CHANGELOG.md. Every part that is done already is skipped, so it can be run again. A
#                                   fault in the commit itself needs the next version: a pushed tag is never moved.
#
# The checks: a clean tree at origin/main; vX.Y.Z new and higher than the newest release; the app's
# CFBundleShortVersionString is X.Y.Z (the TestFlight upload of the release has the same version); CHANGELOG.md has
# "## X.Y.Z" with text; backend and frontend CI green on main at this commit; the public check (tools/public-check.sh);
# the upgrade check (tools/upgrade-check.sh) from the newest release, or from :latest before the first, to this commit's
# image; and the speed check (tools/performance-check.sh) of the same two: a page that got clearly slower stops the release.
# The owner takes a slower page anyway? SLOWER_OK=1 in front: it still measures and shows. Both are heavy jobs: the script
# asks tools/verify.sh --machine first.
# Exit 0 = done, 1 = a check failed or a step stopped (it says what is left), 2 = wrong arguments, 75 = the machine is busy.
set -euo pipefail

usage() { echo "usage: $0 X.Y.Z [--push]" >&2; exit 2; }
[ $# -ge 1 ] && [ $# -le 2 ] || usage
VERSION=$1 PUSH=${2:-}
[[ $VERSION =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "not a version: $VERSION (X.Y.Z)" >&2; exit 2; }
[ -z "$PUSH" ] || [ "$PUSH" = --push ] || usage
TAG=v$VERSION
OFFICIAL=limitlessrange/opencoach   # the only repo whose workflows publish (backend.yml, frontend.yml: publish `if`)
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
here() { git -C "$ROOT" "$@"; }
stop() { echo "release: $*" >&2; exit 1; }

REPO=$(here remote get-url origin | sed -E 's#^(https://github.com/|git@github.com:)##; s#\.git$##')
# Only tools/release-test.sh sets this. It opens the origin check for a repo on this disk and nothing else, and the name it
# gives gh and docker cannot exist (GitHub allows no hyphen at the end of a name): a real remote is never reached.
if [ "${RELEASE_TEST:-}" = 1 ]; then
  for address in "$REPO" "$(here remote get-url --push origin)"; do
    case "$address" in file:///*) ;; *) stop "RELEASE_TEST is for a repo on this disk (file://) only" ;; esac
  done
  echo "release: TEST MODE (RELEASE_TEST=1), a made-up repo: this is NOT a release" >&2
  REPO=test-/public OFFICIAL=test-/public
fi
[ "$REPO" = "$OFFICIAL" ] || stop "origin is $REPO: releases come from $OFFICIAL"
prefix=ghcr.io/${REPO%%/*}
checked="$(here rev-parse --path-format=absolute --git-common-dir)/opencoach-release/$TAG"   # which tag the checks belong to

# The part of <ref>'s CHANGELOG.md under "## X.Y.Z", up to the next "## ".
notes() { here show "$1:CHANGELOG.md" | awk -v v="## $VERSION" '$0 == v || index($0, v " ") == 1 {on = 1; next} on && /^## / {exit} on'; }

if [ "$PUSH" = --push ]; then
  mine=$(here rev-parse -q --verify "refs/tags/$TAG") || stop "no tag $TAG here: run without --push first"
  [ "$(cat "$checked" 2>/dev/null)" = "$mine" ] || stop "$TAG here was not made by this script, so nothing checked it: git tag -d $TAG, then run without --push"
  # 1. The tag. Work may have reached main since the prepare: the release stays the commit that was checked.
  here fetch -q --no-tags origin main
  here merge-base --is-ancestor "$TAG^{commit}" origin/main || stop "$TAG is not on origin's main: git tag -d $TAG, then prepare again"
  # Asked in a step of its own: a lookup that fails stops here, and is not "no such tag".
  theirs=$(here ls-remote --tags origin "refs/tags/$TAG") || stop "cannot read the tags of origin"
  if [ -z "$theirs" ]; then
    here push -q origin "refs/tags/$TAG"
  elif [ "${theirs%%[[:space:]]*}" != "$mine" ]; then
    stop "$TAG on origin is another tag than the one here: look first which one is right"
  fi
  echo "ok    $REPO: $TAG"
  # 2. The images: both workflows on the tag, unless their images are there already.
  exists() { # <image>: only "not found" is a no. Any other failure (Docker, the registry) stops, so nothing is published twice.
    local out
    if out=$(docker buildx imagetools inspect "$prefix/opencoach-$1:$VERSION" 2>&1); then return 0; fi
    grep -qi 'not found' <<<"$out" || stop "cannot tell whether $1 $VERSION exists: $out"
    return 1
  }
  conclusion() { # <run>: waits until it is finished. A watch that breaks off says nothing about the run, so ask the run itself.
    local state
    for _ in $(seq 1 60); do
      gh run watch "$1" --repo "$REPO" --interval 60 >/dev/null 2>&1 || true
      state=$(gh run view "$1" --repo "$REPO" --json status,conclusion --jq '"\(.status) \(.conclusion)"' 2>/dev/null) || state=""
      case "$state" in "completed "*) echo "${state#completed }"; return 0 ;; esac
      sleep 60
    done
    return 1
  }
  for app in backend frontend; do
    # backend.yml makes two images, one after the other: one of them alone is half a release, and the run is done again.
    images=$app; [ "$app" = frontend ] || images="backend stub"
    missing=""
    for image in $images; do exists "$image" || missing="$missing $image"; done
    if [ -z "$missing" ]; then echo "ok    $app $VERSION published already"; continue; fi
    # A run of an earlier --push that still goes: a second one would cancel it.
    run=$(gh run list --repo "$REPO" --workflow "$app.yml" --branch "$TAG" --event workflow_dispatch --limit 5 \
      --json databaseId,status --jq '[.[] | select(.status != "completed")][0].databaseId // empty') ||
      stop "cannot list the runs of $app.yml: run --push again"
    if [ -z "$run" ]; then
      since=$(date -u -v-30S +%Y-%m-%dT%H:%M:%SZ)
      gh workflow run "$app.yml" --repo "$REPO" --ref "$TAG"
      for _ in $(seq 1 30); do
        run=$(gh run list --repo "$REPO" --workflow "$app.yml" --branch "$TAG" --event workflow_dispatch --limit 5 \
          --json databaseId,createdAt --jq "[.[] | select(.createdAt >= \"$since\")][0].databaseId // empty") || run=""
        [ -n "$run" ] && break
        sleep 10
      done
    fi
    [ -n "$run" ] || stop "$app.yml on $TAG did not start in 5 minutes: run --push again"
    echo "      $app.yml on $TAG: gh run view $run --repo $REPO"
    result=$(conclusion "$run") || stop "cannot tell how $app.yml on $TAG ended (gh run view $run --repo $REPO): run --push again"
    if [ "$result" != success ]; then
      echo "release: $app.yml on $TAG: $result (gh run view $run --repo $REPO --log-failed)" >&2
      echo "  Something passing, such as the network or the registry: run --push again." >&2
      echo "  A fault in the commit: $TAG stays as it is, without a Release. Fix it on main and release the next version" >&2
      echo "  (the changelog's heading and the app's version too): a tag that was pushed is never moved." >&2
      exit 1
    fi
    published=$(gh run view "$run" --repo "$REPO" --json jobs --jq '[.jobs[] | select(.name == "publish")][0].conclusion // empty')
    [ "$published" = success ] || stop "$app.yml on $TAG is green but did not publish (publish: ${published:-no such job})"
    for image in $images; do exists "$image" || stop "$prefix/opencoach-$image:$VERSION does not exist after a green run: run --push again"; done
  done
  echo "ok    images $VERSION of backend, stub and frontend"
  # 3. The GitHub Release.
  if ! gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then
    notes "$TAG" | gh release create "$TAG" --repo "$REPO" --verify-tag --title "OpenCoach $VERSION" --notes-file -
  fi
  echo "release: $TAG is out. Upload the app with version $VERSION to TestFlight (mobile/README.md)."
  exit 0
fi

# --- the checks: the tag is made only when they all pass ---
here fetch -q --tags origin main
[ -z "$(here status --porcelain)" ] || stop "uncommitted changes here"
sha=$(here rev-parse HEAD)
[ "$sha" = "$(here rev-parse origin/main)" ] || stop "HEAD is not origin/main: release from the tip of main"
[ -z "$(here tag --list "$TAG")" ] || stop "$TAG exists already"
# The newest release is one with a GitHub Release: a tag alone can be a version that never came out, without images.
releases=$(gh release list --repo "$REPO" --exclude-drafts --limit 1000 --json tagName --jq '.[].tagName') || stop "cannot read the releases of $REPO"
newest=$(sed 's/^v//' <<<"$releases" | grep -E '^[0-9]+\.[0-9]+\.[0-9]+$' | sort -V | tail -1 || true)
[ -z "$newest" ] || [ "$(printf '%s\n%s\n' "$newest" "$VERSION" | sort -V | tail -1)" = "$VERSION" ] || stop "$VERSION is not higher than $newest"
app=$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$ROOT/mobile/iosApp/OpenCoach/Info.plist")
[ "$app" = "$VERSION" ] || stop "the app's version is $app: set CFBundleShortVersionString in mobile/iosApp/OpenCoach/Info.plist to $VERSION"
[ -n "$(notes HEAD | tr -d '[:space:]')" ] || stop "CHANGELOG.md has no \"## $VERSION\" with text under it"
for workflow in backend.yml frontend.yml; do
  green=$(gh run list --repo "$REPO" --workflow "$workflow" --branch main --commit "$sha" --json conclusion \
    --jq '[.[] | select(.conclusion == "success")] | length')
  [ "$green" -gt 0 ] || stop "no green $workflow run on main at ${sha:0:8}: gh workflow run $workflow --ref main, then wait"
done
echo "ok    clean tip of main ${sha:0:8}, $TAG is new, app version, changelog, CI green"

"$ROOT/tools/public-check.sh" "$sha" >/dev/null || stop "the public check failed: tools/public-check.sh $sha"
echo "ok    public check"
rc=0; "$ROOT/tools/verify.sh" --machine >/dev/null || rc=$?
[ "$rc" = 0 ] || { echo "release: the machine is busy (tools/verify.sh --machine): try again later" >&2; exit 75; }
"$ROOT/tools/upgrade-check.sh" "$prefix" "${newest:-latest}" "$prefix" "$sha" || stop "the upgrade check failed"
rc=0; "$ROOT/tools/performance-check.sh" "$prefix" "${newest:-latest}" "$prefix/opencoach-backend:$sha" || rc=$?
case "$rc" in
  0) ;;
  3) [ "${SLOWER_OK:-}" = 1 ] || stop "a page got slower: fix it, or ask the owner (SLOWER_OK=1 takes it)"
     echo "ok    slower pages taken (SLOWER_OK=1)" ;;
  *) stop "the speed check did not finish" ;;
esac

here tag -a "$TAG" -m "OpenCoach $VERSION" "$sha" || stop "the tag was not made"
mkdir -p "$(dirname "$checked")"; here rev-parse "refs/tags/$TAG" > "$checked"

echo
echo "release: $TAG is ready on ${sha:0:8}, nothing pushed. The notes:"
notes HEAD
echo
echo "After the owner's yes: tools/release.sh $VERSION --push"
echo "Undo instead: git -C $ROOT tag -d $TAG"
