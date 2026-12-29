-- ADR 0035 section 12 (issue #362): something small at a very low score ("an exercise" in code), as the server remembers it.
-- energy_exercise: ONE row per person, the last offer; the new one writes over the old one (no history). offered_on is the local date the offer was shown
-- on, null while it is withdrawn (a wrong tap that was corrected, or never offered yet): then it is due and the number is the stored one. part: the part that
-- was low (BODY, FEELING, MIND); number: 1-4, one count for all parts together; state: OFFERED, OPENED, NOT_NOW or NEVER ("Nooit meer tonen").
-- energy_settings.exercises: the switch, on by default; off = nothing is offered or served, the row stays.
-- These rows are health data (ADR 0035 section 4): "Wis mijn energiegegevens" deletes the row (JdbcEnergyDataWipe) and, with the settings row, the switch.
-- The export holds the row; no retention rule (one row). Only adds: nothing is changed or removed.
--
-- Same shape as the other user tables (ADR 0019): user_id first in the key, ON DELETE CASCADE, user_isolation row-level security, NO default on user_id (U19).
CREATE TABLE energy_exercise (
    user_id    bigint      NOT NULL PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    offered_on date,
    part       text        NOT NULL CONSTRAINT energy_exercise_part_check CHECK (part IN ('BODY', 'FEELING', 'MIND')),
    number     smallint    NOT NULL CONSTRAINT energy_exercise_number_check CHECK (number BETWEEN 1 AND 4),
    state      text        NOT NULL CONSTRAINT energy_exercise_state_check CHECK (state IN ('OFFERED', 'OPENED', 'NOT_NOW', 'NEVER')),
    updated_at timestamptz NOT NULL
);

ALTER TABLE energy_settings ADD COLUMN exercises boolean NOT NULL DEFAULT true;

ALTER TABLE energy_exercise ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON energy_exercise
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON energy_exercise TO garmincoach_app;
