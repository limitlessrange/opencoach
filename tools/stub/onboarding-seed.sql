-- Onboarding seed (O5 fix W12, ADR 0033 sections 2.1 and 8) for the SYNTHETIC stub database ONLY, so the stub stack shows the first-login flow at /welkom
-- instead of an owner whose flow the V46 backfill marked as finished (EXISTING):
--
--   docker compose exec -T postgres-stub psql -U garmincoach -d garmincoach < tools/stub/onboarding-seed.sql
--   docker compose exec -T postgres-stub psql -v done=1 -U garmincoach -d garmincoach < tools/stub/onboarding-seed.sql   # restore
--
-- Reset (default): deletes the two onboarding rows of the stub owner (the lowest app_user id: user_onboarding and user_functions). No row
-- means "never started": GET /api/onboarding answers show true at WELCOME, and GET /api/functions computes its defaults live (nothing is
-- written by a GET). Re-runnable: running it again on a reset owner changes nothing.
-- Restore (`-v done=1`): the state V46 gives an existing user: the flow finished (COACH, EXISTING) and every function on (EXISTING).
-- Also re-runnable. Nothing else is touched: no Garmin, coach or journal data.
\set ON_ERROR_STOP on
\if :{?done}
\else
  \set done 0
\endif

BEGIN;

-- ADR 0019: the rows are the owner's (the lowest user id); the policies read this setting.
SELECT set_config('garmincoach.user_id', coalesce((SELECT min(id)::text FROM app_user), ''), true);

DO $guard$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM app_user) THEN
        RAISE EXCEPTION 'refusing to seed: table app_user is empty; start the stub backend once first';
    END IF;
END
$guard$;

DELETE FROM user_onboarding WHERE user_id = (SELECT min(id) FROM app_user);
DELETE FROM user_functions WHERE user_id = (SELECT min(id) FROM app_user);

\if :done
INSERT INTO user_onboarding (user_id, step, completed_at, completed_via, updated_at)
SELECT min(id), 'COACH', now(), 'EXISTING', now() FROM app_user;

INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at)
SELECT min(id), true, true, true, 'EXISTING', now(), now() FROM app_user;
\endif

COMMIT;
