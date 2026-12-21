-- ADR 0010 sections 2 and 4: journal entries, labelled/dismissed moments, parsed Body Battery events (+ backfill from raw).

CREATE TABLE journal_entry (
    calendar_date date        NOT NULL,
    item          text        NOT NULL CHECK (item IN ('SPORTS_MASSAGE', 'SAUNA', 'STRETCHING', 'PHYSIO',
                  'FOAM_ROLLING', 'COLD_EXPOSURE', 'ALCOHOL', 'LATE_CAFFEINE', 'LATE_MEAL', 'SCREEN_IN_BED',
                  'STRESSFUL_DAY', 'TRAVEL', 'ILL')),
    time_local    time,                                   -- optional wall-clock time (minutes), display only
    parts         text[]      NOT NULL DEFAULT '{}',      -- ADR 0009 §1 ids, validated in core; body-part items only
    source        text        NOT NULL DEFAULT 'USER' CHECK (source IN ('USER', 'AUTO_CONFIRMED')),
    moment_id     text,                                   -- §5 id when created by labelling a moment
    created_at    timestamptz NOT NULL,
    updated_at    timestamptz NOT NULL,
    PRIMARY KEY (calendar_date, item)
);

CREATE TABLE journal_moment (                             -- only moments the user acted on
    moment_id     text        PRIMARY KEY,                -- §5 id
    calendar_date date        NOT NULL,
    status        text        NOT NULL CHECK (status IN ('LABELLED', 'DISMISSED')),
    item          text        CHECK (item IN ('SPORTS_MASSAGE', 'SAUNA', 'STRETCHING', 'PHYSIO', 'FOAM_ROLLING',
                  'COLD_EXPOSURE', 'ALCOHOL', 'LATE_CAFFEINE', 'LATE_MEAL', 'SCREEN_IN_BED', 'STRESSFUL_DAY',
                  'TRAVEL', 'ILL')),
    reason        text        CHECK (reason IN ('NAP', 'OTHER')),
    created_at    timestamptz NOT NULL,
    updated_at    timestamptz NOT NULL,
    CHECK ((status = 'LABELLED') = (item IS NOT NULL)),
    CHECK (status = 'DISMISSED' OR reason IS NULL)
);

-- Parsed events, backfilled from the stored raw (V4 pattern: every cast guarded)
CREATE TABLE body_battery_event (
    calendar_date  date        NOT NULL REFERENCES body_battery (calendar_date) ON DELETE CASCADE,
    event_type     text        NOT NULL,
    start_utc      timestamptz NOT NULL,
    duration_s     bigint,
    impact         integer,
    feedback_type  text,
    short_feedback text,
    PRIMARY KEY (calendar_date, event_type, start_utc)
);
-- Duplicates on (date, type, start) keep the LAST element, like the live mapping. Stored raw was parsed by the
-- generated DTO, so every matching time is a valid date-time.
INSERT INTO body_battery_event (calendar_date, event_type, start_utc, duration_s, impact, feedback_type, short_feedback)
SELECT DISTINCT ON (bb.calendar_date, e.value ->> 'eventType', ((e.value ->> 'eventStartTimeGmt')::timestamp AT TIME ZONE 'UTC'))
       bb.calendar_date, e.value ->> 'eventType',
       (e.value ->> 'eventStartTimeGmt')::timestamp AT TIME ZONE 'UTC',
       CASE WHEN jsonb_typeof(e.value -> 'durationInMilliseconds') = 'number'
            THEN trunc((e.value ->> 'durationInMilliseconds')::numeric / 1000)::bigint END,
       CASE WHEN jsonb_typeof(e.value -> 'bodyBatteryImpact') = 'number'
            THEN round((e.value ->> 'bodyBatteryImpact')::numeric)::integer END,
       e.value ->> 'feedbackType', e.value ->> 'shortFeedback'
FROM body_battery bb
CROSS JOIN LATERAL jsonb_array_elements(
    CASE WHEN jsonb_typeof(bb.raw -> 'bodyBatteryActivityEvent') = 'array'
         THEN bb.raw -> 'bodyBatteryActivityEvent' ELSE '[]'::jsonb END) WITH ORDINALITY AS e(value, ordinality)
WHERE jsonb_typeof(e.value) = 'object'
  AND jsonb_typeof(e.value -> 'eventType') = 'string'
  AND (e.value ->> 'eventStartTimeGmt') ~ '^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,9})?$'
ORDER BY bb.calendar_date, e.value ->> 'eventType', ((e.value ->> 'eventStartTimeGmt')::timestamp AT TIME ZONE 'UTC'), e.ordinality DESC;
