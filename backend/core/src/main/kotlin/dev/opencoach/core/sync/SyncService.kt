package dev.opencoach.core.sync

import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.port.ActivityRepository
import dev.opencoach.core.sync.port.GarminDataSources
import dev.opencoach.core.sync.port.GarminSourceException
import dev.opencoach.core.sync.port.ProgressSnapshotRepository
import dev.opencoach.core.sync.port.StrengthBackfillRepository
import dev.opencoach.core.sync.port.StrengthDecoder
import dev.opencoach.core.sync.port.SyncRunRepository
import dev.opencoach.core.sync.port.SyncStateRepository
import dev.opencoach.core.sync.port.HistoryKeepFrom
import dev.opencoach.core.sync.port.WellnessRepository
import dev.opencoach.core.sync.port.RouteBackfillRepository
import dev.opencoach.core.sync.port.RouteDecoder
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock

/** What [SyncService.pollActivities] did (ADR 0001 A1). */
sealed interface PollOutcome {
    /** The sync lock was taken or the light calls are paused: nothing was called, and it is no attempt. */
    data object Held : PollOutcome

    /**
     * Garmin or the user's availability said no. [inserted] holds activity ids stored before the failure (a poll that failed while
     * enriching); [rateLimited] ends the tick for every later user.
     */
    data class Failed(val rateLimited: Boolean, val inserted: List<Long> = emptyList()) : PollOutcome

    /** The list was read and stored; [inserted] are the activity ids that were not stored before. */
    data class Done(val inserted: List<Long>) : PollOutcome
}

/**
 * Pulls one user's Garmin data into the repositories, stream by stream, with that user's own key ([sources]). At most
 * one run at a time over ALL users (ADR 0019 section 4): one process-wide lock, so the pacing and back-off of ADR 0001
 * apply to all calls together. Every call names the user explicitly; there is no ambient user in core.
 */
class SyncService(
    private val sources: GarminDataSources,
    private val wellness: WellnessRepository,
    private val activities: ActivityRepository,
    private val progressRepo: ProgressSnapshotRepository,
    private val stateRepo: SyncStateRepository,
    private val runRepo: SyncRunRepository,
    /** Asked at the start of a run and again before every stream: a user disabled or deleted mid-run stops there. */
    private val availability: (UserId) -> SyncAvailability,
    private val settings: SyncSettings,
    private val clock: Clock,
    streams: List<SyncStream> = SyncStream.entries,
    routeRepository: RouteBackfillRepository? = null,
    routeDecoder: RouteDecoder? = null,
    strengthRepository: StrengthBackfillRepository? = null,
    strengthDecoder: StrengthDecoder? = null,
    /** ADR 0033 section 4: the first-sync progress of `status`; without it `status.backfill` stays null. */
    private val firstSync: FirstSyncProgress? = null,
    /** ADR 0049 section 2.4: the first day the person keeps; the plan never fetches before it. Null for everyone who made no choice. */
    private val historyKeepFrom: HistoryKeepFrom = HistoryKeepFrom.EVERYTHING,
) {
    init {
        require((routeRepository == null) == (routeDecoder == null)) { "routeRepository and routeDecoder go together" }
        require((strengthRepository == null) == (strengthDecoder == null)) { "strengthRepository and strengthDecoder go together" }
    }

    private val streams = streams.sorted()
    private val progress = ProgressRecorder(progressRepo, settings, clock)
    private val routeBackfill =
        if (routeRepository != null && routeDecoder != null) RouteBackfill(routeRepository, routeDecoder, settings) else null
    private val strengthBackfill =
        if (strengthRepository != null && strengthDecoder != null) StrengthBackfill(strengthRepository, strengthDecoder, settings) else null
    private val lock = ReentrantLock()

    /** The user whose run or snapshot holds [lock]; null while it is free. */
    @Volatile
    private var holder: UserId? = null

    /**
     * ADR 0031 A8.2 and ADR 0001 A1.6: the light calls (weigh-in refreshes and activity polls) make no Garmin call before this
     * instant. Set by a 429 in a poll or a refresh, or by a full run that ends RATE_LIMITED; shared, so one rate limit stops both.
     */
    @Volatile
    private var lightCallsPausedUntil: Instant? = null

    private fun pauseLightCalls(): Instant = clock.instant().plus(settings.refreshRateLimitPause).also { lightCallsPausedUntil = it }

    /** The end of the pause when it still lasts, else null. */
    private fun activePause(): Instant? = lightCallsPausedUntil?.takeIf { clock.instant().isBefore(it) }

    /** Per user, in memory (a restart polls at once): the last poll attempt and the end of the last full run, for the A1.3 due rule. */
    private val lastPollAttempts = ConcurrentHashMap<UserId, Instant>()
    private val lastFullRuns = ConcurrentHashMap<UserId, Instant>()

    /** True while a run or snapshot of ANY user holds the lock. */
    val isRunning: Boolean get() = lock.isLocked

    /** True while a run or snapshot of [userId] holds the lock (ADR 0019 U6: `status.running` is per user). */
    fun isRunningFor(userId: UserId): Boolean = holder == userId

    /** The last [snapshotIfDue] attempt of one user (any outcome but AlreadyRunning): when, for which sync-zone date,
     * and whether it failed. One immutable value per user, so a reader never sees a torn mix. In memory: a restart
     * retries at once. Single caller (the scheduler); the check in [snapshotIfDue] is outside the lock by design. */
    private data class LastAttempt(val at: Instant, val date: LocalDate, val failed: Boolean)

    private val lastAttempts = ConcurrentHashMap<UserId, LastAttempt>()

    /** Per user, in memory: the newest Body Battery report reading stored by an energy refresh (to tell a new point from a re-fetch). */
    private val lastReportPoints = ConcurrentHashMap<UserId, Instant>()

    /** Per user, in memory: the local day whose Body Battery report is still owed (a refresh that failed after the summary changed). */
    private val reportOwed = ConcurrentHashMap<UserId, LocalDate>()

    /** [userId] was deleted (ADR 0019 U5/U6): drops the in-memory state kept for them (the snapshot back-off). */
    fun forgetUser(userId: UserId) {
        lastAttempts.remove(userId)
        lastReportPoints.remove(userId)
        reportOwed.remove(userId)
        lastPollAttempts.remove(userId)
        lastFullRuns.remove(userId)
    }

    /**
     * Blocking. Runs [userId]'s sync. Returns [SyncOutcome.AlreadyRunning] instead of queueing when any run (of any
     * user) is in progress.
     */
    fun run(userId: UserId, trigger: SyncTrigger): SyncOutcome {
        if (!lock.tryLock()) return SyncOutcome.AlreadyRunning
        holder = userId
        try {
            (availability(userId) as? SyncAvailability.Disabled)?.let {
                return SyncOutcome.Disabled(it.reason)
            }
            val (run, abort) = execute(userId, runRepo.start(userId, trigger, clock.instant()), trigger)
            // ADR 0001 A1.3 and A1.6: a poll never repeats what a run just did; a run that hit the rate limit pauses the light calls too.
            if (abort != SyncAbort.INTERRUPTED && abort != SyncAbort.STOPPED) lastFullRuns[userId] = clock.instant()
            if (abort == SyncAbort.RATE_LIMITED) pauseLightCalls()
            // After the run row is finished (it must not stay RUNNING during decodes), still under the lock. Not after
            // an interrupt (shutdown) or a stop (the user is gone or disabled).
            if (abort != SyncAbort.INTERRUPTED && abort != SyncAbort.STOPPED) {
                runRouteBackfill(userId)
                // The route backfill restores the interrupt flag when it was interrupted: do not start more work.
                if (!Thread.currentThread().isInterrupted) runStrengthBackfill(userId)
            }
            return SyncOutcome.Completed(run, abort)
        } finally {
            holder = null
            lock.unlock()
        }
    }

    /**
     * Lightweight hourly job (ADR 0005) for [userId]: fetches only today's daily summary, upserts it and records a
     * progress snapshot. Shares the run lock: returns [SnapshotOutcome.AlreadyRunning] instead of queueing (a full run
     * writes its own snapshot). Touches neither `sync_run` nor `sync_state`. Never throws.
     */
    fun snapshotToday(userId: UserId): SnapshotOutcome {
        if (!lock.tryLock()) return SnapshotOutcome.AlreadyRunning
        holder = userId
        try {
            return snapshotLocked(userId, trackBodyBattery = false).outcome
        } finally {
            holder = null
            lock.unlock()
        }
    }

    /** [outcome] of the snapshot; [bodyBatteryChanged]: it recorded a changed `body_battery_latest`, or the first snapshot of the local day. */
    private class Snapshotted(val outcome: SnapshotOutcome, val bodyBatteryChanged: Boolean, val interrupted: Boolean = false)

    /**
     * The body of [snapshotToday]; the caller holds [lock] and [holder]. Never throws. With [trackBodyBattery] (the energy pull, ADR 0001
     * A1.6) an interrupt restores the flag and is [Snapshotted.interrupted]: no failure is logged and the caller records no attempt.
     */
    private fun snapshotLocked(userId: UserId, trackBodyBattery: Boolean): Snapshotted {
        try {
            val today = LocalDate.now(clock.withZone(settings.zone))
            val before = if (trackBodyBattery) progressRepo.latest(userId, today) else null
            val summaries = sources.forUser(userId).dailySummaries(DateRange.single(today))
            wellness.upsertDailySummaries(userId, summaries)
            val outcome = progress.record(userId, summaries)
            val latest = summaries.firstOrNull { it.date == today }?.bodyBatteryLatest
            val changed = trackBodyBattery && outcome == SnapshotOutcome.Recorded &&
                (before == null || (latest != null && latest != before.bodyBatteryLatest))
            return Snapshotted(outcome, changed)
        } catch (e: Exception) {
            if (trackBodyBattery && e.isInterruption()) {
                Thread.currentThread().interrupt()
                return Snapshotted(SnapshotOutcome.AlreadyRunning, bodyBatteryChanged = false, interrupted = true)
            }
            log.warn("Progress snapshot failed", e)
            return Snapshotted(SnapshotOutcome.Failed(describe(e), rateLimited = e is GarminSourceException.RateLimited), false)
        }
    }

    /**
     * ADR 0034 section 3.5: ONE fetch of today's Body Battery report (`DateRange.single(today)`, with the configured chunks) for [userId],
     * stored as the stream does. Only [energyPullIfDue] calls it: the caller holds [lock] and [holder] and has checked the pause and the
     * user's availability. A Garmin failure (a rejected key is marked by the data source, as in a run) is [BodyBatteryRefresh.Failed],
     * logged by class only; a 429 also pauses every light call; an interrupt restores the flag and is [BodyBatteryRefresh.Held].
     * Never throws.
     */
    private fun refreshReportLocked(userId: UserId): BodyBatteryRefresh {
        try {
            val today = DateRange.single(LocalDate.now(clock.withZone(settings.zone)))
            val records = sources.forUser(userId).bodyBattery(today)
            wellness.upsertBodyBattery(userId, records)
            val newest = records.flatMap { it.samples }.maxOfOrNull { it.timestamp }
            val previous = lastReportPoints[userId]
            val newPoint = newest != null && (previous == null || newest.isAfter(previous))
            if (newest != null && newPoint) lastReportPoints[userId] = newest
            return BodyBatteryRefresh.Done(newPoint)
        } catch (e: Exception) {
            if (e.isInterruption()) {
                Thread.currentThread().interrupt()
                return BodyBatteryRefresh.Held
            }
            if (e is GarminSourceException.RateLimited) {
                val until = pauseLightCalls()
                log.warn("The Body Battery refresh of user {}: Garmin is rate limiting; light calls pause until {}", userId, until)
                return BodyBatteryRefresh.Failed(rateLimited = true)
            }
            log.warn("The Body Battery refresh of user {} failed ({})", userId, e::class.simpleName)
            return BodyBatteryRefresh.Failed(rateLimited = false)
        }
    }

    /**
     * ADR 0034 section 3.5, for a user the scheduler found to have Energie on with the current consent (core reads no switch): the
     * snapshot check of [snapshotIfDue] with `settings.energyPull.maxAge` (the 15-minute pull; the failure back-off is never shorter than
     * that, EB4: at most two requests per 15 minutes), then, under the SAME lock hold, today's Body Battery report
     * when the snapshot recorded a changed latest value or it was the first snapshot of the local day (or a report is still owed from a
     * failed refresh). Null when not due, and null without any call while the light calls are paused (unlike the hourly snapshot, this
     * one obeys the shared pause). [SnapshotOutcome.AlreadyRunning] when the lock is held: nothing is called and it is no attempt. After
     * a 429 in the summary no report is asked. Writes no `sync_run` and no `sync_state`. Single caller (the scheduler); never throws.
     */
    fun energyPullIfDue(userId: UserId, failureBackoff: Duration): EnergyPullOutcome? {
        val maxAge = settings.energyPull.maxAge
        val backoff = maxOf(failureBackoff, maxAge)
        activePause()?.let { until ->
            log.info("The energy pull of user {} is held: Garmin rate-limited a light call, paused until {}", userId, until)
            return null
        }
        val now = clock.instant()
        val today = LocalDate.now(clock.withZone(settings.zone))
        if (!snapshotDue(userId, maxAge, backoff, now, today)) return null
        if (!lock.tryLock()) return EnergyPullOutcome(SnapshotOutcome.AlreadyRunning)
        holder = userId
        try {
            (availability(userId) as? SyncAvailability.Disabled)?.let {
                log.info("The energy pull of user {} is skipped: {}", userId, it.reason)
                lastAttempts[userId] = LastAttempt(now, today, failed = true)
                return EnergyPullOutcome(SnapshotOutcome.Failed("Unavailable"))
            }
            val snapshot = snapshotLocked(userId, trackBodyBattery = true)
            // ADR 0001 A1.6: an interrupt is HELD: no attempt, no failure line, the flag stays set.
            if (snapshot.interrupted) return EnergyPullOutcome(SnapshotOutcome.AlreadyRunning)
            if ((snapshot.outcome as? SnapshotOutcome.Failed)?.rateLimited == true) {
                val until = pauseLightCalls()
                log.warn("The energy pull of user {}: Garmin is rate limiting; light calls pause until {}", userId, until)
            }
            val owed = reportOwed[userId] == today
            val report = if ((snapshot.bodyBatteryChanged || owed) && snapshot.outcome !is SnapshotOutcome.Failed && activePause() == null) {
                refreshReportLocked(userId).also { reportOwed.compute(userId) { _, _ -> if (it is BodyBatteryRefresh.Done) null else today } }
            } else {
                null
            }
            val failed = snapshot.outcome is SnapshotOutcome.Failed || report is BodyBatteryRefresh.Failed
            lastAttempts[userId] = LastAttempt(now, today, failed)
            return EnergyPullOutcome(snapshot.outcome, report)
        } finally {
            holder = null
            lock.unlock()
        }
    }

    /**
     * ADR 0031 A6: fetches [userId]'s Garmin weigh-ins of today again (ONE weight call with that user's own key) and replaces
     * today's stored ones, right before a planned weigh-in push. Shares the run lock, so the pacing and back-off of ADR 0001 hold:
     * while any run or snapshot holds it, nothing is called and the answer is [WeighInRefresh.HELD]. A user that sync would not
     * run (no key, disabled) is not called ([WeighInRefresh.FAILED]); so is any Garmin failure (rejected key, 403, 429, 5xx,
     * stall): it is logged by class only and never touches `sync_run` or `sync_state`. An interrupt restores the flag and is
     * HELD. Never throws.
     *
     * A8.2: a rate limit pauses ALL refreshes of the process for [SyncSettings.refreshRateLimitPause]: until then every refresh
     * answers FAILED without asking Garmin (the stored weigh-ins decide), so one tick with many planned users makes no second call
     * into a rate limit. A8.4: a user without a key (or otherwise not synced) is logged with that reason, not as a Garmin failure.
     */
    fun refreshWeightToday(userId: UserId): WeighInRefresh {
        activePause()?.let { until ->
            log.info("Today's weigh-ins of user {} are not refreshed: Garmin rate-limited a light call, paused until {}", userId, until)
            return WeighInRefresh.FAILED
        }
        if (!lock.tryLock()) return WeighInRefresh.HELD
        holder = userId
        try {
            (availability(userId) as? SyncAvailability.Disabled)?.let {
                log.info("Today's weigh-ins of user {} are not refreshed: {}", userId, it.reason)
                return WeighInRefresh.FAILED
            }
            val today = DateRange.single(LocalDate.now(clock.withZone(settings.zone)))
            val entries = sources.forUser(userId).weight(today)
            wellness.replaceWeight(userId, today, entries)
            return WeighInRefresh.REFRESHED
        } catch (e: Exception) {
            if (e.isInterruption()) {
                Thread.currentThread().interrupt()
                return WeighInRefresh.HELD
            }
            if (e is GarminSourceException.RateLimited) {
                val until = pauseLightCalls()
                log.warn("Refreshing today's weigh-ins of user {}: Garmin is rate limiting; light calls pause until {}", userId, until)
                return WeighInRefresh.FAILED
            }
            log.warn("Refreshing today's weigh-ins of user {}: Garmin did not answer ({})", userId, e::class.simpleName)
            return WeighInRefresh.FAILED
        } finally {
            holder = null
            lock.unlock()
        }
    }

    /**
     * ADR 0001 A1: ONE poll of [userId]'s activity list: `[today - 1, today]` through the activity syncer's paging, then at most
     * `activityPoll.maxEnrichments` pending activities get their detail and FIT file. Writes no `sync_run` and no `sync_state`.
     * Takes the process-wide lock with `tryLock` (as [refreshWeightToday]): while any run, snapshot or refresh holds it, or the light
     * calls are paused after a rate limit, the answer is [PollOutcome.Held] and nothing is called. A user that sync would not run
     * is [PollOutcome.Failed]; so is any Garmin failure, logged by class only; a 429 also pauses every poll and refresh. An
     * interrupt restores the flag and is Held. Never throws.
     */
    fun pollActivities(userId: UserId): PollOutcome {
        activePause()?.let { until ->
            log.info("The activity poll of user {} is held: Garmin rate-limited a light call, paused until {}", userId, until)
            return PollOutcome.Held
        }
        if (!lock.tryLock()) return PollOutcome.Held
        holder = userId
        val inserted = mutableListOf<Long>() // owned here: a failure on a later page keeps the earlier pages' ids
        try {
            (availability(userId) as? SyncAvailability.Disabled)?.let {
                log.info("The activity poll of user {} is skipped: {}", userId, it.reason)
                return PollOutcome.Failed(rateLimited = false)
            }
            val today = LocalDate.now(clock.withZone(settings.zone))
            val syncer = ActivitySyncer(userId, sources.forUser(userId), activities, settings)
            syncer.fetchAndStore(DateRange(today.minusDays(1), today), inserted)
            syncer.enrich(settings.activityPoll.maxEnrichments, inserted.toSet())
            return PollOutcome.Done(inserted.toList())
        } catch (e: Exception) {
            if (e.isInterruption()) {
                Thread.currentThread().interrupt()
                return PollOutcome.Held
            }
            if (e is GarminSourceException.RateLimited) {
                val until = pauseLightCalls()
                log.warn("The activity poll of user {}: Garmin is rate limiting; light calls pause until {}", userId, until)
                return PollOutcome.Failed(rateLimited = true, inserted = inserted.toList())
            }
            log.warn("The activity poll of user {} failed ({})", userId, e::class.simpleName)
            return PollOutcome.Failed(rateLimited = false, inserted = inserted.toList())
        } finally {
            holder = null
            lock.unlock()
        }
    }

    /**
     * ADR 0001 A1.3: [pollActivities] when it is due, else null. Due when the poll is enabled, the local time in the sync zone is in
     * `[from, until)`, and both this user's last poll attempt and last completed full run are at least `interval` ago (in memory:
     * after a restart the first tick in the window polls). A Held poll does not count as an attempt, so the next tick tries again.
     * Single caller (the scheduler); the check is outside the lock by design.
     */
    fun pollActivitiesIfDue(userId: UserId): PollOutcome? {
        val poll = settings.activityPoll
        if (!poll.enabled) return null
        val now = clock.instant()
        val local = now.atZone(settings.zone).toLocalTime()
        if (local.isBefore(poll.from) || !local.isBefore(poll.until)) return null
        val earliest = now - poll.interval
        if (lastPollAttempts[userId]?.isAfter(earliest) == true || lastFullRuns[userId]?.isAfter(earliest) == true) return null
        return pollActivities(userId).also { if (it !is PollOutcome.Held) lastPollAttempts[userId] = now }
    }

    /**
     * Catch-up after sleep (ADR 0005), per user: a missed cron is never re-run, so a frequent check asks whether a
     * snapshot of [userId] is due. Due when BOTH hold:
     * - today's newest snapshot (sync zone) is missing or older than [maxAge];
     * - there is no last attempt for this user, OR it was for another calendar date than today (an unchanged attempt
     *   at 23:40 must not block the first snapshot after midnight), OR it is older than [failureBackoff] when it
     *   failed (a recovering network should be retried soon) or older than [maxAge] otherwise (identical values do not
     *   advance `observed_at`, so without this every tick would hit Garmin while the watch has not synced).
     * "Older" is strict: exactly the limit is not due.
     * Returns null when not due, else the outcome of [snapshotToday]. An AlreadyRunning attempt does not count.
     * Single caller (the scheduler); the check is outside the lock by design.
     */
    fun snapshotIfDue(userId: UserId, maxAge: Duration, failureBackoff: Duration): SnapshotOutcome? {
        val now = clock.instant()
        val today = LocalDate.now(clock.withZone(settings.zone))
        if (!snapshotDue(userId, maxAge, failureBackoff, now, today)) return null
        return snapshotToday(userId).also {
            if (it !is SnapshotOutcome.AlreadyRunning) lastAttempts[userId] = LastAttempt(now, today, it is SnapshotOutcome.Failed)
        }
    }

    /** The due rule of [snapshotIfDue], shared with [energyPullIfDue]. */
    private fun snapshotDue(userId: UserId, maxAge: Duration, failureBackoff: Duration, now: Instant, today: LocalDate): Boolean {
        val newest = progressRepo.latest(userId, today)
        if (newest != null && !newest.observedAt.isBefore(now - maxAge)) return false
        val last = lastAttempts[userId]
        return !(last != null && last.date == today && !last.at.isBefore(now - if (last.failed) failureBackoff else maxAge))
    }

    /**
     * Marks [userId]'s runs left RUNNING by a previous process (killed or stopped mid-run) as FAILED. Call once per
     * user at startup, before the first run. Does nothing while a run of this instance is in progress.
     */
    fun failStaleRuns(userId: UserId): Int {
        if (!lock.tryLock()) {
            log.info("Stale-run cleanup skipped: a sync run is in progress")
            return 0
        }
        try {
            return runRepo.failStaleRuns(userId, clock.instant(), STALE_RUN_ERROR).also {
                if (it > 0) log.warn("Marked {} stale sync run(s) of user {} as failed", it, userId)
            }
        } finally {
            lock.unlock()
        }
    }

    fun status(userId: UserId): SyncStatus {
        val saved = stateRepo.findAll(userId).associateBy { it.stream }
        val states = streams.map { saved[it] ?: SyncState.initial(it) }
        return SyncStatus(
            availability = availability(userId),
            running = isRunningFor(userId),
            lastRun = runRepo.latest(userId),
            streams = states,
            backfill = firstSync?.of(userId, states),
        )
    }

    private class Result(val status: SyncRunStatus, val error: String?, val abort: SyncAbort? = null)

    private fun execute(userId: UserId, run: SyncRun, trigger: SyncTrigger): Pair<SyncRun, SyncAbort?> {
        val today = LocalDate.now(clock.withZone(settings.zone))
        val result = try {
            syncAll(userId, today, trigger)
        } catch (e: Exception) {
            // Only reachable when persistence itself fails; the run row must not stay RUNNING forever.
            log.error("Sync run {} crashed", run.id, e)
            Result(SyncRunStatus.FAILED, describe(e))
        }
        val finishedAt = clock.instant()
        runRepo.finish(userId, run.id, result.status, finishedAt, result.error)
        return run.copy(status = result.status, error = result.error, finishedAt = finishedAt) to result.abort
    }

    private fun syncAll(userId: UserId, today: LocalDate, trigger: SyncTrigger): Result {
        // Built per run: the source carries this user's key, the syncers store as this user.
        val source = sources.forUser(userId)
        val syncers = streams.associateWith { streamSyncer(userId, it, source, wellness, activities, settings, progress) }
        val failed = mutableListOf<SyncStream>()
        // ADR 0001 A2: streams this run did not ask Garmin for are neither a success nor a failure of it.
        var skipped = 0
        for (stream in streams) {
            if (Thread.currentThread().isInterrupted) return interrupted(stream)
            // ADR 0019 U6: a user disabled or deleted (or whose key went away) since the previous stream stops here.
            (availability(userId) as? SyncAvailability.Disabled)?.let {
                log.info("Sync of user {} stopped at {}: no longer available", userId, stream)
                return Result(SyncRunStatus.FAILED, "$STOPPED at $stream: ${it.reason}".take(MAX_ERROR_LENGTH), SyncAbort.STOPPED)
            }
            try {
                if (!isDue(userId, stream, trigger, today)) {
                    skipped++
                    log.debug("Sync of {} skipped: nothing new expected until tomorrow", stream)
                    continue
                }
                syncStream(userId, stream, syncers.getValue(stream), today)
            } catch (e: Exception) {
                if (e.isInterruption()) {
                    // No lastError on the stream: the interrupt says nothing about Garmin or this stream.
                    log.warn("Sync interrupted at {}", stream, e)
                    return interrupted(stream)
                }
                recordFailure(userId, stream, e)
                if (e.abortsRun()) {
                    log.warn("Sync aborted at {}", stream, e)
                    val abort = if (e is GarminSourceException.RateLimited) SyncAbort.RATE_LIMITED else SyncAbort.UNAUTHORIZED
                    return Result(SyncRunStatus.FAILED, "Aborted at $stream: ${describe(e)}", abort)
                }
                log.warn("Sync of {} failed", stream, e)
                failed += stream
            }
        }
        return when {
            failed.isEmpty() -> Result(SyncRunStatus.SUCCEEDED, null)
            failed.size == streams.size - skipped -> Result(SyncRunStatus.FAILED, "All streams failed: $failed")
            else -> Result(SyncRunStatus.PARTIAL, "Failed streams: $failed")
        }
    }

    /**
     * ADR 0001 A2.2 and A2.4: [StreamCadence.due] for [stream]. The quiet check (one stored-data read) is made only for the food log
     * and only when its state could make the answer matter; every other stream is always due and costs no read.
     */
    private fun isDue(userId: UserId, stream: SyncStream, trigger: SyncTrigger, today: LocalDate): Boolean {
        if (stream != SyncStream.FOOD_LOG || trigger == SyncTrigger.MANUAL) return true
        return try {
            val state = loadState(userId, stream)
            if (!state.backfillComplete && !state.refusedForGood(clock.instant())) return true
            StreamCadence.due(stream, state, trigger, foodLogQuiet(userId, state, today), clock.instant(), settings.zone)
        } catch (e: Exception) {
            if (e.isInterruption()) throw e
            // A read that fails says nothing about Garmin or the stream: fetch as before, no failure recorded (A2.4).
            log.warn("The quiet check of {} failed ({}); it is fetched", stream, e::class.simpleName)
            true
        }
    }

    private fun interrupted(stream: SyncStream) = Result(SyncRunStatus.FAILED, "$INTERRUPTED at $stream", SyncAbort.INTERRUPTED)

    /**
     * Not a stream: local work after the stream loop, whatever its outcome (a Garmin outage or a missing key must not
     * stop it). Its failure is logged only; it never marks a stream or the run FAILED and is not a stored record.
     */
    private fun runRouteBackfill(userId: UserId) {
        val backfill = routeBackfill ?: return
        try {
            val stored = backfill.run(userId)
            log.info("Route backfill: {} routes stored", stored)
        } catch (e: Exception) {
            // Catching InterruptedException cleared the flag; restore it for the caller (scheduler shutdown).
            if (e.isInterruption()) Thread.currentThread().interrupt()
            log.warn("Route backfill failed ({})", e::class.simpleName)
        }
    }

    /** Same contract as [runRouteBackfill]: local work, failure logged only (ADR 0015 section 3). */
    private fun runStrengthBackfill(userId: UserId) {
        val backfill = strengthBackfill ?: return
        try {
            val stored = backfill.run(userId)
            log.info("Strength backfill: {} activities stored", stored)
        } catch (e: Exception) {
            if (e.isInterruption()) Thread.currentThread().interrupt()
            log.warn("Strength backfill failed ({})", e::class.simpleName)
        }
    }

    private fun syncStream(userId: UserId, stream: SyncStream, syncer: StreamSyncer, today: LocalDate) {
        var state = loadState(userId, stream)
        val keepFrom = keepFromOf(userId, today)
        val plan = SyncPlanner.plan(stream, state, today, settings, keepFrom)
        if (stream.kind == SyncStream.Kind.PER_DAY) {
            syncDays(userId, state, syncer, plan, today, SyncPlanner.floor(stream, today, settings, keepFrom))
            return
        }
        var stored = 0
        for (chunk in plan.chunks) {
            stored += syncer.sync(chunk)
            state = state.covering(chunk, clock.instant()).also { stateRepo.save(userId, it) }
        }
        if (plan.completesBackfill && !state.backfillComplete) stateRepo.save(userId, state.backfillCompleted(clock.instant()))
        stored += syncer.finish()
        log.info("Synced {}: {} chunks, {} records stored", stream, plan.chunks.size, stored)
    }

    /** ADR 0048 R41: a stream of one request per day steps over a day Garmin refuses. Throws what the stream fails with. */
    private fun syncDays(userId: UserId, start: SyncState, syncer: StreamSyncer, plan: SyncPlan, today: LocalDate, floor: LocalDate) {
        val stream = start.stream
        val walked = DayWalk(syncer, settings, clock, today) { stateRepo.save(userId, it) }.run(start, plan.chunks, floor)
        if (!walked.answered) {
            val state = walked.state.refusingAll(clock.instant())
            stateRepo.save(userId, state)
            if (stream == SyncStream.FOOD_LOG && state.refusedForGood(clock.instant()) && foodLogQuiet(userId, state, today)) {
                // R41 (c): the run is not "partly done" for a food log that had no food in it; the reason stays on the stream.
                walked.refusal?.let { recordFailure(userId, stream, it) }
                log.info("Garmin has refused {} since {} and there was no recent food in it: not counted as a failure", stream, state.refusedSince)
                return
            }
        } else if (walked.finished && plan.completesBackfill && !walked.state.backfillComplete) {
            stateRepo.save(userId, walked.state.backfillCompleted(clock.instant()))
        }
        log.info("Synced {}: {} chunks planned, {} records stored, {} days refused by Garmin", stream, plan.chunks.size, walked.stored, walked.state.refusedDays.size)
        walked.refusal?.let { throw it }
    }

    /**
     * ADR 0001 A2.1: no Garmin food in the last `food-log-quiet-days`. While Garmin refuses the whole food log, those are the days before it
     * began to (ADR 0048 R41 c): otherwise the refusal itself would make someone who logs food quiet.
     */
    private fun foodLogQuiet(userId: UserId, state: SyncState, today: LocalDate): Boolean {
        val latest = wellness.latestGarminFoodDate(userId) ?: return true
        val until = state.refusedSince?.atZone(settings.zone)?.toLocalDate() ?: today
        return latest.isBefore(until.minusDays(settings.foodLogQuietDays.toLong()))
    }

    /** A failed read of the choice fetches as usual: what is fetched too much, the nightly job removes (it never deletes on a failed read). */
    private fun keepFromOf(userId: UserId, today: LocalDate): LocalDate? = try {
        historyKeepFrom.keepFrom(userId, today)
    } catch (e: RuntimeException) {
        log.warn("The retention choice could not be read ({}); fetching as usual", e::class.simpleName)
        null
    }

    private fun recordFailure(userId: UserId, stream: SyncStream, e: Exception) {
        stateRepo.save(userId, loadState(userId, stream).failed(describe(e), clock.instant()))
    }

    private fun loadState(userId: UserId, stream: SyncStream) = stateRepo.find(userId, stream) ?: SyncState.initial(stream)

    /**
     * Persisted into `last_error` and served by the status API. Only [GarminSourceException] and [SyncLimitExceeded]
     * have messages we control (values-free, retro 003); any other exception (JDBC, mapping, ...) may quote bound
     * Garmin values, so only its class name is kept.
     */
    private fun describe(e: Exception): String {
        val valuesFree = e is GarminSourceException || e is SyncLimitExceeded || e is ActivitiesNotStored
        return (if (valuesFree) "${e::class.simpleName}: ${e.message}" else e::class.simpleName.orEmpty()).take(MAX_ERROR_LENGTH)
    }

    private companion object {
        const val MAX_ERROR_LENGTH = 500
        const val INTERRUPTED = "Run interrupted"
        const val STOPPED = "Stopped"
        const val STALE_RUN_ERROR = "interrupted (application stopped)"
        val log = LoggerFactory.getLogger(SyncService::class.java)
    }
}
