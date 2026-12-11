-- ADR 0027 section 4: the coach's short note on Vandaag, at most one per (user, date, part of day). FAILED is a marker that
-- the attempt for that part of the day failed or was refused (no retry storm); the card is hidden then. Rows older than 14
-- days are deleted when a new note is written. user_id first in the key like every data table (ADR 0019).
CREATE TABLE coach_daily_note (
    user_id     bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    note_date   date        NOT NULL,
    part_of_day text        NOT NULL CHECK (part_of_day IN ('MORNING', 'AFTERNOON', 'EVENING')),
    status      text        NOT NULL CHECK (status IN ('READY', 'FAILED')),
    text        text        NULL,
    written_at  timestamptz NOT NULL,
    PRIMARY KEY (user_id, note_date, part_of_day),
    CHECK ((status = 'READY') = (text IS NOT NULL))
);

ALTER TABLE coach_daily_note ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON coach_daily_note
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

GRANT SELECT, INSERT, UPDATE, DELETE ON coach_daily_note TO garmincoach_app;
