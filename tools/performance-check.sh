#!/usr/bin/env bash
# The speed check of a release (#302): the newest release and the new version open the same pages in turns, on the same five
# years of synthetic data, measured with Gatling. A page that got clearly slower, or takes too long, stops the release. Only
# here, on the Mac: not in tools/verify.sh and not at night. tools/performance/ has the parts; its own compose project, all of
# it removed at the end. A Docker stack, so a heavy job (CLAUDE.md "Machine resources"): run `tools/verify.sh --machine` first.
# tools/release.sh runs it.
#
#   tools/performance-check.sh <old prefix> <old tag> <new image | new jar>
#     e.g. tools/performance-check.sh ghcr.io/limitlessrange 0.1.0 backend/app/build/libs/garmincoach.jar
#   exit 0 = no page got slower, 1 = a step failed, 2 = wrong arguments, 3 = a page got slower or takes too long
#   The report with every percentile: tools/performance/build/reports/gatling/
set -euo pipefail

[ $# -eq 3 ] || { echo "usage: $0 <old prefix> <old tag> <new image | new jar>" >&2; exit 2; }
OLD_PREFIX=$1 OLD_TAG=$2 NEW=$3
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
HERE="$ROOT/tools/performance"
# The pages the app and the site open; a page that is new in a release joins after it, as the old one does not have it.
PAGES="/api/home /api/dashboard /api/status /api/week /api/food /api/food/target/history /api/food/recent /api/insights /api/journal
/api/strength /api/body/suggestions /api/workouts /api/history /api/days /api/weight /api/activities"
JARS=$(mktemp -d)
JRE=$(sed -nE 's/^FROM (eclipse-temurin:[^ ]+) AS runtime$/\1/p' "$ROOT/backend/Dockerfile")
FIRST_SYNC=true
export JARS JRE FIRST_SYNC
pulled=""

dc() { docker compose -f "$HERE/compose.yml" "$@"; }
cleanup() {
  dc down -v >/dev/null 2>&1 || true
  # shellcheck disable=SC2086
  [ -z "$pulled" ] || docker rmi $pulled >/dev/null 2>&1 || true
  rm -rf "$JARS"
}
trap cleanup EXIT
wrong() { echo "WRONG $1" >&2; dc logs --tail 40 old new >&2 2>/dev/null || true; exit 1; }
db() { dc exec -T postgres psql -qtA -v ON_ERROR_STOP=1 -v zone=UTC -U garmincoach -d "$@"; }
take() { # <image> <path in it> <to>: copies a file or folder out of an image, without running it
  docker image inspect "$1" >/dev/null 2>&1 || pulled="$pulled $1"
  docker pull -q --platform linux/amd64 "$1" >/dev/null || wrong "cannot pull $1"
  local id; id=$(docker create --platform linux/amd64 "$1")
  local rc=0; docker cp -q "$id:$2" "$3" || rc=$?
  docker rm "$id" >/dev/null
  [ "$rc" = 0 ] || wrong "no $2 in $1"
}
seed() { # <file>: the old release's own version of it, as its database may not have what a newer one fills
  git -C "$ROOT" show "v$OLD_TAG:tools/stub/$1" 2>/dev/null || cat "$ROOT/tools/stub/$1"
}

[ -n "$JRE" ] || wrong "no Java image in backend/Dockerfile"
for port in 30235 30236; do
  ! lsof -nP -iTCP:$port -sTCP:LISTEN >/dev/null 2>&1 || { echo "port $port is in use"; exit 1; }
done
take "$OLD_PREFIX/opencoach-backend:$OLD_TAG" /app/application.jar "$JARS/old.jar"
take "$OLD_PREFIX/opencoach-stub:$OLD_TAG" /app "$JARS/stub"
if [ -f "$NEW" ]; then cp "$NEW" "$JARS/new.jar"; else take "$NEW" /app/application.jar "$JARS/new.jar"; fi
[ "${NOISE:-}" = 1 ] || ! cmp -s "$JARS/old.jar" "$JARS/new.jar" || wrong "old and new are the same jar (on purpose, to see the noise: NOISE=1)"

# --- five years of data, from the old release ---
dc down -v >/dev/null 2>&1 || true   # what a killed run left
dc up -d --wait --wait-timeout 300 postgres stub old >/dev/null 2>&1 || wrong "the old release does not start"
synced=0
for _ in $(seq 1 120); do
  synced=$(db garmincoach -c "SELECT count(*) FROM sync_run WHERE status IN ('SUCCEEDED', 'PARTIAL')")
  [ "$synced" != 0 ] && break
  sleep 5
done
[ "$synced" != 0 ] || wrong "the old release did not sync from the stub in 10 minutes"
dc stop old >/dev/null 2>&1
for file in body-log-seed.sql journal-seed.sql coach-seed.sql weigh-days-seed.sql; do
  seed "$file" | db garmincoach >/dev/null || wrong "$file failed"
done
db garmincoach < "$HERE/five-years.sql" || wrong "copying the data to five years failed"
db garmincoach -c 'VACUUM ANALYZE'
db postgres -c 'CREATE DATABASE garmincoach_new TEMPLATE garmincoach'
echo "ok    five years of data: $(db garmincoach -c "SELECT count(DISTINCT calendar_date) || ' days, ' || (SELECT count(*) FROM activity) || ' workouts' FROM daily_summary")"

# --- both versions, each on its own copy; the new one migrates its copy first ---
FIRST_SYNC=false
dc up -d --wait --wait-timeout 300 old new >/dev/null 2>&1 || wrong "a version does not start on five years of data"
db garmincoach -c 'VACUUM ANALYZE'; db garmincoach_new -c 'VACUUM ANALYZE'
run=$(db garmincoach -c "SELECT max(activity_id) FROM activity WHERE type_key = 'running' AND route_status = 'DONE'")
[ -n "$run" ] || wrong "no run with a route in the data"
rm -rf "$HERE/build/reports/gatling" "$HERE/build/times.tsv"; mkdir -p "$HERE/build"
read -ra pages <<<"$(tr '\n' ' ' <<<"$PAGES") /api/workouts/$run"
# An empty page is fast in any version: what a page shows must be more than its frame.
for page in "${pages[@]}"; do
  size=$(curl -sf "http://127.0.0.1:30236$page" | wc -c | tr -d ' ') || wrong "$page does not answer"
  [ "$size" -ge 400 ] || wrong "$page answers only $size bytes: nothing to measure"
  echo "      $page: $size bytes"
done
OLD_URL=http://127.0.0.1:30235 NEW_URL=http://127.0.0.1:30236 PAGES="${pages[*]}" WARM_UP=60 ROUNDS=60 TIMES="$HERE/build/times.tsv" \
  "$ROOT/backend/gradlew" -p "$HERE" --max-workers=2 --console=plain gatlingRun > "$HERE/build/gatling.log" 2>&1 \
  || { tail -40 "$HERE/build/gatling.log" >&2; wrong "Gatling failed: a page did not answer 200, or it did not run"; }
rc=0; python3 -I "$HERE/compare.py" "$HERE/build/times.tsv" "${#pages[@]}" 60 || rc=$?
echo "      Gatling's report: $(find "$HERE/build/reports/gatling" -name index.html | head -1)"
case "$rc" in
  0) echo "performance-check: no page got slower than in $OLD_TAG" ;;
  3) echo "performance-check: a page is too slow" >&2; exit 3 ;;
  *) wrong "the comparison failed" ;;
esac
