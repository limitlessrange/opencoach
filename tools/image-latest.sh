#!/usr/bin/env bash
# The last step of a publish job (ADR 0046 §1.6): an image that was pushed as :<sha>, scanned and attested gets its moving
# tags, :latest unless others are named (ADR 0044 §3: main also gets :edge). It must be the very same image: the signed
# statement belongs to its digest.
#
#   tools/image-latest.sh <image> <sha> [tag...]   e.g. ghcr.io/limitlessrange/opencoach-backend 1a2b3c... latest edge
set -euo pipefail

[ $# -ge 2 ] || { echo "usage: tools/image-latest.sh <image> <sha> [tag...]" >&2; exit 2; }
image=$1 sha=$2
shift 2
[ $# -ge 1 ] || set -- latest
digest() { docker buildx imagetools inspect "$1" --format '{{.Manifest.Digest}}'; }

args=()
for tag in "$@"; do args+=(-t "$image:$tag"); done
docker buildx imagetools create --prefer-index=false "${args[@]}" "$image:$sha"
checked=$(digest "$image:$sha")
for tag in "$@"; do
  new=$(digest "$image:$tag")
  [ -n "$new" ] && [ "$new" = "$checked" ] || { echo "image-latest: $image:$tag is $new, not the checked $checked" >&2; exit 1; }
  echo "image-latest: $image:$tag is $new"
done
