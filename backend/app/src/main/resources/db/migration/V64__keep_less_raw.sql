-- ADR 0046 section 2.2 (issue #40): the raw Garmin JSON is cleared after garmincoach.retention.raw-days (default 90) by a nightly job.
-- This migration clears nothing. It (1) gives the two sleep values that were still read from `raw` their own columns, filled from `raw`
-- here (`raw ->> 'x'`, exactly what the dashboard read until now: an absent key and a JSON null are NULL), and (2) drops NOT NULL from every
-- `raw` the job clears, because a cleared value is NULL, never `{}`. The heart-rate series (`daily_heart_rate.raw -> 'heartRateValues'`) needs no
-- column: its only reader looks at most 17 days back (ADR 0046 section 2.2). Product and recipe data (`food_product`, `mealie_recipe`) is not personal
-- and keeps its NOT NULL. `food_entry.raw` and `activity.detail_raw` are nullable already.
ALTER TABLE sleep ADD COLUMN score_feedback text;
ALTER TABLE sleep ADD COLUMN score_insight text;

UPDATE sleep SET score_feedback = raw ->> 'sleepScoreFeedback', score_insight = raw ->> 'sleepScoreInsight';

ALTER TABLE daily_summary      ALTER COLUMN raw DROP NOT NULL;
ALTER TABLE sleep              ALTER COLUMN raw DROP NOT NULL;
ALTER TABLE hrv                ALTER COLUMN raw DROP NOT NULL;
ALTER TABLE body_battery       ALTER COLUMN raw DROP NOT NULL;
ALTER TABLE stress             ALTER COLUMN raw DROP NOT NULL;
ALTER TABLE vo2_max            ALTER COLUMN raw DROP NOT NULL;
ALTER TABLE daily_heart_rate   ALTER COLUMN raw DROP NOT NULL;
ALTER TABLE fitness_age        ALTER COLUMN raw DROP NOT NULL;
ALTER TABLE heart_rate_zones   ALTER COLUMN raw DROP NOT NULL;
ALTER TABLE weight_entry       ALTER COLUMN raw DROP NOT NULL;
ALTER TABLE weight_goal        ALTER COLUMN raw DROP NOT NULL;
ALTER TABLE garmin_food_day    ALTER COLUMN raw DROP NOT NULL;
ALTER TABLE activity           ALTER COLUMN summary_raw DROP NOT NULL;
