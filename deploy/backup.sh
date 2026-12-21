#!/usr/bin/env bash
# Encrypted backups of an OpenCoach server (ADR 0046 §1.2). Put this file next to compose.yml and backend.env; it needs
# only Docker. Explanation: README.md "Backups".
#
#   ./backup.sh setup                        once: makes the recovery key and shows it one time
#   ./backup.sh setup --recipient age1...    once: for a key you made yourself with age-keygen, somewhere else
#   ./backup.sh now [--keep <n>]             one encrypted file in backups/; --keep removes all but the newest <n>
#   ./backup.sh restore <file> [--yes]       replaces everything on this server with the backup; asks for the recovery key
#
# One file holds the database, the key volume and OPENCOACH_SECRETS_KEY when it is set. Each part is encrypted with age
# (https://age-encryption.org) to the public key in backup.pub before it reaches the disk. This server cannot read its
# own backups: only the recovery key can, and that is not stored here.
set -euo pipefail
umask 077
export COPYFILE_DISABLE=1   # macOS tar: no extra ._ files

cd "$(dirname "$0")"

TOOL_IMAGE=opencoach-backup-tool:1
PUBLIC_KEY_FILE=backup.pub
BACKUP_DIR=backups
KEY_DIR=/home/garmincoach/.config/garmin
PARTS="database.age keys.age env-key.age"

part_dir=""
trap '[ -z "$part_dir" ] || rm -rf "$part_dir"' EXIT

say() { echo "backup: $*"; }
die() { echo "backup: $*" >&2; exit 1; }
usage() { sed -n '5,8s/^# *//p' "$0" >&2; exit 2; }

dc() { docker compose --progress quiet --env-file backend.env "$@"; }   # quiet: cron mails every line on stderr
in_backend() { dc run --rm --no-deps -T --entrypoint bash backend -c "$1"; }   # also when the backend is stopped
# shellcheck disable=SC2016  # expands in the container
env_secrets_key() { in_backend 'printf %s "${OPENCOACH_SECRETS_KEY:-${GARMINCOACH_SECRETS_KEY:-}}"'; }
sql() { local db=$1; shift; dc exec -T postgres psql -qtA -v ON_ERROR_STOP=1 -U garmincoach -d "$db" "$@"; }
# The newest migration in a database; 0 when OpenCoach never started on it.
schema_version() { # <database>
  [ "$(sql "$1" -c "SELECT to_regclass('public.flyway_schema_history') IS NOT NULL")" = t ] || { echo 0; return; }
  sql "$1" -c 'SELECT coalesce(max(version::int), 0) FROM flyway_schema_history WHERE success'
}
start_database() { dc up -d --wait postgres >/dev/null 2>&1 || die "the database does not start: docker compose --env-file backend.env logs postgres"; }

# age in a container of its own: nothing to install, no network, nothing written.
tool() { docker run --rm -i --network none --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges "$TOOL_IMAGE" "$@"; }
need_tool() {
  docker image inspect "$TOOL_IMAGE" >/dev/null 2>&1 && return 0
  say "building the small image with age (once)"
  docker build -q -t "$TOOL_IMAGE" - >/dev/null <<'EOF'
FROM alpine:3.23@sha256:469c9ea410b9215eaee7976ba6c0639039b444be8e5d638f7abbada189971eb2
RUN apk add --no-cache age
USER nobody
EOF
}

encrypt() { tool age -r "$recipient"; }
# Decrypts one part of $file to stdout. The key goes in as the first line of stdin: never an argument, never on the disk.
decrypt() {
  { printf '%s\n' "$recovery_key"; tar -xOf "$file" "$1"; } |
    tool sh -c 'IFS= read -r key && printf "%s\n" "$key" > /tmp/key && exec age -d -i /tmp/key'
}

# Replaces the key volume with the tar on stdin, as the backend's own user. Emptied first: a key file of this server's user 2
# must not end up with the backup's user 2. With the tar of the small image: the one in the backend needs a kernel call
# (openat2) that older NAS kernels and emulation do not have.
replace_keys() { # <uid:gid>
  docker run --rm -i --network none --read-only --cap-drop ALL --security-opt no-new-privileges --user "$1" \
    --volumes-from "$(dc ps -aq backend)" "$TOOL_IMAGE" sh -c "cd $KEY_DIR && find . -mindepth 1 -delete && tar -xf -"
}

need_server() {
  [ -f compose.yml ] && [ -f backend.env ] || die "compose.yml and backend.env must be in the same folder as this script"
}

setup() {
  local key again recipient
  [ ! -e "$PUBLIC_KEY_FILE" ] || die "$PUBLIC_KEY_FILE is already there. Remove it first if you want a new key; old backups keep needing the old key."
  need_tool
  if [ "${1:-}" = --recipient ]; then
    recipient=${2:-}
    tool age -r "$recipient" </dev/null >/dev/null 2>&1 || die "not a public age key (it starts with age1)"
  else
    [ $# -eq 0 ] || usage
    [ -t 0 ] && [ -t 1 ] || die "setup shows the recovery key on the screen: run it in a terminal"
    key=$(tool age-keygen 2>/dev/null | grep '^AGE-SECRET-KEY-')
    recipient=$(printf '%s\n' "$key" | tool age-keygen -y)
    printf '\nYour recovery key:\n\n  %s\n\n' "$key"   # no here-document: bash may write those to the disk
    echo "Save it now, outside this server: in a password manager, or on paper. It is shown only this once."
    echo "Without it nobody can open a backup, you neither. With it anybody can, so do not keep it next to the backups."
    echo
    read -r -p "Saved it? Press Enter. The screen is then cleared and you paste the key back, to be sure. "
    printf '\033[2J\033[3J\033[H'
    while :; do
      read -rs -p "Paste the recovery key (nothing is shown): " again; echo
      [ "$again" != "$key" ] || break
      echo "That is not the key. Try again, or stop with Ctrl+C and run setup again for a new one."
    done
  fi
  printf '%s\n' "$recipient" > "$PUBLIC_KEY_FILE"
  say "ready. Make the first backup with: ./backup.sh now"
}

now() {
  local keep="" stamp target recipient
  if [ "${1:-}" = --keep ]; then
    keep=${2:-}
    [[ "$keep" =~ ^[1-9][0-9]*$ ]] || die "--keep needs a number, 1 or more"
    shift 2
  fi
  [ $# -eq 0 ] || usage
  need_server
  [ -s "$PUBLIC_KEY_FILE" ] || die "no $PUBLIC_KEY_FILE yet: run ./backup.sh setup first"
  recipient=$(cat "$PUBLIC_KEY_FILE")
  need_tool
  start_database
  [ "$(schema_version garmincoach)" != 0 ] || die "there is no OpenCoach data here: is this the right folder, and has OpenCoach been started? No backup was made"

  stamp=$(date +%Y-%m-%d-%H%M%S)
  mkdir -p "$BACKUP_DIR"
  part_dir=$(mktemp -d "$BACKUP_DIR/.partial.XXXXXX")
  dc exec -T postgres pg_dump -U garmincoach -Fc garmincoach | encrypt > "$part_dir/database.age"
  in_backend "tar -C $KEY_DIR -cf - ." | encrypt > "$part_dir/keys.age"
  env_secrets_key | encrypt > "$part_dir/env-key.age"

  target="$BACKUP_DIR/opencoach-$stamp.age.tar"
  # shellcheck disable=SC2086  # the list of parts
  tar -C "$part_dir" -cf "$part_dir/backup.tar" $PARTS
  mv "$part_dir/backup.tar" "$target"
  # The Veiligheid page shows the age of this note (ADR 0046 §1.5); not noting it never fails the backup.
  sql garmincoach -c "INSERT INTO server_setting (key, value, secret, updated_at) VALUES ('backup.lastEncryptedAt', to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"'), false, now()) ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = EXCLUDED.updated_at" >/dev/null 2>&1 \
    || echo "backup: made the backup, but OpenCoach could not note it: its Veiligheid page keeps the previous time" >&2
  say "made $target ($(du -h "$target" | cut -f1 | tr -d ' ')). Copy it to another machine: a backup on this disk is lost with it."

  if [ -n "$keep" ]; then
    find "$BACKUP_DIR" -maxdepth 1 -type f -name 'opencoach-*.age.tar' | sort -r | tail -n "+$((keep + 1))" | while IFS= read -r old; do
      rm -- "$old"
      say "removed $old"
    done
  fi
}

restore() {
  local file=${1:-} yes=${2:-} recovery_key env_key current_key current_version backend_user answer part
  [ -n "$file" ] && [ $# -le 2 ] || usage
  [ -z "$yes" ] || [ "$yes" = --yes ] || usage
  need_server
  [ -f "$file" ] || die "no such file: $file"
  for part in $PARTS; do
    tar -tf "$file" "$part" >/dev/null 2>&1 || die "$file is not a complete backup of this script ($part is missing); nothing was changed"
  done
  need_tool

  if [ -t 0 ]; then read -rs -p "Recovery key (nothing is shown): " recovery_key; echo; else IFS= read -r recovery_key || true; fi

  # Read all of it before anything on this server changes: a wrong key or a damaged file stops here.
  say "checking the backup"
  env_key=$(decrypt env-key.age 2>/dev/null) || die "this key does not open this backup; nothing was changed"
  decrypt keys.age | tar -tf - >/dev/null || die "the backup is damaged (keys); nothing was changed"
  decrypt database.age >/dev/null || die "the backup is damaged (database); nothing was changed"

  current_key=$(env_secrets_key)
  if [ -z "$env_key" ] && [ -n "$current_key" ]; then
    die "backend.env sets OPENCOACH_SECRETS_KEY and the server of this backup did not: remove that line first, or the stored links cannot be read. Nothing was changed"
  fi

  if [ "$yes" != --yes ]; then
    [ -t 0 ] || die "add --yes to restore without a question"
    echo "This replaces ALL data on this server with $(basename "$file"). Everyone has to log in again."
    read -r -p "Type restore to go on: " answer
    [ "$answer" = restore ] || die "stopped; nothing was changed"
  fi

  start_database
  current_version=$(schema_version garmincoach)
  # The way back from restoring the wrong file.
  if [ "$current_version" != 0 ] && [ -s "$PUBLIC_KEY_FILE" ]; then
    say "first a backup of what is here now"
    "./$(basename "$0")" now || die "what is here now could not be backed up. To restore without that, rename $PUBLIC_KEY_FILE and run this again. Nothing was changed"
  fi

  say "restoring the database next to the current one"
  # The dump grants rights to this role; on an empty server it is not there yet (as in afterMigrate.sql, ADR 0019 U3).
  sql postgres -c "DO \$\$ BEGIN
      IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'garmincoach_app') THEN
        CREATE ROLE garmincoach_app NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
      END IF; END \$\$"
  sql postgres -c 'SET client_min_messages = warning' -c 'DROP DATABASE IF EXISTS garmincoach_restore WITH (FORCE)' \
    -c 'CREATE DATABASE garmincoach_restore OWNER garmincoach'
  decrypt database.age | dc exec -T postgres pg_restore -U garmincoach -d garmincoach_restore --exit-on-error ||
    die "the database could not be restored; the current one was not changed"
  if [ "$current_version" != 0 ] && [ "$(schema_version garmincoach_restore)" -gt "$current_version" ]; then
    sql postgres -c 'DROP DATABASE garmincoach_restore WITH (FORCE)'
    die "this backup is from a newer OpenCoach than the one here: update first (docker compose --env-file backend.env pull, then up -d). Nothing was changed"
  fi
  # A session that was ended after the backup (a lost phone) must not come back to life.
  sql garmincoach_restore -c 'DELETE FROM auth_session'

  # On an empty server the backend's container is not there yet; its volume is needed below.
  dc create backend >/dev/null 2>&1 || die "the backend's container cannot be made: docker compose --env-file backend.env create backend. Nothing was changed"
  # shellcheck disable=SC2016  # expands in the container
  backend_user=$(in_backend 'echo "$(id -u):$(id -g)"')

  say "replacing the data"
  dc stop backend frontend >/dev/null 2>&1 || die "OpenCoach does not stop; nothing was changed"
  sql postgres -c 'SET client_min_messages = warning' -c 'DROP DATABASE IF EXISTS garmincoach WITH (FORCE)' -c 'ALTER DATABASE garmincoach_restore RENAME TO garmincoach'
  decrypt keys.age | replace_keys "$backend_user" ||
    die "the database is restored but the keys are not: run the same restore again"
  if [ -n "$env_key" ] && [ "$env_key" != "$current_key" ]; then
    printf '\n# From the backup %s (the last line with this name counts).\nOPENCOACH_SECRETS_KEY=%s\n' "$(basename "$file")" "$env_key" >> backend.env
    say "added the backup's OPENCOACH_SECRETS_KEY to backend.env"
  fi

  say "starting OpenCoach"
  dc up -d >/dev/null 2>&1 || die "the data is back, but OpenCoach does not start. Is its version older than the backup's, or was POSTGRES_PASSWORD changed after the first start? See: docker compose --env-file backend.env logs backend"
  say "done. Log in with the accounts and passwords of the backup."
}

command=${1:-}
[ $# -eq 0 ] || shift
case "$command" in
  setup) setup "$@" ;;
  now) now "$@" ;;
  restore) restore "$@" ;;
  *) usage ;;
esac
