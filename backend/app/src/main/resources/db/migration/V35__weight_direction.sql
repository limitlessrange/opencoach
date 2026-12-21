-- ADR 0022 F23 (persona backlog B7, design D77): lose, maintain or gain.
-- coach_profile.weight_direction says what the person wants the weight to do; weight_pace_kg_per_week stays a magnitude.
-- NULL = not chosen (computed as maintain: no deficit, no surplus). Every existing row keeps its target exactly: LOSE with its
-- stored pace, or HOLD when the pace is 0 (the old formula is the LOSE/HOLD formula). New rows start not chosen, so the pace
-- default moves from 0.5 to 0 (a row created by a language save no longer assumes a deficit).
-- food_target_day keeps what the day was computed with, so an earlier day shows what the person was shown then.
-- No new table: both tables keep their row-level-security policies and grants (a column added to a table keeps both).

ALTER TABLE coach_profile
    ADD COLUMN weight_direction text
        CONSTRAINT coach_profile_direction_check CHECK (weight_direction IN ('LOSE', 'HOLD', 'GAIN'));

UPDATE coach_profile
SET weight_direction = CASE WHEN weight_pace_kg_per_week = 0 THEN 'HOLD' ELSE 'LOSE' END;

ALTER TABLE coach_profile ALTER COLUMN weight_pace_kg_per_week SET DEFAULT 0;

-- The pairs of the ADR: LOSE 0.25 / 0.5 / 0.75, HOLD 0, GAIN 0.25 / 0.5, not chosen (NULL) 0. A CASE, not AND/OR: with a NULL
-- direction a boolean chain is NULL, and a CHECK accepts NULL.
ALTER TABLE coach_profile
    ADD CONSTRAINT coach_profile_direction_pace_check CHECK (
        CASE weight_direction
            WHEN 'LOSE' THEN weight_pace_kg_per_week IN (0.25, 0.5, 0.75)
            WHEN 'GAIN' THEN weight_pace_kg_per_week IN (0.25, 0.5)
            ELSE weight_pace_kg_per_week = 0
        END
    );

ALTER TABLE food_target_day
    ADD COLUMN direction         text CONSTRAINT food_target_day_direction_check CHECK (direction IN ('LOSE', 'HOLD', 'GAIN')),
    ADD COLUMN pace_kg_per_week  numeric(3, 2),
    ADD COLUMN surplus_kcal      integer,
    ADD COLUMN pace_cap          text CONSTRAINT food_target_day_pace_cap_check CHECK (pace_cap IN ('WEIGHT', 'KCAL'));

-- Days computed before this migration had a deficit or none: LOSE with the person's pace (0.5 when there is no profile row), or HOLD.
UPDATE food_target_day t
-- A day with a target but deficit 0 was a LOSE day whose goal was reached (the old formula zeroed the deficit): it stays LOSE and keeps
-- reading as goal reached. Only a pace of 0 (the person was holding) makes it HOLD.
SET direction = CASE
        WHEN t.deficit_kcal > 0 THEN 'LOSE'
        WHEN t.target_kcal IS NOT NULL
            AND COALESCE((SELECT p.weight_pace_kg_per_week FROM coach_profile p WHERE p.user_id = t.user_id), 0.5) > 0 THEN 'LOSE'
        ELSE 'HOLD'
    END,
    pace_kg_per_week = CASE
        WHEN t.deficit_kcal > 0 THEN COALESCE(
            (SELECT p.weight_pace_kg_per_week FROM coach_profile p WHERE p.user_id = t.user_id AND p.weight_pace_kg_per_week > 0), 0.5)
        WHEN t.target_kcal IS NOT NULL THEN COALESCE((SELECT p.weight_pace_kg_per_week FROM coach_profile p WHERE p.user_id = t.user_id), 0.5)
        ELSE 0
    END,
    surplus_kcal = 0
WHERE t.deficit_kcal IS NOT NULL;
