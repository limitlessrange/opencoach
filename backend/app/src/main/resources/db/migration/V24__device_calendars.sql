-- ADR 0023 section 6: a phone is a calendar source. A DEVICE row has no secret (no URL, nothing to seal) and carries the
-- random per-install id the app generates; ICS rows stay as they are. calendar_busy, RLS and grants are unchanged.
ALTER TABLE calendar_feed ADD COLUMN kind text NOT NULL DEFAULT 'ICS' CHECK (kind IN ('ICS', 'DEVICE'));
ALTER TABLE calendar_feed ADD COLUMN install_id uuid NULL;
ALTER TABLE calendar_feed ALTER COLUMN secret_ref DROP NOT NULL;
ALTER TABLE calendar_feed ADD CONSTRAINT calendar_feed_kind_secret CHECK ((kind = 'ICS') = (secret_ref IS NOT NULL));
CREATE UNIQUE INDEX calendar_feed_install_idx ON calendar_feed (user_id, install_id) WHERE install_id IS NOT NULL;

-- ADR 0023 R1: a removed device stays removed. DELETE of a DEVICE source remembers its install id; a later PUT with it
-- is refused (410), so a removal from the web or another device sticks. Rows only, RLS and grants as the other tables.
CREATE TABLE calendar_device_removed (
    user_id    bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    install_id uuid        NOT NULL,
    removed_at timestamptz NOT NULL,
    PRIMARY KEY (user_id, install_id)
);

ALTER TABLE calendar_device_removed ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON calendar_device_removed
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);

GRANT SELECT, INSERT, UPDATE, DELETE ON calendar_device_removed TO garmincoach_app;
