-- ADR 0022 F15: fixed meals, a meal the person eats the same way on set weekdays. Kept on the coach profile as a JSON list
-- [{id, slot, name, weekdays, items}] (validated in core: at most 10 meals, one per slot and weekday), and an entry that was
-- logged from one remembers its id. Both tables keep their row-level-security policies and R14 grants (afterMigrate.sql
-- re-applies the grants on every start).

ALTER TABLE coach_profile ADD COLUMN fixed_meals jsonb NOT NULL DEFAULT '[]';
ALTER TABLE food_entry ADD COLUMN fixed_meal_id text NULL;

GRANT SELECT, INSERT, UPDATE, DELETE ON coach_profile TO garmincoach_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON food_entry TO garmincoach_app;
