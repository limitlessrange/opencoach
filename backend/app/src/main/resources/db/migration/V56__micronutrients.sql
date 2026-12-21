-- ADR 0041 (vitamins and minerals): food_entry.micros holds the known fibre, vitamin and mineral values of exactly that entry as
-- {"vitaminC": 120, "salt": 0.2} (wire ids, known keys only). NULL = none known; an empty object is never written. Existing rows stay NULL.
-- One jsonb instead of 21 columns (ruling V4): the values are read and written together and summed in core, never filtered in SQL.
-- No new table: RLS and grants are unchanged (a column added to a table keeps both). food_product gets no column (ruling V5: its micros
-- are derived from `raw` on read); food_entry.portion_nutrition and coach_profile.fixed_meals items gain an optional `micros` key
-- without a migration (absent = none known).
ALTER TABLE food_entry ADD COLUMN micros jsonb NULL
    CONSTRAINT food_entry_micros_object CHECK (micros IS NULL OR jsonb_typeof(micros) = 'object');
