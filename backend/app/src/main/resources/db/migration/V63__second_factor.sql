-- ADR 0049 section 3.1 (#47): a second step at login (TOTP) and its recovery codes.
-- Login tables like auth_session: NO row-level security, because the login reads them before there is a user and the admin's list reads all.
-- Neither is in the export (OwnTables: "login data"). A person without a row has no second step: nothing changes for them.
--
-- second_factor: one row per person. The secret is sealed with SecretCipher (ref 'second-factor'; the user id is in the authenticated data, so a
-- copied value does not open on another row). confirmed_at NULL = started, not on yet (valid 30 minutes from created_at); "on" means confirmed_at is
-- set. last_used_step is the last 30-second step that was accepted: a step that is not later than it is refused, so one code passes once.
CREATE TABLE second_factor (
    user_id           bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE PRIMARY KEY,
    secret_nonce      bytea       NOT NULL CHECK (octet_length(secret_nonce) = 12),
    secret_ciphertext bytea       NOT NULL,
    created_at        timestamptz NOT NULL,
    confirmed_at      timestamptz,
    last_used_step    bigint
);

-- recovery_code: ten per person, stored as SHA-256 hex (80 random bits need no bcrypt). used_at NULL = still good.
CREATE TABLE recovery_code (
    user_id     bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    code_sha256 text        NOT NULL CHECK (code_sha256 ~ '^[0-9a-f]{64}$'),
    used_at     timestamptz,
    PRIMARY KEY (user_id, code_sha256)
);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON second_factor TO garmincoach_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON recovery_code TO garmincoach_app;
