-- Activity detail gets the same lifecycle as the FIT file (V1): PENDING -> DONE | UNAVAILABLE | FAILED, with an
-- attempt counter. Before, "detail_synced_at IS NULL" meant "retry forever", so one activity whose detail never
-- loads could fill the per-run enrichment limit and starve every activity behind it.

ALTER TABLE activity
    ADD COLUMN detail_status   text    NOT NULL DEFAULT 'PENDING'
        CHECK (detail_status IN ('PENDING', 'DONE', 'UNAVAILABLE', 'FAILED')),
    ADD COLUMN detail_attempts integer NOT NULL DEFAULT 0,
    ADD COLUMN detail_error    text;

UPDATE activity SET detail_status = 'DONE' WHERE detail_synced_at IS NOT NULL;

DROP INDEX activity_pending_idx;
CREATE INDEX activity_pending_idx ON activity (start_time DESC)
    WHERE detail_status = 'PENDING' OR file_status = 'PENDING';
