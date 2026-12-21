-- ADR 0037 C1: Garmin's bodyWater (a percentage) as a parsed column; raw keeps the untouched value.
ALTER TABLE weight_entry ADD COLUMN body_water_pct numeric;
UPDATE weight_entry SET body_water_pct = (raw->>'bodyWater')::numeric WHERE jsonb_typeof(raw->'bodyWater') = 'number';
