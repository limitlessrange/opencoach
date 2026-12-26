-- ADR 0049 section 2.3 (#46): how long a person lets history and coach chats stay. One row per person, written only by the person's own PUT
-- /api/account/retention. NO row (and a null in a column) means "keep everything": nothing is backfilled and nothing is deleted without a choice.
-- history_months: 12, 24 or 60; chat_months: 3 or 12. The nightly job (OwnRetention) reads this row and is the only code that deletes stored
-- health data by itself; it skips a row whose updated_at is less than an hour old.
--
-- Same shape as the other user tables (ADR 0019): user_id first, ON DELETE CASCADE, user_isolation row-level security, NO default on user_id (U19).
CREATE TABLE data_retention (
    user_id        bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE PRIMARY KEY,
    history_months smallint    CHECK (history_months IN (12, 24, 60)),
    chat_months    smallint    CHECK (chat_months IN (3, 12)),
    updated_at     timestamptz NOT NULL
);

ALTER TABLE data_retention ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON data_retention
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON data_retention TO garmincoach_app;
