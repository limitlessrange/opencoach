-- ADR 0021 sections 7-8 (task A1): Garmin weight and the weight goal, two new sync streams.
-- Same shape as V13: user_id NOT NULL -> app_user ON DELETE CASCADE, a key that starts with user_id, and the
-- user_isolation row-level-security policy. There is no staging default on user_id: these tables are new, so every
-- statement names its user. The grants come from afterMigrate.sql (all tables) and the default privileges of V13.

-- One row per weigh-in (Garmin's allWeightMetrics[] entry). The spec has no sample id: the natural key is the
-- measurement instant. weight_kg is kilograms, the official spec's unit (ADR 0021 R1; the first real sync confirms
-- it, section 13). muscle_mass is stored as reported: the spec names no unit for it.
CREATE TABLE weight_entry (
    user_id           bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    timestamp_gmt     timestamptz NOT NULL,
    calendar_date     date        NOT NULL,
    weight_kg         numeric     NOT NULL,
    bmi               numeric,
    body_fat_pct      numeric,
    muscle_mass       numeric,
    raw               jsonb       NOT NULL,
    synced_at         timestamptz NOT NULL,
    PRIMARY KEY (user_id, timestamp_gmt)
);
CREATE INDEX weight_entry_date_idx ON weight_entry (user_id, calendar_date DESC);

-- The current effective weight goal (at most one per user); no goal at Garmin = no row.
CREATE TABLE weight_goal (
    user_id    bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE PRIMARY KEY,
    goal_grams numeric     NOT NULL,
    start_date date,
    end_date   date,
    category   text,
    raw        jsonb       NOT NULL,
    synced_at  timestamptz NOT NULL
);

ALTER TABLE weight_entry ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON weight_entry
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

ALTER TABLE weight_goal ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON weight_goal
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON weight_entry, weight_goal TO garmincoach_app;
