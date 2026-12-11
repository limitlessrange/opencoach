-- ADR 0014 section 5 (S20): when a night's sleep_seconds first arrived HERE (our sync time, not the watch's upload).
-- No backfill: the first arrival of an existing row is unknowable, and a re-sync must never invent one.
ALTER TABLE sleep ADD COLUMN first_synced_at timestamptz;
