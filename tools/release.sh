#!/usr/bin/env bash
# A release (ADR 0044 §3), in two steps, run on a Mac from the private repo at the tip of main:
#
#   tools/release.sh X.Y.Z <public clone>          checks, then prepares: the sync commit and the tag vX.Y.Z in the clone of
#                                                  the public repo, and the tag on this repo's main. Pushes nothing.
#   tools/release.sh X.Y.Z <public clone> --push   after the owner's yes: pushes both (atomic, never with force), runs both
#                                                  workflows on the tag in the public repo, checks that the images exist,
#                                                  then makes the GitHub Release from the tag's CHANGELOG.md. Every part
#                                                  that is done already is skipped, so after a failure: fix, run it again.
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

[ $# -ge 2 ] && [ $# -le 3 ] || { echo "usage: $0 X.Y.Z <public clone> [--push]" >&2; exit 2; }
VERSION=$1 CLONE=$2 PUSH=${3:-}
[[ $VERSION =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "not a version: $VERSION (X.Y.Z)" >&2; exit 2; }
[ -z "$PUSH" ] || [ "$PUSH" = --push ] || { echo "usage: $0 X.Y.Z <public clone> [--push]" >&2; exit 2; }
TAG=v$VERSION
OFFICIAL=limitlessrange/opencoach   # the only repo whose workflows publish (backend.yml, frontend.yml: publish `if`)
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CLONE="$(cd "$CLONE" && pwd)"
here() { git -C "$ROOT" "$@"; }
there() { git -C "$CLONE" "$@"; }
stop() { echo "release: $*" >&2; exit 1; }
slug() { sed -E 's#^(https://github.com/|git@github.com:)##; s#\.git$##' <<<"$1"; }

PRIVATE=$(slug "$(here remote get-url origin)")
PUBLIC=$(slug "$(there remote get-url origin)")
# Only tools/release-test.sh sets this. It opens the origin check for two repos on this disk and nothing else, and the names
# it gives gh and docker cannot exist (GitHub allows no hyphen at the end of a name): a real remote is never reached.
if [ "${RELEASE_TEST:-}" = 1 ]; then
  case "$PRIVATE$PUBLIC" in file:///*file:///*) ;; *) stop "RELEASE_TEST is for repos on this disk (file://) only" ;; esac
  echo "release: TEST MODE (RELEASE_TEST=1), made-up repos: this is NOT a release" >&2
  PRIVATE=test-/private PUBLIC=test-/public OFFICIAL=test-/public
fi
[ "$PUBLIC" = "$OFFICIAL" ] || stop "$CLONE is a clone of $PUBLIC: releases come from $OFFICIAL"
[ "$PUBLIC" != "$PRIVATE" ] || stop "run this from the private repo"
lower() { tr '[:upper:]' '[:lower:]' <<<"$1"; }
public_prefix=ghcr.io/$(lower "${PUBLIC%%/*}")
private_prefix=ghcr.io/$(lower "${PRIVATE%%/*}")

# The part of <ref>'s CHANGELOG.md under "## X.Y.Z", up to the next "## ".
notes() { here show "$1:CHANGELOG.md" | awk -v v="## $VERSION" '$0 == v || index($0, v " ") == 1 {on = 1; next} on && /^## / {exit} on'; }
first_release() { [ -z "$(here ls-remote --tags --refs origin 'v*')" ]; }
edge_reminder() {
  first_release || return 0
  echo "release: FIRST RELEASE. From the tag on, :latest is the release and main only gets :edge. The owner's server"
  echo "         must follow :edge before --push (ADR 0044 §3; docs/private/own-server.md \"Updates\")."
}

if [ "$PUSH" = --push ]; then
  here rev-parse -q --verify "refs/tags/$TAG" >/dev/null || stop "no tag $TAG here: run without --push first"
  public_sha=$(there rev-parse -q --verify "$TAG^{commit}") || stop "no tag $TAG in $CLONE: run without --push first"
  edge_reminder
  there fetch -q origin main
  # 1. The public repo: the sync commit on main and the tag, together or not at all.
  if [ "$(there rev-parse origin/main)" != "$public_sha" ]; then
    [ "$(there rev-parse "$public_sha~1")" = "$(there rev-parse origin/main)" ] || stop "the public main moved since: undo and prepare again"
    there push -q --atomic origin "$public_sha:refs/heads/main" "refs/tags/$TAG"
  elif [ -z "$(there ls-remote --tags origin "refs/tags/$TAG")" ]; then
    there push -q origin "refs/tags/$TAG"
  fi
  echo "ok    $PUBLIC: main and $TAG"
  # 2. The private repo's tag.
  [ -n "$(here ls-remote --tags origin "refs/tags/$TAG")" ] || here push -q origin "refs/tags/$TAG"
  echo "ok    $PRIVATE: $TAG"
  # 3. The images: both workflows on the tag, unless the image is there already.
  for app in backend frontend; do
    # Only "not found" starts a run: any other failure (Docker, the registry) stops, so a release is never published twice.
    if out=$(docker buildx imagetools inspect "$public_prefix/opencoach-$app:$VERSION" 2>&1); then
      echo "ok    $app $VERSION published already"; continue
    fi
    grep -qi 'not found' <<<"$out" || stop "cannot tell whether $app $VERSION exists: $out"
    since=$(date -u -v-30S +%Y-%m-%dT%H:%M:%SZ)
    gh workflow run "$app.yml" --repo "$PUBLIC" --ref "$TAG"
    run=""
    for _ in $(seq 1 30); do
      run=$(gh run list --repo "$PUBLIC" --workflow "$app.yml" --branch "$TAG" --event workflow_dispatch --limit 5 \
        --json databaseId,createdAt --jq "[.[] | select(.createdAt >= \"$since\")][0].databaseId // empty")
      [ -n "$run" ] && break
      sleep 10
    done
    [ -n "$run" ] || stop "$app.yml on $TAG did not start in 5 minutes: run --push again"
    echo "      $app.yml on $TAG: gh run view $run --repo $PUBLIC"
    gh run watch "$run" --repo "$PUBLIC" --exit-status --interval 60 >/dev/null 2>&1 \
      || stop "$app.yml on $TAG failed (gh run view $run --repo $PUBLIC): fix it, then run --push again"
    published=$(gh run view "$run" --repo "$PUBLIC" --json jobs --jq '[.jobs[] | select(.name == "publish")][0].conclusion // empty')
    [ "$published" = success ] || stop "$app.yml on $TAG is green but did not publish (publish: ${published:-no such job})"
  done
  for image in backend stub frontend; do
    docker buildx imagetools inspect "$public_prefix/opencoach-$image:$VERSION" >/dev/null 2>&1 \
      || stop "$public_prefix/opencoach-$image:$VERSION does not exist: no GitHub Release"
  done
  echo "ok    images $VERSION of backend, stub and frontend"
  # 4. The GitHub Release.
  if ! gh release view "$TAG" --repo "$PUBLIC" >/dev/null 2>&1; then
    notes "$TAG" | gh release create "$TAG" --repo "$PUBLIC" --verify-tag --title "OpenCoach $VERSION" --notes-file -
  fi
  echo "release: $TAG is out. Upload the app with version $VERSION to TestFlight (mobile/README.md)."
  exit 0
fi

# --- the checks: nothing changes until they all pass ---
here fetch -q --tags origin main
[ -z "$(here status --porcelain)" ] || stop "uncommitted changes here"
sha=$(here rev-parse HEAD)
[ "$sha" = "$(here rev-parse origin/main)" ] || stop "HEAD is not origin/main: release from the tip of main"
releases=$(here tag --list 'v*' | sed 's/^v//' | grep -E '^[0-9]+\.[0-9]+\.[0-9]+$' | sort -V || true)
newest=$(tail -1 <<<"$releases")
! grep -qxF "$VERSION" <<<"$releases" || stop "$TAG exists already"
[ -z "$newest" ] || [ "$(printf '%s\n%s\n' "$newest" "$VERSION" | sort -V | tail -1)" = "$VERSION" ] || stop "$VERSION is not higher than $newest"
app=$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$ROOT/mobile/iosApp/OpenCoach/Info.plist")
[ "$app" = "$VERSION" ] || stop "the app's version is $app: set CFBundleShortVersionString in mobile/iosApp/OpenCoach/Info.plist to $VERSION"
[ -n "$(notes HEAD | tr -d '[:space:]')" ] || stop "CHANGELOG.md has no \"## $VERSION\" with text under it"
for workflow in backend.yml frontend.yml; do
  green=$(gh run list --repo "$PRIVATE" --workflow "$workflow" --branch main --commit "$sha" --json conclusion \
    --jq '[.[] | select(.conclusion == "success")] | length')
  [ "$green" -gt 0 ] || stop "no green $workflow run on main at ${sha:0:8}: gh workflow run $workflow --ref main, then wait"
done
echo "ok    clean tip of main ${sha:0:8}, $TAG is new, app version, changelog, CI green"

[ -z "$(there status --porcelain)" ] || stop "uncommitted changes in $CLONE"
there fetch -q --tags origin main
! there rev-parse -q --verify "refs/tags/$TAG" >/dev/null || stop "$TAG exists in $CLONE already"
there rev-parse -q --verify refs/heads/main >/dev/null || stop "the clone has no branch main"
there merge-base --is-ancestor main origin/main || stop "the clone's main has commits that are not on its origin"

"$ROOT/tools/public-check.sh" "$sha" >/dev/null || stop "the public check failed: tools/public-check.sh $sha"
echo "ok    public check"
rc=0; "$ROOT/tools/verify.sh" --machine >/dev/null || rc=$?
[ "$rc" = 0 ] || { echo "release: the machine is busy (tools/verify.sh --machine): try again later" >&2; exit 75; }
"$ROOT/tools/upgrade-check.sh" "$public_prefix" "${newest:-latest}" "$private_prefix" "$sha" || stop "the upgrade check failed"
rc=0; "$ROOT/tools/performance-check.sh" "$public_prefix" "${newest:-latest}" "$private_prefix/opencoach-backend:$sha" || rc=$?
case "$rc" in
  0) ;;
  3) [ "${SLOWER_OK:-}" = 1 ] || stop "a page got slower: fix it, or ask the owner (SLOWER_OK=1 takes it)"
     echo "ok    slower pages taken (SLOWER_OK=1)" ;;
  *) stop "the speed check did not finish" ;;
esac

# --- prepare: the sync commit and the tags, all local; a stop halfway puts the clone back ---
prepared=""
undo() {
  [ -z "$prepared" ] || return 0
  there reset -q --hard origin/main; there clean -qfd
  there tag -d "$TAG" >/dev/null 2>&1 || true; here tag -d "$TAG" >/dev/null 2>&1 || true
  echo "release: stopped while preparing; $CLONE is back at its origin/main, no tag made" >&2
  exit 1   # not git's own 128
}
there switch -q main   # before the trap: undo resets the branch it is on
trap undo EXIT
there reset -q --hard origin/main
there rm -rq --ignore-unmatch .
here archive "$sha" | tar -x -C "$CLONE"
there add -A
there commit -q -m "chore(release): $VERSION, from ${sha:0:8}"
there tag -a "$TAG" -m "OpenCoach $VERSION"
here tag -a "$TAG" -m "OpenCoach $VERSION" "$sha"
prepared=1

echo
there show --stat --format='%h %s' HEAD | tail -5
echo
echo "release: $TAG is ready here and in $CLONE, nothing pushed. The notes:"
notes HEAD
echo
edge_reminder
echo "After the owner's yes: tools/release.sh $VERSION $CLONE --push"
echo "Undo instead: git -C $ROOT tag -d $TAG; git -C $CLONE tag -d $TAG; git -C $CLONE reset --hard origin/main"
