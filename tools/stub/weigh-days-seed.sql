-- Weigh-day seed (N9, ADR 0022 F25 / design D80) for the SYNTHETIC stub database ONLY, so the stub stack shows the Week weigh lines
-- (planned "Wegen · 's ochtends" and done "Wegen · ✓ gewogen"):
--
--   docker compose exec -T postgres-stub psql -v zone=UTC -U garmincoach -d garmincoach < tools/stub/weigh-days-seed.sql
--
-- Run it AFTER the stub sync (the weigh-ins come from the stub's Garmin weight generator: about one day in eight has none, some
-- days two). `zone` is the backend's garmincoach.sync.zone (default UTC). Re-runnable: it only sets coach_profile.weigh_days
-- (the other profile columns stay as they are; a missing profile row is created with the column defaults), so a re-run on a later
-- day converges on the same shape relative to that day. T = today in `zone`. The weigh days are the ISO weekdays of:
--   W1  the two newest dates of T-6..T that have a weigh-in     -> Week shows "gewogen" on them
--   W2  the newest date of T-6..T-1 WITHOUT a weigh-in, if any   -> Week shows the plan, past and not done
--   W3  T+2                                                      -> Week shows the plan on a coming day
-- (weekdays repeat, so a day can be both: the set has 2 to 4 weekdays, never empty.)
\set ON_ERROR_STOP on
\if :{?zone}
\else
  \set zone UTC
\endif

BEGIN;

-- ADR 0019: the seeded rows are the owner's (the lowest user id), via the user_id column default.
SELECT set_config('garmincoach.user_id', coalesce((SELECT min(id)::text FROM app_user), ''), true);

DO $guard$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM activity) THEN
        RAISE EXCEPTION 'refusing to seed: table activity is empty; run the stub sync first';
    END IF;
    IF EXISTS (SELECT 1 FROM activity WHERE activity_id < 99000000000) THEN
        RAISE EXCEPTION 'refusing to seed: this database holds non-stub activities (stub ids start at 99000000000). Use the postgres-stub database only';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM weight_entry) THEN
        RAISE EXCEPTION 'refusing to seed: no weigh-ins; run the stub sync first';
    END IF;
END
$guard$;

CREATE TEMP TABLE weigh_today ON COMMIT DROP AS SELECT (now() AT TIME ZONE :'zone')::date AS today;

CREATE TEMP TABLE weigh_week ON COMMIT DROP AS
SELECT w.today - g AS d,
       EXISTS (SELECT 1 FROM weight_entry e WHERE e.calendar_date = w.today - g) AS weighed
FROM weigh_today w, generate_series(0, 6) AS g;

CREATE TEMP TABLE weigh_pick ON COMMIT DROP AS
SELECT d FROM (SELECT d FROM weigh_week WHERE weighed ORDER BY d DESC LIMIT 2) done
UNION ALL
SELECT d FROM (SELECT k.d FROM weigh_week k, weigh_today w WHERE NOT k.weighed AND k.d < w.today ORDER BY k.d DESC LIMIT 1) missed
UNION ALL
SELECT today + 2 FROM weigh_today;

INSERT INTO coach_profile (user_id, weigh_days, updated_at)
SELECT (SELECT min(id) FROM app_user),
       ARRAY(SELECT DISTINCT extract(isodow FROM d)::smallint FROM weigh_pick ORDER BY 1),
       now()
WHERE EXISTS (SELECT 1 FROM app_user)
ON CONFLICT (user_id) DO UPDATE SET weigh_days = EXCLUDED.weigh_days, updated_at = EXCLUDED.updated_at;

COMMIT;
