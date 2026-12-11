-- ADR 0015 section 2: per-set strength data and the Garmin workout decoded from the stored FIT files, the user's
-- rep-range settings and the state of advice. The FIT bytes stay in activity_file (raw), so everything is re-decodable.

ALTER TABLE activity ADD COLUMN strength_status text NOT NULL DEFAULT 'PENDING'
    CHECK (strength_status IN ('PENDING', 'DONE', 'NONE', 'FAILED'));
UPDATE activity SET strength_status = 'NONE' WHERE file_status IN ('UNAVAILABLE', 'FAILED');

CREATE TABLE strength_workout_step (
  activity_id bigint NOT NULL REFERENCES activity (activity_id) ON DELETE CASCADE,
  step_index integer NOT NULL, workout_name text, duration_type text, target_reps integer,
  category text, exercise_name text, weight_kg numeric(6,2), rounds integer NOT NULL DEFAULT 1,
  PRIMARY KEY (activity_id, step_index));

CREATE TABLE strength_set (
  activity_id bigint NOT NULL REFERENCES activity (activity_id) ON DELETE CASCADE,
  seq integer NOT NULL, start_time timestamptz, category text, exercise_name text,
  reps integer, weight_kg numeric(6,2), duration_seconds real, step_index integer,
  PRIMARY KEY (activity_id, seq));

CREATE TABLE strength_exercise_setting (
  exercise_key text PRIMARY KEY, rep_low smallint NOT NULL, rep_high smallint NOT NULL,
  sets smallint NOT NULL, step_kg numeric(4,2) NOT NULL, updated_at timestamptz NOT NULL);

CREATE TABLE strength_advice_state (
  advice_id text PRIMARY KEY, state text NOT NULL CHECK (state IN ('DONE', 'DISMISSED')),
  decided_at timestamptz NOT NULL);
