# ADR 0005: Intraday progress snapshots (time-of-day comparison, option b')

- Status: phase 1 accepted; phase 2 outlined, with its contract still to be fixed
- Date: 2026-11-19
- Owners: architect (this ADR); backend-lead (phase 1)

## Context
The user wants today's cumulative metrics compared with their own average **up to the same time of day**. The four
metrics are steps, intensity minutes, average stress and Body Battery charged/drained.

Garmin's Personal API has no intraday series for steps, intensity minutes or stress. The spec offers only daily
endpoints (`/usersummary-service/stats/steps/daily`, `/stats/stress/daily` with a map of daily totals) and the daily
summary. Body Battery has 6 samples per day (125/125 stored days), which is too coarse to rebuild cumulative
charged/drained values. See ADR 0004 §5.

The daily summary of the *current* day does carry running totals, and we already fetch it. If we keep a timestamped
copy of those totals, we build our own intraday history. That history can't be reconstructed afterwards, so
collection starts now. Until it is valid, the UI keeps ADR 0004 §5's behaviour: "so far today", with no verdict.

## Decisions

### Phase 1: collect (backend only, no contract change)
- **Table (migration V5).**
  `daily_progress(calendar_date date, observed_at timestamptz, steps int, intensity_moderate int,
  intensity_vigorous int, stress_avg int, body_battery_charged int, body_battery_drained int,
  PRIMARY KEY (calendar_date, observed_at))`. All metric columns are nullable. Values come from the same
  `UserDailySummaryV2DTO` fields we already map (ADR 0004 / `daily_summary`). There is no `raw`: the full raw is
  in `daily_summary`, and a snapshot is a derived observation.
- **When a snapshot is written.**
  - Whenever the daily summary for **the current local day** (`garmincoach.sync.zone`) is fetched, one row is
    inserted for (today, `observed_at`). That happens in the DAILY_SUMMARY stream of any sync run, and in the
    snapshot job below.
  - Never for past days. A past day's totals are final and say nothing about the time of day.
  - Backfill is impossible, so there is no backfill.
- **`observed_at`** is our fetch instant from the injected `Clock`, truncated to the minute. The insert is
  `ON CONFLICT DO NOTHING`, so it is idempotent per (date, `observed_at`).
- **Snapshot skipping.** A snapshot whose metric values are all equal to the previous snapshot of the same date is
  skipped. The watch hasn't synced to Garmin in between, so the row would carry no information.
- **Resolution: an hourly lightweight snapshot job, not an hourly full sync.** *(The fixed `snapshot-cron` below is
  SUPERSEDED by the catch-up check, see "Catch-up after sleep". The one-request lightweight job itself stays.)*
  - Job `garmincoach.sync.snapshot-cron`, default `0 5 * * * *` (every hour at :05).
  - It fetches ONLY today's daily summary (1 request), upserts `daily_summary` and inserts the snapshot.
  - It respects availability (no key -> skip) and the run lock (it skips while a full sync is running; the full
    sync writes a snapshot itself).
  - Why: a full sync every hour would double the per-day and range requests against undocumented rate limits for
    no gain. The snapshot needs 1 request.
- **Catch-up after sleep** (amended 2026-11-19, observed). The user's laptop slept through :05 twice (Hikari
  "clock leap" 14m44s and 9m55s), and Spring never re-runs a missed cron, so `daily_progress` kept 1 row.
  - The fixed `snapshot-cron` is **replaced** by a fixed-delay check: `garmincoach.sync.snapshot-check-interval`,
    default 5 min.
  - On each tick, a snapshot is **due** when BOTH of these are older than `garmincoach.sync.snapshot-max-age` *(the
    attempt clause is refined below: a failed attempt uses a 15-min back-off, and only counts for its own date)*
    (default 55 min), or don't exist:
    - the newest stored snapshot of **today** (in the sync zone);
    - the last snapshot **attempt**, kept in memory. An attempt is any completed fetch: recorded, unchanged, no data
      or failed. "Disabled" and "lock held" are not attempts.

    When due, take one now (`snapshotToday`, with the same skips: no key, lock held).
  - Why the attempt clause (amended 2026-11-19, backend-lead): identical snapshots are skipped, so while the watch
    doesn't sync (overnight), the newest row never advances. Without the clause, every 5-min tick would call Garmin,
    about 12 times an hour.
  - The attempt time resets on restart, so startup still catches up. A failed attempt waits *(superseded: `snapshot-failure-backoff`, 15 min, see Refinements)* before retrying,
    which avoids hammering on a 401 or 429.
  - Refinements (2026-11-19, after 9d0eb6f):
    - A **failed** attempt blocks only for `snapshot-failure-backoff` (default 15 min), not max-age. After wake the
      network is often still down, so recovery should be quicker; one request per 15 min still isn't hammering.
    - An attempt only counts for **its own calendar date** in the sync zone. An unchanged attempt at 23:40 must not
      block today's first snapshot after midnight.
  - This also covers startup and wake from sleep: the first tick afterwards catches up.
  - Ticks are cheap: one indexed `max(observed_at)` query, and no Garmin request unless a snapshot is due.
  - Tests: no snapshot yet -> take one; 30 min old -> skip; 70 min old -> take one; the zone midnight boundary
    (yesterday's snapshot doesn't count); a clock jump forward (sleep) -> take one; mutation checks.
- **Retention.** Keep everything, unless the person chose a period (ADR 0049 §2.2); at most about 24 rows a day, with Energie on about 70.
- **Stress totals** (amended 2026-12-27, #338; the owner's decision). A snapshot also keeps the four stress totals of the day so far:
  `stress_rest_seconds`, `stress_low_seconds`, `stress_medium_seconds`, `stress_high_seconds` (V72, `integer`, nullable, seconds as in `daily_summary`).
  - Why: Garmin has no stress line. The difference between two snapshots says how much stress came in between, and that cannot be rebuilt later.
    A count before this change (2026-12-26): the totals are there on most days, and a day has a handful of snapshots. How long a block is follows from
    how often the watch syncs: with Energie on 15 minutes at the shortest (ADR 0034 §3.5), else longer, and often hours. A reader takes the real time between two rows, never a fixed block.
  - From the summary that is fetched anyway: no extra request. They count in "is anything changed", so a fetch in which only stress moved is a row too.
    That row is right for the readers there are, as one in which only the steps moved always was: the watch has synced, so a Body Battery value that is
    still the same is a fresh one. "Now" on Energie gets the later time (ADR 0034 §3.6), and "stress so far" compares at the later time (ADR 0014).
  - For everyone, like the rest of the row: Garmin data of the whole app, not an Energie log. No CHECK (as `body_battery_latest`, ADR 0034 §9).
  - **What the row's rules do with them, all by the row:** the export has them by itself (it reads the columns from the schema, ADR 0049 §1.1); a
    chosen period removes them with the row (ADR 0049 §2.2); the 90 days of `raw` do not touch them, because they are columns (ADR 0046 §2.2);
    "Wis mijn energiegegevens" leaves them, as every Garmin table (ADR 0034 §2.3), and they go with the account; `user_id` and the row policy separate people (ADR 0019).
  - **Nothing reads them yet:** no screen, no REST field, no coach key, no log line. The strip of #351 is the first reader, after about two weeks of days. It
    must take a missing total as "not measured", never as 0, and a total that went down (Garmin recounted the day) as no answer for that stretch.
- **Tests.**
  - core/app unit tests: today vs a past day, idempotency, skipping identical snapshots, the zone boundary at
    midnight, and skipping on no key or a running sync.
  - A Testcontainers test for V5.
  - Mutation checks.

### Phase 2: compare (later; both leads, contract-first)
- **Trigger:** at least **7 distinct past days** with snapshots in `daily_progress`. The lead checks this with a
  count query. It is recorded in `docs/next-levels.md`.
- **Outline, to be fixed in an ADR 0005 amendment before building:**
  - For each eligible metric on today, the baseline is the **median** over previous days of that day's value at the
    **latest snapshot at or before the same local time-of-day**.
  - It is valid with at least 7 such days within the last 28.
  - Contract: a top-level `asOf` (the latest `observed_at` for today) plus a per-metric
    `baselineSameTime { median, sampleDays, valid }`.
  - The UI replaces "so far today" with a real comparison where `valid`, and keeps ADR 0004 §5 otherwise.

## Consequences
- History only exists from deployment onwards. The comparison becomes useful about a week after phase 1 ships.
- Garmin traffic increases by 24 small requests a day.
- Accuracy depends on how often the watch syncs to Garmin. Snapshots record what Garmin knew at `observed_at`.
