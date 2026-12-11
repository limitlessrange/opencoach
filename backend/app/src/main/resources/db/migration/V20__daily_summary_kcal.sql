-- ADR 0022 sections 4 and 6 (task F1): Garmin's burned calories per day as parsed columns, for the expenditure estimate.
-- The daily summary endpoint (UserDailySummaryV2DTO) reports them under `calories`: burnedTotal, burnedActive and
-- burnedResting (the resting part is the basal metabolic rate). Old rows are backfilled from the stored raw JSON.
-- Every cast is guarded by jsonb_typeof = 'number', so a null or a string in raw never fails the migration.

ALTER TABLE daily_summary
    ADD COLUMN total_kcal  numeric,
    ADD COLUMN active_kcal numeric,
    ADD COLUMN bmr_kcal    numeric;

UPDATE daily_summary SET
    total_kcal = CASE WHEN jsonb_typeof(raw #> '{calories,burnedTotal}') = 'number'
        THEN (raw #>> '{calories,burnedTotal}')::numeric END,
    active_kcal = CASE WHEN jsonb_typeof(raw #> '{calories,burnedActive}') = 'number'
        THEN (raw #>> '{calories,burnedActive}')::numeric END,
    bmr_kcal = CASE WHEN jsonb_typeof(raw #> '{calories,burnedResting}') = 'number'
        THEN (raw #>> '{calories,burnedResting}')::numeric END;
