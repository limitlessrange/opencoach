# Migrations

- Flyway, `backend/app/src/main/resources/db/migration/V<n>__<snake_description>.sql`.
- Never edit an applied migration; add a new one. Every schema change ships with a Testcontainers test.
- snake_case names; `timestamptz` for instants; `date` for Garmin calendar days; `CHECK` constraints for enums.
- Natural keys from Garmin are primary keys (`calendar_date`, `(calendar_date, sport)`, `activity_id`).
- Multi-user (ADR 0019): every data table has `user_id bigint NOT NULL REFERENCES app_user(id) ON DELETE CASCADE`, which
  leads its primary/unique keys and indexes, and is covered by one RLS policy
  `user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint`. Exempt only `app_user`, `auth_session`,
  `flyway_schema_history` (a schema test enforces it). Every SQL string in `app/persistence` names `user_id` itself
  (a hygiene test enforces it); RLS is the second layer. New table = user_id + policy + grants in the same migration, its name in its group list in
  `backend/app/src/test/kotlin/dev/opencoach/app/support/DataTables.kt` (`MultiUserSchemaTest` compares it with the
  schema) and in the cleanup list of every e2e class that writes it (`grep -rln '<a sibling table>' backend/app/src/test`);
  those classes join the targeted run (retro 041: `FoodEndToEndTest` leaked a row).
- The number is 1 + the highest `V<n>` on ANY branch (parallel sessions share this repo's refs), checked again right
  before the lead's full verification run: `git fetch -q origin`, then `git log --all --since=7.days --name-only
  --format= -- backend/app/src/main/resources/db/migration | grep -o 'V[0-9]*__' | sort -uV | tail -1`. Taken = `git mv`
  to the next free number before the run (retro 041: V56 and V57 were taken mid-verification; three full runs).
  `user_id` has no column default (V38): every INSERT, seed and test names it. In the image Flyway runs as the
  owner in a process before the server, which logs in as a LOGIN role without the owner's password (`backend/start.sh`, ADR
  0046 §1.4): nothing in the application may need the owner. From the IDE it is one process, as the owner.
  App connections run as `garmincoach_app` (set by the pool hook); test setup and inspection SQL uses the owner connection.
  One Garmin key per user, never shared (ToS risk accepted by the user, ADR 0019 section 0).
