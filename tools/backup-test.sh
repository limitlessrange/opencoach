#!/usr/bin/env bash
# deploy/backup.sh and deploy/compose.yml for real (ADR 0046 §1.2): a server with made-up data, a backup, nothing readable in
# it, a wrong key, and a restore on an empty server with other passwords. A Docker stack, so a heavy job (CLAUDE.md "Machine
# resources"): tools/verify.sh runs it as the check `backup`. Uses the published images (the newest, whatever HEAD has), its
# own compose project and its own folder; removes all of it.
#
#   tools/backup-test.sh        exit 0 = every case as expected, 1 = not
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP=$(mktemp -d)
export COMPOSE_PROJECT_NAME=gc-backup-test
IMAGES="ghcr.io/limitlessrange/opencoach-backend:latest ghcr.io/limitlessrange/opencoach-frontend:latest"
API=http://127.0.0.1:30234
MARK="MARKER-$RANDOM$RANDOM"
pulled=""

dc() { docker compose --env-file backend.env "$@"; }
cleanup() {
  cd "$TMP/server" 2>/dev/null && dc down -v >/dev/null 2>&1
  # shellcheck disable=SC2086
  [ -z "$pulled" ] || docker rmi $pulled >/dev/null 2>&1
  rm -rf "$TMP"
}
trap cleanup EXIT

ok() { echo "ok    $1"; }
wrong() { echo "WRONG $1"; exit 1; }
check() { local name=$1; shift; if "$@"; then ok "$name"; else wrong "$name"; fi; }
refused() { # <name> <text in the output> <command...>
  local name=$1 text=$2; shift 2
  if "$@" > "$TMP/out" 2>&1; then wrong "$name: it was not refused"; fi
  grep -qF -- "$text" "$TMP/out" || { cat "$TMP/out"; wrong "$name: not in the output: $text"; }
  ok "$name"
}
settings() { # <postgres password> <admin password> [more lines]: a server's backend.env
  printf 'POSTGRES_PASSWORD=%s\nPUBLIC_HOST=coach.example.test\nOPENCOACH_SYNC_ZONE=Europe/Amsterdam\nOPENCOACH_AUTH_USERNAME=tester\nOPENCOACH_AUTH_PASSWORD=%s\n%s\n' "$1" "$2" "${3:-}" > backend.env
}
db() { dc exec -T postgres psql -qtA -v ON_ERROR_STOP=1 -U garmincoach -d garmincoach -c "$1"; }
keys() { dc exec -T backend bash -c "cd ~/.config/garmin && $1"; }
login() { # <password> -> the http status
  curl -s -o "$TMP/login" -w '%{http_code}' -H 'Origin: app://garmincoach' -H 'Content-Type: application/json' \
    -d "{\"username\":\"tester\",\"password\":\"$1\",\"client\":\"APP\"}" "$API/api/auth/login"
}
token() { sed -E 's/.*"token":"([^"]+)".*/\1/' "$TMP/login"; }
only_backup() { find backups -name 'opencoach-*.age.tar' | sort | tail -1; }
count_backups() { find backups -mindepth 1 | wc -l | tr -d ' '; }

if lsof -nP -iTCP:30233,30234 -sTCP:LISTEN >/dev/null 2>&1; then echo "port 30233 or 30234 is in use"; exit 1; fi
for image in $IMAGES; do
  docker image inspect "$image" >/dev/null 2>&1 && continue
  docker pull -q --platform linux/amd64 "$image" >/dev/null
  pulled="$pulled $image"
done

mkdir "$TMP/server"
cd "$TMP/server"
cp "$ROOT/deploy/compose.yml" "$ROOT/deploy/backup.sh" .

# --- a server with data ---
settings first-db-password 'the first password' "OPENCOACH_SECRETS_KEY=$(openssl rand -base64 32)"
first_secret=$(grep SECRETS_KEY backend.env)
dc up -d >/dev/null 2>&1
check "the first server lets its admin in" test "$(login 'the first password')" = 200
curl -sf -o /dev/null -H "Authorization: Bearer $(token)" "$API/api/notifications/vapid-key"   # a sealed secret
db "INSERT INTO coach_message (user_id, role, text, created_at) SELECT min(id), 'USER', '$MARK', now() FROM app_user"
keys "umask 077; mkdir -p made/up && echo $MARK > made/up/made-up-key"   # not in users/: the app removes keys without a user there

refused "no backup before setup" "run ./backup.sh setup first" ./backup.sh now
refused "setup wants a terminal for a new key" "run it in a terminal" ./backup.sh setup </dev/null
refused "setup refuses what is no public key" "not a public age key" ./backup.sh setup --recipient nonsense
docker run --rm --network none opencoach-backup-tool:1 age-keygen > "$TMP/key" 2>/dev/null
docker run --rm --network none opencoach-backup-tool:1 age-keygen > "$TMP/other-key" 2>/dev/null
./backup.sh setup --recipient "$(sed -n 's/^# public key: //p' "$TMP/key")" >/dev/null
refused "setup never replaces a key" "already there" ./backup.sh setup --recipient age1x

# --- the backup ---
./backup.sh now >/dev/null
file=$(only_backup)
check "one file, and no parts left behind" test "$(count_backups)" = 1
check "only its owner can read the file" test -z "$(find "$file" -perm +077 2>/dev/null || find "$file" -perm /077)"
for text in "$MARK" PGDMP made-up-key coach_message "${first_secret#*=}"; do
  if LC_ALL=C grep -qaF -- "$text" "$file"; then wrong "readable in the backup: $text"; fi
done
ok "nothing readable in the backup"
sleep 1
./backup.sh now --keep 1 2>"$TMP/err" >/dev/null
check "nothing for cron to mail when it goes well" test -z "$(grep -v "does not match the detected host platform" "$TMP/err")"   # that line: only on an arm machine
check "--keep 1 leaves the newest" test "$(count_backups)" = 1 -a "$(only_backup)" != "$file"
noted() { db "SELECT value FROM server_setting WHERE key = 'backup.lastEncryptedAt'"; }
is_time() { grep -qE '^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$' <<<"$1"; }
first_note=$(noted)
check "the backup notes its time for the Veiligheid page" is_time "$first_note"
db "ALTER TABLE server_setting RENAME TO server_setting_away" >/dev/null
sleep 1
check "a backup it cannot note still succeeds" ./backup.sh now --keep 1 2>"$TMP/err" >/dev/null
db "ALTER TABLE server_setting_away RENAME TO server_setting" >/dev/null
check "and says so once" test "$(grep -c "could not note it" "$TMP/err")" = 1
# The restores below need a dump that has the table again.
sleep 1
./backup.sh now --keep 1 >/dev/null
check "the next backup notes its own time" test "$(noted)" != "$first_note"
file=$(only_backup)

# --- what must not change anything ---
db "UPDATE coach_message SET text = 'newer than the backup'"
refused "a wrong key" "does not open this backup" ./backup.sh restore "$file" --yes < <(grep SECRET "$TMP/other-key")
head -c "$(($(wc -c < "$file") / 2))" "$file" > "$TMP/half.age.tar"
refused "half a file" "nothing was changed" ./backup.sh restore "$TMP/half.age.tar" --yes < <(grep SECRET "$TMP/key")
refused "no --yes and nobody to ask" "add --yes" ./backup.sh restore "$file" < <(grep SECRET "$TMP/key")
check "the data is untouched after the refusals" test "$(db 'SELECT text FROM coach_message')" = "newer than the backup"
check "and so are the keys" test "$(keys 'cat made/up/made-up-key')" = "$MARK"

# --- another, empty server: other passwords, nothing started yet ---
cp "$file" "$TMP/moved.age.tar"
dc down -v >/dev/null 2>&1
rm -rf backups backup.pub
settings second-db-password 'the second password'
echo age1x > backup.pub
refused "no backup of a server without data" "no OpenCoach data here" ./backup.sh now
rm backup.pub
./backup.sh restore "$TMP/moved.age.tar" --yes < <(grep SECRET "$TMP/key")
check "the database is back" test "$(db 'SELECT text FROM coach_message')" = "$MARK"
check "the key files are back" test "$(keys 'cat made/up/made-up-key')" = "$MARK"
check "and the time of the backup before it" is_time "$(noted)"
# shellcheck disable=SC2016  # expands in the container
check "and belong to the app's user, for it alone" test "$(keys 'find . -type f ! -perm 600; find . ! -user "$(id -u)"' | wc -l | tr -d ' ')" = 0
check "nobody is still logged in" test "$(db 'SELECT count(*) FROM auth_session')" = 0
check "the secrets key is back in backend.env" grep -qxF "$first_secret" backend.env
check "the old password works" test "$(login 'the first password')" = 200
check "a stored secret can still be opened" curl -sf -o /dev/null -H "Authorization: Bearer $(token)" "$API/api/notifications/vapid-key"
check "row-level security holds after the restore" test "$(db "SET ROLE garmincoach_app; SELECT count(*) FROM coach_message")" = 0
check "no work database left" test "$(db "SELECT count(*) FROM pg_database WHERE datname = 'garmincoach_restore'")" = 0

# --- on a server in use: what is newer disappears ---
db "INSERT INTO coach_message (user_id, role, text, created_at) SELECT min(id), 'USER', 'newer', now() FROM app_user"
keys "mkdir -p made/newer && echo x > made/newer/made-up-key"
./backup.sh restore "$TMP/moved.age.tar" --yes < <(grep SECRET "$TMP/key") >/dev/null
check "a newer row is gone" test "$(db 'SELECT count(*) FROM coach_message')" = 1
check "a newer key file is gone" keys 'test ! -e made/newer'

settings second-db-password 'the second password'
./backup.sh setup --recipient "$(sed -n 's/^# public key: //p' "$TMP/key")" >/dev/null
./backup.sh now >/dev/null
file=$(only_backup)
./backup.sh restore "$file" --yes < <(grep SECRET "$TMP/key") >/dev/null
check "a restore first backs up what is there" test "$(count_backups)" = 2
db "UPDATE flyway_schema_history SET version = '1' WHERE version IS NOT NULL"   # as if this server runs an older OpenCoach
refused "a backup of a newer OpenCoach" "update first" ./backup.sh restore "$file" --yes < <(grep SECRET "$TMP/key")
check "that refusal leaves the data and no work database" test "$(db "SELECT max(version::int) || ' ' || (SELECT count(*) FROM pg_database WHERE datname = 'garmincoach_restore') FROM flyway_schema_history")" = "1 0"
settings second-db-password 'the second password' "$first_secret"
refused "a secrets key the backup does not know" "remove that line first" ./backup.sh restore "$file" --yes < <(grep SECRET "$TMP/key")
echo "backup-test: every case as expected"
