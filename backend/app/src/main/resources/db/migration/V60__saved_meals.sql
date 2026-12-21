-- ADR 0022 F36 (GitHub issue 10): "Mijn maaltijden", a meal you save once and log again on any day. A saved meal is a name and 1 to 30
-- items per user, with no meal of the day and no weekday; it holds a COPY of what was logged, so no foreign key points from or to food_entry:
-- changing or deleting a saved meal never changes a logged entry, and logging one inserts new entries.
--
-- Same shape as V41 (ADR 0019): user_id first, ON DELETE CASCADE, user_isolation row-level security, NO default on user_id (U19), primary
-- keys (user_id, id) so that the item's foreign keys name the user too. The name is unique per user, case-insensitive (the unique index is the
-- last word when two saves of one name meet). The limits of 100 meals and 30 items are core's (SavedMeals); the table only holds the shape.
CREATE TABLE food_saved_meal (
    user_id      bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    id           bigint      GENERATED ALWAYS AS IDENTITY,
    name         text        NOT NULL CHECK (char_length(name) BETWEEN 1 AND 120),
    created_at   timestamptz NOT NULL,
    updated_at   timestamptz NOT NULL,
    last_used_at timestamptz NOT NULL,
    PRIMARY KEY (user_id, id)
);

CREATE UNIQUE INDEX food_saved_meal_name_idx ON food_saved_meal (user_id, lower(name));

-- The columns of food_entry an item keeps (same types and checks as V21, V33, V40, V41, V56, V57). The source is one of the five a saved meal
-- can hold: a PLANNED entry is saved as MEALIE or ESTIMATE and a GARMIN entry cannot be saved at all. kcal is always known.
CREATE TABLE food_saved_meal_item (
    user_id           bigint  NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    id                bigint  GENERATED ALWAYS AS IDENTITY,
    meal_id           bigint  NOT NULL,
    position          integer NOT NULL CHECK (position >= 0),
    source            text    NOT NULL CHECK (source IN ('OFF', 'MEALIE', 'ESTIMATE', 'QUICK', 'OWN')),
    name              text    NOT NULL CHECK (char_length(name) <= 120),
    amount            numeric NOT NULL CHECK (amount > 0),
    unit              text    NOT NULL CHECK (unit IN ('g', 'ml', 'serving')),
    kcal              numeric NOT NULL CHECK (kcal >= 0),
    protein_g         numeric NULL,
    carbs_g           numeric NULL,
    fat_g             numeric NULL,
    alcohol_g         numeric NULL CHECK (alcohol_g IS NULL OR alcohol_g >= 0),
    product_code      text    NULL,
    recipe_id         text    NULL,
    portion_name      text    NULL,
    portion_count     numeric NULL,
    portion_nutrition jsonb   NULL,
    own_product_id    bigint  NULL,
    own_snapshot      jsonb   NULL,
    micros            jsonb   NULL CONSTRAINT food_saved_meal_item_micros_object CHECK (micros IS NULL OR jsonb_typeof(micros) = 'object'),
    nova_group        smallint NULL CONSTRAINT food_saved_meal_item_nova_group_range CHECK (nova_group BETWEEN 1 AND 4),
    nova_source       text    NULL CONSTRAINT food_saved_meal_item_nova_source_known CHECK (nova_source IN ('OFF', 'ESTIMATE', 'USER')),
    PRIMARY KEY (user_id, id),
    CONSTRAINT food_saved_meal_item_meal_fk FOREIGN KEY (user_id, meal_id) REFERENCES food_saved_meal (user_id, id) ON DELETE CASCADE,
    -- As V41: deleting the own product only clears the link (the column list: user_id is NOT NULL and must stay).
    CONSTRAINT food_saved_meal_item_own_product_fk FOREIGN KEY (user_id, own_product_id) REFERENCES food_own_product (user_id, id) ON DELETE SET NULL (own_product_id),
    CONSTRAINT food_saved_meal_item_own_snapshot CHECK (source <> 'OWN' OR own_snapshot IS NOT NULL),
    CONSTRAINT food_saved_meal_item_portion_both CHECK ((portion_name IS NULL) = (portion_count IS NULL)),
    CONSTRAINT food_saved_meal_item_portion_count_bounds CHECK (portion_count IS NULL OR (portion_count > 0 AND portion_count <= 100)),
    CONSTRAINT food_saved_meal_item_portion_nutrition_needs_portion CHECK (portion_nutrition IS NULL OR portion_name IS NOT NULL),
    CONSTRAINT food_saved_meal_item_nova_pair CHECK ((nova_group IS NULL) = (nova_source IS NULL)),
    -- The order of the items; checked at commit so that a reorder by several UPDATEs in one transaction cannot trip over itself.
    CONSTRAINT food_saved_meal_item_position_key UNIQUE (user_id, meal_id, position) DEFERRABLE INITIALLY DEFERRED
);

ALTER TABLE food_saved_meal ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON food_saved_meal
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

ALTER TABLE food_saved_meal_item ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON food_saved_meal_item
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON food_saved_meal, food_saved_meal_item TO garmincoach_app;
