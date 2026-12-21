-- ADR 0004 section 3: parsed inputs for the daily dashboard, backfilled from the stored raw JSON.
-- Every cast is guarded by jsonb_typeof = 'number', so a null or a string in raw never fails the migration.

ALTER TABLE daily_summary
    ADD COLUMN stress_rest_seconds   integer,
    ADD COLUMN stress_low_seconds    integer,
    ADD COLUMN stress_medium_seconds integer,
    ADD COLUMN stress_high_seconds   integer;

UPDATE daily_summary SET
    stress_rest_seconds = CASE WHEN jsonb_typeof(raw #> '{stress,restDurationInMillis}') = 'number'
        THEN trunc((raw #>> '{stress,restDurationInMillis}')::numeric / 1000)::integer END,
    stress_low_seconds = CASE WHEN jsonb_typeof(raw #> '{stress,lowStressDurationInMillis}') = 'number'
        THEN trunc((raw #>> '{stress,lowStressDurationInMillis}')::numeric / 1000)::integer END,
    stress_medium_seconds = CASE WHEN jsonb_typeof(raw #> '{stress,mediumStressDurationInMillis}') = 'number'
        THEN trunc((raw #>> '{stress,mediumStressDurationInMillis}')::numeric / 1000)::integer END,
    stress_high_seconds = CASE WHEN jsonb_typeof(raw #> '{stress,highStressDurationInMillis}') = 'number'
        THEN trunc((raw #>> '{stress,highStressDurationInMillis}')::numeric / 1000)::integer END;

ALTER TABLE sleep
    ADD COLUMN sleep_end                 timestamptz,
    ADD COLUMN sleep_need_minutes        integer,
    ADD COLUMN sleep_need_baseline_minutes integer;

UPDATE sleep SET
    sleep_end = CASE WHEN jsonb_typeof(raw -> 'sleepEndTimestampGMT') = 'number'
        THEN to_timestamp((raw ->> 'sleepEndTimestampGMT')::numeric / 1000) END,
    sleep_need_minutes = CASE WHEN jsonb_typeof(raw #> '{sleepNeed,actual}') = 'number'
        THEN round((raw #>> '{sleepNeed,actual}')::numeric)::integer END,
    sleep_need_baseline_minutes = CASE WHEN jsonb_typeof(raw #> '{sleepNeed,baseline}') = 'number'
        THEN round((raw #>> '{sleepNeed,baseline}')::numeric)::integer END;

CREATE TABLE body_battery_sample (
    calendar_date date        NOT NULL REFERENCES body_battery (calendar_date) ON DELETE CASCADE,
    ts            timestamptz NOT NULL,
    level         smallint    NOT NULL,
    PRIMARY KEY (calendar_date, ts)
);

-- Element 0 is epoch ms, element 1 the level (the descriptor fallback). Skip an element when either cell is not a number.
-- A duplicate (date, ts) inside one array keeps the LAST element, like the live mapping (associateBy).
INSERT INTO body_battery_sample (calendar_date, ts, level)
SELECT DISTINCT ON (bb.calendar_date, to_timestamp((e.value ->> 0)::numeric / 1000))
       bb.calendar_date,
       to_timestamp((e.value ->> 0)::numeric / 1000),
       round((e.value ->> 1)::numeric)::smallint
FROM body_battery bb
CROSS JOIN LATERAL jsonb_array_elements(
    CASE WHEN jsonb_typeof(bb.raw -> 'bodyBatteryValuesArray') = 'array'
         THEN bb.raw -> 'bodyBatteryValuesArray' ELSE '[]'::jsonb END) WITH ORDINALITY AS e(value, ordinality)
WHERE jsonb_typeof(e.value) = 'array'
  AND jsonb_typeof(e.value -> 0) = 'number'
  AND jsonb_typeof(e.value -> 1) = 'number'
ORDER BY bb.calendar_date, to_timestamp((e.value ->> 0)::numeric / 1000), e.ordinality DESC;
