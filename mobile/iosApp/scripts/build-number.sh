#!/bin/bash
# Sets CFBundleVersion in the BUILT Info.plist to 10000 + the number of commits in this checkout.
#   scripts/build-number.sh --print    only prints that number, for the skill `testflight`; it changes nothing
# 10000: this repo started small, and the builds before it (from the old repo, ADR 0052) went up to about 3000. Never lower it.
# Why: App Store Connect wants a build number that only goes up, one per upload (ADR 0044 section 3). Raising it by hand
# in Info.plist (as db924320 did) is a step that gets forgotten. The count only goes up for an archive from a full clone
# at the tip of main, and a new upload needs a new commit (mobile/README.md "Archive and upload").
# The source Info.plist is never touched: it keeps its number (5) as the fallback for a build without git.
# Not a git checkout, or no git: one `warning:` line (Xcode shows it) and the value stays. A shallow clone gives too low a
# number: a warning in Debug, a failure in Release. Any other git or PlistBuddy failure fails the build.
#
# ADR 0050 A3: it runs for the app AND the notification extension, so both carry the same CFBundleVersion, and the same
# CFBundleShortVersionString: the app's SOURCE `OpenCoach/Info.plist` is the one place the version is written (tools/release.sh reads it
# there), and the extension's built plist takes it from there. scripts/check-push-signing.sh checks both on a signed build.
set -euo pipefail

number() { local count; count="$(git -C "$1" rev-list --count HEAD)" && echo $((10000 + count)); }
if [ "${1:-}" = --print ]; then
  here="$(cd "$(dirname "$0")" && pwd)"
  [ "$(git -C "$here" rev-parse --is-shallow-repository)" = false ] || { echo "error: not a full clone" >&2; exit 1; }
  number "$here"
  exit 0
fi

plist="${TARGET_BUILD_DIR:?TARGET_BUILD_DIR not set}/${INFOPLIST_PATH:?INFOPLIST_PATH not set}"
src="${SRCROOT:-.}"

version="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$src/OpenCoach/Info.plist")"
/usr/libexec/PlistBuddy -c "Set :CFBundleShortVersionString $version" "$plist"
echo "CFBundleShortVersionString = $version"

if ! command -v git >/dev/null 2>&1 || [ "$(git -C "$src" rev-parse --is-inside-work-tree 2>/dev/null)" != true ]; then
  echo "warning: no git checkout, CFBundleVersion stays as in the source Info.plist (5): do not upload this build" >&2
  exit 0
fi

if [ "$(git -C "$src" rev-parse --is-shallow-repository)" = true ]; then
  message="a shallow clone counts too few commits: archive from a full clone (git fetch --unshallow)"
  if [ "${CONFIGURATION:-}" = Release ]; then
    echo "error: $message" >&2
    exit 1
  fi
  echo "warning: $message" >&2
fi

build="$(number "$src")"
/usr/libexec/PlistBuddy -c "Set :CFBundleVersion $build" "$plist"
echo "CFBundleVersion = $build"
