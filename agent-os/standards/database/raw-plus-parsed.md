# Raw + Parsed Storage and Idempotent Upserts

Every Garmin record = parsed columns + the untouched JSON fragment + `synced_at`:

```sql
raw        jsonb       NOT NULL,   -- exactly what Garmin returned for this record
synced_at  timestamptz NOT NULL
```

Writes are upserts on the natural key, batched:

```sql
INSERT INTO sleep (calendar_date, ..., raw, synced_at)
VALUES (:date, ..., CAST(:raw AS jsonb), :syncedAt)
ON CONFLICT (calendar_date) DO UPDATE SET ... = EXCLUDED...., raw = EXCLUDED.raw, synced_at = EXCLUDED.synced_at
```

- Re-syncing must be a no-op apart from refreshed values: that is what makes sync idempotent and resumable.
- Only parse columns a feature needs; new needs can backfill columns from `raw` in a migration, no re-fetch.
- Activity upserts must not reset enrichment state (`detail_*`, `file_*`).
- Plain SQL via `NamedParameterJdbcTemplate`/`JdbcClient` in `app/persistence`; no JPA. Nullable ints via
  `rs.getObject(col, Integer::class.java)` (helpers in `ResultSetExtensions.kt`), never `getInt` (null -> 0).
