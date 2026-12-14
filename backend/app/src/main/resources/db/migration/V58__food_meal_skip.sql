-- ADR 0022 F35: "Niet gegeten". One row = one planned or fixed meal the person did not eat on one date. No foreign key to the
-- plan meal: a replaced plan gives new ids, so its old rows no longer match and are harmless (the user cascade removes all).
-- Same shape as V21: user_id -> app_user ON DELETE CASCADE, the user_isolation row-level-security policy, explicit grants.
CREATE TABLE food_meal_skip (
    user_id         bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    calendar_date   date        NOT NULL,
    planned_meal_id bigint,
    fixed_meal_id   text,
    created_at      timestamptz NOT NULL,
    CONSTRAINT food_meal_skip_one_ref CHECK (num_nonnulls(planned_meal_id, fixed_meal_id) = 1)
);
CREATE UNIQUE INDEX food_meal_skip_planned_idx ON food_meal_skip (user_id, calendar_date, planned_meal_id) WHERE planned_meal_id IS NOT NULL;
CREATE UNIQUE INDEX food_meal_skip_fixed_idx ON food_meal_skip (user_id, calendar_date, fixed_meal_id) WHERE fixed_meal_id IS NOT NULL;

ALTER TABLE food_meal_skip ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON food_meal_skip
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

GRANT SELECT, INSERT, UPDATE, DELETE ON food_meal_skip TO garmincoach_app;
