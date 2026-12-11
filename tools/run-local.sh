#!/usr/bin/env bash
# Start (or stop) your own OpenCoach stack on this Mac, reachable from your phone/iPad on home Wi-Fi.
#   tools/run-local.sh            build if needed, then start Postgres, backend (:8080) and web (:3000)
#   tools/run-local.sh --rebuild  rebuild the backend jar and the web app first
#   tools/run-local.sh stop       stop backend and web (Postgres keeps running; your data stays)
#   tools/run-local.sh status     show what is running
#   tools/run-local.sh install    run backend and web as macOS login services (launchd): they start at login and
#                                 come back by themselves when they stop. After that, start/--rebuild/stop drive them.
#   tools/run-local.sh uninstall  remove the login services again (back to the plain start above)
#   tools/run-local.sh serve backend|web   foreground mode the login services run (not for daily use)
# Logs: ~/.garmincoach/logs/{backend,web}.log. Never removes volumes or data.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
RUN="$HOME/.garmincoach"
LOGS="$RUN/logs"
mkdir -p "$LOGS"

LAN_IP="${OPENCOACH_LAN_IP:-${GARMINCOACH_LAN_IP:-$(ipconfig getifaddr en0 2>/dev/null || true)}}"
MAC_ZONE="$(readlink /etc/localtime 2>/dev/null | sed 's#.*/zoneinfo/##')"
ZONE="${OPENCOACH_SYNC_ZONE:-${GARMINCOACH_SYNC_ZONE:-${MAC_ZONE:-UTC}}}"
JAR="$ROOT/backend/app/build/libs/garmincoach.jar"
AGENTS="$HOME/Library/LaunchAgents"
LABEL="dev.garmincoach"
DOMAIN="gui/$(id -u)"

pid_alive() { [[ -f "$1" ]] && kill -0 "$(cat "$1")" 2>/dev/null; }
installed() { [[ -f "$AGENTS/$LABEL.backend.plist" && -f "$AGENTS/$LABEL.web.plist" ]]; }

wait_for_postgres() {
  (cd "$ROOT" && docker compose up -d postgres >/dev/null)
  until (cd "$ROOT" && docker compose exec -T postgres pg_isready -U garmincoach -q) 2>/dev/null; do sleep 1; done
}

# The Host/Origin allow-lists of the API filter (ADR 0002 §6): loopback, the app, and this Mac's LAN address.
server_env() {
  HOSTS="localhost,127.0.0.1,[::1]"
  ORIGINS="http://localhost:3000,http://127.0.0.1:3000,http://localhost:8080,http://127.0.0.1:8080,app://garmincoach"
  if [[ -n "$LAN_IP" ]]; then HOSTS="$HOSTS,$LAN_IP"; ORIGINS="$ORIGINS,http://$LAN_IP:3000"; fi
  # The Mac's Bonjour name (<name>.local) stays the same on every network, so the phone keeps one server address.
  local mdns
  mdns="$(scutil --get LocalHostName 2>/dev/null || true)"
  if [[ -n "$mdns" ]]; then HOSTS="$HOSTS,$mdns.local"; ORIGINS="$ORIGINS,http://$mdns.local:3000"; fi
}

wait_until_up() {
  for _ in $(seq 1 90); do
    curl -s -o /dev/null -m 2 http://127.0.0.1:8080/api/home && curl -s -o /dev/null -m 2 http://127.0.0.1:3000/ && return 0
    sleep 2
  done
}

stop() {
  if installed; then
    for name in web backend; do launchctl bootout "$DOMAIN/$LABEL.$name" 2>/dev/null && echo "stopped $name (service)"; done
    echo "The login services are stopped until 'tools/run-local.sh' starts them again (or the next login)."
  fi
  for name in web backend; do
    if pid_alive "$RUN/$name.pid"; then kill "$(cat "$RUN/$name.pid")" && echo "stopped $name"; fi
    rm -f "$RUN/$name.pid"
  done
}

status() {
  for name in backend web; do
    if installed; then
      local pid
      pid="$( { launchctl print "$DOMAIN/$LABEL.$name" 2>/dev/null || true; } | awk '/^\tpid = /{print $3}')"
      if [[ -n "$pid" ]]; then echo "$name: running as a login service (pid $pid)"; else echo "$name: login service not running"; fi
    elif pid_alive "$RUN/$name.pid"; then echo "$name: running (pid $(cat "$RUN/$name.pid"))"; else echo "$name: stopped"; fi
  done
  curl -s -o /dev/null -m 3 -w "backend http %{http_code}\n" http://127.0.0.1:8080/api/home || true
  curl -s -o /dev/null -m 3 -w "web     http %{http_code}\n" http://127.0.0.1:3000/ || true
}

# Foreground mode for launchd: waits for Docker and Wi-Fi after a login, then becomes the process (exec), so launchd
# sees it stop and starts it again.
serve() {
  case "${1:-}" in
    backend)
      until docker info >/dev/null 2>&1; do echo "waiting for Docker…"; sleep 10; done
      wait_for_postgres
      for _ in $(seq 1 30); do [[ -n "$LAN_IP" ]] && break; sleep 2; LAN_IP="$(ipconfig getifaddr en0 2>/dev/null || true)"; done
      server_env
      cp "$JAR" "$RUN/garmincoach-run.jar"
      echo "backend starting $(date '+%F %T'), LAN ${LAN_IP:-none}"
      exec env OPENCOACH_SYNC_ZONE="$ZONE" OPENCOACH_SECURITY_ALLOWEDHOSTS="$HOSTS" \
        OPENCOACH_SECURITY_ALLOWEDORIGINS="$ORIGINS" java -jar "$RUN/garmincoach-run.jar"
      ;;
    web)
      cd "$ROOT/frontend"
      echo "web starting $(date '+%F %T')"
      exec "$ROOT/frontend/node_modules/.bin/next" start -p 3000 -H 0.0.0.0
      ;;
    *) echo "usage: tools/run-local.sh serve backend|web" >&2; exit 2 ;;
  esac
}

plist() {
  local name="$1" path
  # launchd starts with a bare PATH: take java, node and docker from the shell that installs.
  path="$(dirname "$(command -v java)"):$(dirname "$(command -v node)"):$(dirname "$(command -v docker)"):/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin"
  cat <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>$LABEL.$name</string>
  <key>ProgramArguments</key>
  <array><string>/bin/bash</string><string>$ROOT/tools/run-local.sh</string><string>serve</string><string>$name</string></array>
  <key>EnvironmentVariables</key>
  <dict><key>PATH</key><string>$path</string><key>OPENCOACH_SYNC_ZONE</key><string>$ZONE</string></dict>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
  <key>ThrottleInterval</key><integer>15</integer>
  <key>StandardOutPath</key><string>$LOGS/$name.log</string>
  <key>StandardErrorPath</key><string>$LOGS/$name.log</string>
</dict>
</plist>
EOF
}

loaded() { launchctl print "$DOMAIN/$LABEL.$1" >/dev/null 2>&1; }

# A loaded service restarts in place (kickstart -k: the serve script copies the new jar and starts over). A service that
# is not loaded is bootstrapped. [fresh] (after install wrote a new plist) unloads first and waits until launchd has let
# go, because bootout is asynchronous and an immediate bootstrap fails ("Input/output error").
load_services() {
  local fresh="${1:-}"
  for name in backend web; do
    if [[ -n "$fresh" ]] && loaded "$name"; then
      launchctl bootout "$DOMAIN/$LABEL.$name" 2>/dev/null || true
      for _ in $(seq 1 20); do loaded "$name" || break; sleep 0.5; done
    fi
    if loaded "$name"; then
      launchctl kickstart -k "$DOMAIN/$LABEL.$name"
    else
      launchctl bootstrap "$DOMAIN" "$AGENTS/$LABEL.$name.plist"
    fi
  done
}

install() {
  command -v java >/dev/null && command -v node >/dev/null && command -v docker >/dev/null \
    || { echo "java, node and docker must be on PATH in this shell" >&2; exit 1; }
  [[ -f "$JAR" && -x "$ROOT/frontend/node_modules/.bin/next" && -d "$ROOT/frontend/.next" ]] \
    || { echo "Build first: tools/run-local.sh --rebuild" >&2; exit 1; }
  stop >/dev/null
  mkdir -p "$AGENTS"
  for name in backend web; do plist "$name" >"$AGENTS/$LABEL.$name.plist"; done
  load_services fresh
  wait_until_up || true
  status
}

uninstall() {
  for name in backend web; do
    launchctl bootout "$DOMAIN/$LABEL.$name" 2>/dev/null || true
    rm -f "$AGENTS/$LABEL.$name.plist"
  done
  echo "Login services removed; start by hand with tools/run-local.sh"
}

case "${1:-start}" in
  stop) stop; exit 0 ;;
  status) status; exit 0 ;;
  serve) serve "${2:-}" ;;
  install) install; exit 0 ;;
  uninstall) uninstall; exit 0 ;;
esac

REBUILD=0; [[ "${1:-}" == "--rebuild" ]] && REBUILD=1

if ! installed && { pid_alive "$RUN/backend.pid" || pid_alive "$RUN/web.pid"; }; then
  echo "Already running; use 'tools/run-local.sh stop' first."; status; exit 1
fi

echo "Postgres…"
wait_for_postgres

if [[ $REBUILD == 1 || ! -f "$JAR" ]]; then
  echo "Building backend jar…"; (cd "$ROOT/backend" && ./gradlew :app:bootJar -q --console=plain)
fi
if [[ $REBUILD == 1 || ! -d "$ROOT/frontend/.next" ]]; then
  echo "Building web app…"; (cd "$ROOT/frontend" && npm ci --silent && npm run build >/dev/null)
fi

if installed; then
  # The login services pick up the new build on a fresh start.
  echo "Restarting the login services…"
  load_services
  wait_until_up || true
  status
  [[ -n "$LAN_IP" ]] && echo "On your phone/iPad (home Wi-Fi): web http://$LAN_IP:3000 · app server http://$LAN_IP:8080"
  exit 0
fi

server_env

# Copy the jar so a later rebuild doesn't replace the file under the running process.
cp "$JAR" "$RUN/garmincoach-run.jar"
echo "Backend…"
OPENCOACH_SYNC_ZONE="$ZONE" OPENCOACH_SECURITY_ALLOWEDHOSTS="$HOSTS" OPENCOACH_SECURITY_ALLOWEDORIGINS="$ORIGINS" \
  nohup java -jar "$RUN/garmincoach-run.jar" >"$LOGS/backend.log" 2>&1 &
echo $! >"$RUN/backend.pid"

echo "Web…"
(cd "$ROOT/frontend" && nohup npx next start -p 3000 -H 0.0.0.0 >"$LOGS/web.log" 2>&1 & echo $! >"$RUN/web.pid")

wait_until_up || true
status
[[ -n "$LAN_IP" ]] && echo "On your phone/iPad (home Wi-Fi): web http://$LAN_IP:3000 · app server http://$LAN_IP:8080"
