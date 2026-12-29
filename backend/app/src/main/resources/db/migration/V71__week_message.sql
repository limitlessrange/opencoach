-- ADR 0051 step 2 (section 7): the Sunday message of "Hulp bij plannen", one row per person and week, written only by the job, and the moment the job
-- stopped sending proposals because three in a row were ignored (null = not paused).
ALTER TABLE user_functions ADD COLUMN planning_paused_at timestamptz;

CREATE TABLE week_message (
    user_id     bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    week_start  date        NOT NULL CHECK (extract(isodow FROM week_start) = 1),
    kind        text        NOT NULL CHECK (kind IN ('PROPOSAL', 'EMPTY', 'FIXED')),
    plan_id     bigint,
    made_at     timestamptz NOT NULL,
    tapped_at   timestamptz,
    PRIMARY KEY (user_id, week_start),
    FOREIGN KEY (user_id, plan_id) REFERENCES week_plan (user_id, id) ON DELETE CASCADE,
    CHECK ((kind = 'PROPOSAL') = (plan_id IS NOT NULL))
);
ALTER TABLE week_message ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON week_message
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);
GRANT SELECT, INSERT, UPDATE, DELETE ON week_message TO garmincoach_app;
