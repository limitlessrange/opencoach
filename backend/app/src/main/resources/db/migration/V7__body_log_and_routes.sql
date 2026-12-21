-- ADR 0009 section 2, 3, 6: body log, V6 check-in migration, activity routes.

CREATE TABLE body_log (
    calendar_date           date        NOT NULL,
    part                    text        NOT NULL,                 -- §1 id, validated in core
    kind                    text        CHECK (kind IN ('STIFF', 'SORE', 'PAIN')),
    severity                text        CHECK (severity IN ('MILD', 'MODERATE', 'BAD')),
    answer                  text        CHECK (answer IN ('BETTER', 'SAME', 'WORSE', 'GONE')),
    rating_tag_activity_id  bigint      REFERENCES activity (activity_id) ON DELETE SET NULL,
    answer_tag_activity_id  bigint      REFERENCES activity (activity_id) ON DELETE SET NULL,
    source                  text        NOT NULL DEFAULT 'USER' CHECK (source IN ('USER', 'CHECKIN')),
    created_at              timestamptz NOT NULL,
    updated_at              timestamptz NOT NULL,
    PRIMARY KEY (calendar_date, part),
    CHECK ((kind IS NULL) = (severity IS NULL)),
    CHECK (kind IS NOT NULL OR answer IS NOT NULL)
);
CREATE INDEX body_log_part_idx ON body_log (part, calendar_date);

ALTER TABLE morning_checkin ALTER COLUMN soreness DROP NOT NULL;
INSERT INTO body_log (calendar_date, part, kind, severity, source, created_at, updated_at)
SELECT c.calendar_date, m.part, 'SORE',
       CASE WHEN c.soreness <= 2 THEN 'MILD' WHEN c.soreness = 3 THEN 'MODERATE' ELSE 'BAD' END,
       'CHECKIN', c.created_at, c.updated_at
FROM morning_checkin c
CROSS JOIN LATERAL unnest(c.areas) AS a(area)
JOIN (VALUES ('NECK', 'neck-back'), ('SHOULDERS', 'side-deltoid-left'), ('SHOULDERS', 'side-deltoid-right'),
             ('ARMS', 'biceps-left'), ('ARMS', 'biceps-right'),
             ('UPPER_BACK', 'middle-trapezius-left'), ('UPPER_BACK', 'middle-trapezius-right'),
             ('LOWER_BACK', 'lower-back'), ('HIPS', 'hip-flexor-left'), ('HIPS', 'hip-flexor-right'),
             ('THIGHS', 'quad-middle-left'), ('THIGHS', 'quad-middle-right'), ('KNEES', 'knee-left'),
             ('KNEES', 'knee-right'), ('CALVES', 'gastrocnemius-left'), ('CALVES', 'gastrocnemius-right'),
             ('ANKLES_FEET', 'ankle-left'), ('ANKLES_FEET', 'ankle-right')) AS m(area, part)
  ON m.area = a.area
ON CONFLICT (calendar_date, part) DO NOTHING;

ALTER TABLE activity ADD COLUMN route_status text NOT NULL DEFAULT 'PENDING'
    CHECK (route_status IN ('PENDING', 'DONE', 'NONE', 'FAILED'));
UPDATE activity SET route_status = 'NONE' WHERE file_status IN ('UNAVAILABLE', 'FAILED');
CREATE TABLE activity_route_point (
    activity_id  bigint           NOT NULL REFERENCES activity (activity_id) ON DELETE CASCADE,
    seq          integer          NOT NULL,           -- 0-based, in time order, after downsampling
    ts           timestamptz      NOT NULL,
    lat          double precision NOT NULL,           -- degrees
    lon          double precision NOT NULL,
    bpm          smallint,
    speed_mps    real,
    PRIMARY KEY (activity_id, seq)
);
