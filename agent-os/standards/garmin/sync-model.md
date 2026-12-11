# Sync Model

- One `sync_state` row per `SyncStream`. Coverage is ONE contiguous interval `[oldest, newest]`.
- Plan per run (`SyncPlanner`, pure): incremental `[newest - overlapDays, today]` forward, then backfill from
  `oldest - 1` down to the window floor, newest chunk first. SNAPSHOT streams: once per run.
- Save state after every chunk (resumable). Never advance state for data that was not stored.
- `overlapDays >= 1` (the zone of "today" can differ from Garmin's calendar zone).
- Failures: `Unauthorized`/`RateLimited`/interruption abort the run (FAILED); anything else, including `Forbidden`
  (403 on a data request), fails one stream (run PARTIAL). Record the error on the stream; never swallow.
  Exception: on interruption write NO per-stream error, end the run FAILED "interrupted".
- Startup: `SyncService.failStaleRuns()` marks leftover RUNNING `sync_run` rows FAILED before the first run.
- Activities: page search per chunk, upsert summaries, then enrich pending (detail + FIT) up to a per-run limit.
  Paging uses the RAW element count (`ActivityPage.fetched`): offset += fetched, stop on an empty page.
  Detail and file each have `*_status` PENDING/DONE/UNAVAILABLE/FAILED + `*_attempts`. NotFound/Forbidden ->
  `UNAVAILABLE` (final); `Unavailable` or any other non-abort exception (bad ZIP/FIT) -> failed attempt, `FAILED`
  after `maxActivityEnrichmentAttempts`; then continue with the next activity. Never leave an item pending forever.
- One run at a time (lock in `SyncService`); runs execute on the single `syncExecutor` thread, never on request threads.
  Exception: `snapshotToday` (ADR 0005) runs on the scheduler thread as a lock holder: 1 request, `tryLock`, no
  `sync_run`/`sync_state` writes; skipped while a run holds the lock.
