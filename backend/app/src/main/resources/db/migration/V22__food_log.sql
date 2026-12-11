-- ADR 0022 sections 4, 6 and 7 (task F2): the rest of the food log schema (V21 holds food_entry and garmin_food_day).
-- User tables: user_id NOT NULL -> app_user ON DELETE CASCADE, keys that start with user_id, the user_isolation
-- row-level-security policy, no staging default on user_id, explicit grants (ADR 0021 R14). food_product is the one
-- global table: Open Food Facts data only, no user data, no RLS.

-- Open Food Facts products (cache, ADR 0022 section 4): never mixed with another source, never anything of a user. The
-- code is the barcode. A null per-100 value = OFF does not know it. fetched_at drives the 30-day refresh on use. raw is
-- the untouched product JSON as OFF returned it (ODbL data, kept as received).
CREATE TABLE food_product (
    code            text        NOT NULL PRIMARY KEY,
    name            text        NOT NULL,
    brand           text,
    kcal_per_100    numeric,
    protein_per_100 numeric,
    carbs_per_100   numeric,
    fat_per_100     numeric,
    serving_g       numeric,
    serving_label   text,
    unit            text        NOT NULL CHECK (unit IN ('g', 'ml')),
    fetched_at      timestamptz NOT NULL,
    raw             jsonb       NOT NULL
);

-- The user's own "I did not log everything this day" flag (section 3: such a day does not count when learning the expenditure).
CREATE TABLE food_day (
    user_id       bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    calendar_date date        NOT NULL,
    incomplete    boolean     NOT NULL DEFAULT false,
    updated_at    timestamptz NOT NULL,
    PRIMARY KEY (user_id, calendar_date)
);

-- Per day: the stored expenditure estimates (section 3: E_g, the smoothed E_a) and the target that was computed (section 2).
-- Created in F2, filled by F3.
CREATE TABLE food_target_day (
    user_id                  bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    calendar_date            date        NOT NULL,
    expenditure_garmin_kcal  numeric,
    expenditure_adaptive_kcal numeric,
    target_kcal              integer,
    source                   text        NOT NULL CHECK (source IN ('GARMIN', 'ADAPTIVE', 'NONE')),
    computed_at              timestamptz NOT NULL,
    PRIMARY KEY (user_id, calendar_date)
);

-- Mealie nutrition per serving (the V15 column holds the calories): numeric when Mealie holds a number, else NULL.
ALTER TABLE mealie_recipe
    ADD COLUMN protein_per_serving_g numeric,
    ADD COLUMN carbs_per_serving_g   numeric,
    ADD COLUMN fat_per_serving_g     numeric;

-- Pace of the weight goal in kg per week (section 2, S2): 0 holds the weight.
ALTER TABLE coach_profile
    ADD COLUMN weight_pace_kg_per_week numeric(3, 2) NOT NULL DEFAULT 0.5
        CONSTRAINT coach_profile_pace_check CHECK (weight_pace_kg_per_week IN (0, 0.25, 0.5, 0.75));

ALTER TABLE food_day ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON food_day
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

ALTER TABLE food_target_day ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON food_target_day
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON food_product, food_day, food_target_day TO garmincoach_app;
