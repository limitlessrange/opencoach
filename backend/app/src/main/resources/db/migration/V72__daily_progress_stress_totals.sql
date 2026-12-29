-- ADR 0005 "Stress totals" (issue #338): each snapshot of the running day also keeps Garmin's four stress totals so far, so that the difference
-- between two snapshots says how much stress came in between. Seconds, as in daily_summary. Nullable, no default, no backfill: an existing row never
-- knew them, and null = Garmin did not report it. No CHECK, as for body_battery_latest (V49): a strange value must not fail the whole stream.
-- RLS, grants, the export and the retention are those of the table. Only adds: nothing is changed or removed.
ALTER TABLE daily_progress
    ADD COLUMN stress_rest_seconds   integer,
    ADD COLUMN stress_low_seconds    integer,
    ADD COLUMN stress_medium_seconds integer,
    ADD COLUMN stress_high_seconds   integer;
