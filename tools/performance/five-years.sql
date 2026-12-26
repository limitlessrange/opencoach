-- For the speed check of a release ONLY (tools/performance-check.sh), on its own SYNTHETIC database: copies the 130 days that
-- were synced from the stub another 13 times, each 130 days earlier, so that there are five years. By column type, so a new
-- column needs nothing here; a new table with a row per day or per workout is one more name in the list.
\set ON_ERROR_STOP on

DO $copy$
DECLARE
    name text;
    days int;
    names text;
    row_values text;
    keep text;
    synced bigint;
    filled bigint;
BEGIN
    -- As the stub's seeds: never on a database with somebody's own data. A stub activity has a number from 99_000_000_000.
    IF (SELECT count(*) FROM activity) = 0 OR EXISTS (SELECT 1 FROM activity WHERE activity_id < 99000000000) THEN
        RAISE EXCEPTION 'refusing to copy: this is not the stub''s data';
    END IF;
    -- The stub only has food from Garmin: here five things a day that someone wrote down in the app, twenty different ones.
    INSERT INTO food_entry (user_id, calendar_date, slot, source, name, amount, unit, kcal, protein_g, carbs_g, fat_g, created_at, updated_at)
    SELECT d.user_id, d.calendar_date, (ARRAY['BREAKFAST', 'LUNCH', 'SNACK', 'DINNER', 'DINNER'])[n], 'QUICK',
           'Food ' || (n + 5 * (d.calendar_date - DATE '2020-01-01')) % 20, 1, 'serving', 200 + 50 * n, 10, 30, 5,
           d.calendar_date + interval '8 hours' * n / 2, d.calendar_date + interval '8 hours' * n / 2
      FROM daily_summary d, generate_series(1, 5) n;
    FOREACH name IN ARRAY ARRAY[   -- parents before children
        'daily_summary', 'sleep', 'hrv', 'body_battery', 'body_battery_sample', 'body_battery_event', 'stress', 'vo2_max', 'daily_heart_rate',
        'fitness_age', 'activity', 'activity_heart_rate_sample', 'activity_route_point', 'strength_workout_step', 'strength_set', 'daily_progress',
        'morning_checkin', 'body_log', 'journal_entry', 'weight_entry', 'food_entry'] LOOP
        IF to_regclass('public.' || name) IS NULL THEN
            RAISE EXCEPTION 'no table %: change the list', name;
        END IF;
        EXECUTE format('SELECT count(*) FROM %I', name) INTO synced;
        FOR copy IN 1..13 LOOP
            days := copy * 130;
            SELECT string_agg(quote_ident(column_name), ', ' ORDER BY ordinal_position),
                   string_agg(CASE
                       WHEN column_name = 'activity_id' THEN format('t.activity_id - %s * 1000000000000::bigint', copy)
                       WHEN column_name = 'external_id' THEN format('t.external_id || ''-%s''', copy)   -- unique per source
                       WHEN column_name = 'raw' AND is_nullable = 'YES' THEN 'NULL'   -- a server clears it after 90 days (ADR 0046 §2)
                       WHEN data_type = 'date' THEN format('t.%I - %s', column_name, days)
                       WHEN data_type LIKE 'timestamp%' THEN format('t.%I - interval ''%s days''', column_name, days)
                       ELSE format('t.%I', column_name) END, ', ' ORDER BY ordinal_position),
                   -- Only what was synced is copied, not the copies: those have a negative activity, or are older.
                   CASE WHEN bool_or(column_name = 'activity_id') THEN 't.activity_id > 0'
                        WHEN bool_or(column_name = 'calendar_date') THEN 't.calendar_date > current_date - 130'
                        WHEN bool_or(column_name = 'start_time') THEN 't.start_time > now() - interval ''130 days'''
                        WHEN bool_or(column_name = 'ts') THEN 't.ts > now() - interval ''130 days'''
                        ELSE 'true' END
              INTO names, row_values, keep
              FROM information_schema.columns
             WHERE table_schema = 'public' AND table_name = name AND is_identity = 'NO' AND is_generated = 'NEVER';
            EXECUTE format('INSERT INTO %I (%s) SELECT %s FROM %I t WHERE %s ON CONFLICT DO NOTHING', name, names, row_values, name, keep);
        END LOOP;
        -- A copy that quietly did nothing would leave a small database, and every version is fast on that.
        EXECUTE format('SELECT count(*) FROM %I', name) INTO filled;
        IF synced = 0 OR filled < 10 * synced THEN
            RAISE EXCEPTION '% has % rows after the copy and % before: not five years of data', name, filled, synced;
        END IF;
    END LOOP;
END
$copy$;
