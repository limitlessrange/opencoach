-- ADR 0034 section 20 (issue #339): one question about a moment that stands out ("Wat deed je hier?"), as the server remembers it.
-- energy_question: one row per question that was once asked, at most two per person and local date (the service's rule, under the Energie write lock).
-- kind, start_at, end_at (rounded to 5 minutes) and the two levels never change after the insert. before_level and after_level are there only and always
-- for DOWN and UP. status: OPEN, ANSWERED (an activity named it) or NOTHING; nothing_at: when somebody said "nothing special", kept when it is answered
-- later, so that undoing that answer can go back to NOTHING. The id is random and made by the server: it stands in a URL.
-- energy_moment.question: the question a moment answers, null for one the person logged by themselves. No foreign key: a moment outlives its question
-- (an answer is never lost because the question is gone). energy_settings.questions: the switch "ask about moments that stand out", on by default.
-- These rows are health data (section 2.4): "Wis mijn energiegegevens" deletes them (JdbcEnergyDataWipe). Only adds: nothing is changed or removed.
--
-- Same shape as the other user tables (ADR 0019): user_id first in the key, ON DELETE CASCADE, user_isolation row-level security, NO default on user_id (U19).
CREATE TABLE energy_question (
    user_id      bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    id           uuid        NOT NULL,
    local_date   date        NOT NULL,
    kind         text        NOT NULL CONSTRAINT energy_question_kind_check CHECK (kind IN ('DOWN', 'UP', 'NAP', 'REST', 'STRESS')),
    start_at     timestamptz NOT NULL,
    end_at       timestamptz NOT NULL,
    before_level smallint,
    after_level  smallint,
    status       text        NOT NULL CONSTRAINT energy_question_status_check CHECK (status IN ('OPEN', 'ANSWERED', 'NOTHING')),
    nothing_at   timestamptz,
    shown_at     timestamptz NOT NULL,
    updated_at   timestamptz NOT NULL,
    PRIMARY KEY (user_id, id),
    UNIQUE (user_id, kind, start_at),
    CONSTRAINT energy_question_times_check CHECK (end_at > start_at),
    CONSTRAINT energy_question_levels_check CHECK (
        (kind IN ('DOWN', 'UP')) = (before_level IS NOT NULL) AND (kind IN ('DOWN', 'UP')) = (after_level IS NOT NULL))
);

CREATE INDEX energy_question_user_date ON energy_question (user_id, local_date);

ALTER TABLE energy_moment ADD COLUMN question uuid;

ALTER TABLE energy_settings ADD COLUMN questions boolean NOT NULL DEFAULT true;

ALTER TABLE energy_question ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON energy_question
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON energy_question TO garmincoach_app;
