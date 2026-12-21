-- Pain-aware coach seed (ADR 0016 §8) for the SYNTHETIC stub database ONLY. Run AFTER body-log-seed.sql:
--   docker compose -p <project> exec -T postgres-stub psql -v zone=UTC -U garmincoach -d garmincoach < tools/stub/coach-seed.sql
-- It adds three parts the main seed does not touch (T = today in `zone`):
--   hamstring-inner-right  STIFF MILD on T-1 and T                         -> STRETCH
--   middle-trapezius-left  STIFF MILD T-18..T-16, GONE T-16; STIFF MILD T-1 -> STRETCH, recurring (2 episodes in 42 d)
--   knee-left              PAIN MILD on T-1                                 -> GENTLE, physio (joint part); by P9 it holds
--                          the Romanian deadlift and goblet squat (PAIN before SORE)
-- The main seed already gives lower-back SORE MODERATE (H2: STRETCH) and gastrocnemius-right STIFF (T4). The REST case (PAIN BAD) is covered by backend tests and fixtures only.
-- The live stub does NOT reproduce suggestions.json's spot set or order: the main seed also opens gastrocnemius-left
-- (H1) and gastrocnemius-right (H8, STIFF), and lower back is last rated on T-1. Compare screens by mode, not order.
-- Re-runnable: removes USER rows of the three parts first.
\set ON_ERROR_STOP on
\if :{?zone}
\else
  \set zone UTC
\endif

BEGIN;

-- ADR 0019 U12, U19.2: the stub stack runs as its only user, the owner (the lowest user id). Every write below names that
-- user_id: there is no column default to fall back on.
CREATE TEMP TABLE coach_owner ON COMMIT DROP AS SELECT min(id) AS user_id FROM app_user;

DO $guard$
BEGIN
    IF (SELECT user_id FROM coach_owner) IS NULL THEN
        RAISE EXCEPTION 'refusing to seed: no user yet; start the stub backend first (it creates the owner)';
    END IF;
    IF (SELECT count(*) FROM app_user) > 1 THEN
        RAISE EXCEPTION 'refusing to seed: more than one user; the stub stack runs as the owner only (ADR 0019 U12)';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM activity) THEN
        RAISE EXCEPTION 'refusing to seed: table activity is empty; run the stub sync first';
    END IF;
    IF EXISTS (SELECT 1 FROM activity WHERE activity_id < 99000000000) THEN
        RAISE EXCEPTION 'refusing to seed: this database holds non-stub activities (stub ids start at 99000000000). Use the postgres-stub database only';
    END IF;
END
$guard$;

CREATE TEMP TABLE coach_today ON COMMIT DROP AS SELECT (now() AT TIME ZONE :'zone')::date AS today;

DELETE FROM body_log
WHERE user_id = (SELECT user_id FROM coach_owner)
  AND source = 'USER' AND part IN ('hamstring-inner-right', 'middle-trapezius-left', 'knee-left');

INSERT INTO body_log (user_id, calendar_date, part, kind, severity, answer, source, created_at, updated_at)
SELECT (SELECT user_id FROM coach_owner), d, part, kind, severity, answer, 'USER',
       (d + time '08:00') AT TIME ZONE :'zone', (d + time '08:00') AT TIME ZONE :'zone'
FROM (
    SELECT today - 1 AS d, 'hamstring-inner-right' AS part, 'STIFF' AS kind, 'MILD' AS severity, NULL::text AS answer FROM coach_today
    UNION ALL SELECT today,      'hamstring-inner-right', 'STIFF', 'MILD', NULL   FROM coach_today
    UNION ALL SELECT today - 18, 'middle-trapezius-left', 'STIFF', 'MILD', NULL   FROM coach_today
    UNION ALL SELECT today - 17, 'middle-trapezius-left', NULL,    NULL,   'SAME' FROM coach_today
    UNION ALL SELECT today - 16, 'middle-trapezius-left', NULL,    NULL,   'GONE' FROM coach_today
    UNION ALL SELECT today - 1,  'middle-trapezius-left', 'STIFF', 'MILD', NULL   FROM coach_today
    UNION ALL SELECT today - 1,  'knee-left',             'PAIN',  'MILD', NULL   FROM coach_today
) r
ON CONFLICT (user_id, calendar_date, part) DO UPDATE SET
    kind = EXCLUDED.kind, severity = EXCLUDED.severity, answer = EXCLUDED.answer,
    source = EXCLUDED.source, created_at = EXCLUDED.created_at, updated_at = EXCLUDED.updated_at;

COMMIT;
