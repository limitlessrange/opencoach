-- ADR 0035 section 5.1 (batch BT2): the daily answers per statement of the three parts (Lichaam, Gevoel, Hoofd), replacing the one-number fatigue check.
-- energy_battery_day: one row per user and local date, only while the date holds an answer or an over-limit answer (the service deletes it when the last
-- answer is cleared and over_limit is null). over_limit: the optional "over your limit today" answer, null = not answered.
-- energy_battery_answer: one row per answered statement, 0 (not true) to 4 (completely true). The statement keys are the enum of the code: a named CHECK,
-- not a catalogue table. A new statement = a new migration that drops and re-adds energy_battery_answer_item_check with a SUPERSET; a key is never removed.
-- Which part a key belongs to is the enum's, not a column. Scores are never stored (computed on read).
-- fatigue_check (V51) is untouched: its rows stay and are only read.
-- These rows are health data (ADR 0034 section 2.4): "Wis mijn energiegegevens" deletes them (JdbcEnergyDataWipe), children first.
--
-- Same shape as the other user tables (ADR 0019): user_id first in the key, ON DELETE CASCADE, user_isolation row-level security, NO default on user_id (U19).
CREATE TABLE energy_battery_day (
    user_id       bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    calendar_date date        NOT NULL,
    over_limit    boolean,
    created_at    timestamptz NOT NULL,
    updated_at    timestamptz NOT NULL,
    PRIMARY KEY (user_id, calendar_date)
);

CREATE TABLE energy_battery_answer (
    user_id       bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    calendar_date date        NOT NULL,
    item          text        NOT NULL CONSTRAINT energy_battery_answer_item_check CHECK (item IN (
        'BODY_STRENGTH', 'BODY_WOKE_RESTED', 'BODY_WALK', 'BODY_AFTER_BREAK', 'BODY_PAIN', 'BODY_MOVE', 'BODY_LIGHT',
        'FEELING_CALM', 'FEELING_CONTACT', 'FEELING_TOMORROW', 'FEELING_COPE', 'FEELING_NEEDS', 'FEELING_JOY', 'FEELING_PATIENT',
        'MIND_CLEAR', 'MIND_STIMULI', 'MIND_PLAN', 'MIND_FOCUS', 'MIND_CONVERSATION', 'MIND_SWITCH', 'MIND_READ_TV')),
    answer        smallint    NOT NULL CONSTRAINT energy_battery_answer_answer_check CHECK (answer BETWEEN 0 AND 4),
    answered_at   timestamptz NOT NULL,
    PRIMARY KEY (user_id, calendar_date, item),
    FOREIGN KEY (user_id, calendar_date) REFERENCES energy_battery_day (user_id, calendar_date) ON DELETE CASCADE
);

ALTER TABLE energy_battery_day ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON energy_battery_day
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

ALTER TABLE energy_battery_answer ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON energy_battery_answer
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON energy_battery_day TO garmincoach_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON energy_battery_answer TO garmincoach_app;
