-- Coach model usage seed (ADR 0043 §8) for the SYNTHETIC stub database ONLY. Run after the stub backend has started
-- (V59 applied, the owner exists):
--   docker compose -p <project> exec -T postgres-stub psql -v zone=UTC -U garmincoach -d garmincoach < tools/stub/coach-usage-seed.sql
-- It inserts 14 days of model calls of the fake model (T-13..T in `zone`), so Settings › Coach › Taalmodel shows a
-- MEASURED amount over 14 days with the stub's ENV price (docker-compose.yml: 0.30 / 2.50 USD per million).
-- Per day: 3 CHAT, 1 DAILY_NOTE, 2 ESTIMATE_FOOD; on T-13 and T-6 also 1 DRAFT_WEEK; on T-3 one CHAT without usage
-- (null counts: priced at typical tokens, C2). Counts only, never text. Re-runnable: removes the owner's rows first.
\set ON_ERROR_STOP on
\if :{?zone}
\else
  \set zone UTC
\endif

BEGIN;

-- ADR 0019 U12: the stub stack runs as its only user, the owner (the lowest user id).
CREATE TEMP TABLE usage_owner ON COMMIT DROP AS SELECT min(id) AS user_id FROM app_user;

DO $guard$
BEGIN
    IF (SELECT user_id FROM usage_owner) IS NULL THEN
        RAISE EXCEPTION 'refusing to seed: no user yet; start the stub backend first (it creates the owner)';
    END IF;
    IF (SELECT count(*) FROM app_user) > 1 THEN
        RAISE EXCEPTION 'refusing to seed: more than one user; the stub stack runs as the owner only (ADR 0019 U12)';
    END IF;
    IF EXISTS (SELECT 1 FROM activity WHERE activity_id < 99000000000) THEN
        RAISE EXCEPTION 'refusing to seed: this database holds non-stub activities (stub ids start at 99000000000). Use the postgres-stub database only';
    END IF;
END
$guard$;

-- RLS (V59): the rows must be written as the owner.
SELECT set_config('garmincoach.user_id', (SELECT user_id FROM usage_owner)::text, true);

CREATE TEMP TABLE usage_today ON COMMIT DROP AS SELECT (now() AT TIME ZONE :'zone')::date AS today;

DELETE FROM coach_model_usage WHERE user_id = (SELECT user_id FROM usage_owner);

-- One row per call: (day offset, local time, purpose, input, output).
INSERT INTO coach_model_usage (user_id, recorded_at, purpose, model, input_tokens, output_tokens, cached_tokens)
SELECT o.user_id,
       ((t.today - d.back) + c.at) AT TIME ZONE :'zone',
       c.purpose, 'fake',
       CASE WHEN c.purpose = 'CHAT' AND d.back = 3 AND c.at = time '12:00' THEN NULL ELSE c.input_tokens END,
       CASE WHEN c.purpose = 'CHAT' AND d.back = 3 AND c.at = time '12:00' THEN NULL ELSE c.output_tokens END,
       NULL::bigint
FROM usage_owner o, usage_today t, generate_series(0, 13) AS d(back)
CROSS JOIN (VALUES
    (time '07:00', 'DAILY_NOTE',    6200, 420),
    (time '08:15', 'ESTIMATE_FOOD', 2100, 380),
    (time '12:00', 'CHAT',          9800, 310),
    (time '12:40', 'ESTIMATE_FOOD', 2300, 410),
    (time '18:30', 'CHAT',         10400, 290),
    (time '21:10', 'CHAT',         11200, 350)
) AS c(at, purpose, input_tokens, output_tokens)
-- The last calls of today are still in the future: leave them out.
WHERE (t.today - d.back) + c.at <= (now() AT TIME ZONE :'zone')
UNION ALL
SELECT o.user_id, ((t.today - w.back) + time '06:30') AT TIME ZONE :'zone', 'DRAFT_WEEK', 'fake', 24000::bigint, 3100::bigint, NULL::bigint
FROM usage_owner o, usage_today t, (VALUES (13), (6)) AS w(back);

COMMIT;
