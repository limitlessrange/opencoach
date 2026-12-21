#!/usr/bin/env bash
# What a publishing CI run gives its images (ADR 0044 §3), from the ref it runs on and the release tags of `origin`:
#   main                    :edge, and :latest as long as the repo has no release yet
#   a release tag vX.Y.Z    :X.Y.Z and :X.Y, and :latest when it is the newest release (a lower version, such as a rerun
#                           of an older release, never takes :latest back); only a commit that is on main
# and the version the backend reports (`server.version`, the jar's Implementation-Version): X.Y.Z for a release, else the
# newest release plus `+edge.<short sha>` on main or `+dev.<short sha>` elsewhere (0.0.0 before the first release).
#
#   tools/image-tags.sh tags <ref> <sha>      the tags, space-separated (no :<sha>: the image already has it)
#   tools/image-tags.sh version <ref> <sha>   the version
# Exit 1: this ref may not publish (`tags` for a ref that is not main or a release tag, or a tag off main); 2: wrong arguments. A failing lookup of
# the tags fails the step, so it never guesses what :latest is. Changed this script? tools/image-tags-test.sh (seconds).
set -euo pipefail

[ $# -eq 3 ] || { echo "usage: $0 tags|version <ref> <sha>" >&2; exit 2; }
mode=$1 ref=$2 sha=$3
case $mode in tags|version) ;; *) echo "usage: $0 tags|version <ref> <sha>" >&2; exit 2 ;; esac
release='^[0-9]+\.[0-9]+\.[0-9]+$'

# The releases of origin, oldest first, without the v.
releases() {
  local refs
  refs=$(git ls-remote --tags --refs origin 'v*') || { echo "cannot read the tags of origin" >&2; exit 1; }
  sed -n 's#.*refs/tags/v##p' <<<"$refs" | grep -E "$release" | sort -V || true
}

case $ref in
  refs/heads/main)
    newest=$(releases | tail -1)
    if [ "$mode" = version ]; then echo "${newest:-0.0.0}+edge.${sha:0:8}"; exit 0; fi
    if [ -z "$newest" ]; then echo "latest edge"; else echo "edge"; fi
    ;;
  refs/tags/v*)
    version=${ref#refs/tags/v}
    [[ $version =~ $release ]] || { echo "not a release tag: $ref (vX.Y.Z)" >&2; exit 1; }
    if [ "$mode" = version ]; then echo "$version"; exit 0; fi
    # On main: main's history contains the commit. CI's checkout is shallow, so first the whole history.
    deep=(); [ "$(git rev-parse --is-shallow-repository)" = true ] && deep=(--unshallow)
    git fetch -q --no-tags ${deep[@]+"${deep[@]}"} origin main || { echo "cannot read main of origin" >&2; exit 1; }
    git merge-base --is-ancestor "$sha" FETCH_HEAD || { echo "$ref is not on main: no release from it" >&2; exit 1; }
    tags="$version ${version%.*}"
    newest=$(releases | tail -1)
    [ "$(printf '%s\n%s\n' "$newest" "$version" | sort -V | tail -1)" = "$version" ] && tags="$tags latest"
    echo "$tags"
    ;;
  *)
    if [ "$mode" = version ]; then newest=$(releases | tail -1); echo "${newest:-0.0.0}+dev.${sha:0:8}"; exit 0; fi
    echo "$ref does not publish: only main and release tags do" >&2; exit 1
    ;;
esac
