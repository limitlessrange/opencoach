-- ADR 0046 section 2.3 and 2.4 (issue #41): a person chooses whether the server keeps their routes, and a stored route is cut 200 m at both ends.
-- `route_settings`: no row = routes off. Every person that exists now gets a row with `true`, so nobody loses a route they have (a new person starts
-- with none, and an opt-in in the app turns it on). `activity.route_status` also allows OFF (the decoder did not run, or the person turned routes off:
-- no points). `route_trimmed` says a stored route has been cut, so a nightly pass cuts it once only.
CREATE TABLE route_settings (
    user_id    bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE PRIMARY KEY,
    routes     boolean     NOT NULL,
    updated_at timestamptz NOT NULL
);

ALTER TABLE route_settings ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON route_settings
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);
GRANT SELECT, INSERT, UPDATE, DELETE ON route_settings TO garmincoach_app;

INSERT INTO route_settings (user_id, routes, updated_at) SELECT id, true, now() FROM app_user;

ALTER TABLE activity DROP CONSTRAINT activity_route_status_check;
ALTER TABLE activity ADD CONSTRAINT activity_route_status_check CHECK (route_status IN ('PENDING', 'DONE', 'NONE', 'FAILED', 'OFF'));

ALTER TABLE activity ADD COLUMN route_trimmed boolean NOT NULL DEFAULT false;
