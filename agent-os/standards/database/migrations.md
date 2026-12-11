# Migrations

- Flyway, `backend/app/src/main/resources/db/migration/V<n>__<snake_description>.sql`.
- Never edit an applied migration; add a new one. Every schema change ships with a Testcontainers test.
- snake_case names; `timestamptz` for instants; `date` for Garmin calendar days; `CHECK` constraints for enums.
- Natural keys from Garmin are primary keys (`calendar_date`, `(calendar_date, sport)`, `activity_id`).
- Multi-user (ADR 0019): every data table has `user_id bigint NOT NULL REFERENCES app_user(id) ON DELETE CASCADE`, which
  leads its primary/unique keys and indexes, and is covered by one RLS policy
  `user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint`. Exempt only `app_user`, `auth_session`,
  `flyway_schema_history` (a schema test enforces it). Every SQL string in `app/persistence` names `user_id` itself
  (a hygiene test enforces it); RLS is the second layer. New table = user_id + policy + grants in the same migration.
  `user_id` has no column default (V38): every INSERT, seed and test names it. The app pool may log in as the optional
  LOGIN role (ADR 0019 U19); Flyway always runs as the owner.
  App connections run as `garmincoach_app` (set by the pool hook); test setup and inspection SQL uses the owner connection.
  One Garmin key per user, never shared (ToS risk accepted by the user, ADR 0019 section 0).
