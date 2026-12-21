-- ADR 0030: natural portions (plakjes, stuks, boterhammen). An entry may count a portion ("4 plakjes"): portion_name is a word
-- of the fixed list (validated in core) and portion_count how many. amount and unit keep the grams or ml (= count x grams of one
-- portion, computed by the server) so every existing reader keeps working. Both or neither.
-- portion_nutrition is the nutrition of ONE portion as {kcal, proteinG, carbsG, fatG}, unrounded: a count edit multiplies from it and
-- rounds only the result, so 3 -> 7 -> 3 plakjes does not drift. Only an entry with a portion has it.
ALTER TABLE food_entry
    ADD COLUMN portion_name      text    NULL,
    ADD COLUMN portion_count     numeric NULL,
    ADD COLUMN portion_nutrition jsonb   NULL,
    ADD CONSTRAINT food_entry_portion_both CHECK ((portion_name IS NULL) = (portion_count IS NULL)),
    ADD CONSTRAINT food_entry_portion_count_bounds CHECK (portion_count IS NULL OR (portion_count > 0 AND portion_count <= 100)),
    ADD CONSTRAINT food_entry_portion_nutrition_needs_portion CHECK (portion_nutrition IS NULL OR portion_name IS NOT NULL);

-- The person's own memory of what one portion of a food weighs or holds ("kalkoenfilet, plakje = 10 g"): the last confirmed size per
-- (food, portion), in grams or ml (unit). A row whose unit differs from the food's is not used. food_key is the Open Food Facts product
-- code when known, else the normalised item name. Same shape as the other user tables: user_id first, ON DELETE CASCADE,
-- user_isolation RLS, no default on user_id. The cap is the widest limit of core's PortionBounds (bord, portie: 1000).
CREATE TABLE food_portion_memory (
    user_id      bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    food_key     text        NOT NULL,
    portion_name text        NOT NULL,
    size         numeric     NOT NULL CHECK (size > 0 AND size <= 1000),
    unit         text        NOT NULL CHECK (unit IN ('g', 'ml')),
    updated_at   timestamptz NOT NULL,
    PRIMARY KEY (user_id, food_key, portion_name)
);

ALTER TABLE food_portion_memory ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON food_portion_memory
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON food_entry, food_portion_memory TO garmincoach_app;
