-- ADR 0034 section 3.4: Body Battery's latest value (`bodyBattery.latestValue` of today's daily summary) becomes our own
-- timestamped sample, so a snapshot that only changed this value is recorded (ADR 0005 "write when any value changed").
-- Nullable, no default, no backfill: an existing row never knew it, and null = Garmin did not report it. RLS and grants are
-- those of the table.
ALTER TABLE daily_progress ADD COLUMN body_battery_latest smallint;
