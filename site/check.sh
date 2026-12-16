#!/usr/bin/env bash
# The gate for site/ (CI runs it: .github/workflows/site.yml; locally: `bash site/check.sh`, needs Docker and curl).
#   1. static rules: every page exists; no inline style or script, nothing loaded from another host (the CSP would block
#      it), only root-relative links, every #anchor exists; then a self-test: each broken sample must be refused
#   2. the image, run with the same hardening as compose.yml: every local link and asset answers 200, a missing page or
#      private file 404, the security headers are there on 200, 301 and 404, `/en` redirects relatively
# Starts one small container on a free local port and removes it and its image afterwards.
set -euo pipefail
cd "$(dirname "$0")"

fail() { echo "FAIL: $*" >&2; exit 1; }
PAGES=(index.html en/index.html privacy/index.html en/privacy/index.html 404.html)
URL_ATTRS='(src|srcset|href|data|poster|action)'

# Prints what is wrong with one page; prints nothing for a good page.
page_errors() {
  local tags id
  tags=$(tr '\n' ' ' <"$1" | grep -oE '<[a-zA-Z][^>]*>')
  grep -iE '^<(style|script)|[[:space:]]style[[:space:]]*=' <<<"$tags" | sed 's/^/inline style or script: /' || true
  grep -iE "[[:space:]]${URL_ATTRS}[[:space:]]*=[[:space:]]*[^\"[:space:]]|[[:space:]]${URL_ATTRS}([[:space:]]+=|=[[:space:]])" <<<"$tags" \
    | sed 's/^/write it as name="value": /' || true
  # links a visitor follows, and the canonical/hreflang links, may name a host; nothing else may
  grep -viE '^<a[[:space:]]|rel="(canonical|alternate)"' <<<"$tags" \
    | grep -iE "[[:space:]]$URL_ATTRS=\"[^\"]*//" | sed 's/^/loads from another host: /' || true
  grep -ioE "[[:space:]]$URL_ATTRS=\"[^\"]*\"" <<<"$tags" | grep -viE '="(/|#|https://|mailto:)' \
    | sed 's/^/not root-relative:/' || true
  while read -r id; do
    [[ -z "$id" ]] || grep -qE "[[:space:]]id=\"$id\"" <<<"$tags" || echo "no such anchor: #$id"
  done < <(grep -oE ' href="#[^"]+"' <<<"$tags" | sed -E 's/.*#([^"]+)"/\1/')
}

for f in "${PAGES[@]}" assets/site.css assets/fonts/archivo.woff2 assets/icon.svg robots.txt; do
  [[ -s "$f" ]] || fail "missing or empty: site/$f"
done
for f in "${PAGES[@]}"; do
  errors=$(page_errors "$f"); [[ -z "$errors" ]] || fail "site/$f"$'\n'"$errors"
done
if grep -nE "@import|url\([\"']?(https?:)?//" assets/site.css; then fail "third-party resource in site.css (above)"; fi
while read -r bad; do
  [[ -n "$(page_errors <(echo "$bad"))" ]] || fail "self-test: the rules accept $bad"
done <<'BAD'
<p style="color:red">
<SCRIPT src="/a.js"></SCRIPT>
<img src='https://example.com/a.png'>
<img src=//example.com/a.png>
<img src="https://example.com/a.png">
<source srcset="/a.webp 1x, https://example.com/a.webp 2x">
<link href="https://example.com/a.css" rel="stylesheet">
<link rel="apple-touch-icon" href="https://example.com/a.png">
<a href="en/">EN</a>
<a href="#nowhere">x</a>
BAD
echo "ok   static rules (and their self-test)"

IMAGE="opencoach-site:check-$$"
CONTAINER=""
cleanup() {
  [[ -z "$CONTAINER" ]] || docker rm -f "$CONTAINER" >/dev/null
  docker image rm "$IMAGE" >/dev/null 2>&1 || true
}
trap cleanup EXIT
docker build -q --pull -t "$IMAGE" . >/dev/null
CONTAINER=$(docker run -d --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges:true \
  -p 127.0.0.1::8080 "$IMAGE")
BASE="http://$(docker port "$CONTAINER" 8080/tcp | head -n 1)"
curl -fsS -o /dev/null --retry 20 --retry-delay 1 --retry-all-errors "$BASE/" 2>/dev/null || fail "the site does not start"

status() { curl -s -o /dev/null -w '%{http_code}' "$BASE$1"; }
# root-relative links, and our own absolute ones (canonical, hreflang, Open Graph)
paths=$(grep -ohE '(href|src|srcset|content)="(https://opencoach\.nl)?/[^"#]*' "${PAGES[@]}" \
  | sed -E 's/^[a-z]+="(https:\/\/opencoach\.nl)?//' | sort -u)
[[ $(wc -l <<<"$paths") -ge 10 ]] || fail "found almost no local links: the pattern is broken"
while read -r p; do
  code=$(status "$p"); [[ "$code" == 200 ]] || fail "$code $p"
done <<<"$paths"
echo "ok   $(wc -l <<<"$paths" | tr -d ' ') local links and assets answer 200"

for p in /does-not-exist /assets/does-not-exist.css /assets/shots/ /README.md /Dockerfile /nginx.conf /compose.yml /check.sh; do
  code=$(status "$p"); [[ "$code" == 404 ]] || fail "expected 404, got $code: $p"
done
echo "ok   missing and private files answer 404"

for p in / /assets/site.css /assets/icon.svg /en /assets/shots/ /does-not-exist; do
  headers=$(curl -sI "$BASE$p" | tr -d '\r' | tr '[:upper:]' '[:lower:]')
  for h in "content-security-policy: default-src 'none'" "x-content-type-options: nosniff" "referrer-policy:" "permissions-policy:" "cache-control: public, no-transform"; do
    [[ "$headers" == *"$h"* ]] || fail "no \"$h\" on $p"
  done
done
[[ "$(curl -sI "$BASE/assets/site.css" | tr '[:upper:]' '[:lower:]')" == *"cache-control: no-cache"* ]] || fail "site.css may go stale"
[[ "$(curl -sI "$BASE/en" | tr -d '\r' | grep -i '^location:')" == "Location: /en/" ]] || fail "/en does not redirect to a relative /en/"
echo "ok   security headers, stylesheet revalidation, relative redirect"
