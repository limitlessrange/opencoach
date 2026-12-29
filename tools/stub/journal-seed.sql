-- Journal seed for the SYNTHETIC stub database ONLY (ADR 0010 section 9, scenarios J1, J2, J3 and J5).
-- (J4, the open moments of yesterday, is produced by the stub's Garmin generator itself: garmin-stub Wellness.kt/Scenarios.kt.)
--
--   (psql >= 13: the script uses \if :{?zone})
--   psql -v zone=UTC -h 127.0.0.1 -p <stub db port> -U garmincoach -d garmincoach -f tools/stub/journal-seed.sql
--   (or, in the compose stack: docker compose exec -T postgres-stub psql -v zone=UTC -U garmincoach -d garmincoach < tools/stub/journal-seed.sql)
--
-- Run it AFTER the stub sync and AFTER tools/stub/body-log-seed.sql (J1 reads the lower-back rows of that seed's H3).
-- `zone` is the backend's garmincoach.sync.zone (default UTC). Re-runnable: it first removes every USER entry (not one
-- made by labelling a moment) of the three seeded items SPORTS_MASSAGE, ALCOHOL and SAUNA (also your own entries for
-- them), then inserts again, so a re-run on a later day converges on the same shape relative to that day.
-- It refuses to run unless EVERY activity is a stub activity (activity_id >= 99_000_000_000, see ActivityPlan.idOf) and
-- the body-log seed has run (lower-back answers BETTER/GONE exist).
--
-- Scenarios (T = today in `zone`):
--   J1  SPORTS_MASSAGE with part lower-back: yesterday (T-1, USER, 15:10) and on D-1 of every lower-back BETTER/GONE
--       answer of the body-log seed's H3 strength block (answers dated in [T-45, T-22], at least 5), so the lower-back
--       pattern JOURNAL:SPORTS_MASSAGE is OK and BETTER. The T-1 entry does not touch the open RELAXED moment of J4.
--   J2  ALCOHOL (20:30) on the last 9 Saturdays up to T-1 that have a stub run AND whose Sunday HRV is >= 2 ms under the
--       mean of the 7 days before it (S2: the Sunday after a Saturday run on the weekly rhythm has an HRV dip; Saturdays
--       in the stub's scenario weeks and basketball rounds have none), so the card is OK, CLEAR, WORSE next morning, and it
--       says that it may also be the day of the week. Nine: with six the chance bar (ADR 0008 amendment #337) is out of
--       reach. That takes about 110 days of synced history (the stub stack syncs 180). The oldest is well over 30 days
--       back, so the journal starts >= 30 days back and WITHOUT >= 5.
--   J3  SAUNA on 2 days (T-3, T-9): NOT_ENOUGH_DATA, "2 of 5".
--   J5  Nothing is logged for today (the smoke logs a massage with parts for today).

\set ON_ERROR_STOP on
\if :{?zone}
\else
  \set zone UTC
\endif

BEGIN;

-- ADR 0019 U12, U19.2: the stub stack runs as its only user, the owner (the lowest user id). Every write below names that
-- user_id: there is no column default to fall back on.
CREATE TEMP TABLE seed_owner ON COMMIT DROP AS SELECT min(id) AS user_id FROM app_user;

DO $guard$
BEGIN
    IF (SELECT user_id FROM seed_owner) IS NULL THEN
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
    IF NOT EXISTS (SELECT 1 FROM body_log WHERE part = 'lower-back' AND answer IN ('BETTER', 'GONE')) THEN
        RAISE EXCEPTION 'refusing to seed: no lower-back BETTER/GONE rows; run tools/stub/body-log-seed.sql first';
    END IF;
END
$guard$;

CREATE TEMP TABLE seed_today ON COMMIT DROP AS SELECT (now() AT TIME ZONE :'zone')::date AS today;

DELETE FROM journal_entry
WHERE user_id = (SELECT user_id FROM seed_owner) AND item IN ('SPORTS_MASSAGE', 'ALCOHOL', 'SAUNA') AND source = 'USER' AND moment_id IS NULL;

-- Rows: (date, item, time, parts)
CREATE TEMP TABLE seed_entries ON COMMIT DROP AS
-- J1: yesterday
SELECT today - 1 AS d, 'SPORTS_MASSAGE' AS item, time '15:10' AS t, ARRAY['lower-back']::text[] AS parts FROM seed_today
UNION ALL
-- J1: the day before each lower-back BETTER/GONE answer of H3 (strength block)
SELECT DISTINCT b.calendar_date - 1, 'SPORTS_MASSAGE', time '18:00', ARRAY['lower-back']::text[]
FROM body_log b, seed_today
WHERE b.part = 'lower-back' AND b.answer IN ('BETTER', 'GONE') AND b.calendar_date BETWEEN today - 45 AND today - 22
UNION ALL
-- J2: the last 9 Saturdays up to T-1 with a run followed by an HRV dip (the stub's S2)
SELECT sat.d, 'ALCOHOL', time '20:30', '{}'::text[] FROM (
    SELECT r.d
    FROM (
        SELECT DISTINCT start_time_local::date AS d
        FROM activity, seed_today
        WHERE type_key = 'running' AND extract(isodow FROM start_time_local) = 6 AND start_time_local::date <= today - 1
    ) r
    JOIN hrv sunday ON sunday.calendar_date = r.d + 1
    WHERE sunday.last_night_avg <= (SELECT avg(h.last_night_avg) FROM hrv h WHERE h.calendar_date BETWEEN r.d - 6 AND r.d) - 2
    ORDER BY r.d DESC LIMIT 9
) sat
UNION ALL
-- J3: two sauna days
SELECT today - 3, 'SAUNA', NULL, '{}'::text[] FROM seed_today
UNION ALL
SELECT today - 9, 'SAUNA', NULL, '{}'::text[] FROM seed_today;

INSERT INTO journal_entry (user_id, calendar_date, item, time_local, parts, source, moment_id, created_at, updated_at)
SELECT (SELECT user_id FROM seed_owner), d, item, t, parts, 'USER', NULL,
       (d + coalesce(t, time '12:00') + interval '30 minutes') AT TIME ZONE :'zone',
       (d + coalesce(t, time '12:00') + interval '30 minutes') AT TIME ZONE :'zone'
FROM seed_entries
ON CONFLICT (user_id, calendar_date, item) DO UPDATE SET
    time_local = EXCLUDED.time_local, parts = EXCLUDED.parts, source = EXCLUDED.source, moment_id = EXCLUDED.moment_id,
    created_at = EXCLUDED.created_at, updated_at = EXCLUDED.updated_at;

COMMIT;
