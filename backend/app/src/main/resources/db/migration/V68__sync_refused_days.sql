-- ADR 0048 R41 (issue #307): one day Garmin refuses no longer holds up the days behind it. `refused_days` are the days the sync stepped over,
-- as [{"date": "2026-11-16", "attempts": 3, "lastAttemptAt": "2026-11-18T08:00:00Z"}]; `refused_since` is when Garmin started to refuse every
-- day of the stream that was asked, null as soon as it answers for one. Only adds: nothing is changed or removed.
ALTER TABLE sync_state
    ADD COLUMN refused_days  jsonb       NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN refused_since timestamptz NULL;
