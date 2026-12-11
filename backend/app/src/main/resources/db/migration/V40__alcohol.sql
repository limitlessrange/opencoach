-- ADR 0022 F27 (persona backlog B15): alcohol is its own nutrient, so a beer keeps its carbs. food_entry.alcohol_g is the grams of
-- alcohol of exactly that entry (NULL = none known, counted as 0 in the energy balance 4/4/9/7). food_product.alcohol_per_100 is the
-- grams per 100 g or ml: Open Food Facts gives nutriments.alcohol_100g in % vol, so grams = % vol x 0.789 (ethanol g/ml), rounded to 0.1.
-- No new table: both tables keep their row-level-security policies and grants (a column added to a table keeps both). The jsonb
-- columns (food_entry.portion_nutrition, coach_profile.fixed_meals) gain an optional alcoholG key without a migration (absent = null).
ALTER TABLE food_entry ADD COLUMN alcohol_g numeric NULL CHECK (alcohol_g IS NULL OR alcohol_g >= 0);

ALTER TABLE food_product ADD COLUMN alcohol_per_100 numeric NULL;

-- The cached products: only a JSON number 0 < v <= 100 counts; a string, 0, a larger value or a missing one stays NULL (the 30-day
-- refresh reads it from OFF again). Existing entries keep alcohol_g NULL.
UPDATE food_product
SET alcohol_per_100 = round((raw -> 'nutriments' ->> 'alcohol_100g')::numeric * 0.789, 1)
WHERE CASE -- a CASE, not AND: SQL does not promise that the type test runs before the cast of a string
          WHEN jsonb_typeof(raw -> 'nutriments' -> 'alcohol_100g') = 'number'
              THEN (raw -> 'nutriments' ->> 'alcohol_100g')::numeric > 0 AND (raw -> 'nutriments' ->> 'alcohol_100g')::numeric <= 100
          ELSE false
      END;
