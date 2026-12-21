-- ADR 0032 (backlog B26): feedback sent from the app as a GitHub issue. This table is not a copy of the feedback: the TEXT IS NOT STORED (it lives in
-- the issue). A row exists for two things only: the per-user daily limit (5 per local day, counted over created_at) and the screenshot the person
-- chose to attach, kept here as a re-encoded JPEG without metadata (never sent to GitHub; the issue links to it, the admin reads it by sender id
-- and this row's random id, ADR 0019 U20). Rows are deleted after 30 days by a daily job, and with the user (cascade).
--
-- Same shape as the other user tables (ADR 0019): user_id first, ON DELETE CASCADE, user_isolation row-level security, NO default on user_id (U19).
-- issue_number stays NULL until GitHub answered 201; a row whose issue failed is deleted at once, a crash in between leaves a row that counts for
-- that day and is purged with the rest.
CREATE TABLE feedback (
    user_id      bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    id           uuid        NOT NULL,
    created_at   timestamptz NOT NULL,
    issue_number integer,
    screenshot   bytea,
    PRIMARY KEY (user_id, id)
);

CREATE INDEX feedback_user_created ON feedback (user_id, created_at);

ALTER TABLE feedback ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON feedback
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

-- ADR 0021 R14: rows only, no TRUNCATE or DDL (afterMigrate.sql re-applies the same grants on every start).
GRANT SELECT, INSERT, UPDATE, DELETE ON feedback TO garmincoach_app;
