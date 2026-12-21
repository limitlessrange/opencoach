#!/usr/bin/env bash
# The upgrade check of a release (ADR 0044 §3): a server on the previous release, with data synced from the synthetic
# Garmin server (ADR 0006) and a row of its own, gets the new backend image on the same database. It must come up healthy,
# migrate forward without a failed step, and keep every row and its login. deploy/compose.yml for real, with the stub
# added, its own compose project, folder and volumes; removes all of it, and the images it pulled. A Docker stack, so a
# heavy job (CLAUDE.md "Machine resources"): run `tools/verify.sh --machine` first. tools/release.sh runs it.
#
#   tools/upgrade-check.sh <old prefix> <old tag> <new prefix> <new tag>
#     e.g. tools/upgrade-check.sh ghcr.io/limitlessrange 0.1.0 ghcr.io/limitlessrange <sha>
#   The old release's stub image (<old prefix>/opencoach-stub:<old tag>) gives the data.
#   exit 0 = upgraded with its data, 1 = not, 2 = wrong arguments
set -euo pipefail

[ $# -eq 4 ] || { echo "usage: $0 <old prefix> <old tag> <new prefix> <new tag>" >&2; exit 2; }
OLD_PREFIX=$1 OLD_TAG=$2 NEW_PREFIX=$3 NEW_TAG=$4
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP=$(mktemp -d)
export COMPOSE_PROJECT_NAME=gc-upgrade-check
API=http://127.0.0.1:30234
MARK="MARKER-$RANDOM$RANDOM"
PASSWORD='the upgrade password'
TABLES="daily_summary sleep hrv activity activity_file coach_message food_entry"
pulled=""

dc() { docker compose -f compose.yml -f upgrade.yml --env-file backend.env "$@"; }
cleanup() {
  { cd "$TMP/server" 2>/dev/null && dc down -v >/dev/null 2>&1; } || true
  # shellcheck disable=SC2086
  [ -z "$pulled" ] || docker rmi $pulled >/dev/null 2>&1 || true
  rm -rf "$TMP"
}
trap cleanup EXIT

ok() { echo "ok    $1"; }
wrong() { echo "WRONG $1" >&2; dc logs --tail 40 backend >&2 2>/dev/null || true; exit 1; }
check() { local name=$1; shift; if "$@"; then ok "$name"; else wrong "$name"; fi; }
db() { dc exec -T postgres psql -qtA -v ON_ERROR_STOP=1 -U garmincoach -d garmincoach -c "$1"; }
login() { # -> the http status
  curl -s -o "$TMP/login" -w '%{http_code}' -H 'Origin: app://garmincoach' -H 'Content-Type: application/json' \
    -d "{\"username\":\"tester\",\"password\":\"$PASSWORD\",\"client\":\"APP\"}" "$API/api/auth/login"
}
counts() { local t n; for t in $TABLES; do n=$(db "SELECT count(*) FROM $t") || wrong "cannot count $t"; echo "$t $n"; done; }
on() { # <prefix> <tag>: the images the next `dc up` uses
  export OPENCOACH_IMAGE_PREFIX=$1 BACKEND_TAG=$2
}
image() { docker inspect --format '{{.Config.Image}}' "$(dc ps -q backend)"; }

if lsof -nP -iTCP:30234 -sTCP:LISTEN >/dev/null 2>&1; then echo "port 30234 is in use"; exit 1; fi
# Always pulled: `latest` or a tag moved since, never a stale copy. Removed at the end unless it was here before.
for image in "$OLD_PREFIX/opencoach-backend:$OLD_TAG" "$OLD_PREFIX/opencoach-stub:$OLD_TAG" "$NEW_PREFIX/opencoach-backend:$NEW_TAG"; do
  docker image inspect "$image" >/dev/null 2>&1 || pulled="$pulled $image"
  docker pull -q --platform linux/amd64 "$image" >/dev/null || wrong "cannot pull $image"
done

mkdir "$TMP/server"
cd "$TMP/server"
cp "$ROOT/deploy/compose.yml" .
# The synthetic Garmin server next to the backend, from the old release (its data is what the old server stored).
printf '%s\n' \
  'services:' \
  '  stub:' \
  "    image: $OLD_PREFIX/opencoach-stub:$OLD_TAG" \
  '    environment:' \
  '      STUB_ZONE: Europe/Amsterdam' \
  '    healthcheck:' \
  '      test: ["CMD", "bash", "-c", "</dev/tcp/127.0.0.1/8090"]' \
  '      interval: 5s' \
  '      retries: 20' \
  '  backend:' \
  '    depends_on:' \
  '      stub:' \
  '        condition: service_healthy' > upgrade.yml
printf '%s\n' \
  'POSTGRES_PASSWORD=upgrade-db-password' \
  'PUBLIC_HOST=coach.example.test' \
  'OPENCOACH_SYNC_ZONE=Europe/Amsterdam' \
  'OPENCOACH_AUTH_USERNAME=tester' \
  "OPENCOACH_AUTH_PASSWORD=$PASSWORD" \
  "OPENCOACH_SECRETS_KEY=$(openssl rand -base64 32)" \
  'OPENCOACH_GARMIN_BASEURL=http://stub:8090' \
  'GARMIN_PERSONAL_API_KEY=stub-key' > backend.env

# --- the old release, with data ---
on "$OLD_PREFIX" "$OLD_TAG"
dc down -v >/dev/null 2>&1 || true   # what a killed run left: never its database as "the old one"
dc up -d --wait --wait-timeout 600 postgres stub backend >/dev/null 2>&1 || wrong "the old release does not start"
check "the old release runs" test "$(image)" = "$OLD_PREFIX/opencoach-backend:$OLD_TAG"
check "its admin logs in" test "$(login)" = 200
synced=""
for _ in $(seq 1 90); do   # 15 minutes: the stub's history, on an emulated amd64 image
  synced=$(db "SELECT count(*) FROM sync_run WHERE status IN ('SUCCEEDED', 'PARTIAL')")
  [ "$synced" != 0 ] && break
  sleep 10
done
check "it synced from the stub" test "$synced" != 0
db "INSERT INTO coach_message (user_id, role, text, created_at) SELECT min(id), 'USER', '$MARK', now() FROM app_user" >/dev/null
[ "$(db "SELECT count(*) FROM sync_run WHERE status = 'RUNNING'")" = 0 ] || sleep 60   # let a sync in progress finish
before=$(counts)
migrations=$(db "SELECT max(installed_rank) FROM flyway_schema_history")
echo "      old: $(tr '\n' ' ' <<<"$before")migration $migrations"

# --- the new image on the same database ---
on "$NEW_PREFIX" "$NEW_TAG"
dc up -d --wait --wait-timeout 600 backend >/dev/null 2>&1 || wrong "the new image does not come up healthy on the old database"
check "the new image runs" test "$(image)" = "$NEW_PREFIX/opencoach-backend:$NEW_TAG"
check "no failed migration" test "$(db 'SELECT count(*) FROM flyway_schema_history WHERE NOT success')" = 0
now=$(db 'SELECT max(installed_rank) FROM flyway_schema_history')
check "no migration lost" test "$now" -ge "$migrations"
after=$(counts)
echo "      new: $(tr '\n' ' ' <<<"$after")migration $now"
[ "$now" -gt "$migrations" ] || echo "      no new migration between the two: the data was kept, but no migration was tried"
fewer=$(awk 'NR == FNR {old[$1] = $2; next} $2 < old[$1] {print $1 " " old[$1] " -> " $2}' <(echo "$before") <(echo "$after"))
check "no table lost rows${fewer:+: $fewer}" test -z "$fewer"
check "its own row is still there" test "$(db "SELECT count(*) FROM coach_message WHERE text = '$MARK'")" = 1
check "the same login works" test "$(login)" = 200
check "row-level security holds" test "$(db "SET ROLE garmincoach_app; SELECT count(*) FROM coach_message")" = 0
version=$(curl -s -H 'Origin: app://garmincoach' "$API/api/auth/session" | sed -nE 's/.*"server":\{"version":"([^"]+)".*/\1/p')
check "it reports a version" test -n "$version"
echo "upgrade-check: $OLD_TAG -> $NEW_TAG ($version) kept its data"
