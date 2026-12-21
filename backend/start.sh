#!/bin/sh
# The image's entrypoint (ADR 0046 §1.4): first the database, in a process of its own that has the owner's password and ends;
# then the server, which no longer has it and logs in with a role that may only read and write rows (ADR 0019 U19.1).
set -eu

# No role of the host's own in backend.env: ours, with a new password at every start. Nobody needs to know it.
if [ -z "${OPENCOACH_DB_APP_USERNAME:-}${GARMINCOACH_DB_APP_USERNAME:-}" ]; then
  OPENCOACH_DB_APP_USERNAME=opencoach_login
  OPENCOACH_DB_APP_PASSWORD=$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')
  export OPENCOACH_DB_APP_USERNAME OPENCOACH_DB_APP_PASSWORD
fi

java -XX:MaxRAMPercentage=75 -jar /app/application.jar migrate "$@"

unset POSTGRES_PASSWORD SPRING_DATASOURCE_USERNAME SPRING_DATASOURCE_PASSWORD
export SPRING_FLYWAY_ENABLED=false
exec java -XX:MaxRAMPercentage=75 -jar /app/application.jar "$@"
