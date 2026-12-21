-- Body-log seed for the SYNTHETIC stub database ONLY (ADR 0009 section 9, scenarios H1-H4 and H7; ADR 0014 section 7, T1-T8).
--
--   (psql >= 13: the script uses \if :{?zone})
--   psql -v zone=UTC -v scenario=default -h 127.0.0.1 -p <stub db port> -U garmincoach -d garmincoach -f tools/stub/body-log-seed.sql
--   (or, in the compose stack: docker compose exec -T postgres-stub psql -v zone=UTC -v scenario=default -U garmincoach -d garmincoach < tools/stub/body-log-seed.sql)
--
-- Run it AFTER the stub sync has stored the activities (it joins `activity`; no ids are hard-coded). `zone` is the
-- backend's garmincoach.sync.zone (default UTC). Re-runnable: it first removes ALL USER rows of the three seeded parts
-- (also your own entries for them), then upserts. The day windows below are anchored to T with fixed bounds, so it is
-- valid on any later day as long as the stub history has not shifted by more than a few days since the stub sync;
-- otherwise recreate postgres-stub (stale activities of earlier syncs would stay in the table).
-- It refuses to run unless EVERY activity is a stub activity (activity_id >= 99_000_000_000, see ActivityPlan.idOf).
--
-- Mapping to the stub's activities (T = today in `zone`, see garmin-stub Days.kt / Scenarios.kt):
--   H1  gastrocnemius-left STIFF MILD rated T (onset), tagged with the stub's evening basketball of T-1 (always present),
--       so it attributes to basketball only and H4 stays n=2 on every weekday (T-1 may also hold a run: Mon, Sat).
--       Its earlier episodes are lapsed (> 14 days), so no follow-up is due.
--   H2  lower-back SORE MODERATE rated T-1 (onset). The auto onsetAfter is the activity of T-2: the stub always has the
--       late ride there (Scenarios.lateNightRide, cycling). The previous lower-back episode ended GONE on T-13.
--   H3  lower-back, after basketball: the stub's basketball streak (T-20..T-14) gives the days T-19..T-13: onset WORSE
--       (rating tagged with the activity of the day before), WORSE x3, WORSE (answer tagged), SAME, GONE => 7 observations,
--       5 WORSE. After strength_training: the 6 newest days in [T-45, T-22] that follow a strength day: BETTER, BETTER, SAME,
--       BETTER, BETTER, GONE => 6 observations, 5 BETTER. The episode's onset row is dated ON the strength day before the
--       first of these (s.d-1); it attributes to the day before THAT (a run or ride, not strength), so the strength n=6 is
--       answers only.
--   H4  gastrocnemius-left after running: exactly 2 onsets (the day after a run), >= 15 days apart so each episode lapses
--       on its own and adds no further observation; the newest is >= 15 days before T (so H1 is a fresh onset).
--   H7  one morning_checkin for T: energy 1 (low energy caps the call at EASY on every weekday), soreness NULL, areas '{}'.
--
-- ADR 0014 section 7 (psql variable `scenario`, default `default`; pass the stub's STUB_SCENARIO, or
-- feel-higher with the stub's `default`, feel-lower with the stub's `good-day`):
--   H8 (T4, every scenario) gastrocnemius-right STIFF, closed by GONE after 5, 5 and 6 days (onsets T-100, T-80, T-60),
--       open again since T-3 (MODERATE), T-1 rated MILD and answered BETTER => day 4, usual 5/5/6 (n 3), ON_TRACK.
--   Arrivals (T2, every scenario): sleep.first_synced_at of T-14..T-1 at 07:30 local (09:30 every third date).
--   Stress history (T5, every scenario): daily_progress every 30 minutes on T-14..T-1 (dates with a daily summary),
--       around today's latest snapshot (+-2), so today is IN_LINE; in `good-day` around 28, so today's 60 is BUSY.
--   good-day:    H2 is MILD (no cap) and today's energy is 4 => GO, lead RECOVERY RECOVERED.
--   feel-higher: H2 is PAIN MODERATE (caps EASY) and today's energy is 5 => FEEL_HIGHER.
--   feel-lower:  today's energy is 1 => ENERGY_LOW sets the level, FEEL_LOWER. Use it with the stub's good-day: with
--                `default` two binding SIGN_WORSE reasons can crowd ENERGY_LOW out of the call's 3 reasons on some weekdays.
-- Observations are attributed to the activities of the DAY BEFORE the row (ADR 0009 section 4), as the pattern code does.

\set ON_ERROR_STOP on
\if :{?zone}
\else
  \set zone UTC
\endif
\if :{?scenario}
\else
  \set scenario default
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
END
$guard$;

CREATE TEMP TABLE seed_today ON COMMIT DROP AS SELECT (now() AT TIME ZONE :'zone')::date AS today;

CREATE TEMP TABLE seed_scenario ON COMMIT DROP AS SELECT :'scenario'::text AS scenario;

DO $scenario$
BEGIN
    IF (SELECT scenario FROM seed_scenario) NOT IN
        ('default', 'rest-paid-off', 'good-day', 'night-pending', 'new', 'no-training', 'feel-higher', 'feel-lower') THEN
        RAISE EXCEPTION 'unknown scenario; use default, rest-paid-off, good-day, night-pending, new, no-training, feel-higher or feel-lower';
    END IF;
END
$scenario$;

-- One activity per local date and type (the smallest id), the thing a tag points at.
CREATE TEMP TABLE seed_day_activity ON COMMIT DROP AS
SELECT start_time_local::date AS day, type_key, min(activity_id) AS activity_id
FROM activity WHERE type_key IS NOT NULL AND start_time_local IS NOT NULL
GROUP BY 1, 2;

-- Days D whose previous day D-1 had a session of the type, newest first.
CREATE TEMP TABLE seed_after_strength ON COMMIT DROP AS
SELECT day + 1 AS d, row_number() OVER (ORDER BY day DESC) AS newest
FROM seed_day_activity, seed_today WHERE type_key = 'strength_training' AND day + 1 BETWEEN today - 45 AND today - 22;

CREATE TEMP TABLE seed_after_run ON COMMIT DROP AS
SELECT day + 1 AS d FROM seed_day_activity, seed_today WHERE type_key = 'running' AND day + 1 <= today - 15;

CREATE TEMP TABLE seed_after_basketball ON COMMIT DROP AS
SELECT day + 1 AS d, row_number() OVER (ORDER BY day) AS rn
FROM seed_day_activity, seed_today WHERE type_key = 'basketball' AND day BETWEEN today - 20 AND today - 14;

DELETE FROM body_log WHERE user_id = (SELECT user_id FROM seed_owner) AND source = 'USER' AND part IN ('lower-back', 'gastrocnemius-left', 'gastrocnemius-right');

-- Rows: (date, part, kind, severity, answer, rating tag, answer tag)
CREATE TEMP TABLE seed_rows ON COMMIT DROP AS
-- H1: today, tagged with the evening basketball of T-1 (see header)
SELECT today AS d, 'gastrocnemius-left' AS part, 'STIFF' AS kind, 'MILD' AS severity, NULL::text AS answer,
       (SELECT activity_id FROM seed_day_activity a WHERE a.day = today - 1 AND a.type_key = 'basketball') AS rating_tag,
       NULL::bigint AS answer_tag
FROM seed_today
UNION ALL
-- H2: yesterday, untagged so onsetAfter is the auto activity of T-2 (good-day: MILD, no cap; feel-higher: PAIN, caps EASY)
SELECT today - 1, 'lower-back',
       CASE scenario WHEN 'feel-higher' THEN 'PAIN' ELSE 'SORE' END,
       CASE scenario WHEN 'good-day' THEN 'MILD' ELSE 'MODERATE' END,
       NULL, NULL, NULL
FROM seed_today, seed_scenario
UNION ALL
-- H8 (ADR 0014 T4): three STIFF episodes closed by GONE after 5, 5 and 6 days, then open again since T-3
SELECT today - o.onset, 'gastrocnemius-right', 'STIFF', 'MODERATE', NULL, NULL, NULL
FROM seed_today, (VALUES (100), (80), (60), (3)) AS o(onset)
UNION ALL
SELECT today - g.gone, 'gastrocnemius-right', NULL, NULL, 'GONE', NULL, NULL
FROM seed_today, (VALUES (96), (76), (55)) AS g(gone)
UNION ALL
SELECT today - 1, 'gastrocnemius-right', 'STIFF', 'MILD', 'BETTER', NULL, NULL FROM seed_today
UNION ALL
-- H3 basketball: 7 consecutive days after the streak T-20..T-14
SELECT b.d, 'lower-back',
       CASE WHEN b.rn = 1 THEN 'SORE' END, CASE WHEN b.rn = 1 THEN 'MODERATE' END,
       CASE b.rn WHEN 1 THEN NULL WHEN 6 THEN 'SAME' WHEN 7 THEN 'GONE' ELSE 'WORSE' END,
       CASE WHEN b.rn = 1 THEN (SELECT activity_id FROM seed_day_activity a WHERE a.day = b.d - 1 AND a.type_key = 'basketball') END,
       CASE WHEN b.rn = 5 THEN (SELECT activity_id FROM seed_day_activity a WHERE a.day = b.d - 1 AND a.type_key = 'basketball') END
FROM seed_after_basketball b WHERE b.rn <= 7
UNION ALL
-- H3 strength: the 6 newest days after a strength session (oldest = first answer), onset dated on the day before the first
SELECT s.d, 'lower-back', NULL,  NULL,
       CASE s.newest WHEN 6 THEN 'BETTER' WHEN 5 THEN 'BETTER' WHEN 4 THEN 'SAME' WHEN 3 THEN 'BETTER' WHEN 2 THEN 'BETTER' ELSE 'GONE' END,
       NULL, NULL
FROM seed_after_strength s WHERE s.newest <= 6
UNION ALL
SELECT s.d - 1, 'lower-back', 'SORE', 'MILD', NULL, NULL, NULL FROM seed_after_strength s WHERE s.newest = 6
UNION ALL
-- H4: two onsets after a run, the newest and the newest one at least 15 days before it
SELECT d, 'gastrocnemius-left', 'SORE', 'MILD', NULL, NULL, NULL FROM (
    SELECT max(d) AS d FROM seed_after_run
    UNION ALL
    SELECT max(d) FROM seed_after_run WHERE d <= (SELECT max(d) FROM seed_after_run) - 15
) h4 WHERE d IS NOT NULL;

INSERT INTO body_log (user_id, calendar_date, part, kind, severity, answer, rating_tag_activity_id, answer_tag_activity_id,
                      source, created_at, updated_at)
SELECT (SELECT user_id FROM seed_owner), d, part, kind, severity, answer, rating_tag, answer_tag, 'USER',
       (d + time '08:00') AT TIME ZONE :'zone', (d + time '08:00') AT TIME ZONE :'zone'
FROM seed_rows
ON CONFLICT (user_id, calendar_date, part) DO UPDATE SET
    kind = EXCLUDED.kind, severity = EXCLUDED.severity, answer = EXCLUDED.answer,
    rating_tag_activity_id = EXCLUDED.rating_tag_activity_id, answer_tag_activity_id = EXCLUDED.answer_tag_activity_id,
    source = EXCLUDED.source, created_at = EXCLUDED.created_at, updated_at = EXCLUDED.updated_at;

-- H7 (good-day: energy 4; feel-higher: energy 5)
INSERT INTO morning_checkin (user_id, calendar_date, energy, soreness, areas, created_at, updated_at)
SELECT (SELECT user_id FROM seed_owner), today, CASE scenario WHEN 'good-day' THEN 4 WHEN 'feel-higher' THEN 5 ELSE 1 END, NULL, '{}',
       (today + time '07:50') AT TIME ZONE :'zone', (today + time '07:50') AT TIME ZONE :'zone'
FROM seed_today, seed_scenario
ON CONFLICT (user_id, calendar_date) DO UPDATE SET energy = EXCLUDED.energy, soreness = EXCLUDED.soreness, areas = EXCLUDED.areas,
    created_at = EXCLUDED.created_at, updated_at = EXCLUDED.updated_at;

-- ADR 0014 T2: when each of the last 14 nights first arrived here (07:30 local, 09:30 every third date)
UPDATE sleep SET first_synced_at =
    (calendar_date + CASE WHEN (seed_today.today - calendar_date) % 3 = 0 THEN time '09:30' ELSE time '07:30' END) AT TIME ZONE :'zone'
FROM seed_today
WHERE sleep.user_id = (SELECT user_id FROM seed_owner) AND calendar_date BETWEEN seed_today.today - 14 AND seed_today.today - 1 AND sleep_seconds IS NOT NULL;

-- ADR 0014 T5: same-time-of-day stress history, every 30 minutes on the 14 days before today that have a summary
INSERT INTO daily_progress (user_id, calendar_date, observed_at, stress_avg)
SELECT ds.user_id, ds.calendar_date,
       (ds.calendar_date + make_interval(mins => 30 * slot)) AT TIME ZONE :'zone',
       c.center + CASE (slot + (t.today - ds.calendar_date)) % 3 WHEN 0 THEN -2 WHEN 1 THEN 0 ELSE 2 END
FROM seed_today t
CROSS JOIN seed_scenario s
CROSS JOIN LATERAL (
    SELECT CASE WHEN s.scenario = 'good-day' THEN 28 ELSE coalesce(
        (SELECT p.stress_avg FROM daily_progress p WHERE p.calendar_date = t.today AND p.stress_avg IS NOT NULL ORDER BY p.observed_at DESC LIMIT 1),
        28) END AS center
) c
JOIN daily_summary ds ON ds.user_id = (SELECT user_id FROM seed_owner) AND ds.calendar_date BETWEEN t.today - 14 AND t.today - 1
CROSS JOIN generate_series(1, 47) AS slot
ON CONFLICT (user_id, calendar_date, observed_at) DO NOTHING;

COMMIT;
