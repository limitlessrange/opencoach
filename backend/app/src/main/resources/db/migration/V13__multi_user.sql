-- ADR 0019 sections 1-2 and rulings U1-U3, U10 (task T0): every data table belongs to a user, and Postgres enforces it.
--
-- The 28 data tables of V1-V11 (all of them get user_id, a key that starts with user_id, and row-level security):
--   V1:  daily_summary, sleep, hrv, body_battery, stress, vo2_max, daily_heart_rate, fitness_age, heart_rate_zones,
--        activity, activity_file, activity_heart_rate_sample, sync_state, sync_run
--   V3:  garmin_connection
--   V4:  body_battery_sample
--   V5:  daily_progress
--   V6:  morning_checkin
--   V7:  body_log, activity_route_point
--   V8:  journal_entry, journal_moment, body_battery_event
--   V10: strength_workout_step, strength_set, strength_exercise_setting, strength_advice_state
--   V11: exercise_done
-- Not data tables (no user_id, no RLS): app_user, auth_session (it has its own user_id), flyway_schema_history.
--
-- U1: the owner is the user with the lowest id. Existing rows become the owner's. A database with data but no user
-- (auth was off) first gets a placeholder owner that cannot log in ('!' is no bcrypt hash); the app claims it when
-- auth is turned on.
-- The column DEFAULT is a staging safety net (review T0): an INSERT that does not name user_id gets the scope's user,
-- and fails (NOT NULL) outside a scope.
-- U2/U3: the app connects as the owner and switches to the NOLOGIN role garmincoach_app on every connection checkout;
-- that role is no superuser and owns nothing, so the policy below applies to it. Flyway stays the owner.

ALTER TABLE app_user ADD COLUMN must_change_password boolean NOT NULL DEFAULT false;

DO $$
DECLARE
    data_tables text[] := ARRAY[
        'daily_summary', 'sleep', 'hrv', 'body_battery', 'stress', 'vo2_max', 'daily_heart_rate', 'fitness_age',
        'heart_rate_zones', 'activity', 'activity_file', 'activity_heart_rate_sample', 'sync_state', 'sync_run',
        'garmin_connection', 'body_battery_sample', 'daily_progress', 'morning_checkin', 'body_log',
        'activity_route_point', 'journal_entry', 'journal_moment', 'body_battery_event', 'strength_workout_step',
        'strength_set', 'strength_exercise_setting', 'strength_advice_state', 'exercise_done'];
    t              text;
    has_rows       boolean := false;
    table_has_rows boolean;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM app_user) THEN
        FOREACH t IN ARRAY data_tables LOOP
            EXECUTE format('SELECT EXISTS (SELECT 1 FROM %I)', t) INTO table_has_rows;
            has_rows := has_rows OR table_has_rows;
        END LOOP;
        IF has_rows THEN
            INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('owner', '!', 'ADMIN', now());
        END IF;
    END IF;

    FOREACH t IN ARRAY data_tables LOOP
        EXECUTE format('ALTER TABLE %I ADD COLUMN user_id bigint', t);
        EXECUTE format('UPDATE %I SET user_id = (SELECT min(id) FROM app_user)', t);
        EXECUTE format('ALTER TABLE %I ALTER COLUMN user_id SET NOT NULL', t);
        EXECUTE format(
            'ALTER TABLE %I ALTER COLUMN user_id SET DEFAULT NULLIF(current_setting(''garmincoach.user_id'', true), '''')::bigint', t);
        EXECUTE format(
            'ALTER TABLE %I ADD CONSTRAINT %I FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE', t, t || '_user_id_fkey');
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format(
            'CREATE POLICY user_isolation ON %I '
            'USING (user_id = NULLIF(current_setting(''garmincoach.user_id'', true), '''')::bigint) '
            'WITH CHECK (user_id = NULLIF(current_setting(''garmincoach.user_id'', true), '''')::bigint)', t);
    END LOOP;
END $$;

-- ---------------------------------------------------------------- keys (U10): user_id first

-- Foreign keys that depend on the primary keys rebuilt below.
ALTER TABLE activity_file DROP CONSTRAINT activity_file_activity_id_fkey;
ALTER TABLE activity_heart_rate_sample DROP CONSTRAINT activity_heart_rate_sample_activity_id_fkey;
ALTER TABLE activity_route_point DROP CONSTRAINT activity_route_point_activity_id_fkey;
ALTER TABLE strength_workout_step DROP CONSTRAINT strength_workout_step_activity_id_fkey;
ALTER TABLE strength_set DROP CONSTRAINT strength_set_activity_id_fkey;
ALTER TABLE body_log DROP CONSTRAINT body_log_rating_tag_activity_id_fkey;
ALTER TABLE body_log DROP CONSTRAINT body_log_answer_tag_activity_id_fkey;
ALTER TABLE body_battery_sample DROP CONSTRAINT body_battery_sample_calendar_date_fkey;
ALTER TABLE body_battery_event DROP CONSTRAINT body_battery_event_calendar_date_fkey;

ALTER TABLE daily_summary DROP CONSTRAINT daily_summary_pkey;
ALTER TABLE daily_summary ADD CONSTRAINT daily_summary_pkey PRIMARY KEY (user_id, calendar_date);
ALTER TABLE sleep DROP CONSTRAINT sleep_pkey;
ALTER TABLE sleep ADD CONSTRAINT sleep_pkey PRIMARY KEY (user_id, calendar_date);
ALTER TABLE hrv DROP CONSTRAINT hrv_pkey;
ALTER TABLE hrv ADD CONSTRAINT hrv_pkey PRIMARY KEY (user_id, calendar_date);
ALTER TABLE body_battery DROP CONSTRAINT body_battery_pkey;
ALTER TABLE body_battery ADD CONSTRAINT body_battery_pkey PRIMARY KEY (user_id, calendar_date);
ALTER TABLE stress DROP CONSTRAINT stress_pkey;
ALTER TABLE stress ADD CONSTRAINT stress_pkey PRIMARY KEY (user_id, calendar_date);
ALTER TABLE vo2_max DROP CONSTRAINT vo2_max_pkey;
ALTER TABLE vo2_max ADD CONSTRAINT vo2_max_pkey PRIMARY KEY (user_id, calendar_date, sport);
ALTER TABLE daily_heart_rate DROP CONSTRAINT daily_heart_rate_pkey;
ALTER TABLE daily_heart_rate ADD CONSTRAINT daily_heart_rate_pkey PRIMARY KEY (user_id, calendar_date);
ALTER TABLE fitness_age DROP CONSTRAINT fitness_age_pkey;
ALTER TABLE fitness_age ADD CONSTRAINT fitness_age_pkey PRIMARY KEY (user_id, calendar_date);
ALTER TABLE heart_rate_zones DROP CONSTRAINT heart_rate_zones_pkey;
ALTER TABLE heart_rate_zones ADD CONSTRAINT heart_rate_zones_pkey PRIMARY KEY (user_id, sport);
ALTER TABLE activity DROP CONSTRAINT activity_pkey;
ALTER TABLE activity ADD CONSTRAINT activity_pkey PRIMARY KEY (user_id, activity_id);
ALTER TABLE activity_file DROP CONSTRAINT activity_file_pkey;
ALTER TABLE activity_file ADD CONSTRAINT activity_file_pkey PRIMARY KEY (user_id, activity_id);
ALTER TABLE activity_heart_rate_sample DROP CONSTRAINT activity_heart_rate_sample_pkey;
ALTER TABLE activity_heart_rate_sample ADD CONSTRAINT activity_heart_rate_sample_pkey PRIMARY KEY (user_id, activity_id, ts);
ALTER TABLE sync_state DROP CONSTRAINT sync_state_pkey;
ALTER TABLE sync_state ADD CONSTRAINT sync_state_pkey PRIMARY KEY (user_id, stream);
-- sync_run keeps its generated id as primary key.
-- garmin_connection: one row per user instead of the single row id = 1 (drops its primary key and CHECK (id = 1)).
ALTER TABLE garmin_connection DROP COLUMN id;
ALTER TABLE garmin_connection ADD CONSTRAINT garmin_connection_pkey PRIMARY KEY (user_id);
ALTER TABLE body_battery_sample DROP CONSTRAINT body_battery_sample_pkey;
ALTER TABLE body_battery_sample ADD CONSTRAINT body_battery_sample_pkey PRIMARY KEY (user_id, calendar_date, ts);
ALTER TABLE daily_progress DROP CONSTRAINT daily_progress_pkey;
ALTER TABLE daily_progress ADD CONSTRAINT daily_progress_pkey PRIMARY KEY (user_id, calendar_date, observed_at);
ALTER TABLE morning_checkin DROP CONSTRAINT morning_checkin_pkey;
ALTER TABLE morning_checkin ADD CONSTRAINT morning_checkin_pkey PRIMARY KEY (user_id, calendar_date);
ALTER TABLE body_log DROP CONSTRAINT body_log_pkey;
ALTER TABLE body_log ADD CONSTRAINT body_log_pkey PRIMARY KEY (user_id, calendar_date, part);
ALTER TABLE activity_route_point DROP CONSTRAINT activity_route_point_pkey;
ALTER TABLE activity_route_point ADD CONSTRAINT activity_route_point_pkey PRIMARY KEY (user_id, activity_id, seq);
ALTER TABLE journal_entry DROP CONSTRAINT journal_entry_pkey;
ALTER TABLE journal_entry ADD CONSTRAINT journal_entry_pkey PRIMARY KEY (user_id, calendar_date, item);
-- moment ids are '<type>-<epochSecond>': they collide across users.
ALTER TABLE journal_moment DROP CONSTRAINT journal_moment_pkey;
ALTER TABLE journal_moment ADD CONSTRAINT journal_moment_pkey PRIMARY KEY (user_id, moment_id);
ALTER TABLE body_battery_event DROP CONSTRAINT body_battery_event_pkey;
ALTER TABLE body_battery_event ADD CONSTRAINT body_battery_event_pkey PRIMARY KEY (user_id, calendar_date, event_type, start_utc);
ALTER TABLE strength_workout_step DROP CONSTRAINT strength_workout_step_pkey;
ALTER TABLE strength_workout_step ADD CONSTRAINT strength_workout_step_pkey PRIMARY KEY (user_id, activity_id, step_index);
ALTER TABLE strength_set DROP CONSTRAINT strength_set_pkey;
ALTER TABLE strength_set ADD CONSTRAINT strength_set_pkey PRIMARY KEY (user_id, activity_id, seq);
ALTER TABLE strength_exercise_setting DROP CONSTRAINT strength_exercise_setting_pkey;
ALTER TABLE strength_exercise_setting ADD CONSTRAINT strength_exercise_setting_pkey PRIMARY KEY (user_id, exercise_key);
ALTER TABLE strength_advice_state DROP CONSTRAINT strength_advice_state_pkey;
ALTER TABLE strength_advice_state ADD CONSTRAINT strength_advice_state_pkey PRIMARY KEY (user_id, advice_id);
ALTER TABLE exercise_done DROP CONSTRAINT exercise_done_pkey;
ALTER TABLE exercise_done ADD CONSTRAINT exercise_done_pkey PRIMARY KEY (user_id, calendar_date, exercise_id, part);

-- Children reference their parent within the same user.
ALTER TABLE activity_file ADD CONSTRAINT activity_file_activity_id_fkey
    FOREIGN KEY (user_id, activity_id) REFERENCES activity (user_id, activity_id) ON DELETE CASCADE;
ALTER TABLE activity_heart_rate_sample ADD CONSTRAINT activity_heart_rate_sample_activity_id_fkey
    FOREIGN KEY (user_id, activity_id) REFERENCES activity (user_id, activity_id) ON DELETE CASCADE;
ALTER TABLE activity_route_point ADD CONSTRAINT activity_route_point_activity_id_fkey
    FOREIGN KEY (user_id, activity_id) REFERENCES activity (user_id, activity_id) ON DELETE CASCADE;
ALTER TABLE strength_workout_step ADD CONSTRAINT strength_workout_step_activity_id_fkey
    FOREIGN KEY (user_id, activity_id) REFERENCES activity (user_id, activity_id) ON DELETE CASCADE;
ALTER TABLE strength_set ADD CONSTRAINT strength_set_activity_id_fkey
    FOREIGN KEY (user_id, activity_id) REFERENCES activity (user_id, activity_id) ON DELETE CASCADE;
-- Only the tag column is cleared when the activity goes: a plain SET NULL would also null user_id (NOT NULL).
ALTER TABLE body_log ADD CONSTRAINT body_log_rating_tag_activity_id_fkey
    FOREIGN KEY (user_id, rating_tag_activity_id) REFERENCES activity (user_id, activity_id) ON DELETE SET NULL (rating_tag_activity_id);
ALTER TABLE body_log ADD CONSTRAINT body_log_answer_tag_activity_id_fkey
    FOREIGN KEY (user_id, answer_tag_activity_id) REFERENCES activity (user_id, activity_id) ON DELETE SET NULL (answer_tag_activity_id);
ALTER TABLE body_battery_sample ADD CONSTRAINT body_battery_sample_calendar_date_fkey
    FOREIGN KEY (user_id, calendar_date) REFERENCES body_battery (user_id, calendar_date) ON DELETE CASCADE;
ALTER TABLE body_battery_event ADD CONSTRAINT body_battery_event_calendar_date_fkey
    FOREIGN KEY (user_id, calendar_date) REFERENCES body_battery (user_id, calendar_date) ON DELETE CASCADE;

-- Indexes lead with user_id (every query runs for one user).
DROP INDEX activity_start_time_idx;
CREATE INDEX activity_start_time_idx ON activity (user_id, start_time DESC);
DROP INDEX activity_pending_idx;
CREATE INDEX activity_pending_idx ON activity (user_id, start_time DESC)
    WHERE detail_status = 'PENDING' OR file_status = 'PENDING';
DROP INDEX sync_run_started_at_idx;
CREATE INDEX sync_run_started_at_idx ON sync_run (user_id, started_at DESC);
DROP INDEX body_log_part_idx;
CREATE INDEX body_log_part_idx ON body_log (user_id, part, calendar_date);

-- ---------------------------------------------------------------- the app role (U3)

-- Roles are cluster-wide: another database of the same cluster (tests) may have created it already, maybe right now.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'garmincoach_app') THEN
        BEGIN
            CREATE ROLE garmincoach_app NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
        EXCEPTION WHEN duplicate_object OR unique_violation THEN
            NULL;
        END;
    END IF;
    -- The migrating (and connecting) user must be able to SET ROLE to it; a superuser already can.
    IF NOT pg_has_role(current_user, 'garmincoach_app', 'MEMBER') THEN
        EXECUTE format('GRANT garmincoach_app TO %I', current_user);
    END IF;
END $$;

GRANT USAGE ON SCHEMA public TO garmincoach_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO garmincoach_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO garmincoach_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO garmincoach_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO garmincoach_app;
