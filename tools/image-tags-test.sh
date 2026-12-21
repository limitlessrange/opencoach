#!/usr/bin/env bash
# tools/image-tags.sh against a made-up repo with releases, cloned shallow as CI does. Light: a few seconds, no Docker.
#   tools/image-tags-test.sh     exit 0 = every case as expected, 1 = not
set -uo pipefail

T="$(cd "$(dirname "$0")" && pwd)/image-tags.sh"
S=$(mktemp -d)
trap 'rm -rf "$S"' EXIT
failed=0
g() { git -C "$S/up" -c user.name=t -c user.email=t@t "$@"; }
expect() { # <expected output> <expected exit> <args...>
  local want=$1 code=$2 got rc; shift 2
  got=$("$T" "$@" 2>/dev/null); rc=$?
  if [ "$got" = "$want" ] && [ "$rc" = "$code" ]; then echo "ok    $* -> $want"; else echo "WRONG $* -> '$got' (exit $rc), want '$want' (exit $code)"; failed=1; fi
}

git init -q -b main "$S/up"
g commit -q --allow-empty -m a
first=$(g rev-parse HEAD)
git clone -q --depth 1 "file://$S/up" "$S/ci"
cd "$S/ci" || exit 1
expect "latest edge" 0 tags refs/heads/main "$first"
expect "0.0.0+edge.${first:0:8}" 0 version refs/heads/main "$first"
expect "0.1.0 0.1 latest" 0 tags refs/tags/v0.1.0 "$first"

g tag v0.1.0
g commit -q --allow-empty -m b; g tag v0.2.0; g tag v0.2.0-rc1; g tag vnext
g commit -q --allow-empty -m c
g tag v0.1.1 HEAD~2
g switch -q -c side HEAD~1; g commit -q --allow-empty -m side; side=$(g rev-parse HEAD); g switch -q main
c=$(g rev-parse HEAD)
cd "$S" && rm -rf "$S/ci" && git clone -q --depth 1 "file://$S/up" "$S/ci" && cd "$S/ci" || exit 1
git fetch -q --depth 1 origin side   # the commit is here, as in CI, but not on main

expect "edge" 0 tags refs/heads/main "$c"
expect "0.2.0+edge.${c:0:8}" 0 version refs/heads/main "$c"
expect "0.2.0+dev.${c:0:8}" 0 version refs/heads/feature "$c"
expect "0.3.0 0.3 latest" 0 tags refs/tags/v0.3.0 "$c"
expect "0.3.0" 0 version refs/tags/v0.3.0 "$c"
expect "0.2.0 0.2 latest" 0 tags refs/tags/v0.2.0 "$(g rev-parse HEAD~1)"
expect "0.1.1 0.1" 0 tags refs/tags/v0.1.1 "$(g rev-parse HEAD~2)"
expect "" 1 tags refs/tags/v0.3.1 "$side"
expect "" 1 tags refs/tags/vnext "$c"
expect "" 1 tags refs/heads/feature "$c"
expect "" 2 tags refs/heads/main
expect "" 2 latest refs/heads/main "$c"

# origin cannot be read: never a guess
git remote set-url origin "file://$S/gone"
expect "" 1 tags refs/heads/main "$c"
expect "" 1 version refs/heads/main "$c"
expect "" 1 tags refs/tags/v0.3.0 "$c"

[ $failed = 0 ] && echo "image-tags-test: every case as expected"
exit $failed
