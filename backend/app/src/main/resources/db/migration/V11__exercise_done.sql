-- ADR 0016 section 3: the exercises the user marked done today, per body part. No library tables: the curated set is
-- read from the classpath at startup (immutable data). created_journal = this mark created that day's STRETCHING entry.
CREATE TABLE exercise_done (
  calendar_date date NOT NULL, exercise_id text NOT NULL, part text NOT NULL,
  created_journal boolean NOT NULL DEFAULT false,
  created_at timestamptz NOT NULL,
  PRIMARY KEY (calendar_date, exercise_id, part));
