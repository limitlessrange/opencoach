-- ADR 0015 K15 (backlog B19): the exercises the person pinned on Kracht. The only new state of the estimated max and the
-- "last five sessions" view: everything else is computed on read from the stored sets (V10).
--
-- Same shape as the other user tables (ADR 0019): user_id first, ON DELETE CASCADE, user_isolation row-level security, NO default on
-- user_id (U19). One row per (user, exercise key); the key is the strength coach's key ("BENCH_PRESS.BARBELL_BENCH_PRESS"). At most 5 per
-- user is core's rule (StrengthService), not a CHECK; a pin whose exercise later has no sessions is kept and not shown.
CREATE TABLE strength_pin (
    user_id      bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    exercise_key text        NOT NULL,
    pinned_at    timestamptz NOT NULL,
    PRIMARY KEY (user_id, exercise_key)
);

ALTER TABLE strength_pin ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON strength_pin
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON strength_pin TO garmincoach_app;
