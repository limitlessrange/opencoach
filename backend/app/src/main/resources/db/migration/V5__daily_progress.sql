-- Intraday progress snapshots of the running totals of the CURRENT day (ADR 0005 phase 1). A derived observation:
-- no raw column, no backfill (history cannot be reconstructed).

CREATE TABLE daily_progress (
    calendar_date           date        NOT NULL,
    observed_at             timestamptz NOT NULL,
    steps                   integer,
    intensity_moderate      integer,
    intensity_vigorous      integer,
    stress_avg              integer,
    body_battery_charged    integer,
    body_battery_drained    integer,
    PRIMARY KEY (calendar_date, observed_at)
);
