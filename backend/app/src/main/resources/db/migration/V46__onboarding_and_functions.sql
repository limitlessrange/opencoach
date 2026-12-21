-- ADR 0033 section 8 (batch O1): onboarding state and the switchable functions.
-- user_onboarding: where the person is in the first-run flow (step), the answer to "Heb je een Garmin?" and how the flow ended. No row = never
-- started (the flow is shown at WELCOME). user_functions: the Weekplan / Eten / Gewicht switches, one row per user, written only by
-- FunctionsService; no row = not fixed yet (the defaults are computed live and nothing is written by a GET).
--
-- Same shape as the other user tables (ADR 0019): user_id first, ON DELETE CASCADE, user_isolation row-level security, NO default on user_id (U19).
CREATE TABLE user_onboarding (
    user_id       bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE PRIMARY KEY,
    step          text        NOT NULL CHECK (step IN ('WELCOME', 'GARMIN', 'FUNCTIONS', 'COACH')),
    garmin_answer text        CHECK (garmin_answer IN ('YES', 'NO')),
    completed_at  timestamptz,
    completed_via text        CHECK (completed_via IN ('DONE', 'LATER', 'EXISTING')),
    updated_at    timestamptz NOT NULL,
    CHECK ((completed_at IS NULL) = (completed_via IS NULL))
);

CREATE TABLE user_functions (
    user_id       bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE PRIMARY KEY,
    week_on       boolean     NOT NULL,
    food_on       boolean     NOT NULL,
    weight_on     boolean     NOT NULL,
    week_chosen   boolean     NOT NULL DEFAULT false,
    food_chosen   boolean     NOT NULL DEFAULT false,
    weight_chosen boolean     NOT NULL DEFAULT false,
    defaults_from text        NOT NULL CHECK (defaults_from IN ('EXISTING', 'EVIDENCE', 'PLAIN')),
    fixed_at      timestamptz NOT NULL,
    updated_at    timestamptz NOT NULL
);

ALTER TABLE user_onboarding ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON user_onboarding
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

ALTER TABLE user_functions ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON user_functions
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON user_onboarding TO garmincoach_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON user_functions TO garmincoach_app;

-- Backfill (ADR 0033 section 2.1, ruling E25; cross-user, run by the owner role as V37): an existing user is one who ever chose a password, or has
-- at least one row in any public base table with a user_id column (other than the two above), so also a user mid admin-reset with only check-ins
-- or a journal. Bookkeeping about logging in or about the app itself is not use of the app and is skipped: auth_session (an invited user who
-- logged in once but never chose a password has a session row) and feedback (the daily-limit and screenshot rows). Generic over the catalog like V38: no table list to keep in sync (garmin_connection and coach_profile are covered). Existing users
-- get a completed flow (EXISTING) and every function on; everyone else (an invited user who never logged in, no rows) gets nothing and sees the
-- flow at the first login. Each table is asked per user with EXISTS, so the user-first keys answer it without a scan.
DO $$
DECLARE
    t text;
    with_rows bigint[];
    existing bigint[];
BEGIN
    SELECT coalesce(array_agg(u.id), '{}') INTO existing FROM app_user u WHERE u.must_change_password = false;
    FOR t IN
        SELECT c.table_name
        FROM information_schema.columns c
        JOIN information_schema.tables tb ON tb.table_schema = c.table_schema AND tb.table_name = c.table_name
        WHERE c.table_schema = 'public' AND c.column_name = 'user_id' AND tb.table_type = 'BASE TABLE'
          AND c.table_name NOT IN ('user_onboarding', 'user_functions', 'auth_session', 'feedback')
        ORDER BY c.table_name
    LOOP
        EXECUTE format('SELECT coalesce(array_agg(u.id), ''{}'') FROM app_user u WHERE EXISTS (SELECT 1 FROM public.%I x WHERE x.user_id = u.id)', t)
            INTO with_rows;
        existing := existing || with_rows;
    END LOOP;

    INSERT INTO user_onboarding (user_id, step, completed_at, completed_via, updated_at)
    SELECT u.id, 'COACH', now(), 'EXISTING', now()
    FROM app_user u
    WHERE u.id = ANY (existing);

    INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at)
    SELECT u.id, true, true, true, 'EXISTING', now(), now()
    FROM app_user u
    WHERE u.id = ANY (existing);
END $$;
