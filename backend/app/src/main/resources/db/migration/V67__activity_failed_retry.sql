-- ADR 0048 R38: a FAILED detail or file of an activity is tried again later, so the time of the last attempt is kept. null = not known (a
-- row from before this migration) or never failed; a FAILED row without it is due at once. The index serves the read of the due ones.
-- Only adds: nothing is changed or removed.
ALTER TABLE activity
    ADD COLUMN detail_failed_at timestamptz NULL,
    ADD COLUMN file_failed_at   timestamptz NULL;

CREATE INDEX activity_failed_idx ON activity (user_id)
    WHERE detail_status = 'FAILED' OR file_status = 'FAILED';
