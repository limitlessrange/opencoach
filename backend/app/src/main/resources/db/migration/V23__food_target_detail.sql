-- ADR 0022 sections 2, 3 and 7 (task F3): what a day's target consisted of, so that an earlier day shows exactly what the
-- user was shown then (the `target` object of GET /api/food) and the history can name the expenditure behind it.
-- V22 holds E_g, the smoothed E_a, the target and the source; the final expenditure E, the deficit, the training
-- adjustment, the floor flag and the protein target were not stored. Rows stay under the V22 row-level-security policy
-- and grants (a column added to a table keeps both). Existing rows (none are written before F3) get NULL / false.

ALTER TABLE food_target_day
    ADD COLUMN expenditure_kcal      numeric,
    ADD COLUMN protein_target_g      integer,
    ADD COLUMN deficit_kcal          numeric,
    ADD COLUMN training_adjust_kcal  integer,
    ADD COLUMN floor_applied         boolean NOT NULL DEFAULT false;
