-- GarminCoach initial schema.
-- Conventions: every Garmin record = parsed columns + the untouched response fragment in `raw` (jsonb).
-- Natural keys from Garmin (calendar_date, activity_id, ...) are primary keys, so writes are idempotent UPSERTs.
-- Single-tenant by design: each user runs their own instance with their own Personal API key (Garmin ToS).

-- ---------------------------------------------------------------- wellness (one row per calendar day)

CREATE TABLE daily_summary (
    calendar_date               date        PRIMARY KEY,
    resting_heart_rate          integer,
    min_heart_rate              integer,
    max_heart_rate              integer,
    steps                       integer,
    step_goal                   integer,
    intensity_minutes_moderate  integer,
    intensity_minutes_vigorous  integer,
    intensity_minutes_goal      integer,
    stress_avg                  integer,
    stress_max                  integer,
    body_battery_min            integer,
    body_battery_max            integer,
    body_battery_charged        integer,
    body_battery_drained        integer,
    raw                         jsonb       NOT NULL,
    synced_at                   timestamptz NOT NULL
);

CREATE TABLE sleep (
    calendar_date        date        PRIMARY KEY,
    sleep_seconds        integer,
    deep_sleep_seconds   integer,
    light_sleep_seconds  integer,
    rem_sleep_seconds    integer,
    awake_sleep_seconds  integer,
    score_overall        integer,
    score_qualifier      text,
    avg_sleep_stress     double precision,
    avg_heart_rate       double precision,
    raw                  jsonb       NOT NULL,
    synced_at            timestamptz NOT NULL
);

CREATE TABLE hrv (
    calendar_date            date        PRIMARY KEY,
    last_night_avg           integer,
    last_night_5min_high     integer,
    weekly_avg               integer,
    status                   text,
    baseline_low_upper       integer,
    baseline_balanced_low    integer,
    baseline_balanced_upper  integer,
    feedback_phrase          text,
    raw                      jsonb       NOT NULL,
    synced_at                timestamptz NOT NULL
);

CREATE TABLE body_battery (
    calendar_date  date        PRIMARY KEY,
    charged        integer,
    drained        integer,
    highest        integer,
    lowest         integer,
    raw            jsonb       NOT NULL,
    synced_at      timestamptz NOT NULL
);

CREATE TABLE stress (
    calendar_date         date        PRIMARY KEY,
    overall_stress_level  integer,
    rest_seconds          integer,
    low_seconds           integer,
    medium_seconds        integer,
    high_seconds          integer,
    raw                   jsonb       NOT NULL,
    synced_at             timestamptz NOT NULL
);

CREATE TABLE vo2_max (
    calendar_date  date        NOT NULL,
    sport          text        NOT NULL CHECK (sport IN ('GENERIC', 'CYCLING', 'ROWING')),
    value          double precision,
    precise_value  double precision,
    raw            jsonb       NOT NULL,
    synced_at      timestamptz NOT NULL,
    PRIMARY KEY (calendar_date, sport)
);

CREATE TABLE daily_heart_rate (
    calendar_date                     date        PRIMARY KEY,
    resting_heart_rate                integer,
    min_heart_rate                    integer,
    max_heart_rate                    integer,
    last_seven_days_avg_resting_hr    integer,
    raw                               jsonb       NOT NULL,  -- includes the intraday heartRateValues series
    synced_at                         timestamptz NOT NULL
);

CREATE TABLE fitness_age (
    calendar_date           date        PRIMARY KEY,           -- "as of" date of the snapshot
    fitness_age             double precision,
    chronological_age       integer,
    achievable_fitness_age  double precision,
    raw                     jsonb       NOT NULL,
    synced_at               timestamptz NOT NULL
);

CREATE TABLE heart_rate_zones (
    sport                     text        PRIMARY KEY,         -- DEFAULT, RUNNING, CYCLING, ...
    training_method           text,
    resting_heart_rate_used   integer,
    max_heart_rate_used       integer,
    zone1_floor               integer,
    zone2_floor               integer,
    zone3_floor               integer,
    zone4_floor               integer,
    zone5_floor               integer,
    raw                       jsonb       NOT NULL,
    synced_at                 timestamptz NOT NULL
);

-- ---------------------------------------------------------------- activities

CREATE TABLE activity (
    activity_id               bigint      PRIMARY KEY,
    name                      text,
    type_key                  text,
    start_time_local          timestamp,
    start_time                timestamptz,
    duration_seconds          double precision,
    distance_meters           double precision,
    average_heart_rate        double precision,
    max_heart_rate            double precision,
    calories                  double precision,
    aerobic_training_effect   double precision,
    anaerobic_training_effect double precision,
    training_load             double precision,
    hr_time_in_zone_seconds   double precision[],             -- zones 1..5
    summary_raw               jsonb       NOT NULL,           -- SummarizedActivityDTO from search
    summary_synced_at         timestamptz NOT NULL,

    detail_raw                jsonb,                          -- ActivitySummaryDTO, NULL until fetched
    recovery_heart_rate       integer,
    training_effect_label     text,
    body_battery_difference   double precision,
    detail_synced_at          timestamptz,

    file_status               text        NOT NULL DEFAULT 'PENDING'
                              CHECK (file_status IN ('PENDING', 'DONE', 'UNAVAILABLE', 'FAILED')),
    file_attempts             integer     NOT NULL DEFAULT 0,
    file_error                text,
    file_synced_at            timestamptz
);

CREATE INDEX activity_start_time_idx ON activity (start_time DESC);
CREATE INDEX activity_pending_idx ON activity (start_time DESC)
    WHERE detail_synced_at IS NULL OR file_status = 'PENDING';

-- Original FIT file, kept so HR series (and future fields) can be re-decoded without re-downloading.
CREATE TABLE activity_file (
    activity_id  bigint      PRIMARY KEY REFERENCES activity (activity_id) ON DELETE CASCADE,
    fit          bytea       NOT NULL,
    stored_at    timestamptz NOT NULL
);

CREATE TABLE activity_heart_rate_sample (
    activity_id  bigint      NOT NULL REFERENCES activity (activity_id) ON DELETE CASCADE,
    ts           timestamptz NOT NULL,
    bpm          smallint    NOT NULL,
    PRIMARY KEY (activity_id, ts)
);

-- ---------------------------------------------------------------- sync bookkeeping

CREATE TABLE sync_state (
    stream                 text        PRIMARY KEY,
    oldest_synced_date     date,
    newest_synced_date     date,
    backfill_completed_at  timestamptz,
    last_attempt_at        timestamptz,
    last_success_at        timestamptz,
    last_error             text,
    CHECK (oldest_synced_date IS NULL OR oldest_synced_date <= newest_synced_date)
);

CREATE TABLE sync_run (
    id           bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    trigger      text        NOT NULL CHECK (trigger IN ('STARTUP', 'SCHEDULED', 'MANUAL')),
    status       text        NOT NULL CHECK (status IN ('RUNNING', 'SUCCEEDED', 'PARTIAL', 'FAILED')),
    started_at   timestamptz NOT NULL,
    finished_at  timestamptz,
    error        text
);

CREATE INDEX sync_run_started_at_idx ON sync_run (started_at DESC);
