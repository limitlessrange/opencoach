-- ADR 0022 F28 (persona backlog B8): the person's own products per 100 g or 100 ml, and the OWN source of a food entry.
-- food_product stays Open Food Facts only (ODbL, ADR 0022 section 4): an own product never goes there, and is never filled from OFF.
--
-- food_own_product: same shape as the other user tables (ADR 0019): user_id first, ON DELETE CASCADE, user_isolation row-level
-- security, NO default on user_id (U19). id is per table (identity); the primary key is (user_id, id) so the entry's foreign key can name
-- the user too. A barcode is typed from the pack (6-14 digits, no check digit) and unique per user. The checks mirror the rules of core
-- (OwnProductService): kcal 0-900 per 100, the four macros null or 0-100; the energy balance 4/4/9/7 is core's, not a CHECK.
CREATE TABLE food_own_product (
    user_id         bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    id              bigint      GENERATED ALWAYS AS IDENTITY,
    name            text        NOT NULL CHECK (char_length(name) BETWEEN 1 AND 120),
    brand           text        NULL CHECK (brand IS NULL OR char_length(brand) <= 120),
    barcode         text        NULL CONSTRAINT food_own_product_barcode_check CHECK (barcode ~ '^[0-9]{6,14}$'),
    unit            text        NOT NULL CHECK (unit IN ('g', 'ml')),
    kcal_per_100    numeric     NOT NULL CHECK (kcal_per_100 >= 0 AND kcal_per_100 <= 900),
    protein_per_100 numeric     NULL CHECK (protein_per_100 IS NULL OR (protein_per_100 >= 0 AND protein_per_100 <= 100)),
    carbs_per_100   numeric     NULL CHECK (carbs_per_100 IS NULL OR (carbs_per_100 >= 0 AND carbs_per_100 <= 100)),
    fat_per_100     numeric     NULL CHECK (fat_per_100 IS NULL OR (fat_per_100 >= 0 AND fat_per_100 <= 100)),
    alcohol_per_100 numeric     NULL CHECK (alcohol_per_100 IS NULL OR (alcohol_per_100 >= 0 AND alcohol_per_100 <= 100)),
    created_at      timestamptz NOT NULL,
    updated_at      timestamptz NOT NULL,
    PRIMARY KEY (user_id, id)
);

CREATE UNIQUE INDEX food_own_product_barcode_idx ON food_own_product (user_id, barcode) WHERE barcode IS NOT NULL;

ALTER TABLE food_own_product ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON food_own_product
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON food_own_product TO garmincoach_app;

-- food_entry: the source CHECK gains OWN (the V21 inline CHECK, named by Postgres food_entry_source_check). own_product_id links an OWN
-- entry to its product; deleting the product only clears the link (ON DELETE SET NULL on that column alone: user_id is NOT NULL and
-- must stay; the column list needs Postgres 15 or later, the stack runs 18). own_snapshot is the product as it was when the entry was
-- made, {unit, brand, per100: {kcal, proteinG, carbsG, fatG, alcoholG}}: an OWN entry edits its amount from it, so it is required.
ALTER TABLE food_entry DROP CONSTRAINT food_entry_source_check;
ALTER TABLE food_entry
    ADD CONSTRAINT food_entry_source_check CHECK (source IN ('OFF', 'MEALIE', 'PLANNED', 'ESTIMATE', 'QUICK', 'GARMIN', 'OWN')),
    ADD COLUMN own_product_id bigint NULL,
    ADD COLUMN own_snapshot jsonb NULL,
    ADD CONSTRAINT food_entry_own_product_fk FOREIGN KEY (user_id, own_product_id) REFERENCES food_own_product (user_id, id) ON DELETE SET NULL (own_product_id),
    ADD CONSTRAINT food_entry_own_snapshot CHECK (source <> 'OWN' OR own_snapshot IS NOT NULL);
