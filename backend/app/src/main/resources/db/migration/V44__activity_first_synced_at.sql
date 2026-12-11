-- ADR 0027 N4 (backlog B25): when an activity first arrived HERE (our sync time, not the watch's upload or the start time). The daily
-- note is stale when an activity of its date arrived after it was written. Written on INSERT only (JdbcActivityRepository), never by
-- the summary refresh, so the 20-minute poll does not move it.
-- No backfill (as V9): the first arrival of an existing row is unknowable, and a re-sync must never invent one. NULL never makes a note
-- stale. No index: the query filters on user_id first (one user's rows of one day). RLS and grants are those of the table.
ALTER TABLE activity ADD COLUMN first_synced_at timestamptz;
