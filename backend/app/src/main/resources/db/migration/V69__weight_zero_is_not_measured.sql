-- ADR 0048 R42 (issue #303): Garmin can send 0 for fat, muscle and water on a weigh-in that did not measure them. Stored as a measurement, the
-- charts began at 0 and said that the person's whole fat and muscle mass was gained since then. 0 becomes "not measured", as the adapter now reads
-- it. The weight itself and `raw` are untouched.
UPDATE weight_entry
SET body_fat_pct   = CASE WHEN body_fat_pct > 0 THEN body_fat_pct END,
    muscle_mass    = CASE WHEN muscle_mass > 0 THEN muscle_mass END,
    body_water_pct = CASE WHEN body_water_pct > 0 THEN body_water_pct END
WHERE body_fat_pct <= 0 OR muscle_mass <= 0 OR body_water_pct <= 0;
