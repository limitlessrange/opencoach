-- ADR 0022 F38 (GitHub issue 11): the person can say "everything is logged" for a day. `food_day.incomplete` (V22) says the opposite; the two
-- statements exclude each other, so a row never holds both. An existing row keeps what it was (complete = false, so no row breaks the check).
-- No new table: row-level security, the grants and the cascade of food_day (V22) cover the column.
ALTER TABLE food_day
    ADD COLUMN complete boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT food_day_statement_exclusive CHECK (NOT (complete AND incomplete));
