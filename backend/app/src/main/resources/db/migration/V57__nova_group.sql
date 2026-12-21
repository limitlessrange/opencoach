-- ADR 0042 (NOVA processing group): food_entry.nova_group (1..4) and nova_source (OFF, ESTIMATE, USER) say how processed the food of
-- that entry is and where the value comes from. Both NULL = unknown; they are set together or not at all. Existing rows stay NULL.
-- Two columns, not jsonb (ruling N3): one small integer with a fixed range is what a CHECK is for, and the day rule may later filter on it.
-- No new table: RLS and grants are unchanged. food_product gets no column (derived from `raw`); a cached product without `nova_group`
-- in `raw` is marked stale so the next lookup refetches it with the new field (ruling N4, on use only).
ALTER TABLE food_entry
    ADD COLUMN nova_group smallint NULL CONSTRAINT food_entry_nova_group_range CHECK (nova_group BETWEEN 1 AND 4),
    ADD COLUMN nova_source text NULL CONSTRAINT food_entry_nova_source_known CHECK (nova_source IN ('OFF', 'ESTIMATE', 'USER')),
    ADD CONSTRAINT food_entry_nova_pair CHECK ((nova_group IS NULL) = (nova_source IS NULL));
UPDATE food_product SET fetched_at = fetched_at - interval '31 days' WHERE NOT (raw ? 'nova_group');
