#!/usr/bin/env bash
# The last step of a publish job (ADR 0046 §1.6): an image that was pushed as :<sha>, scanned and attested becomes :latest.
# It must be the very same image: the signed statement belongs to its digest.
#
#   tools/image-latest.sh <image> <sha>      e.g. ghcr.io/limitlessrange/opencoach-backend 1a2b3c...
set -euo pipefail

[ $# -eq 2 ] || { echo "usage: tools/image-latest.sh <image> <sha>" >&2; exit 2; }
digest() { docker buildx imagetools inspect "$1" --format '{{.Manifest.Digest}}'; }

docker buildx imagetools create --prefer-index=false -t "$1:latest" "$1:$2"
new=$(digest "$1:latest") checked=$(digest "$1:$2")
[ -n "$new" ] && [ "$new" = "$checked" ] || { echo "image-latest: $1:latest is $new, not the checked $checked" >&2; exit 1; }
echo "image-latest: $1:latest is $new"
