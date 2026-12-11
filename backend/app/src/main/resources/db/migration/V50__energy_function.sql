-- ADR 0034 section 9 (batch E2): Energie as the fourth function switch, its consent, medication answer and threshold, and the per-user display settings.
-- user_functions gets the Energie switch (off for everyone, existing users included: health consent is explicit, so no backfill and no EXISTING all-on).
-- energy_settings: the consent (version + moment, both set or both null), the medication answer (null = not answered, treated as no) and the low-energy
-- threshold. No row = no consent and the defaults. user_display: "Grote letters en veel contrast" and the start screen; it is NOT health data and is kept
-- by "Wis mijn energiegegevens" (a start screen ENERGY is reset to TODAY by the wipe). No row = the defaults.
--
-- Same shape as the other user tables (ADR 0019): user_id first, ON DELETE CASCADE, user_isolation row-level security, NO default on user_id (U19).
ALTER TABLE user_functions
    ADD COLUMN energy_on     boolean NOT NULL DEFAULT false,
    ADD COLUMN energy_chosen boolean NOT NULL DEFAULT false;

CREATE TABLE energy_settings (
    user_id               bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE PRIMARY KEY,
    consent_version       text,
    consent_at            timestamptz,
    heart_rate_medication boolean,
    threshold             smallint    NOT NULL DEFAULT 25 CHECK (threshold BETWEEN 5 AND 60 AND threshold % 5 = 0),
    updated_at            timestamptz NOT NULL,
    CHECK ((consent_version IS NULL) = (consent_at IS NULL))
);

CREATE TABLE user_display (
    user_id      bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE PRIMARY KEY,
    large_text   boolean     NOT NULL DEFAULT false,
    start_screen text        NOT NULL DEFAULT 'TODAY' CHECK (start_screen IN ('TODAY', 'ENERGY')),
    updated_at   timestamptz NOT NULL
);

ALTER TABLE energy_settings ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON energy_settings
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

ALTER TABLE user_display ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON user_display
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON energy_settings TO garmincoach_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON user_display TO garmincoach_app;
