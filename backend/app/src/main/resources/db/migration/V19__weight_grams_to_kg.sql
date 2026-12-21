-- Repair for spec deviation D8: the first real weight sync stored Garmin's weight in GRAMS (93209...99779) in
-- weight_entry.weight_kg, because the official spec says kilograms. The adapter now converts; this fixes the rows
-- already written. No human weighs more than 500 kg, so a value above it is grams: idempotent, kg rows are untouched.
-- muscle_mass stays as reported (unit unverified). The raw jsonb keeps Garmin's untouched value.
UPDATE weight_entry SET weight_kg = weight_kg / 1000 WHERE weight_kg > 500;
