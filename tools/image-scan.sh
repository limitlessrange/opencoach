#!/usr/bin/env bash
# Known vulnerabilities in our published images (ADR 0046 §1.6), with grype. Fails on one that is high or critical AND has
# a fixed version: then something can be done (take the newer base image or library). The publish jobs run it on :<sha>
# before that image becomes :latest; the `changed` jobs of backend.yml and frontend.yml run it at night on :latest.
#
#   tools/image-scan.sh <image>...      e.g. ghcr.io/limitlessrange/opencoach-backend:latest
#
# Exit: 0 clean, 1 a fixable high or critical vulnerability, 3 the scan itself did not work (no network, no such image).
# Exceptions, each with a reason: .grype.yaml. Needs only Docker; a private image needs GRYPE_REGISTRY_AUTH_AUTHORITY,
# _USERNAME and _PASSWORD. The list of vulnerabilities is downloaded on every run (1 to 2 GB on the disk, removed afterwards).
set -euo pipefail

# v0.122.1, pinned by hand: Dependabot does not read shell scripts. An old grype still gets the newest list.
GRYPE=anchore/grype@sha256:661583704a253c0448ed63998b5ea2cd9d5a76ee71eedc4aed439b8ce3e93a1c

[ $# -gt 0 ] || { echo "usage: tools/image-scan.sh <image>..." >&2; exit 3; }
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
VOLUME="opencoach-image-scan-$$"
trap 'docker volume rm -f "$VOLUME" >/dev/null 2>&1 || true' EXIT

vulnerable="" broken=""
for image in "$@"; do
  echo "== $image"
  code=0
  docker run --rm --cap-drop ALL --security-opt no-new-privileges \
    -v "$VOLUME:/db" -v "$ROOT/.grype.yaml:/grype.yaml:ro" -e GRYPE_DB_CACHE_DIR=/db \
    -e GRYPE_REGISTRY_AUTH_AUTHORITY -e GRYPE_REGISTRY_AUTH_USERNAME -e GRYPE_REGISTRY_AUTH_PASSWORD \
    "$GRYPE" --config /grype.yaml --platform linux/amd64 --only-fixed --fail-on high "registry:$image" || code=$?
  case $code in
    0) ;;
    2) vulnerable="$vulnerable $image" ;;   # grype: --fail-on was met
    *) broken="$broken $image" ;;
  esac
done
[ -z "$vulnerable" ] || { echo "image-scan: a high or critical vulnerability with a fix:$vulnerable" >&2; exit 1; }
[ -z "$broken" ] || { echo "image-scan: the scan did not work:$broken" >&2; exit 3; }
echo "image-scan: passed"
