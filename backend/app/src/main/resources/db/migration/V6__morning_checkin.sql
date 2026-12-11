-- V6__morning_checkin.sql
CREATE TABLE morning_checkin (
    calendar_date date        PRIMARY KEY,
    energy        smallint    NOT NULL CHECK (energy BETWEEN 1 AND 5),
    soreness      smallint    NOT NULL CHECK (soreness BETWEEN 1 AND 5),
    areas         text[]      NOT NULL DEFAULT '{}' CHECK (areas <@ ARRAY['NECK','SHOULDERS','ARMS','UPPER_BACK',
                  'LOWER_BACK','HIPS','THIGHS','KNEES','CALVES','ANKLES_FEET']::text[]),
    created_at    timestamptz NOT NULL,
    updated_at    timestamptz NOT NULL
);
