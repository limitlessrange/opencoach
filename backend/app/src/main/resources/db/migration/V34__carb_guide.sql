-- ADR 0022 F22 (persona backlog B5): the carb guide and fuelling around long sessions.
-- coach_profile.carb_guide is the person's own switch (off by default, ADR 0022 F22 / proposal B5 D5).
-- food_target_day keeps what the day's target was built from, so an earlier day shows what the person was shown then:
-- the training day class and its minutes and the long-day spread are stored always; the carb columns only when the guide
-- gave a number. No new table: both tables keep their row-level-security policies and grants (a column added to a table
-- keeps both). Existing rows get false / NULL.

ALTER TABLE coach_profile
    ADD COLUMN carb_guide boolean NOT NULL DEFAULT false;

ALTER TABLE food_target_day
    ADD COLUMN carb_target_g      integer,
    ADD COLUMN carb_g_per_kg      integer,
    ADD COLUMN carb_guide_g       integer,
    ADD COLUMN carb_capped        boolean,
    ADD COLUMN carb_ref_kg        text CHECK (carb_ref_kg IN ('GOAL', 'WEIGHT')),
    ADD COLUMN carb_day_class     text CHECK (carb_day_class IN ('REST', 'LIGHT', 'MODERATE', 'HARD', 'LONG')),
    ADD COLUMN training_minutes   integer,
    ADD COLUMN long_spread_kcal   integer;
