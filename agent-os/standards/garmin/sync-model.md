# Sync Model

- One `sync_state` row per `SyncStream`. Coverage is ONE contiguous interval `[oldest, newest]`.
- Plan per run (`SyncPlanner`, pure): incremental `[newest - overlapDays, today]` forward, then backfill from
  `oldest - 1` down to the window floor, newest chunk first. SNAPSHOT streams: once per run.
- Save state after every chunk (resumable). Never advance state for data that was not stored.
- `overlapDays >= 1` (the zone of "today" can differ from Garmin's calendar zone).
- Failures: `Unauthorized`/`RateLimited`/interruption abort the run (FAILED); anything else, including `Forbidden`
  (403 on a data request), fails one stream (run PARTIAL). Record the error on the stream; never swallow.
  Exception: on interruption write NO per-stream error, end the run FAILED "interrupted".
- PER_DAY streams (`DayWalk`, ADR 0048 R41): a day Garmin refuses while another day of the stream answers is stepped over and
  remembered in `sync_state.refused_days` (the one exception to "never advance"); it fails the stream for three attempts, then is retried a day and later
  a week apart. No answer in 5 new refused days: today and the far end of the plan are asked too; that answer is stored but NEVER covered (the days
  between were not asked). No day answers: nothing is stepped over, the stream fails; a quiet food log refused for a day stops failing the run.
- Startup: `SyncService.failStaleRuns()` marks leftover RUNNING `sync_run` rows FAILED before the first run.
- Activities: page search per chunk, upsert summaries, then enrich pending (detail + FIT) up to a per-run limit.
  Paging uses the RAW element count (`ActivityPage.fetched`): offset += fetched, stop on an empty page.
  Detail and file each have `*_status` PENDING/DONE/UNAVAILABLE/FAILED + `*_attempts`. NotFound/Forbidden ->
  `UNAVAILABLE` (final); `Unavailable` or any other non-abort exception (bad ZIP/FIT) -> failed attempt, `FAILED`
  after `maxActivityEnrichmentAttempts`; then continue with the next activity. Never leave an item pending forever.
  Fetched but not saved counts the same, and the stream still ends failed after the last activity; when no save of that kind
  worked and two or more failed, it is the storage's fault and no attempt counts (ADR 0048 R13).
  FAILED leaves the normal queue only: a full run also retries at most 5 of them, a day after the last attempt and from the tenth
  on a week after it, never in place of a pending one; the activity poll never does (ADR 0048 R38).
- One run at a time (lock in `SyncService`); runs execute on the single `syncExecutor` thread, never on request threads.
  Exception: `snapshotToday` (ADR 0005) runs on the scheduler thread as a lock holder: 1 request, `tryLock`, no
  `sync_run`/`sync_state` writes; skipped while a run holds the lock.
