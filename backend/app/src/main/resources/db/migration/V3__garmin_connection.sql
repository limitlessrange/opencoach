-- Non-secret metadata about the Garmin API key (ADR 0002). Single row (id = 1). The key itself lives in the key
-- file and never in this table: no column may hold any part of it.

CREATE TABLE garmin_connection (
    id              smallint PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    key_set_at      timestamptz,
    expires_on      date,
    rejected_at     timestamptz,
    rejected_reason text
);
