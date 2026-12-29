# Raw + Parsed Storage and Idempotent Upserts

Every Garmin record = parsed columns + the untouched JSON fragment + `synced_at`:

```sql
raw        jsonb,                  -- exactly what Garmin returned; NULL (never {}) once it is older than 90 days
synced_at  timestamptz NOT NULL
```

Writes are upserts on the natural key, batched:

```sql
INSERT INTO sleep (calendar_date, ..., raw, synced_at)
VALUES (:date, ..., CAST(:raw AS jsonb), :syncedAt)
ON CONFLICT (calendar_date) DO UPDATE SET ... = EXCLUDED...., raw = EXCLUDED.raw, synced_at = EXCLUDED.synced_at
```

- Re-syncing must be a no-op apart from refreshed values: that is what makes sync idempotent and resumable.
- Only parse columns a feature needs. What the app shows has its own column, written when the record is saved: `GarminDataRetention`
  clears `raw` after 90 days (`garmincoach.retention.raw-days`, ADR 0046 §2.2). A new column can be filled from `raw` in its migration for
  the last 90 days only; older rows stay NULL for good, and the feature must say what it does then.
- FIT files go a day after every decoder is done (30 days when one failed). A new decoder sets its status to `PENDING` in its own
  migration, only where the `activity_file` row still exists; a missing file means "nothing to do", never `FAILED`, never points removed.
- Activity upserts must not reset enrichment state (`detail_*`, `file_*`).
- Plain SQL via `NamedParameterJdbcTemplate`/`JdbcClient` in `app/persistence`; no JPA. Nullable ints via
  `rs.getObject(col, Integer::class.java)` (helpers in `ResultSetExtensions.kt`), never `getInt` (null -> 0).
